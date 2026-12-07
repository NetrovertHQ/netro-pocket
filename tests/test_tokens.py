"""Live test for GET /pocket/api/tokens (1.3.0 watchlist). Throwaway keypair, nothing linked, no real user data touched."""
import base64, os, sys, time, requests
from nacl.signing import SigningKey
B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
def b58(b):
    n = int.from_bytes(b, "big"); s = ""
    while n: n, r = divmod(n, 58); s = B58[r] + s
    return "1" * (len(b) - len(b.lstrip(b"\0"))) + s
HOST = sys.argv[1] if len(sys.argv) > 1 else "pocket.netroverthq.com"
A = f"https://{HOST}/pocket/api"; fails = []
def ok(n, c, x=""): print(("PASS " if c else "FAIL ") + n + (f"  {x}" if not c else "")); c or fails.append(n)
sk = SigningKey.generate(); w = b58(bytes(sk.verify_key))
c = requests.get(A + "/challenge", timeout=15).json()
sig = base64.b64encode(sk.sign(c["message"].encode()).signature).decode()
t = requests.post(A + "/auth", json={"wallet": w, "message": c["message"], "signature": sig}, timeout=15).json()["session"]
H = {"Authorization": "Bearer " + t}
SOLM = "So11111111111111111111111111111111111111112"; USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"; BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
FAKE = b58(os.urandom(32)); FAKE = FAKE if len(FAKE) >= 32 else USDC[::-1]
def tk(m, h=H): return requests.get(A + "/tokens", params={"mints": m}, headers=h, timeout=30)
ok("needs sign-in (401)", tk(SOLM, {}).status_code == 401)
ok("garbage token is 401", tk(SOLM, {"Authorization": "Bearer nope"}).status_code == 401)
r = tk(f"{SOLM},{USDC},{BONK}"); j = r.json()
ok("three real mints priced", r.status_code == 200 and len(j.get("tokens", [])) == 3 and not j.get("unknown"), r.text[:300])
by = {x["mint"]: x for x in j.get("tokens", [])}
ok("price positive + symbol + 24h change present", all(x["price"] > 0 and x["symbol"] and x["change_24h"] is not None for x in by.values()), r.text[:300])
ok("USDC about $1, SOL symbol", 0.9 < by[USDC]["price"] < 1.1 and by[SOLM]["symbol"].upper() in ("SOL", "WSOL"), str(by.get(USDC)))
ok("no-store header", r.headers.get("Cache-Control") == "no-store")
r = tk(f"{USDC},{FAKE}"); j = r.json()
ok("unknown valid-looking mint goes to 'unknown', real one still priced", r.status_code == 200 and j["unknown"] == [FAKE] and [x["mint"] for x in j["tokens"]] == [USDC], r.text[:300])
r = tk(f"{USDC},{USDC}"); ok("duplicates collapse", r.status_code == 200 and len(r.json()["tokens"]) == 1)
r = tk(SOLM.lower()); ok("wrong-case copy of a real mint is 'unknown'", r.status_code == 200 and r.json()["tokens"] == [] and r.json()["unknown"] == [SOLM.lower()], r.text[:200])
for bad, name in [("hello", "short text"), ("0" * 44, "0 not base58"), ("O" * 44, "O not base58"), (USDC + "x" * 10, "too long"), ("", "empty")]:
    r = tk(bad); ok(f"bad mint rejected: {name}", r.status_code == 400 and r.json().get("error") in ("bad_mint", "bad_request"), f"{r.status_code} {r.text[:120]}")
r = tk(",".join(b58(os.urandom(32)) for _ in range(11))); ok("11 mints refused (cap 10)", r.status_code == 400 and r.json().get("error") in ("too_many", "bad_mint"), r.text[:120])
r = tk(",".join([USDC, SOLM, BONK] + [b58(os.urandom(32)) for _ in range(7)])); ok("10 mints accepted", r.status_code == 200 and len(r.json()["tokens"]) == 3, r.text[:200])
r = requests.get(A + "/tokens?mints=" + USDC + "&mints=" + BONK, headers=H, timeout=30); ok("only first mints= param used", r.status_code == 200 and len(r.json()["tokens"]) == 1)
r = requests.get(A + "/tokens?mints=%27%3B%20drop%20table%20--", headers=H, timeout=30); ok("injection-looking input is just a bad mint", r.status_code == 400)
# existing endpoints still fine
ok("market 200 + 4 coins", (lambda m: m.status_code == 200 and len(m.json()["coins"]) == 4)(requests.get(A + "/market", timeout=15)))
ok("health", requests.get(A + "/health", timeout=15).json().get("ok") is True)
ok("wallet endpoint for fresh wallet", requests.get(A + "/wallet", headers=H, timeout=30).status_code == 200)
ok("/me before link is 409", requests.get(A + "/me", headers=H, timeout=15).status_code == 409)
r = requests.post(A + "/session/refresh", headers=H, json={}, timeout=15); t2 = r.json().get("session"); ok("refresh rotates", r.status_code == 200 and t2 and t2 != t)
H2 = {"Authorization": "Bearer " + t2}
ok("tokens works with the refreshed session", tk(USDC, H2).status_code == 200)
ok("signout", requests.post(A + "/signout", headers=H2, json={}, timeout=15).status_code == 200)
ok("revoked session cannot read tokens", tk(USDC, H2).status_code == 401)
# rate limit last (per-wallet 30/min)
sk2 = SigningKey.generate(); w2 = b58(bytes(sk2.verify_key)); c2 = requests.get(A + "/challenge", timeout=15).json()
t3 = requests.post(A + "/auth", json={"wallet": w2, "message": c2["message"], "signature": base64.b64encode(sk2.sign(c2["message"].encode()).signature).decode()}, timeout=15).json()["session"]
codes = [tk(USDC, {"Authorization": "Bearer " + t3}).status_code for _ in range(33)]
ok("per-wallet rate limit kicks in (429)", 429 in codes, str(codes[26:]))
requests.post(A + "/signout", headers={"Authorization": "Bearer " + t3}, json={}, timeout=15)
print("\nFAILED: " + ", ".join(fails) if fails else "\nALL PASS"); sys.exit(1 if fails else 0)
