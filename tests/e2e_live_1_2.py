"""Live smoke test for 1.2.0 through nginx (fresh throwaway keypair, nothing linked, no practice data touched)."""
import base64, sys, time, requests
from nacl.signing import SigningKey
B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
def b58(b):
    n = int.from_bytes(b, "big"); s = ""
    while n: n, r = divmod(n, 58); s = B58[r] + s
    return "1" * (len(b) - len(b.lstrip(b"\0"))) + s
HOST = sys.argv[1] if len(sys.argv) > 1 else "96-30-198-115.sslip.io"
A = f"https://{HOST}/pocket/api"; fails = []
def ok(n, c, x=""): print(("PASS " if c else "FAIL ") + n + (f" {x}" if not c else "")); c or fails.append(n)
sk = SigningKey.generate(); w = b58(bytes(sk.verify_key))
r = requests.get(A + "/challenge", timeout=15); c = r.json()
ok("https challenge, HSTS + no-store headers", r.status_code == 200 and "max-age" in r.headers.get("Strict-Transport-Security", "") and r.headers.get("Cache-Control") == "no-store" and r.headers.get("X-Content-Type-Options") == "nosniff", dict(r.headers))
ok("message names pocket.netroverthq.com and the app", "Domain: pocket.netroverthq.com" in c["message"] and "App: com.netrovert.pocket" in c["message"] and "Expiration Time:" in c["message"])
sig = base64.b64encode(sk.sign(c["message"].encode()).signature).decode()
r = requests.post(A + "/auth", json={"wallet": w, "message": c["message"], "signature": sig}, timeout=15); j = r.json()
ok("auth", r.status_code == 200 and j["session"].startswith("ps2_") and j["expires_at"] - time.time() <= 7 * 86400 + 10, r.text[:200])
t = j["session"]; H = {"Authorization": "Bearer " + t}
ok("replay rejected", requests.post(A + "/auth", json={"wallet": w, "message": c["message"], "signature": sig}, timeout=15).json().get("error") == "nonce_used")
r = requests.get(A + "/wallet", headers=H, timeout=30); ok("wallet endpoint for a fresh wallet", r.status_code == 200, r.text[:200])
ok("/me before link is 409", requests.get(A + "/me", headers=H, timeout=15).status_code == 409)
ok("market", requests.get(A + "/market", timeout=15).status_code == 200)
r = requests.post(A + "/session/refresh", headers=H, json={}, timeout=15); t2 = r.json().get("session"); ok("refresh rotates", r.status_code == 200 and t2 and t2 != t)
H2 = {"Authorization": "Bearer " + t2}
ok("write-off without link refused (409)", requests.post(A + "/bag/writeoff", headers=H2, json={"token": "solana:x"}, timeout=15).status_code == 409)
ok("signout", requests.post(A + "/signout", headers=H2, json={}, timeout=15).status_code == 200)
ok("revoked token is dead server-side", requests.get(A + "/me", headers=H2, timeout=15).status_code == 401 and requests.post(A + "/session/refresh", headers=H2, json={}, timeout=15).status_code == 401)
try: p = requests.get("http://96.30.198.115/pocket/api/health", headers={"Host": HOST}, timeout=10, allow_redirects=False); ok("plain http (port 80) does not serve the API", p.status_code in (301, 308, 404), p.status_code)
except Exception as e: ok("plain http (port 80) does not serve the API", True)
ok("unknown path 404", requests.get(A + "/nope", timeout=10).status_code == 404)
ok("PUT not allowed", requests.put(A + "/me", timeout=10).status_code in (403, 405, 501))
print("\nFAILED: " + ", ".join(fails) if fails else "\nALL PASSED"); sys.exit(1 if fails else 0)
