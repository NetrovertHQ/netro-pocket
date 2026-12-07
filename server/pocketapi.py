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
from nacl.signing import VerifyKey

CG = "https://pro-api.coingecko.com/api/v3"
NET = {"solana": "solana", "sol": "solana", "base": "base", "ethereum": "eth", "eth": "eth", "bsc": "bsc", "bnb": "bsc",
       "robinhood": "robinhood", "elysium": "elysium", "hyperevm": "hyperevm", "avalanche": "avax", "arbitrum": "arbitrum",
       "polygon": "polygon_pos", "ink": "ink"}
CHAIN_LABEL = {"solana": "Solana", "base": "Base", "eth": "Ethereum", "bsc": "BNB", "robinhood": "Robinhood", "elysium": "Elysium",
               "hyperevm": "HyperEVM", "avax": "Avalanche", "arbitrum": "Arbitrum", "polygon_pos": "Polygon", "ink": "Ink"}
SESSION_TTL = 30 * 86400
NONCE_TTL = 600
MAX_PRICED = 60
B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
LK = threading.Lock(); RATE = {}; USED_NONCES = {}; PX = {}; MKT = {}; ME = {}
STATS = {"cg_calls": 0, "cg_errors": 0}


def env(n, d=""): return (os.environ.get(n) or d).strip()
def _secret():
    s = env("POCKET_SECRET"); return s.encode() if len(s) >= 32 else None
def b64(b): return base64.urlsafe_b64encode(b).rstrip(b"=").decode()
def unb64(s): return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))


def b58decode(s):
    n = 0
    for ch in s:
        i = B58.find(ch)
        if i < 0: raise ValueError("bad base58")
        n = n * 58 + i
    raw = n.to_bytes((n.bit_length() + 7) // 8, "big") if n else b""
    return b"\0" * (len(s) - len(s.lstrip("1"))) + raw


def mac(tag, body): return b64(hmac.new(_secret(), tag + body.encode(), hashlib.sha256).digest()[:18])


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


# ---------- auth ----------
def challenge():
    ts = int(time.time()); rnd = secrets.token_hex(8); body = f"{ts}.{rnd}"
    nonce = body + "." + mac(b"pn1|", body)
    iso = datetime.fromtimestamp(ts, timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
    msg = ("Sign in to Netro Pocket\n\nThis only proves you own this wallet. It is free and moves no funds.\n\n"
           f"Nonce: {nonce}\nIssued: {iso}")
    return {"nonce": nonce, "message": msg, "expires_in": NONCE_TTL}


def check_signin(wallet, message, sig_b64):
    if not (isinstance(wallet, str) and re.fullmatch(r"[1-9A-HJ-NP-Za-km-z]{32,44}", wallet)): return "bad_wallet"
    m = re.search(r"\nNonce: (\d+)\.([0-9a-f]{16})\.([A-Za-z0-9_-]+)\n", message or "")
    if not m or not (message.startswith("Sign in to Netro Pocket\n")): return "bad_message"
    body = f"{m.group(1)}.{m.group(2)}"
    if not hmac.compare_digest(m.group(3), mac(b"pn1|", body)): return "bad_nonce"
    if time.time() - int(m.group(1)) > NONCE_TTL: return "expired"
    try:
        pk = b58decode(wallet); sig = base64.b64decode(sig_b64)
        if len(pk) != 32 or len(sig) != 64: return "bad_signature"
        VerifyKey(pk).verify(message.encode(), sig)
    except Exception:
        return "bad_signature"
    with LK:
        now = time.time()
        for k in [k for k, t in USED_NONCES.items() if now - t > NONCE_TTL]: USED_NONCES.pop(k, None)
        if body in USED_NONCES: return "nonce_used"
        USED_NONCES[body] = now
    return None


def make_session(wallet):
    body = b64(f"{wallet}.{int(time.time() + SESSION_TTL)}".encode())
    return body + "." + mac(b"ps1|", body)


def read_session(tok):
    if not isinstance(tok, str) or tok.count(".") != 1 or len(tok) > 300: return None
    body, sig = tok.split(".")
    if not hmac.compare_digest(sig, mac(b"ps1|", body)): return None
    try: wallet, exp = unb64(body).decode().rsplit(".", 1)
    except Exception: return None
    return wallet if int(exp) > time.time() else None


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
        rows.append({"token": tok, "symbol": p.get("symbol") or "?", "chain": CHAIN_LABEL.get(net, str(p.get("chain") or "?").title()),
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
        out["positions"] = rows
        pr = [r for r in rows if r.get("price") is not None]
        out["open_value"] = round(sum(r["value"] for r in pr), 2); out["open_pnl"] = round(sum(r["pnl"] for r in pr), 2)
        out["priced"] = len(pr); out["unpriced"] = len(rows) - len(pr)
    ME[chat] = (time.time(), out)
    if len(ME) > 2000: ME.clear()
    return 200, out


# ---------- bag actions: go through the bot process (pocketq), never written here ----------
def bag_action(wallet, token, action):
    chat = chat_for(wallet)
    if not chat: return 409, {"error": "not_linked", "message": "Link your Telegram first."}
    u = dashboard.user(chat) or {}
    if not isinstance(token, str) or token not in (u.get("positions") or {}):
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
            if action == "writeoff": ME.pop(chat, None)
            return 200, out
        time.sleep(0.25)
    return 504, {"error": "busy", "message": "The bot is busy right now. Try again in a minute."}


# ---------- HTTP ----------
def limited(ip, bucket, per_min):
    now = time.time()
    with LK:
        k = (ip, bucket); q = [t for t in RATE.get(k, []) if now - t < 60]; q.append(now); RATE[k] = q
        if len(RATE) > 10000: RATE.clear()
        return len(q) > per_min


class H(BaseHTTPRequestHandler):
    server_version = "netro-pocket"; sys_version = ""
    protocol_version = "HTTP/1.1"

    def _json(self, code, obj):
        b = json.dumps(obj, separators=(",", ":")).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store"); self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)

    def _ip(self): return self.headers.get("X-Real-IP") or self.client_address[0]

    def _wallet(self):
        a = self.headers.get("Authorization", "")
        return read_session(a[7:].strip()) if a.startswith("Bearer ") else None

    def _body(self):
        try:
            n = int(self.headers.get("Content-Length") or 0)
            if n > 4096: return None
            return json.loads(self.rfile.read(n) or b"{}")
        except Exception: return None

    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/pocket/api/health": return self._json(200, {"ok": True})
        if limited(self._ip(), "get", 90): return self._json(429, {"error": "slow_down", "message": "Too many requests. Try again in a minute."})
        try:
            if path == "/pocket/api/challenge": return self._json(200, challenge())
            if path == "/pocket/api/market": return self._json(200, market())
            if path == "/pocket/api/wallet":
                w = self._wallet()
                if not w: return self._json(401, {"error": "signed_out", "message": "Please sign in again."})
                q = parse_qs(urlparse(self.path).query)
                c = walletpnl._load_cache(w)
                stale = time.time() - c.get("scanned_ts", 0) > 300
                st = walletpnl.start_sync(w, force=q.get("refresh") == ["1"]) if (stale or q.get("refresh") == ["1"]) else (walletpnl._SYNC.get(w) or {})
                out = dict(walletpnl.build(w, cg)) if c.get("scanned_ts") else {"wallet": w, "has_activity": False, "scanned": 0, "first_sync": True}
                out["sync"] = {"running": bool(st.get("running")), "done": st.get("done", 0), "total": st.get("total", 0), "error": st.get("error")}
                out["linked"] = bool(chat_for(w))
                return self._json(200, out)
            if path == "/pocket/api/me":
                w = self._wallet()
                if not w: return self._json(401, {"error": "signed_out", "message": "Please sign in again."})
                return self._json(*me(w))
        except Exception as e:
            sys.stderr.write(f"pocket error {type(e).__name__}: {e}\n"); return self._json(500, {"error": "server", "message": "Something went wrong. Pull to try again."})
        return self._json(404, {"error": "not_found"})

    def do_POST(self):
        path = urlparse(self.path).path
        if limited(self._ip(), "post", 20): return self._json(429, {"error": "slow_down", "message": "Too many tries. Wait a minute."})
        b = self._body()
        if b is None: return self._json(400, {"error": "bad_request"})
        try:
            if path == "/pocket/api/auth":
                err = check_signin(b.get("wallet"), b.get("message"), b.get("signature"))
                if err: return self._json(401, {"error": err, "message": "Couldn't verify the signature. Try connecting again."})
                w = b["wallet"]; return self._json(200, {"session": make_session(w), "linked": bool(chat_for(w))})
            w = self._wallet()
            if not w: return self._json(401, {"error": "signed_out", "message": "Please sign in again."})
            if path == "/pocket/api/link":
                chat = pocketlink.verify(b.get("code"))
                if not chat: return self._json(400, {"error": "bad_code", "message": "That code didn't work or expired. Get a fresh one from the bot."})
                with LK:
                    d = _links(); d[w] = {"chat": chat, "ts": int(time.time())}; _save_links(d)
                sys.stderr.write("pocket linked a wallet\n")
                return self._json(200, {"linked": True})
            if path in ("/pocket/api/bag/check", "/pocket/api/bag/writeoff"):
                if limited(self._ip(), "bag", 12): return self._json(429, {"error": "slow_down", "message": "Too many tries. Wait a minute."})
                return self._json(*bag_action(w, b.get("token"), path.rsplit("/", 1)[-1]))
            if path == "/pocket/api/unlink":
                with LK:
                    d = _links(); d.pop(w, None); _save_links(d)
                return self._json(200, {"linked": False})
        except Exception as e:
            sys.stderr.write(f"pocket error {type(e).__name__}: {e}\n"); return self._json(500, {"error": "server", "message": "Something went wrong. Try again."})
        return self._json(404, {"error": "not_found"})

    def log_message(self, fmt, *args):  # path only, never headers or bodies
        sys.stderr.write("pocket %s %s\n" % (self.command, urlparse(self.path).path))


def main(port=8788):
    if not _secret() or not pocketlink._secret(): sys.stderr.write("pocket: POCKET_SECRET/DASH_SECRET missing, refusing to start\n"); sys.exit(1)
    srv = ThreadingHTTPServer(("127.0.0.1", port), H); srv.daemon_threads = True
    sys.stderr.write(f"pocket: listening on 127.0.0.1:{port}\n"); srv.serve_forever()


if __name__ == "__main__":
    main(int(env("POCKET_PORT", "8788")))
