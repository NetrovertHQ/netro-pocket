"""Netro Pocket 1.4.0 read-only market features (Dec 2026): chart preview, top traders on a watched token, a trader's recent
trades, wallet holdings (tokenized stocks and other non-crypto assets tagged), and a one-line "why it moved".
Everything here is READ-ONLY: CoinGecko on-chain data (key stays on the server, never logged), plus the existing QuickNode
swap parser (walletpnl) as a cached fallback for a trader's trades. Nothing here writes bot or user files."""
import calendar, json, os, re, sys, threading, time, urllib.request, urllib.error
from urllib.parse import urlencode

CG = "https://pro-api.coingecko.com/api/v3"
SOL = "So11111111111111111111111111111111111111112"
QUOTES = {SOL: "SOL", "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v": "USDC", "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB": "USDT"}
B58RE = re.compile(r"^[1-9A-HJ-NP-Za-km-z]{32,44}$")
BOT_TRADES = 10000            # buys + sells above this = "likely bot" (light mark only)
_LK = threading.Lock()
_C = {}                       # (kind, key) -> (t, value)
STATS = {"calls": 0, "errors": 0}


def _env(n, d=""): return (os.environ.get(n) or d).strip()


def cg(path, params=None, timeout=8):
    """(status, json|None). status 0 = network error. Never logs the key or the full URL."""
    k = _env("COINGECKO_API_KEY")
    if not k: return 0, None
    url = CG + path + ("?" + urlencode(params) if params else "")
    req = urllib.request.Request(url, headers={"x-cg-pro-api-key": k, "accept": "application/json", "user-agent": "netro-pocket/1.4"})
    STATS["calls"] += 1
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r: return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        if e.code != 404: STATS["errors"] += 1; sys.stderr.write(f"pocketx cg {e.code} {path.split('/')[1:4]}\n")
        return e.code, None
    except Exception as e:
        STATS["errors"] += 1; sys.stderr.write(f"pocketx cg error {type(e).__name__}\n"); return 0, None


def _get(kind, key, ttl):
    with _LK:
        hit = _C.get((kind, key))
    return hit[1] if hit and time.time() - hit[0] < ttl else None


def _put(kind, key, val):
    with _LK:
        _C[(kind, key)] = (time.time(), val)
        if len(_C) > 5000:
            for k in sorted(_C, key=lambda k: _C[k][0])[:1500]: _C.pop(k, None)
    return val


def _f(x):
    try: return float(x) if x is not None else None
    except Exception: return None


# ---------- chart preview ----------
TF = {"30s": ("second", 30, 30, 20), "1m": ("minute", 1, 60, 20), "5m": ("minute", 5, 300, 60), "15m": ("minute", 15, 900, 120)}
POINTS = 60


def fill(rows, step, n=POINTS, now=None):
    """rows = [[ts, o, h, l, c, v], ...] in any order. Returns n [ts, close] points on a fixed grid ending at the newest candle,
    gaps (intervals with no trades) carry the previous close forward. Leading gaps before the first candle take its open."""
    return [[p[0], p[4]] for p in fill_ohlc(rows, step, n, now)]


def fill_ohlc(rows, step, n=POINTS, now=None):
    """1.4.1: same grid and gap rules as fill(), returning n [ts, open, high, low, close] candles.
    A gap (interval with no trades) is a flat candle: open = high = low = close = the previous close.
    Leading gaps before the first candle are flat at its open. A candle whose own open/high/low is missing falls back to its close."""
    rows = sorted((r for r in rows if r and len(r) >= 5 and _f(r[4]) is not None), key=lambda r: r[0])
    if not rows: return []
    last = int(rows[-1][0]); start = last - (n - 1) * step
    by = {int(r[0]) // step * step: r for r in rows}
    first_open = _f(rows[0][1]) or _f(rows[0][4])
    before = [r for r in rows if int(r[0]) < start]
    prev = _f(before[-1][4]) if before else first_open
    out = []
    for i in range(n):
        t = start + i * step
        r = by.get(t // step * step)
        if r is None:
            out.append([t, prev, prev, prev, prev]); continue
        c = _f(r[4]); o = _f(r[1]); h = _f(r[2]); l = _f(r[3])
        o = c if o is None else o; h = c if h is None else h; l = c if l is None else l
        out.append([t, o, max(h, o, c), min(l, o, c), c])
        prev = c
    return out


def chart(mint, tf):
    if not isinstance(mint, str) or not B58RE.match(mint): return 400, {"error": "bad_mint", "message": "That doesn't look like a Solana token address."}
    if tf not in TF: return 400, {"error": "bad_tf", "message": "Pick 30s, 1m, 5m or 15m."}
    frame, agg, step, ttl = TF[tf]
    hit = _get("chart", (mint, tf), ttl)
    if hit: return 200, hit
    st, d = cg(f"/onchain/networks/solana/tokens/{mint}/ohlcv/{frame}",
               {"aggregate": str(agg), "limit": str(POINTS + 10), "currency": "usd", "include_empty_intervals": "true"})
    if st == 404: return 200, _put("chart", (mint, tf), {"mint": mint, "tf": tf, "step": step, "points": [], "candles": [], "empty": True, "attribution": "Data by CoinGecko"})
    if st != 200 or not d: return 503, {"error": "busy", "message": "Chart data is resting. Try again in a moment."}
    rows = ((d.get("data") or {}).get("attributes") or {}).get("ohlcv_list") or []
    candles = fill_ohlc(rows, step)
    pts = [[p[0], p[4]] for p in candles]   # unchanged [ts, close] points, so 1.4.0 keeps working
    ch = None
    if len(pts) >= 2 and pts[0][1] and pts[-1][1]: ch = round((pts[-1][1] / pts[0][1] - 1) * 100, 2)
    out = {"mint": mint, "tf": tf, "step": step, "points": pts, "candles": candles, "change_pct": ch, "empty": not pts, "updated": int(time.time()), "attribution": "Data by CoinGecko"}
    return 200, _put("chart", (mint, tf), out)


# ---------- top traders on a watched token ----------
def traders(mint):
    if not isinstance(mint, str) or not B58RE.match(mint): return 400, {"error": "bad_mint", "message": "That doesn't look like a Solana token address."}
    hit = _get("traders", mint, 600)
    if hit: return 200, hit
    st, d = cg(f"/onchain/networks/solana/tokens/{mint}/top_traders", {"traders": "10", "sort": "realized_pnl_usd_desc"})
    if st == 404:
        return 200, _put("traders", mint, {"mint": mint, "available": False, "traders": [], "attribution": "Data by CoinGecko"})
    if st != 200 or not d: return 503, {"error": "busy", "message": "Top traders are resting. Try again in a moment."}
    rows = (((d.get("data") or {}).get("attributes") or {}).get("traders")) or []
    out = []
    for r in rows:
        a = r.get("address")
        if not isinstance(a, str) or not B58RE.match(a): continue
        buys, sells = int(r.get("total_buy_count") or 0), int(r.get("total_sell_count") or 0)
        out.append({"address": a, "realized": _f(r.get("realized_pnl_usd")), "unrealized": _f(r.get("unrealized_pnl_usd")),
                    "buys": buys, "sells": sells, "bought_usd": _f(r.get("total_buy_usd")), "sold_usd": _f(r.get("total_sell_usd")),
                    "likely_bot": buys + sells > BOT_TRADES})
    out.sort(key=lambda t: -(t["realized"] or 0))
    return 200, _put("traders", mint, {"mint": mint, "available": bool(out), "traders": out, "updated": int(time.time()),
                                        "attribution": "Data by CoinGecko (top traders are in beta)"})


# ---------- one trader's recent trades ----------
def _side(frm, to):
    if frm in QUOTES and to not in QUOTES: return "buy", to
    if to in QUOTES and frm not in QUOTES: return "sell", frm
    return None, None


def _ts(s):
    try: return int(calendar.timegm(time.strptime(s[:19], "%Y-%m-%dT%H:%M:%S")))
    except Exception: return 0


def _from_cg(addr):
    st, d = cg(f"/onchain/networks/solana/wallets/{addr}/trades")
    if st != 200 or d is None: return None
    out = []
    for r in d.get("data") or []:
        a = r.get("attributes") or {}
        if a.get("is_anomalous"): continue
        side, mint = _side(a.get("from_token_address"), a.get("to_token_address"))
        if not side: continue
        qty = _f(a.get("to_token_amount") if side == "buy" else a.get("from_token_amount"))
        px = _f(a.get("price_to_in_usd") if side == "buy" else a.get("price_from_in_usd"))
        out.append({"side": side, "mint": mint, "qty": qty, "price": px, "usd": _f(a.get("volume_in_usd")) or 0.0,
                    "ts": _ts(a.get("block_timestamp") or ""), "sig": a.get("tx_hash")})
    return out


def _from_chain(addr, walletpnl, sol_px):
    """Pocket's own QuickNode swap parser (cached on disk, budget-capped). Starts a background sync; returns what's parsed so far."""
    st = walletpnl.start_sync(addr)
    c = walletpnl._load_cache(addr)
    out = []
    for s in c.get("swaps") or []:
        usd = abs(s.get("usd") or 0) or abs((s.get("sol") or 0) * (sol_px or 0))
        side = "buy" if s.get("qty", 0) > 0 else "sell"
        q = abs(s.get("qty") or 0)
        out.append({"side": side, "mint": s.get("mint"), "qty": q, "price": (usd / q) if q else None, "usd": usd, "ts": s.get("ts") or 0, "sig": s.get("sig")})
    return out, bool((st or {}).get("running"))


def trader(addr, focus, walletpnl, cg_simple, allow_chain=True):
    if not isinstance(addr, str) or not B58RE.match(addr): return 400, {"error": "bad_address", "message": "That doesn't look like a Solana wallet."}
    focus = focus if isinstance(focus, str) and B58RE.match(focus or "") else None
    hit = _get("trader", addr, 300)
    if hit and not hit.get("syncing"): return 200, _shape(hit, focus)
    trades = _from_cg(addr); source = "coingecko"; syncing = False
    if not trades:
        if not allow_chain:
            return 200, {"address": addr, "source": "none", "syncing": False, "buys": [], "notable": [], "message": "No recent trades found for this wallet."}
        sp = None
        try: sp = ((cg_simple("/simple/price", {"ids": "solana", "vs_currencies": "usd"}) or {}).get("solana") or {}).get("usd")
        except Exception: pass
        trades, syncing = _from_chain(addr, walletpnl, sp); source = "onchain"
    trades.sort(key=lambda t: -t["ts"])
    mints = list(dict.fromkeys(t["mint"] for t in trades if t["mint"]))[:60]
    info = walletpnl.token_info(cg_simple, mints) if mints else {}
    for t in trades:
        m = info.get(t["mint"]) or {}
        t["symbol"] = m.get("symbol") or (t["mint"][:4] + "…")
        t["usd"] = round(t["usd"], 2)
    val = {"address": addr, "source": source, "syncing": syncing, "trades": trades[:200], "updated": int(time.time()), "attribution": "Data by CoinGecko"}
    _put("trader", addr, val)
    return 200, _shape(val, focus)


def _shape(v, focus):
    tr = v.get("trades") or []
    buys = [t for t in tr if t["side"] == "buy"][:10]
    notable = sorted(tr, key=lambda t: -t["usd"])[:5]
    out = {k: v[k] for k in ("address", "source", "syncing", "updated", "attribution") if k in v}
    out["buys"] = buys; out["notable"] = notable
    if focus: out["focus"] = [t for t in tr if t["mint"] == focus][:10]
    if not tr: out["message"] = "Still reading this wallet's swaps. Check back in a minute." if v.get("syncing") else "No recent trades found for this wallet."
    return out


# ---------- holdings (tokenized stocks and other non-crypto assets tagged) ----------
STOCK_CATS = ("tokenized-stock", "xstocks-ecosystem", "tokenized-exchange-traded-funds-etfs")
RWA_CATS = ("tokenized-gold", "tokenized-silver", "tokenized-commodities", "tokenized-treasuries", "tokenized-t-bills", "real-estate")


def asset_tags():
    """{coingecko_coin_id: 'Stock' | 'RWA'} from CoinGecko categories, cached for a day (about 10 to 15 calls a day)."""
    hit = _get("tags", "all", 86400)
    if hit is not None: return hit
    tags = {}; ok = False
    for cats, label in ((RWA_CATS, "RWA"), (STOCK_CATS, "Stock")):   # Stock wins when a coin is in both
        for cat in cats:
            for page in range(1, 5):
                st, d = cg("/coins/markets", {"vs_currency": "usd", "category": cat, "per_page": "250", "page": str(page)})
                if st != 200 or not isinstance(d, list): break
                ok = True
                for c in d:
                    if c.get("id"): tags[c["id"]] = label
                if len(d) < 250: break
    if not ok:
        old = _C.get(("tags", "all"))
        return old[1] if old else {}
    return _put("tags", "all", tags)


def holdings(wallet):
    """Current token balances of the signed-in wallet from CoinGecko wallet data, with a Stock or RWA tag. 60 s cache."""
    hit = _get("hold", wallet, 60)
    if hit: return 200, hit
    st, d = cg(f"/onchain/wallets/{wallet}/balances", {"networks": "solana"})
    if st != 200 or not d: return 503, {"error": "busy", "message": "Holdings are resting. Try again in a moment."}
    bal = (((d.get("data") or {}).get("attributes") or {}).get("balances")) or []
    tags = asset_tags()
    rows = []
    for b in bal:
        m = b.get("address")
        if not isinstance(m, str) or m in QUOTES or b.get("network") not in (None, "solana"): continue
        if str(b.get("symbol") or "").upper() in ("SOL", "WSOL", "USDC", "USDT"): continue   # cash, not a holding
        qty, px, val = _f(b.get("balance")), _f(b.get("price_usd")), _f(b.get("value_usd"))
        if not qty or qty <= 0: continue
        if val is None and px is not None: val = qty * px
        tag = tags.get(b.get("coingecko_coin_id") or "")
        if (val or 0) < 1 and not tag: continue   # dust and spam airdrops stay out
        rows.append({"mint": m, "symbol": b.get("symbol") or (m[:4] + "…"), "name": b.get("name") or "", "qty": qty, "price": px,
                     "value": round(val, 2) if val is not None else None, "change_24h": _f(b.get("h24_price_change_percentage")), "tag": tag})
    rows.sort(key=lambda r: -(r["value"] or 0))
    out = {"wallet": wallet, "holdings": rows[:50], "updated": int(time.time()), "attribution": "Data by CoinGecko"}
    return 200, _put("hold", wallet, out)


# ---------- one-line "why it moved" (reuses the bot's cgmove, read-only CoinGecko data) ----------
_TAG = re.compile(r"<[^>]+>")


def why(mint):
    if not isinstance(mint, str) or not B58RE.match(mint): return 400, {"error": "bad_mint", "message": "That doesn't look like a Solana token address."}
    hit = _get("why", mint, 300)
    if hit: return 200, hit
    try:
        import cgmove, html as _h
    except Exception:
        return 503, {"error": "off", "message": "Why it moved is resting right now."}
    if not cgmove.enabled(): return 200, {"mint": mint, "line": None, "off": True}
    note, ok = cgmove.note(mint)
    if not ok: return 503, {"error": "busy", "message": "Couldn't load why it moved right now."}
    line = None
    for raw in note.split("\n"):
        t = _h.unescape(_TAG.sub("", raw)).strip()
        if t.startswith("👉"): line = t.lstrip("👉").strip(); break
    if line is None:
        plain = _h.unescape(_TAG.sub("", note)).strip()
        line = plain.split("\n")[0] if plain else None
    if line and line.lower().startswith("what stands out:"): line = line[len("what stands out:"):].strip()
    if line: line = line[0].upper() + line[1:]
    return 200, _put("why", mint, {"mint": mint, "line": line, "attribution": "From market data by CoinGecko, not news"})


# ---------- 1.4.2 token logos ----------
IMG_TTL = 24 * 3600          # a found logo is kept a day
IMG_MISS_TTL = 3600          # "no logo" is retried after an hour
_PLACEHOLDER = re.compile(r"missing|placeholder", re.I)


def clean_image(u):
    """https URL of a real logo, or None for missing/placeholder images (CoinGecko uses .../missing.png)."""
    if not isinstance(u, str) or not u.startswith("https://"): return None
    path = u.split("?", 1)[0]
    return None if _PLACEHOLDER.search(path.rsplit("/", 1)[-1]) or "/missing." in path else u


def images(mints, net="solana"):
    """{mint: image_url or None}, cached per (network, mint). One CoinGecko onchain multi-token call per 30 uncached mints."""
    out = {}; need = []; now = time.time()
    for m in dict.fromkeys(m for m in mints if isinstance(m, str) and m):
        with _LK: hit = _C.get(("img", (net, m.lower())))
        if hit and now - hit[0] < (IMG_TTL if hit[1] else IMG_MISS_TTL): out[m] = hit[1]
        else: need.append(m)
    for i in range(0, len(need), 30):
        chunk = need[i:i + 30]
        st, d = cg(f"/onchain/networks/{net}/tokens/multi/{','.join(chunk)}")
        if st != 200 or not isinstance(d, dict):
            for m in chunk: out.setdefault(m, None)   # temporary failure: not cached, retried next time
            continue
        got = {}
        for r in d.get("data") or []:
            a = r.get("attributes") or {}
            if isinstance(a.get("address"), str): got[a["address"].lower()] = clean_image(a.get("image_url"))
        for m in chunk:
            v = got.get(m.lower())
            _put("img", (net, m.lower()), v)
            out[m] = v
    return out


def add_images(rows, key="mint", net="solana", net_key=None, net_map=None):
    """Adds image_url to each row in place (additive). net_key/net_map: per-row chain for multi-chain practice bags."""
    try:
        groups = {}
        for r in rows or []:
            if not isinstance(r, dict) or not r.get(key): continue
            n = net
            if net_key:
                n = (net_map or {}).get(str(r.get(net_key) or "").lower())
                if not n: r["image_url"] = None; continue
            groups.setdefault(n, []).append(r)
        for n, rs in groups.items():
            got = images([r[key] for r in rs], n)
            for r in rs: r["image_url"] = logo_out(got.get(r[key]))
    except Exception as e:
        sys.stderr.write(f"pocketx images {type(e).__name__}\n")
    return rows


# ---------- logo proxy ----------
# assets.geckoterminal.com answers 403 to the app's default "okhttp" User-Agent, so those logos are served through Pocket instead.
PROXY_HOSTS = ("assets.geckoterminal.com",)
LOGO_BASE = (_env("POCKET_PUBLIC_API", "https://pocket.netroverthq.com/pocket/api")).rstrip("/")
_LOGOS = {}                  # url -> (t, content_type, bytes)
LOGO_TTL = 24 * 3600
LOGO_MAX = 3_000_000


def logo_out(u):
    """URL the app should load: blocked-host logos go through /logo on our API, everything else unchanged."""
    if not u: return u
    try:
        from urllib.parse import urlparse, quote
        p = urlparse(u)
        if p.hostname in PROXY_HOSTS:
            return LOGO_BASE + "/logo?u=" + quote(u, safe="")
    except Exception: pass
    return u


def fetch_logo(u):
    """(status, content_type, bytes). Only https URLs on PROXY_HOSTS; cached a day in memory."""
    from urllib.parse import urlparse
    if not isinstance(u, str) or len(u) > 500 or not u.startswith("https://"): return 400, None, None
    p = urlparse(u)
    if p.hostname not in PROXY_HOSTS or p.username or p.port: return 400, None, None
    with _LK: hit = _LOGOS.get(u)
    if hit and time.time() - hit[0] < LOGO_TTL: return 200, hit[1], hit[2]
    req = urllib.request.Request(u, headers={"user-agent": "netro-pocket/1.4", "accept": "image/*"})
    try:
        with urllib.request.urlopen(req, timeout=8) as r:
            ct = (r.headers.get("content-type") or "").split(";")[0].strip().lower()
            b = r.read(LOGO_MAX + 1)
    except urllib.error.HTTPError as e:
        return (404 if e.code == 404 else 502), None, None
    except Exception:
        return 502, None, None
    if not ct.startswith("image/") or not b or len(b) > LOGO_MAX: return 502, None, None
    with _LK:
        _LOGOS[u] = (time.time(), ct, b)
        if len(_LOGOS) > 1500:
            for k in sorted(_LOGOS, key=lambda k: _LOGOS[k][0])[:500]: _LOGOS.pop(k, None)
    return 200, ct, b
