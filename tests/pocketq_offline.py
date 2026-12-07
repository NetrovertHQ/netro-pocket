"""Offline test of pocketq on a TEMP COPY of one user file (practice.path patched). Never touches live user data."""
import sys, json, os; sys.path.insert(0, "/tmp/pqt"); sys.path.insert(1, "/home/netro/workspace/copytrade/tg_bot")
import practice, pocketq
practice.path = lambda cid: "/tmp/pqt/%s.json" % int(cid)
CH = int(sys.argv[1])
u = practice.get(CH); cash0 = u["cash"]; n0 = len(u["history"])
def run(rid, token, action):
    pocketq._handle(rid, {"chat": CH, "token": token, "action": action})
    return json.load(open(f"/tmp/pqt/q/res-{rid}.json"))
res = {}
for i, (t, p) in enumerate(list(u["positions"].items())[:10]):
    r = run(f"c{i}", t, "check"); res[t] = r; print(p.get("symbol"), p.get("chain"), r)
dead = [t for t, r in res.items() if r.get("dead")]; alive = [t for t, r in res.items() if r.get("ok") and not r.get("dead")]
if alive: print("alive writeoff:", run("w1", alive[0], "writeoff"))
if dead: print("dead writeoff:", run("w2", dead[0], "writeoff"))
print("bogus:", run("w3", "NotARealToken", "writeoff"))
u2 = practice.get(CH); print("cash before/after", cash0, u2["cash"], "| history rows", n0, len(u2["history"])); print("last row", u2["history"][-1])
