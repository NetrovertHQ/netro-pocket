"""Netro Pocket auth core (1.2.0): Sign-In-With-Solana style message, server-side sessions, rate limiter, one-time link codes.
No network, no bot imports. State files live in POCKET_DATA (the service's only writable path), mode 0600.
Nothing here logs tokens, signatures or message bodies."""
import base64, hashlib, hmac, json, os, re, secrets, threading, time
from datetime import datetime, timezone

DOMAIN = os.environ.get("POCKET_DOMAIN", "pocket.netroverthq.com")   # the name the wallet shows and the server checks
APP_ID = "com.netrovert.pocket"
NONCE_TTL = 300            # a challenge is good for 5 minutes
SKEW = 30                  # tolerated clock skew when checking Issued At
SESSION_TTL = 7 * 86400    # one session token lives 7 days
SESSION_MAX = 30 * 86400   # refreshes keep a sign-in alive at most 30 days from the wallet signature
GRACE = 120                # a refreshed-away token still works this long (lost response, slow network)
MAX_SESSIONS_PER_WALLET = 5
LK = threading.RLock()


def data_dir(): return os.environ.get("POCKET_DATA") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "data")
def _secret():
    s = (os.environ.get("POCKET_SECRET") or "").strip(); return s.encode() if len(s) >= 32 else None
def b64(b): return base64.urlsafe_b64encode(b).rstrip(b"=").decode()
def mac(tag, body): return b64(hmac.new(_secret(), tag + body.encode(), hashlib.sha256).digest()[:18])
def iso(ts): return datetime.fromtimestamp(ts, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _read(name, default):
    try:
        with open(os.path.join(data_dir(), name)) as fh: return json.load(fh)
    except Exception: return default


def _write(name, obj):
    os.makedirs(data_dir(), exist_ok=True); p = os.path.join(data_dir(), name); tmp = p + ".tmp"
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w") as fh: json.dump(obj, fh)
    os.replace(tmp, p)


# ---------------- sign-in message (SIWS style) ----------------
def build_message(ts, rnd):
    body = f"{ts}.{rnd}"; nonce = body + "." + mac(b"pn2|", body)
    return nonce, ("Sign in to Netro Pocket\n\n"
                   "This only proves you own this wallet. It is free and moves no funds.\n\n"
                   f"Domain: {DOMAIN}\nURI: https://{DOMAIN}\nApp: {APP_ID}\nChain: solana:mainnet\nVersion: 1\n"
                   f"Nonce: {nonce}\nIssued At: {iso(ts)}\nExpiration Time: {iso(ts + NONCE_TTL)}")


def challenge():
    ts = int(time.time()); nonce, msg = build_message(ts, secrets.token_hex(8))
    return {"nonce": nonce, "message": msg, "expires_in": NONCE_TTL, "domain": DOMAIN}


_B58 = re.compile(r"[1-9A-HJ-NP-Za-km-z]{32,44}")
_B58A = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"


def b58decode(s):
    n = 0
    for ch in s:
        i = _B58A.find(ch)
        if i < 0: raise ValueError("bad base58")
        n = n * 58 + i
    raw = n.to_bytes((n.bit_length() + 7) // 8, "big") if n else b""
    return b"\0" * (len(s) - len(s.lstrip("1"))) + raw


def check_signin(wallet, message, sig_b64, now=None):
    """Returns None when valid, else a short error code. Checks domain, app, nonce MAC, issued-at, expiry, signature, replay."""
    from nacl.signing import VerifyKey
    now = now or time.time()
    if not (isinstance(wallet, str) and _B58.fullmatch(wallet)): return "bad_wallet"
    if not isinstance(message, str) or len(message) > 700 or not message.startswith("Sign in to Netro Pocket\n"): return "bad_message"
    if f"\nDomain: {DOMAIN}\n" not in message: return "bad_domain"
    if f"\nApp: {APP_ID}\n" not in message: return "bad_app"
    m = re.search(r"\nNonce: (\d+)\.([0-9a-f]{16})\.([A-Za-z0-9_-]+)\n", message)
    if not m: return "bad_message"
    ts, rnd = int(m.group(1)), m.group(2)
    if not hmac.compare_digest(m.group(3), mac(b"pn2|", f"{ts}.{rnd}")): return "bad_nonce"
    expected = build_message(ts, rnd)[1]
    if not hmac.compare_digest(expected.encode(), message.encode()): return "bad_message"   # byte-exact: domain, URI, app, chain, times
    if ts > now + SKEW: return "not_yet_valid"
    if now > ts + NONCE_TTL: return "expired"
    try:
        pk = b58decode(wallet); sig = base64.b64decode(sig_b64 or "", validate=True)
        if len(pk) != 32 or len(sig) != 64: return "bad_signature"
        VerifyKey(pk).verify(message.encode(), sig)
    except Exception:
        return "bad_signature"
    nid = f"{ts}.{rnd}"
    with LK:
        used = {k: t for k, t in _read("nonces.json", {}).items() if now - t < NONCE_TTL + 60}
        if nid in used: return "nonce_used"
        used[nid] = now; _write("nonces.json", used)
    return None


# ---------------- sessions (opaque, server-side, revocable) ----------------
def _h(tok): return hashlib.sha256(tok.encode()).hexdigest()
_SESS = None


def _load():
    global _SESS
    if _SESS is None: _SESS = _read("sessions.json", {})
    return _SESS


def _save(now):
    s = _load()
    for k in [k for k, v in s.items() if v["exp"] < now - 60]: s.pop(k, None)
    _write("sessions.json", s)


def new_session(wallet, origin=None, now=None):
    now = int(now or time.time()); origin = origin or now
    tok = "ps2_" + secrets.token_urlsafe(32); exp = min(now + SESSION_TTL, origin + SESSION_MAX)
    with LK:
        s = _load(); mine = sorted([k for k, v in s.items() if v["w"] == wallet and v["exp"] > now], key=lambda k: s[k]["iat"])
        for k in mine[:max(0, len(mine) - (MAX_SESSIONS_PER_WALLET - 1))]: s.pop(k, None)
        s[_h(tok)] = {"w": wallet, "iat": now, "exp": exp, "org": origin}
        _save(now)
    return tok, exp


def read_session(tok, now=None):
    if not isinstance(tok, str) or not tok.startswith("ps2_") or len(tok) > 80: return None
    now = now or time.time()
    with LK:
        v = _load().get(_h(tok))
    return v["w"] if v and v["exp"] > now else None


def refresh_session(tok, now=None):
    """Rotate: new token for the same wallet; the old one keeps working for GRACE seconds. None when it can't be refreshed."""
    now = int(now or time.time())
    with LK:
        s = _load(); v = s.get(_h(tok or ""))
        if not v or v["exp"] <= now or v["org"] + SESSION_MAX <= now: return None
        new, exp = new_session(v["w"], origin=v["org"], now=now)
        s = _load(); old = s.get(_h(tok))
        if old: old["exp"] = min(old["exp"], now + GRACE); old["nx"] = _h(new)
        _save(now)
    return v["w"], new, exp


def revoke_session(tok):
    """Sign out: drop this token, the token it was refreshed from, and the one it was refreshed into."""
    h = _h(tok or "")
    with LK:
        s = _load(); v = s.pop(h, None)
        for k in [k for k, x in s.items() if x.get("nx") == h]: s.pop(k, None)
        if v and v.get("nx"): s.pop(v["nx"], None)
        _save(time.time())
    return bool(v)


def revoke_wallet(wallet):
    with LK:
        s = _load()
        for k in [k for k, x in s.items() if x["w"] == wallet]: s.pop(k, None)
        _save(time.time())


# ---------------- one-time link codes ----------------
def code_used(code, now=None):
    now = now or time.time(); h = hashlib.sha256(code.encode()).hexdigest()[:32]
    with LK:
        d = {k: t for k, t in _read("used_codes.json", {}).items() if now - t < 1800}
        if h in d: return True
        d[h] = now; _write("used_codes.json", d)
    return False


# ---------------- rate limiter (sliding window, in memory) ----------------
class Limiter:
    def __init__(self): self.h = {}; self.lk = threading.Lock()

    def hit(self, key, limit, window):
        """Count this request. Returns seconds to wait when over the limit, else 0."""
        now = time.time()
        with self.lk:
            q = [t for t in self.h.get(key, ()) if now - t < window]
            if len(q) >= limit:
                self.h[key] = q; return max(1, int(window - (now - q[0])) + 1)
            q.append(now); self.h[key] = q
            if len(self.h) > 50000: self._prune(now)
        return 0

    def count(self, key, window):
        now = time.time()
        with self.lk: return sum(1 for t in self.h.get(key, ()) if now - t < window)

    def add(self, key):
        with self.lk: self.h.setdefault(key, []).append(time.time())

    def _prune(self, now):
        for k in [k for k, q in self.h.items() if not q or now - q[-1] > 7200]: self.h.pop(k, None)
        if len(self.h) > 50000: self.h.clear()
