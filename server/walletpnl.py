"""Netro Pocket real-wallet analytics (Dec 2026). READ-ONLY on-chain: reads a wallet's recent Solana swaps through our
QuickNode endpoint (URL from env QN_SOLANA_HTTP, never logged or returned), prices them with CoinGecko, and computes
realized/unrealized PnL with average cost. No signing, no trading.
Budget: history capped (MAX_TXS newest txs, MAX_DAYS days), parsed txs cached on disk so refreshes only fetch new ones,
own daily credit cap POCKET_QN_DAILY_CREDITS (default 300k = under 0.4% of the 80M/month Build plan per day at worst).
Also respects the bot's shared QN_DAILY_CREDIT_CAP by reading tg_bot/data/qn_usage.json (read-only)."""
import json, os, re, threading, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone

DATA = os.environ.get("POCKET_DATA", "/home/netro/pocket/data")
SWAPS = os.path.join(DATA, "swaps")
USAGE = os.path.join(DATA, "qn_pocket.json")
SHARED_USAGE = "/home/netro/workspace/copytrade/tg_bot/data/qn_usage.json"
MAX_TXS = int(os.environ.get("POCKET_MAX_TXS", "300"))
MAX_DAYS = 30
CREDITS_PER_CALL = 30
SOL = "So11111111111111111111111111111111111111112"
STABLES = {"EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v": "USDC", "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB": "USDT"}
RESULT_TTL = 120
_LK = threading.Lock(); _SYNC = {}; _RES = {}; _META = {}
_POOL = ThreadPoolExecutor(max_workers=6, thread_name_prefix="qn")
_RATE = []; _RLK = threading.Lock()


def _day(): return time.strftime("%Y-%m-%d", time.gmtime())


def _usage():
    try:
        with open(USAGE) as fh: return json.load(fh)
    except Exception: return {}


def credits_today():
    return int((_usage().get(_day()) or {}).get("credits", 0))


def _note(calls):
    with _LK:
        d = _usage(); day = d.setdefault(_day(), {"calls": 0, "credits": 0})
        day["calls"] += calls; day["credits"] += calls * CREDITS_PER_CALL
        for k in sorted(k for k in d if k[:2] == "20")[:-30]: d.pop(k, None)
        os.makedirs(DATA, exist_ok=True); tmp = USAGE + ".tmp"
        with open(tmp, "w") as fh: json.dump(d, fh)
        os.replace(tmp, USAGE)


def budget_ok():
    if credits_today() >= int(os.environ.get("POCKET_QN_DAILY_CREDITS", "300000")): return False
    try:
        with open(SHARED_USAGE) as fh: sh = json.load(fh)
        shared = ((sh.get(_day()) or {}).get("_total") or {}).get("credits", 0)
        if shared + credits_today() >= int(os.environ.get("QN_DAILY_CREDIT_CAP") or 1_500_000): return False
    except Exception: pass
    return True


def _throttle(rps=12):
    while True:
        with _RLK:
            now = time.time(); _RATE[:] = [t for t in _RATE if now - t < 1]
            if len(_RATE) < rps: _RATE.append(now); return
        time.sleep(0.05)


def rpc(method, params, timeout=10):
    url = (os.environ.get("QN_SOLANA_HTTP") or "").strip()
    if not url or not budget_ok(): return None
    _throttle()
    body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": params}).encode()
    req = urllib.request.Request(url, data=body, headers={"Content-Type": "application/json", "User-Agent": "netro-pocket/1.1"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r: d = json.loads(r.read())
        _note(1)
        return d.get("result")
    except Exception as e:
        _note(1)
        import sys; sys.stderr.write(f"pocket qn {method} {type(e).__name__}\n")  # never the URL
        return None


# ---------- parsing ----------
def parse_tx(tx, wallet):
    """One swap dict or None. Quote side is SOL (incl. wSOL) or USDC/USDT; exactly one other mint must move the other way."""
    if not tx or not tx.get("meta") or tx["meta"].get("err") is not None: return None
    meta = tx["meta"]; msg = tx["transaction"]["message"]
    keys = [k["pubkey"] if isinstance(k, dict) else k for k in msg.get("accountKeys", [])]
    if wallet not in keys: return None
    wi = keys.index(wallet)
    sol = (meta["postBalances"][wi] - meta["preBalances"][wi]) / 1e9
    if wi == 0: sol += meta.get("fee", 0) / 1e9  # fee shown separately
    deltas = {}
    for side, sign in (("preTokenBalances", -1), ("postTokenBalances", 1)):
        for b in meta.get(side) or []:
            if b.get("owner") != wallet: continue
            amt = float((b.get("uiTokenAmount") or {}).get("uiAmountString") or 0)
            deltas[b["mint"]] = deltas.get(b["mint"], 0.0) + sign * amt
    sol += deltas.pop(SOL, 0.0)
    stab = {m: deltas.pop(m) for m in list(deltas) if m in STABLES}
    others = {m: v for m, v in deltas.items() if abs(v) > 1e-12}
    if len(others) != 1: return None
    mint, q = next(iter(others.items()))
    stable_usd = sum(stab.values())
    if abs(stable_usd) >= 0.01 and (stable_usd > 0) != (q > 0): quote_sol, quote_usd = 0.0, -stable_usd
    elif abs(sol) >= 0.0005 and (sol > 0) != (q > 0): quote_sol, quote_usd = -sol, 0.0
    else: return None
    # quote_* > 0 means paid (buy), < 0 means received (sell)
    return {"sig": tx["transaction"]["signatures"][0], "ts": tx.get("blockTime") or 0, "mint": mint, "qty": q,
            "sol": round(quote_sol, 9), "usd": round(quote_usd, 6), "fee": meta.get("fee", 0) / 1e9}


def _load_cache(wallet):
    try:
        with open(os.path.join(SWAPS, wallet + ".json")) as fh: return json.load(fh)
    except Exception: return {"seen": [], "swaps": [], "newest": None}


def _save_cache(wallet, c):
    os.makedirs(SWAPS, exist_ok=True); p = os.path.join(SWAPS, wallet + ".json"); tmp = p + ".tmp"
    with open(tmp, "w") as fh: json.dump(c, fh)
    os.replace(tmp, p)


def sync(wallet):
    st = _SYNC[wallet]
    try:
        c = _load_cache(wallet); cutoff = time.time() - MAX_DAYS * 86400
        sigs, before = [], None
        while len(sigs) < MAX_TXS:
            params = {"limit": min(1000, MAX_TXS - len(sigs))}
            if before: params["before"] = before
            if c.get("newest"): params["until"] = c["newest"]
            page = rpc("getSignaturesForAddress", [wallet, params])
            if page is None: st["error"] = "busy"; break
            page = [s for s in page if (s.get("blockTime") or 0) >= cutoff]
            sigs += [s for s in page if not s.get("err")]
            if len(page) < params["limit"]: break
            before = page[-1]["signature"]
        seen = set(c.get("seen", []))
        todo = [s["signature"] for s in sigs if s["signature"] not in seen]
        st["total"] = len(todo); st["done"] = 0
        def one(sig):
            tx = rpc("getTransaction", [sig, {"encoding": "jsonParsed", "maxSupportedTransactionVersion": 1, "commitment": "confirmed"}])
            st["done"] += 1
            return sig, tx
        new_swaps = []; missed = 0
        for sig, tx in _POOL.map(one, todo):
            if tx is None: missed += 1; continue
            seen.add(sig)
            s = parse_tx(tx, wallet)
            if s: new_swaps.append(s)
        if sigs and not st.get("error") and not missed: c["newest"] = sigs[0]["signature"]
        if missed: st["error"] = "partial"
        swaps = {s["sig"]: s for s in c.get("swaps", []) + new_swaps}
        c["swaps"] = sorted([s for s in swaps.values() if s["ts"] >= cutoff], key=lambda s: s["ts"])
        c["seen"] = list(seen)[-3000:]; c["scanned_ts"] = time.time()
        c["scanned"] = max(len(c["seen"]), c.get("scanned", 0))
        _save_cache(wallet, c)
        with _LK: _RES.pop(wallet, None)
    except Exception as e:
        import sys; sys.stderr.write(f"pocket sync error {type(e).__name__}: {e}\n"); st["error"] = "server"
    finally:
        st["running"] = False; st["finished"] = time.time()


def start_sync(wallet, force=False):
    with _LK:
        st = _SYNC.get(wallet)
        if st and st.get("running"): return st
        if st and not force and time.time() - st.get("finished", 0) < 90: return st
        st = _SYNC[wallet] = {"running": True, "total": 0, "done": 0, "error": None, "finished": 0}
    threading.Thread(target=sync, args=(wallet,), daemon=True).start()
    return st


# ---------- pricing (CoinGecko, server side) ----------
def sol_history(cg):
    hit = _META.get("solhist")
    if hit and time.time() - hit[0] < 3600: return hit[1]
    d = cg("/coins/solana/market_chart", {"vs_currency": "usd", "days": "31"})
    pts = (d or {}).get("prices") or []
    if pts: _META["solhist"] = (time.time(), pts)
    return pts or (hit[1] if hit else [])


def sol_at(pts, ts):
    if not pts: return None
    lo, hi = 0, len(pts) - 1; t = ts * 1000
    while lo < hi:
        mid = (lo + hi) // 2
        if pts[mid][0] < t: lo = mid + 1
        else: hi = mid
    return pts[lo][1]


def token_info(cg, mints):
    """{mint: {symbol, name, image, price, change24}} via CoinGecko onchain multi-token endpoint (30 per call, 60 s cache)."""
    out = {}; need = []
    for m in mints:
        hit = _META.get(("tok", m))
        if hit and time.time() - hit[0] < 60: out[m] = hit[1]
        else: need.append(m)
    for i in range(0, len(need), 30):
        chunk = need[i:i + 30]
        d = cg(f"/onchain/networks/solana/tokens/multi/{','.join(chunk)}", {"include": "top_pools"})
        rows = (d or {}).get("data") or []
        got = {}
        for r in rows:
            a = r.get("attributes") or {}
            try: px = float(a.get("price_usd")) if a.get("price_usd") is not None else None
            except Exception: px = None
            img = a.get("image_url"); img = img if isinstance(img, str) and img.startswith("https://") else None
            got[a.get("address")] = {"symbol": a.get("symbol") or "?", "name": a.get("name") or "", "image": img, "price": px}
        for m in chunk:
            v = got.get(m) or {"symbol": None, "name": "", "image": None, "price": None}
            if d is not None: _META[("tok", m)] = (time.time(), v)
            out[m] = v
    return out


def balances(wallet):
    """{mint: ui amount} for the wallet's SPL + Token-2022 accounts (2 calls)."""
    out = {}
    for prog in ("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA", "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"):
        r = rpc("getTokenAccountsByOwner", [wallet, {"programId": prog}, {"encoding": "jsonParsed"}])
        if r is None: return None
        for acc in r.get("value") or []:
            info = ((acc.get("account") or {}).get("data") or {}).get("parsed", {}).get("info", {})
            amt = float((info.get("tokenAmount") or {}).get("uiAmountString") or 0)
            if amt > 0: out[info.get("mint")] = out.get(info.get("mint"), 0) + amt
    return out


# ---------- analytics ----------
def build(wallet, cg):
    with _LK:
        hit = _RES.get(wallet)
        if hit and time.time() - hit[0] < RESULT_TTL: return hit[1]
    c = _load_cache(wallet)
    swaps = c.get("swaps", [])
    out = {"wallet": wallet, "scanned": c.get("scanned", 0), "scanned_ts": int(c.get("scanned_ts", 0)), "window_days": MAX_DAYS,
           "max_txs": MAX_TXS, "has_activity": bool(swaps), "attribution": "Prices by CoinGecko", "generated": int(time.time())}
    if not swaps:
        return out
    pts = sol_history(cg)
    pos = {}; closed = {}; days = {}
    wk_from = time.time() - 7 * 86400; wk = {}   # 1.4.0 weekly card: realized PnL and cost basis of sells in the last 7 days, per token
    for s in swaps:
        usd = s["usd"] if s["usd"] else (s["sol"] * (sol_at(pts, s["ts"]) or 0))
        s["usd_val"] = usd
        p = pos.setdefault(s["mint"], {"qty": 0.0, "cost": 0.0, "bought": 0.0, "realized": 0.0, "sold_cost": 0.0, "buys": 0, "sells": 0, "last": 0})
        p["last"] = max(p["last"], s["ts"])
        if s["qty"] > 0:  # buy
            p["qty"] += s["qty"]; p["cost"] += usd; p["bought"] += usd; p["buys"] += 1
        else:
            sold = -s["qty"]; proceeds = -usd; p["sells"] += 1
            if p["qty"] <= 0: continue  # bought before the window: cost unknown, skip
            frac = min(1.0, sold / p["qty"]); cbasis = p["cost"] * frac
            matched = proceeds * min(1.0, p["qty"] / sold) if sold > 0 else 0
            pl = matched - cbasis
            p["realized"] += pl; p["sold_cost"] += cbasis
            p["qty"] -= min(sold, p["qty"]); p["cost"] -= cbasis
            day = time.strftime("%Y-%m-%d", time.gmtime(s["ts"] + 3600))
            days[day] = days.get(day, 0.0) + pl
            if s["ts"] >= wk_from:
                w = wk.setdefault(s["mint"], {"pl": 0.0, "cost": 0.0}); w["pl"] += pl; w["cost"] += cbasis
    mints = list(pos.keys())[-90:]
    info = token_info(cg, mints)
    bal = balances(wallet)
    open_rows, trades = [], []
    for m, p in pos.items():
        meta = info.get(m) or {}
        sym = meta.get("symbol") or (m[:4] + "…")
        if p["sold_cost"] > 0:
            trades.append({"mint": m, "symbol": sym, "image": meta.get("image"), "pl": round(p["realized"], 2),
                           "pct": round(p["realized"] / p["sold_cost"] * 100, 1), "ts": p["last"]})
        held = p["qty"] if bal is None else min(p["qty"], bal.get(m, 0.0))
        if held > 0 and p["cost"] > 0.01:
            cost = p["cost"] * (held / p["qty"]) if p["qty"] else 0
            px = meta.get("price")
            row = {"mint": m, "symbol": sym, "image": meta.get("image"), "qty": held, "cost": round(cost, 2), "price": px}
            if px is not None:
                row["value"] = round(held * px, 2); row["pnl"] = round(row["value"] - cost, 2)
                row["pct"] = round(row["pnl"] / cost * 100, 1) if cost else None
            open_rows.append(row)
    realized = round(sum(t["pl"] for t in trades), 2)
    priced = [r for r in open_rows if r.get("value") is not None]
    unreal = round(sum(r["pnl"] for r in priced), 2)
    wins = sum(1 for t in trades if t["pl"] > 0)
    now = time.time(); series = []; run = 0.0
    for i in range(MAX_DAYS - 1, -1, -1):
        d = time.strftime("%Y-%m-%d", time.gmtime(now + 3600 - i * 86400))
        run += days.get(d, 0.0); series.append({"day": d[8:], "cum": round(run, 2)})
    vol = sum(abs(s["usd_val"]) for s in swaps)
    out.update({
        "tiles": {"realized": realized, "unrealized": unreal, "total": round(realized + unreal, 2), "win_rate": round(100 * wins / len(trades)) if trades else None,
                  "wins": wins, "closed": len(trades), "swaps": len(swaps), "volume": round(vol, 2), "open_value": round(sum(r["value"] for r in priced), 2)},
        "series": series,
        "open": sorted(open_rows, key=lambda r: -(r.get("value") if r.get("value") is not None else r["cost"])),
        "best": max(trades, key=lambda t: t["pct"]) if trades and max(t["pct"] for t in trades) > 0 else None,
        "worst": min(trades, key=lambda t: t["pct"]) if trades and min(t["pct"] for t in trades) < 0 else None,
        "recent": [{"mint": s["mint"], "symbol": (info.get(s["mint"]) or {}).get("symbol") or s["mint"][:4] + "…", "side": "buy" if s["qty"] > 0 else "sell",
                    "usd": round(abs(s["usd_val"]), 2), "ts": s["ts"], "sig": s["sig"]} for s in reversed(swaps[-12:])],
        "balances_ok": bal is not None})
    # Weekly snapshot. pct = realized profit from sells in the last 7 days / the average-cost basis of what was sold.
    wrows = [{"mint": m, "symbol": (info.get(m) or {}).get("symbol") or (m[:4] + "…"), "pl": round(v["pl"], 2),
              "pct": round(v["pl"] / v["cost"] * 100, 1) if v["cost"] > 0 else None} for m, v in wk.items() if v["cost"] > 0]
    if wrows:
        wpl = sum(v["pl"] for v in wk.values()); wcost = sum(v["cost"] for v in wk.values())
        out["week"] = {"from": int(wk_from), "realized": round(wpl, 2), "cost": round(wcost, 2), "pct": round(wpl / wcost * 100, 1) if wcost > 0 else None,
                       "closes": len(wrows), "best": max(wrows, key=lambda r: r["pct"] if r["pct"] is not None else -1e9),
                       "worst": min(wrows, key=lambda r: r["pct"] if r["pct"] is not None else 1e9),
                       "definition": "Realized profit from your sells in the last 7 days, divided by what those tokens cost you (average cost)."}
    with _LK: _RES[wallet] = (time.time(), out)
    return out
