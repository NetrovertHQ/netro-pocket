"""Netro Pocket API (Dec 2026, Long Tail Seeker track). Own service on 127.0.0.1:8788 behind nginx HTTPS at /pocket/api/.
READ-ONLY on bot data: reads practice/users/<chat>.json through dashboard.build (read-only). Never imports trading code,
never writes bot files. Its only writes are its own wallet<->chat links in POCKET_DATA/links.json.
CoinGecko key stays on the server (x-cg-pro-api-key), never sent to the app, never logged."""
import base64, hashlib, hmac, json, os, re, secrets, sys, threading, time
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlencode, urlparse, parse_qs
import urllib.request

BOT_DIR = os.environ.get("POCKET_BOT_DIR", "/home/netro/workspace/copytrade/tg_bot")
HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.environ.get("POCKET_DATA", os.path.join(HERE, "data"))
sys.path.insert(0, HERE); sys.path.append(BOT_DIR)
import dashboard, pocketlink, pocketq, walletpnl  # dashboard.py is the bot's read-only stats builder
import pocketx  # 1.4.0: chart, top traders, trader trades, holdings, why it moved (read-only CoinGecko)
import pocketauth

CG = "https://pro-api.coingecko.com/api/v3"
NET = {"solana": "solana", "sol": "solana", "base": "base", "ethereum": "eth", "eth": "eth", "bsc": "bsc", "bnb": "bsc",
       "robinhood": "robinhood", "elysium": "elysium", "hyperevm": "hyperevm", "avalanche": "avax", "arbitrum": "arbitrum",
       "polygon": "polygon_pos", "ink": "ink"}
CHAIN_LABEL = {"solana": "Solana", "base": "Base", "eth": "Ethereum", "bsc": "BNB", "robinhood": "Robinhood", "elysium": "Elysium",
               "hyperevm": "HyperEVM", "avax": "Avalanche", "arbitrum": "Arbitrum", "polygon_pos": "Polygon", "ink": "Ink"}
MAX_PRICED = 60
LK = threading.Lock(); LIM = pocketauth.Limiter(); PX = {}; MKT = {}; ME = {}
STATS = {"cg_calls": 0, "cg_errors": 0}


def env(n, d=""): return (os.environ.get(n) or d).strip()
def _secret():
    s = env("POCKET_SECRET"); return s.encode() if len(s) >= 32 else None
def b64(b): return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


# ---------- links (own file, atomic writes) ----------
def _links():
    try:
        with open(os.path.join(DATA, "links.json")) as fh: return json.load(fh)
    except Exception: return {}


def _save_links(d):
    os.makedirs(DATA, exist_ok=True); p = os.path.join(DATA, "links.json"); tmp = p + ".tmp"
    with open(tmp, "w") as fh: json.dump(d, fh)
    os.replace(tmp, p)


def chat_for(wallet): return (_links().get(wallet) or {}).get("chat")


# ---------- CoinGecko (server side only) ----------
def cg(path, params=None, timeout=6):
    k = env("COINGECKO_API_KEY")
    if not k: return None
    url = CG + path + ("?" + urlencode(params) if params else "")
    req = urllib.request.Request(url, headers={"x-cg-pro-api-key": k, "accept": "application/json", "user-agent": "netro-pocket/1.0"})
    STATS["cg_calls"] += 1
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r: return json.loads(r.read())
    except Exception as e:
        STATS["cg_errors"] += 1; sys.stderr.write(f"pocket cg error {path.split('?')[0][:60]} {type(e).__name__}\n"); return None


def prices(net, addrs):
    """{addr_lower: (price, change24)} with a 60 s shared cache."""
    now = time.time(); out = {}; need = []
    for a in addrs:
        hit = PX.get((net, a.lower()))
        if hit and now - hit[0] < 60: out[a.lower()] = hit[1]
        else: need.append(a)
    for i in range(0, len(need), 30):
        chunk = need[i:i + 30]
        d = cg(f"/onchain/simple/networks/{net}/token_price/{','.join(chunk)}", {"include_24hr_price_change": "true"})
        at = ((d or {}).get("data") or {}).get("attributes") or {}
        tp = {k.lower(): v for k, v in (at.get("token_prices") or {}).items()}
        ch = {k.lower(): v for k, v in (at.get("h24_price_change_percentage") or {}).items()}
        for a in chunk:
            p = tp.get(a.lower())
            try: val = (float(p), float(ch[a.lower()]) if ch.get(a.lower()) is not None else None) if p is not None else None
            except Exception: val = None
            if d is not None: PX[(net, a.lower())] = (now, val)
            if val: out[a.lower()] = val
    if len(PX) > 20000: PX.clear()
    return out


def positions(u):
    pos = u.get("positions") or {}
    rows = []
    for key, p in pos.items():
        tok = str(key).rsplit(":", 1)[-1]
        net = NET.get(str(p.get("chain") or "").lower())
        try: qty = float(p.get("qty") or 0); cost = float(p.get("cost") or 0)
        except Exception: continue
        if qty <= 0: continue
        rows.append({"token": tok, "key": str(key), "chain_id": str(p.get("chain") or ""), "symbol": p.get("symbol") or "?", "chain": CHAIN_LABEL.get(net, str(p.get("chain") or "?").title()),
                     "net": net, "qty": qty, "cost": round(cost, 2), "entry_px": cost / qty if qty else None,
                     "opened_ts": p.get("ts"), "tp": p.get("tp"), "sl": p.get("sl")})
    rows.sort(key=lambda r: -r["cost"])
    priced = rows[:MAX_PRICED]
    by = {}
    for r in priced:
        if r["net"]: by.setdefault(r["net"], []).append(r["token"])
    px = {}
    for net, addrs in by.items(): px[net] = prices(net, list(dict.fromkeys(addrs)))
    for r in rows:
        v = (px.get(r["net"]) or {}).get(r["token"].lower())
        if v:
            r["price"] = v[0]; r["change_24h"] = None if v[1] is None else round(v[1], 2)
            r["value"] = round(r["qty"] * v[0], 2); r["pnl"] = round(r["value"] - r["cost"], 2)
            r["pct"] = round(r["pnl"] / r["cost"] * 100, 1) if r["cost"] else None
        else:
            r["price"] = None
        r.pop("net", None)
    return rows


def market():
    now = time.time()
    if MKT.get("t") and now - MKT["t"] < 120: return MKT["d"]
    d = cg("/simple/price", {"ids": "solana,ethereum,binancecoin,bitcoin", "vs_currencies": "usd", "include_24hr_change": "true"})
    g = cg("/global")
    if d is None and MKT.get("d"): return MKT["d"]
    names = [("bitcoin", "BTC"), ("solana", "SOL"), ("ethereum", "ETH"), ("binancecoin", "BNB")]
    coins = [{"id": i, "symbol": s, "price": (d or {}).get(i, {}).get("usd"), "change_24h": (d or {}).get(i, {}).get("usd_24h_change")} for i, s in names]
    gd = (g or {}).get("data") or {}
    out = {"coins": [c for c in coins if c["price"] is not None],
           "global": {"mcap_change_24h": gd.get("market_cap_change_percentage_24h_usd"), "mcap_usd": (gd.get("total_market_cap") or {}).get("usd")} if gd else None,
           "updated": int(now), "attribution": "Data by CoinGecko"}
    MKT["t"], MKT["d"] = now, out
    return out


MAX_WATCH = 10
B58RE = re.compile(r"^[1-9A-HJ-NP-Za-km-z]{32,44}$")


def tokens(mints):
    """Watchlist lookup: [{mint, symbol, name, price, change_24h}] for Solana mints CoinGecko can price, plus the ones it can't.
    Reuses the same helpers and 60 s shared caches as the wallet and bag prices. Returns (status, body)."""
    seen = []
    for m in mints:
        if not isinstance(m, str) or not B58RE.match(m): return 400, {"error": "bad_mint", "message": "That doesn't look like a Solana token address."}
        if m not in seen: seen.append(m)
    if not seen: return 400, {"error": "bad_request", "message": "Nothing to look up."}
    if len(seen) > MAX_WATCH: return 400, {"error": "too_many", "message": f"You can watch up to {MAX_WATCH} tokens."}
    err0 = STATS["cg_errors"]
    info = walletpnl.token_info(cg, seen)
    px = prices("solana", seen)
    out, unknown = [], []
    for m in seen:
        meta = info.get(m) or {}; v = px.get(m.lower())
        price = v[0] if v else meta.get("price")
        if meta.get("symbol") is None or price is None or not (price > 0): unknown.append(m); continue   # CoinGecko must know the token by its exact address
        out.append({"mint": m, "symbol": meta["symbol"], "name": meta.get("name") or "", "price": price,
                    "change_24h": None if not v or v[1] is None else round(v[1], 2),
                    "image_url": pocketx.logo_out(pocketx.clean_image(meta.get("image")))})   # 1.4.2 logo (additive)
    if not out and STATS["cg_errors"] > err0:
        return 503, {"error": "busy", "message": "Price data is resting. Try again in a moment."}
    return 200, {"tokens": out, "unknown": unknown, "updated": int(time.time()), "attribution": "Data by CoinGecko"}


def me(wallet):
    chat = chat_for(wallet)
    if not chat: return 409, {"error": "not_linked", "message": "Link your Telegram first."}
    hit = ME.get(chat)
    if hit and time.time() - hit[0] < 20: return 200, hit[1]
    d = dashboard.build(chat)
    out = {"linked": True, "wallet": wallet, "has_account": d.get("has_account"), "name": d.get("name") or "",
           "empty": d.get("empty"), "generated": int(time.time()), "attribution": "Live prices by CoinGecko"}
    if d.get("has_account"):
        for k in ("tiles", "series", "alerts_work", "best_worst", "tips", "enough"): out[k] = d.get(k)
        u = dashboard.user(chat) or {}
        rows = positions(u)
        pocketx.add_images(rows, "token", net_key="chain_id", net_map=NET)   # 1.4.2 logos (additive)
        out["positions"] = rows
        pr = [r for r in rows if r.get("price") is not None]
        out["open_value"] = round(sum(r["value"] for r in pr), 2); out["open_pnl"] = round(sum(r["pnl"] for r in pr), 2)
        out["priced"] = len(pr); out["unpriced"] = len(rows) - len(pr)
    ME[chat] = (time.time(), out)
    if len(ME) > 2000: ME.clear()
    return 200, out


# ---------- bag actions: go through the bot process (pocketq), never written here ----------
def bag_action(wallet, token, action, need_held=True):
    chat = chat_for(wallet)
    if not chat: return 409, {"error": "not_linked", "message": "Link your Telegram first."}
    if not isinstance(token, str) or len(token) > 120: return 400, {"error": "bad_request", "message": "That token address doesn't look right."}
    if need_held:
        u = dashboard.user(chat) or {}   # chat comes only from the server-side link table for THIS session's wallet, never from the request
        if token not in (u.get("positions") or {}):
            return 404, {"error": "not_held", "message": "You don't hold that one anymore. Pull to refresh."}
    rid = secrets.token_hex(12); ts = int(time.time())
    q = pocketq.QDIR; os.makedirs(q, exist_ok=True)
    req = {"id": rid, "chat": int(chat), "token": token, "action": action, "ts": ts, "sig": pocketq.sig(rid, chat, token, action, ts)}
    tmp = os.path.join(q, f".tmp-{rid}")
    with open(tmp, "w") as fh: json.dump(req, fh)
    os.replace(tmp, os.path.join(q, f"req-{rid}.json"))
    res = os.path.join(q, f"res-{rid}.json"); end = time.time() + 25
    while time.time() < end:
        if os.path.exists(res):
            try:
                with open(res) as fh: out = json.load(fh)
            finally:
                try: os.remove(res)
                except OSError: pass
            if action != "check" and not action.startswith(("dw:", "buyprev")): ME.pop(chat, None)
            return 200, out
        time.sleep(0.25)
    return 504, {"error": "busy", "message": "The bot is busy right now. Try again in a minute."}


# ---------- HTTP ----------
# (rule name) -> (per-IP limit, per-wallet limit, window seconds). Wallet limits apply once a session or wallet is known.
RULES = {
    "health": (60, None, 60), "challenge": (15, None, 60), "market": (30, None, 60), "tokens": (60, 30, 60), "wallet": (60, 30, 60), "me": (60, 30, 60),
    "auth": (20, 10, 60), "refresh": (20, 12, 60), "signout": (20, 12, 60), "link": (12, 5, 600), "check": (20, 12, 60),
    "writeoff": (10, 5, 60), "unlink": (10, 6, 600),
    # 1.4.0 (all additive; 1.2.x and 1.3.x apps never call these)
    "chart": (120, 80, 60), "traders": (40, 25, 60), "trader": (30, 15, 60), "holdings": (40, 20, 60), "why": (40, 25, 60), "devwatches": (30, 20, 60),
    "sell": (12, 6, 60), "tpsl": (20, 12, 60), "buy": (10, 6, 60), "confirm": (12, 8, 60), "devwatch": (12, 6, 60),
}
GET_SESSION = ("wallet", "me", "tokens", "chart", "traders", "trader", "holdings", "why", "devwatches")
SELL_PCTS = (25, 50, 100)


def _cg_simple(path, params=None): return cg(path, params)


def _wallet_changes(out):
    """1.4.0: add change_24h to open wallet bags (shared 60 s price cache) so the app can show a one-line why it moved past a threshold."""
    rows = out.get("open") or []
    if not rows: return out
    px = prices("solana", [r["mint"] for r in rows if r.get("mint")])
    for r in rows:
        v = px.get(str(r.get("mint", "")).lower())
        r["change_24h"] = None if not v or v[1] is None else round(v[1], 2)
    return out


class H(BaseHTTPRequestHandler):
    server_version = "netro-pocket"; sys_version = ""
    protocol_version = "HTTP/1.1"
    timeout = 15  # slow clients can't hold a thread

    def _logo(self, q):
        """Public image proxy for token logos on hosts that refuse the app's User-Agent. Allowlisted hosts only."""
        if LIM.hit(("ip", "logo", self._ip()), 240, 60): return self._json(429, {"error": "slow_down"})
        st, ct, b = pocketx.fetch_logo((q.get("u") or [""])[0])
        if st != 200: return self._json(st, {"error": "logo"})
        self.send_response(200); self.send_header("Content-Type", ct)
        self.send_header("Cache-Control", "public, max-age=86400"); self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)

    def _json(self, code, obj, retry=None):
        b = json.dumps(obj, separators=(",", ":")).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store"); self.send_header("X-Content-Type-Options", "nosniff")
        if retry: self.send_header("Retry-After", str(retry))
        self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)

    def _ip(self): return self.headers.get("X-Real-IP") or self.client_address[0]

    def _token(self):
        a = self.headers.get("Authorization", "")
        return a[7:].strip() if a.startswith("Bearer ") else ""

    def _wallet(self): return pocketauth.read_session(self._token())

    def _body(self):
        try:
            n = int(self.headers.get("Content-Length") or 0)
            if n > 4096: return None
            return json.loads(self.rfile.read(n) or b"{}")
        except Exception: return None

    def _limit(self, rule, wallet=None, extra=()):
        """Per-IP and per-wallet limits for this endpoint. Returns True after answering 429."""
        ip_n, w_n, win = RULES[rule]; ip = self._ip()
        waits = [LIM.hit(("ip", rule, ip), ip_n, win)]
        if wallet and w_n: waits.append(LIM.hit(("w", rule, wallet), w_n, win))
        for key, n, w in extra: waits.append(LIM.hit(key, n, w))
        wait = max(waits)
        if wait: self._json(429, {"error": "slow_down", "message": "Too many tries. Wait a minute and try again."}, retry=wait); return True
        return False

    def _session_reply(self, w, tok, exp, **extra):
        out = {"session": tok, "expires_at": int(exp), "refresh_after": int(max(0, exp - 4 * 86400)), "linked": bool(chat_for(w))}; out.update(extra)
        return self._json(200, out)

    def do_GET(self):
        path = urlparse(self.path).path
        rule = {"/pocket/api/health": "health", "/pocket/api/challenge": "challenge", "/pocket/api/market": "market",
                "/pocket/api/wallet": "wallet", "/pocket/api/me": "me", "/pocket/api/tokens": "tokens",
                "/pocket/api/chart": "chart", "/pocket/api/traders": "traders", "/pocket/api/trader": "trader", "/pocket/api/holdings": "holdings",
                "/pocket/api/why": "why", "/pocket/api/devwatches": "devwatches"}.get(path)
        if not rule and path == "/pocket/api/logo": return self._logo(parse_qs(urlparse(self.path).query))
        if not rule: return self._json(404, {"error": "not_found"})
        w = self._wallet() if rule in GET_SESSION else None
        if rule in GET_SESSION and not w: 
            if self._limit(rule): return
            return self._json(401, {"error": "signed_out", "message": "Please sign in again."})
        q = parse_qs(urlparse(self.path).query); force = q.get("refresh") == ["1"]
        extra = [(("w", "wallet_refresh", w), 4, 600), (("ip", "wallet_refresh", self._ip()), 20, 600)] if (rule == "wallet" and force) else []
        if rule == "trader": extra.append((("w", "trader_h", w or ""), 60, 3600))
        if rule != "health" and self._limit(rule, w, extra): return
        if rule == "health" and self._limit(rule): return
        try:
            if rule == "health": return self._json(200, {"ok": True})
            if rule == "challenge": return self._json(200, pocketauth.challenge())
            if rule == "market": return self._json(200, market())
            if rule == "wallet":
                c = walletpnl._load_cache(w)
                stale = time.time() - c.get("scanned_ts", 0) > 300
                st = walletpnl.start_sync(w, force=force) if (stale or force) else (walletpnl._SYNC.get(w) or {})
                out = dict(walletpnl.build(w, cg)) if c.get("scanned_ts") else {"wallet": w, "has_activity": False, "scanned": 0, "first_sync": True}
                out["sync"] = {"running": bool(st.get("running")), "done": st.get("done", 0), "total": st.get("total", 0), "error": st.get("error")}
                out["linked"] = bool(chat_for(w))
                try: _wallet_changes(out)
                except Exception: pass
                try:   # 1.4.2 logos (additive); wallet rows already carry "image", image_url is the cleaned copy
                    for r in out.get("open") or []:
                        if isinstance(r, dict): r["image_url"] = pocketx.logo_out(pocketx.clean_image(r.get("image")))
                    miss = [r["mint"] for r in out.get("open") or [] if isinstance(r, dict) and r.get("mint") and not r.get("image_url")]
                    if miss:
                        got = pocketx.images(miss)
                        for r in out["open"]:
                            if isinstance(r, dict) and not r.get("image_url"): r["image_url"] = pocketx.logo_out(got.get(r.get("mint")))
                except Exception: pass
                return self._json(200, out)
            if rule == "me": return self._json(*me(w))
            if rule == "tokens":
                raw = (q.get("mints") or [""])[0]
                return self._json(*tokens([x for x in raw.split(",") if x][:MAX_WATCH + 1]))
            one = lambda k: (q.get(k) or [""])[0]
            if rule == "chart":
                st_c, cb = pocketx.chart(one("mint"), one("tf") or "1m")
                if st_c == 200 and isinstance(cb, dict):   # 1.4.2: logo for the token sheet header (additive)
                    cb = dict(cb); cb["image_url"] = pocketx.logo_out(pocketx.images([cb.get("mint") or one("mint")]).get(cb.get("mint") or one("mint")))
                return self._json(st_c, cb)
            if rule == "traders": return self._json(*pocketx.traders(one("mint")))
            if rule == "trader":
                # QuickNode fallback only within the shared daily credit cap, and at most 10 fresh trader reads per wallet per hour
                allow = LIM.hit(("w", "trader_chain", w), 10, 3600) == 0
                return self._json(*pocketx.trader(one("address"), one("mint") or None, walletpnl, _cg_simple, allow_chain=allow))
            if rule == "holdings":
                st_h, hb = pocketx.holdings(w)
                if st_h == 200 and isinstance(hb, dict):
                    hb = dict(hb); hb["holdings"] = [dict(r) for r in hb.get("holdings") or []]
                    pocketx.add_images(hb["holdings"])   # 1.4.2 logos (additive), cached copies stay untouched
                return self._json(st_h, hb)
            if rule == "why": return self._json(*pocketx.why(one("mint")))
            if rule == "devwatches":
                if not chat_for(w): return self._json(200, {"linked": False, "mints": []})
                st, out = bag_action(w, "-", "dw:list", need_held=False)
                return self._json(st, {"linked": True, "mints": out.get("mints") or [], "max": out.get("max"), "on": out.get("on")} if st == 200 else out)
        except Exception as e:
            sys.stderr.write(f"pocket error {type(e).__name__}: {e}\n"); return self._json(500, {"error": "server", "message": "Something went wrong. Pull to try again."})

    def do_POST(self):
        path = urlparse(self.path).path; ip = self._ip()
        rule = {"/pocket/api/auth": "auth", "/pocket/api/session/refresh": "refresh", "/pocket/api/signout": "signout", "/pocket/api/link": "link",
                "/pocket/api/bag/check": "check", "/pocket/api/bag/writeoff": "writeoff", "/pocket/api/unlink": "unlink",
                "/pocket/api/practice/sell": "sell", "/pocket/api/practice/tpsl": "tpsl", "/pocket/api/practice/buy": "buy",
                "/pocket/api/practice/confirm": "confirm", "/pocket/api/devwatch": "devwatch"}.get(path)
        if not rule: return self._json(404, {"error": "not_found"})
        if rule == "auth" and LIM.count(("authfail", ip), 600) >= 10:
            return self._json(429, {"error": "slow_down", "message": "Too many failed sign-ins. Try again in a few minutes."}, retry=300)
        tok = self._token(); w = self._wallet()
        b = self._body()
        if b is None: return self._json(400, {"error": "bad_request"})
        claimed = b.get("wallet") if rule == "auth" and isinstance(b.get("wallet"), str) and len(b["wallet"]) <= 44 else None
        extra = [(("ip", "post_all", ip), 40, 60)]
        if rule == "writeoff": extra.append((("w", "writeoff_h", w or ""), 20, 3600))
        if rule in ("sell", "buy"): extra.append((("w", rule + "_h", w or ""), 60, 3600))
        if rule == "auth": extra.append((("ip", "auth_h", ip), 60, 3600))
        if self._limit(rule, w or claimed, extra): return
        try:
            if rule == "auth":
                err = pocketauth.check_signin(b.get("wallet"), b.get("message"), b.get("signature"))
                if err:
                    LIM.add(("authfail", ip)); return self._json(401, {"error": err, "message": "Couldn't verify the signature. Try connecting again."})
                wl = b["wallet"]; t, exp = pocketauth.new_session(wl)
                return self._session_reply(wl, t, exp)
            if rule == "refresh":
                r = pocketauth.refresh_session(tok)
                if not r: return self._json(401, {"error": "signed_out", "message": "Please sign in again."})
                return self._session_reply(r[0], r[1], r[2])
            if rule == "signout":
                pocketauth.revoke_session(tok); return self._json(200, {"ok": True})
            if not w: return self._json(401, {"error": "signed_out", "message": "Please sign in again."})
            if rule == "link":
                if LIM.count(("linkfail", w), 900) >= 5: return self._json(429, {"error": "slow_down", "message": "Too many wrong codes. Wait a few minutes."}, retry=300)
                code = b.get("code"); chat = pocketlink.verify(code) if isinstance(code, str) and len(code) < 80 else None
                if not chat or pocketauth.code_used(code.strip().upper()):
                    LIM.add(("linkfail", w)); return self._json(400, {"error": "bad_code", "message": "That code didn't work or expired. Get a fresh one from the bot."})
                with LK:
                    d = _links(); d[w] = {"chat": chat, "ts": int(time.time())}; _save_links(d)
                sys.stderr.write("pocket linked a wallet\n")
                return self._json(200, {"linked": True})
            if rule in ("check", "writeoff"):
                return self._json(*bag_action(w, b.get("token"), rule))
            if rule == "sell":
                pct = b.get("pct")
                if pct not in SELL_PCTS: return self._json(400, {"error": "bad_request", "message": "Pick 25%, 50% or all."})
                return self._json(*bag_action(w, b.get("token"), f"sell:{pct}"))
            if rule == "tpsl":
                kind, val = b.get("kind"), b.get("value")
                if kind == "off": act = "tpsl:off"
                elif kind in ("tp", "sl") and (val == "off" or isinstance(val, (int, float))): act = f"{kind}:{'off' if val == 'off' else int(val)}"
                else: return self._json(400, {"error": "bad_request", "message": "Pick one of the preset levels."})
                return self._json(*bag_action(w, b.get("token"), act))
            if rule == "buy":
                usd, chain = b.get("usd"), str(b.get("chain") or "sol").lower()
                if not isinstance(usd, (int, float)) or not (1 <= usd <= 100000): return self._json(400, {"error": "bad_request", "message": "The amount should be a number, like 25."})
                if not re.fullmatch(r"[a-z]{2,12}", chain): return self._json(400, {"error": "bad_request", "message": "Unknown chain."})
                return self._json(*bag_action(w, b.get("token"), f"buyprev:{usd:g}:{chain}", need_held=False))
            if rule == "confirm":
                pid, go = b.get("pid"), b.get("confirm")
                if not isinstance(pid, str) or not re.fullmatch(r"[0-9a-f]{8}", pid): return self._json(400, {"error": "bad_request", "message": "That buy expired. Try again."})
                return self._json(*bag_action(w, "-", ("buyok:" if go is True else "buyno:") + pid, need_held=False))
            if rule == "devwatch":
                tok, on = b.get("token"), b.get("on")
                if not isinstance(tok, str) or not B58RE.match(tok) or not isinstance(on, bool): return self._json(400, {"error": "bad_request", "message": "That doesn't look like a Solana token address."})
                return self._json(*bag_action(w, tok, "dw:add" if on else "dw:stop", need_held=False))
            if rule == "unlink":
                with LK:
                    d = _links(); gone = d.pop(w, None) or {}; _save_links(d)
                ME.pop(gone.get("chat"), None)
                pocketauth.revoke_wallet(w); t, exp = pocketauth.new_session(w)   # old token dies, app swaps to the fresh one
                return self._session_reply(w, t, exp, linked=False)
        except Exception as e:
            sys.stderr.write(f"pocket error {type(e).__name__}: {e}\n"); return self._json(500, {"error": "server", "message": "Something went wrong. Try again."})
        return self._json(404, {"error": "not_found"})

    def log_message(self, fmt, *args):  # path only, never headers, bodies or tokens
        sys.stderr.write("pocket %s %s\n" % (self.command, urlparse(self.path).path))


def main(port=8788):
    if not pocketauth._secret() or not pocketlink._secret(): sys.stderr.write("pocket: POCKET_SECRET/DASH_SECRET missing, refusing to start\n"); sys.exit(1)
    srv = ThreadingHTTPServer(("127.0.0.1", port), H); srv.daemon_threads = True; srv.request_queue_size = 64
    sys.stderr.write(f"pocket: listening on 127.0.0.1:{port}\n"); srv.serve_forever()


if __name__ == "__main__":
    main(int(env("POCKET_PORT", "8788")))
