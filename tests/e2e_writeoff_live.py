"""Live path through the bot: auth -> link -> /bag/check on bags -> /bag/writeoff on a bag with a WORKING pool (bot refuses, no data change)
-> /bag/writeoff on a token not held (API refuses) -> unlink. Never writes off a real dead bag."""
import os, requests, base64, time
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
print("check before link:", requests.post(A + "/bag/check", json={"token": "x"}, headers=H).status_code)
print("link", requests.post(A + "/link", json={"code": os.environ["CODE"]}, headers=H).json())
me = requests.get(A + "/me", headers=H).json(); pos = me["positions"]; cash0 = me["tiles"]["cash"]; n0 = me["tiles"]["open_bags"]
alive = None
for p in sorted(pos, key=lambda p: p["price"] is None)[:12]:
    t = time.time(); r = requests.post(A + "/bag/check", json={"token": p["token"]}, headers=H)
    print(f"check {p['symbol']:<12} cg_price={p['price'] is not None} -> {r.status_code} {r.json()} {time.time()-t:.1f}s")
    if r.ok and r.json().get("ok") and not r.json().get("dead"): alive = p; break
if alive:
    r = requests.post(A + "/bag/writeoff", json={"token": alive["token"]}, headers=H); print("writeoff ALIVE bag (expect bot refusal):", r.status_code, r.json())
print("writeoff not-held:", requests.post(A + "/bag/writeoff", json={"token": "So11111111111111111111111111111111111111112"}, headers=H).json())
time.sleep(21)
me2 = requests.get(A + "/me", headers=H).json(); print("cash/open bags before", cash0, n0, "after", me2["tiles"]["cash"], me2["tiles"]["open_bags"])
print("unlink", requests.post(A + "/unlink", json={}, headers=H).json())
