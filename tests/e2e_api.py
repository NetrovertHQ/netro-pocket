"""End-to-end API test: fresh keypair -> challenge -> sign -> auth -> link (code from argv/env) -> me -> unlink."""
import os,requests,base64,time,sys
from nacl.signing import SigningKey
B58="123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
def b58(b):
    n=int.from_bytes(b,"big");s=""
    while n: n,r=divmod(n,58); s=B58[r]+s
    return "1"*(len(b)-len(b.lstrip(b"\0")))+s
A="https://96-30-198-115.sslip.io/pocket/api"
sk=SigningKey.generate(); w=b58(bytes(sk.verify_key))
c=requests.get(A+"/challenge").json()
sig=base64.b64encode(sk.sign(c["message"].encode()).signature).decode()
r=requests.post(A+"/auth",json={"wallet":w,"message":c["message"],"signature":sig}); print("auth",r.status_code,r.json().get("linked"))
s=r.json()["session"]; H={"Authorization":"Bearer "+s}
print("replay",requests.post(A+"/auth",json={"wallet":w,"message":c["message"],"signature":sig}).json().get("error"))
print("forged",requests.post(A+"/auth",json={"wallet":w,"message":c["message"].replace("Sign in","Sign in"),"signature":base64.b64encode(b"\0"*64).decode()}).json().get("error"))
print("me before link",requests.get(A+"/me",headers=H).status_code)
print("badcode",requests.post(A+"/link",json={"code":"NP-XYZ"},headers=H).json().get("error"))
print("link",requests.post(A+"/link",json={"code":os.environ["CODE"]},headers=H).json())
t=time.time(); m=requests.get(A+"/me",headers=H).json(); print("me secs",round(time.time()-t,2))
print({k:m.get(k) for k in ("has_account","tiles","priced","unpriced","open_value","open_pnl","best_worst")})
print("alerts_work",m.get("alerts_work"))
for p in (m.get("positions") or [])[:4]: print({k:p.get(k) for k in ("symbol","chain","cost","price","pct","change_24h")})
t=time.time(); requests.get(A+"/me",headers=H); print("cached secs",round(time.time()-t,2))
if "--keep" not in sys.argv: print("unlink",requests.post(A+"/unlink",json={},headers=H).json())
