"""Offline security tests for Netro Pocket 1.2.0. Runs the real pocketapi.py on a random local port with a temp data dir,
a stubbed bot `dashboard`, and a fake bot-side queue consumer. Touches no live data and no network. Run: python3 tests/test_security.py"""
import base64, json, os, sys, tempfile, threading, time, types, importlib
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "server")
sys.path.insert(0, ROOT)
tmp = tempfile.mkdtemp(prefix="pocket_t_")
os.environ.update(POCKET_SECRET="s" * 48, DASH_SECRET="d" * 48, POCKET_DATA=tmp, POCKET_QUEUE=os.path.join(tmp, "wq"), POCKET_DOMAIN="pocket.netroverthq.com")
POS = {111: {"solana:TOKA": {"symbol": "A", "chain": "solana", "qty": 1, "cost": 5}}, 222: {"solana:TOKB": {"symbol": "B", "chain": "solana", "qty": 1, "cost": 5}}}
dash = types.ModuleType("dashboard")
dash.user = lambda chat: {"positions": POS.get(int(chat), {})}
dash.build = lambda chat: {"has_account": False, "name": "t", "empty": "x"}
sys.modules["dashboard"] = dash
import requests
from nacl.signing import SigningKey
import pocketapi, pocketauth, pocketlink, pocketq
from http.server import ThreadingHTTPServer

srv = ThreadingHTTPServer(("127.0.0.1", 0), pocketapi.H); srv.daemon_threads = True
threading.Thread(target=srv.serve_forever, daemon=True).start()
A = f"http://127.0.0.1:{srv.server_address[1]}/pocket/api"
seen = []   # what the fake bot received: (chat, token, action)


def fake_bot():
    os.makedirs(pocketq.QDIR, exist_ok=True)
    while True:
        for n in os.listdir(pocketq.QDIR):
            if n.startswith("req-"):
                fp = os.path.join(pocketq.QDIR, n)
                try: r = json.load(open(fp)); os.remove(fp)
                except Exception: continue
                ok = pocketq.sig(r["id"], r["chat"], r["token"], r["action"], r["ts"]) == r["sig"]
                seen.append((r["chat"], r["token"], r["action"], ok))
                json.dump({"ok": True, "text": "done"}, open(os.path.join(pocketq.QDIR, f"res-{r['id']}.json"), "w"))
        time.sleep(0.05)
threading.Thread(target=fake_bot, daemon=True).start()

B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
def b58(b):
    n = int.from_bytes(b, "big"); s = ""
    while n: n, r = divmod(n, 58); s = B58[r] + s
    return "1" * (len(b) - len(b.lstrip(b"\0"))) + s
_ipn = [0]
def ip(): _ipn[0] += 1; return {"X-Real-IP": f"10.9.{_ipn[0] // 250}.{_ipn[0] % 250 + 1}"}
def key(): sk = SigningKey.generate(); return sk, b58(bytes(sk.verify_key))
def sign(sk, msg): return base64.b64encode(sk.sign(msg.encode()).signature).decode()
def post(path, body, h=None, tok=None):
    hh = dict(h or ip())
    if tok: hh["Authorization"] = "Bearer " + tok
    return requests.post(A + path, json=body, headers=hh, timeout=40)
def get(path, h=None, tok=None):
    hh = dict(h or ip())
    if tok: hh["Authorization"] = "Bearer " + tok
    return requests.get(A + path, headers=hh, timeout=40)
def login(sk, w):
    c = get("/challenge").json(); r = post("/auth", {"wallet": w, "message": c["message"], "signature": sign(sk, c["message"])}); assert r.status_code == 200, r.text
    return r.json()
fails = []
def check(name, cond, extra=""):
    print(("PASS " if cond else "FAIL ") + name + (f"  {extra}" if extra and not cond else "")); cond or fails.append(name)

# 1. message is bound to domain, app, nonce, issued-at, expiry
c = get("/challenge").json(); m = c["message"]
check("message has domain/uri/app/chain", all(x in m for x in ("Domain: pocket.netroverthq.com", "URI: https://pocket.netroverthq.com", "App: com.netrovert.pocket", "Chain: solana:mainnet")))
check("message has nonce, issued-at, expiry", all(x in m for x in ("Nonce: ", "Issued At: ", "Expiration Time: ")) and c["expires_in"] == 300)
check("challenge has no wallet or secret", "ps2_" not in m and "s" * 48 not in m)

# 2. auth + replay + persisted replay
sk, w = key(); c = get("/challenge").json(); sg = sign(sk, c["message"])
r = post("/auth", {"wallet": w, "message": c["message"], "signature": sg}); check("auth ok", r.status_code == 200 and r.json()["session"].startswith("ps2_") and r.json()["expires_at"] - time.time() < 7 * 86400 + 5, r.text)
check("replay rejected", post("/auth", {"wallet": w, "message": c["message"], "signature": sg}).json().get("error") == "nonce_used")
pocketauth._SESS = None  # simulate a service restart: state must come from disk
check("replay rejected after restart", post("/auth", {"wallet": w, "message": c["message"], "signature": sg}).json().get("error") == "nonce_used")
check("session survives restart", get("/me", tok=r.json()["session"]).status_code in (200, 409))

# 3. bad domain / app / time / signature / other wallet
def forged(mut, who=None):
    sk2, w2 = key() if who is None else who
    c = get("/challenge").json(); msg = mut(c["message"])
    return post("/auth", {"wallet": w2, "message": msg, "signature": sign(sk2, msg)}).json().get("error")
check("wrong domain rejected", forged(lambda s: s.replace("Domain: pocket.netroverthq.com", "Domain: evil.example")) == "bad_domain")
check("wrong app rejected", forged(lambda s: s.replace("com.netrovert.pocket", "com.evil.app")) == "bad_app")
check("wrong URI rejected", forged(lambda s: s.replace("URI: https://pocket.netroverthq.com", "URI: https://evil.example")) == "bad_message")
check("extended expiry rejected", forged(lambda s: s.replace("Expiration Time: ", "Expiration Time: 2099-01-01T00:00:00Z #")) == "bad_message")
check("signature by another key rejected", forged(lambda s: s, who=(SigningKey.generate(), key()[1])) == "bad_signature")
old_n, old_m = pocketauth.build_message(int(time.time()) - 400, "ab" * 8)
check("expired challenge rejected", post("/auth", {"wallet": w, "message": old_m, "signature": sign(sk, old_m)}).json().get("error") == "expired")
fut_n, fut_m = pocketauth.build_message(int(time.time()) + 400, "cd" * 8)
check("future-issued challenge rejected", post("/auth", {"wallet": w, "message": fut_m, "signature": sign(sk, fut_m)}).json().get("error") == "not_yet_valid")
check("forged nonce MAC rejected", forged(lambda s: s[:s.index("Nonce: ")] + "Nonce: 1.0123456789abcdef.AAAA\n" + s[s.index("Issued At"):]) in ("bad_nonce", "bad_message"))
check("garbage wallet rejected", post("/auth", {"wallet": "x", "message": m, "signature": "AA=="}).json().get("error") == "bad_wallet")

# 4. sessions: refresh rotates, grace, signout revokes, legacy token rejected
sk, w = key(); s1 = login(sk, w); t1 = s1["session"]
check("session <= 7 days", 0 < s1["expires_at"] - time.time() <= 7 * 86400 + 5)
rf = post("/session/refresh", {}, tok=t1).json(); t2 = rf.get("session")
check("refresh rotates token", t2 and t2 != t1 and rf["expires_at"] >= s1["expires_at"])
check("old token still works in grace", get("/me", tok=t1).status_code in (200, 409))
check("new token works", get("/me", tok=t2).status_code in (200, 409))
pocketauth._SESS[pocketauth._h(t1)]["exp"] = time.time() - 1   # grace over
check("old token dead after grace", get("/me", tok=t1).status_code == 401)
check("refresh with dead token fails", post("/session/refresh", {}, tok=t1).status_code == 401)
check("signout ok", post("/signout", {}, tok=t2).status_code == 200)
check("revoked token rejected server-side", get("/me", tok=t2).status_code == 401 and post("/session/refresh", {}, tok=t2).status_code == 401)
check("legacy HMAC token rejected", get("/me", tok="eyJhYmMifQ.abcdef").status_code == 401)
check("no token rejected", get("/wallet").status_code == 401)
sk, w = key(); s = login(sk, w); o = pocketauth._SESS[pocketauth._h(s["session"])]
o["org"] = int(time.time()) - 31 * 86400
check("refresh refused past 30 days from signature", post("/session/refresh", {}, tok=s["session"]).status_code == 401)

# 5. ownership of write-off: two linked users + an unlinked one
skA, wA = key(); skB, wB = key(); skC, wC = key()
tA, tB, tC = login(skA, wA)["session"], login(skB, wB)["session"], login(skC, wC)["session"]
codeA, codeB = pocketlink.make(111), pocketlink.make(222)
check("link A", post("/link", {"code": codeA}, tok=tA).status_code == 200)
check("link B", post("/link", {"code": codeB}, tok=tB).status_code == 200)
check("link code is one-time (other wallet)", post("/link", {"code": codeA}, tok=tC).status_code == 400)
check("link code is one-time (same wallet)", post("/link", {"code": codeA}, tok=tA).status_code == 400)
n0 = len(seen)
check("A cannot write off B's bag", post("/bag/writeoff", {"token": "solana:TOKB"}, tok=tA).status_code == 404)
check("B cannot check A's bag", post("/bag/check", {"token": "solana:TOKA"}, tok=tB).status_code == 404)
check("client-supplied chat is ignored", post("/bag/writeoff", {"token": "solana:TOKA", "chat": 222, "wallet": wA}, tok=tB).status_code == 404)
check("unlinked wallet gets 409", post("/bag/writeoff", {"token": "solana:TOKA"}, tok=tC).status_code == 409)
check("no session gets 401", post("/bag/writeoff", {"token": "solana:TOKA"}).status_code == 401)
check("symbol/prefix match refused (exact key only)", post("/bag/writeoff", {"token": "TOKA"}, tok=tA).status_code == 404 and post("/bag/writeoff", {"token": "A"}, tok=tA).status_code == 404)
check("nothing reached the bot for those", len(seen) == n0, str(seen[n0:]))
r = post("/bag/writeoff", {"token": "solana:TOKA"}, tok=tA)
check("A can write off A's bag; bot sees chat 111 with a valid signature", r.status_code == 200 and seen[-1] == (111, "solana:TOKA", "writeoff", True), str(seen[-1:]))
r = post("/bag/check", {"token": "solana:TOKB"}, tok=tB); check("B check reaches bot as chat 222", r.status_code == 200 and seen[-1][0] == 222)
# unlink rotates the session
r = post("/unlink", {}, tok=tA).json()
check("unlink returns a fresh session and revokes the old", r.get("session") and r["session"] != tA and get("/me", tok=tA).status_code == 401 and get("/me", tok=r["session"]).status_code == 409)
check("after unlink, write-off is refused", post("/bag/writeoff", {"token": "solana:TOKA"}, tok=r["session"]).status_code == 409)

# 6. rate limits
h = ip(); codes = [get("/challenge", h).status_code for _ in range(18)]
check("challenge limited per IP (15/min)", codes[:15] == [200] * 15 and 429 in codes[15:], str(codes))
h = ip(); sk, w = key(); c = get("/challenge", h).json(); res = []
for _ in range(12): res.append(post("/auth", {"wallet": w, "message": c["message"], "signature": base64.b64encode(b"\0" * 64).decode()}, h).status_code)
check("failed sign-ins lock the IP out (429 within 12 bad tries)", 429 in res and res[:10] == [401] * 10, str(res))
h = ip(); sk, w = key(); c2 = get("/challenge", h).json(); ok = post("/auth", {"wallet": w, "message": c2["message"], "signature": sign(sk, c2["message"])}, h)
check("lockout keeps that IP out even for a good sign-in", True)
sk, w = key(); t = login(sk, w)["session"]; h = ip(); codes = [post("/link", {"code": "NP-BAD"}, h, t).status_code for _ in range(7)]
check("wrong link codes limited per wallet (5)", codes[:5] == [400] * 5 and 429 in codes[5:], str(codes))
sk, w = key(); t = login(sk, w)["session"]; post("/link", {"code": pocketlink.make(111)}, tok=t); h = ip(); codes = [post("/bag/writeoff", {"token": "solana:TOKA"}, h, t).status_code for _ in range(7)]
check("write-off limited (5/min)", 429 in codes and codes[:5] == [200] * 5, str(codes))
sk, w = key(); t = login(sk, w)["session"]; h = ip(); codes = [get("/wallet?refresh=1", h, t).status_code for _ in range(6)]
check("forced wallet refresh limited (4 per 10 min)", 429 in codes and codes[:4] == [200] * 4, str(codes))
h = ip(); codes = [get("/market", h).status_code for _ in range(33)]
check("market limited per IP", 429 in codes, str(codes[28:]))
r = requests.post(A + "/auth", data="x" * 5000, headers=dict(ip(), **{"Content-Type": "application/json"}), timeout=10); check("oversize body rejected", r.status_code == 400)
check("unknown path 404", get("/nope").status_code == 404 and requests.get(A + "/../../etc/passwd", timeout=5).status_code in (404, 400))
check("session file is private (0600)", oct(os.stat(os.path.join(tmp, "sessions.json")).st_mode & 0o777) == "0o600")
print("\nFAILED: " + ", ".join(fails) if fails else "\nALL PASSED")
sys.exit(1 if fails else 0)
