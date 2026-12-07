"""Fresh keypair -> sign in -> /wallet (calm empty state for a brand-new wallet, sync status)."""
import requests, base64, time
from nacl.signing import SigningKey
B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
def b58(b):
    n = int.from_bytes(b, "big"); s = ""
    while n: n, r = divmod(n, 58); s = B58[r] + s
    return "1" * (len(b) - len(b.lstrip(b"\0"))) + s
A = "https://96-30-198-115.sslip.io/pocket/api"
sk = SigningKey.generate(); w = b58(bytes(sk.verify_key))
c = requests.get(A + "/challenge").json()
s = requests.post(A + "/auth", json={"wallet": w, "message": c["message"], "signature": base64.b64encode(sk.sign(c["message"].encode()).signature).decode()}).json()["session"]
H = {"Authorization": "Bearer " + s}
for i in range(6):
    r = requests.get(A + "/wallet", headers=H).json(); print(i, {k: r.get(k) for k in ("has_activity", "scanned", "sync", "linked", "first_sync")})
    if not r["sync"]["running"] and not r.get("first_sync"): break
    time.sleep(1.5)
print("no session:", requests.get(A + "/wallet").status_code, "| /me unlinked:", requests.get(A + "/me", headers=H).status_code)
