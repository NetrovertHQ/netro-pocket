"""Run ON the VPS as root. TEST bag only: synthetic chat ids in a TEMP practice dir (practice.path patched). Never reads or writes live user data
except borrowing one live position's field NAMES as a schema. Goes through pocketq._handle exactly like the live API path."""
import sys, os, json, glob, tempfile, time
sys.path.insert(0, "/home/netro/workspace/copytrade/tg_bot"); os.chdir("/home/netro/workspace/copytrade/tg_bot")
tmp = tempfile.mkdtemp(prefix="wotest_"); os.environ["POCKET_QUEUE"] = tmp + "/q"; os.makedirs(tmp + "/q")
import practice, pocketq
practice.path = lambda cid: f"{tmp}/{int(cid)}.json"
A, B = 777000001, 777000002
DEAD = "Dead1111111111111111111111111111111111111Zz"           # not a real mint: no pool, no price
ALIVE = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"           # BONK: working pool
schema = None
for f in glob.glob("practice/users/*.json")[:5]:
    try:
        u = json.load(open(f)); 
        for t, p in (u.get("positions") or {}).items(): schema = dict(p); break
    except Exception: pass
    if schema: break
def bag(sym, chain="solana", cost=50.0):
    p = dict(schema or {}); p.update({"symbol": sym, "chain": chain, "cost": cost, "invested": cost, "qty": 1000.0, "amount": 1000.0, "entry": cost / 1000.0, "avg": cost / 1000.0}); return p
practice.start(A, "TestA"); practice.start(B, "TestB"); ua = practice.get(A)
ua["positions"][DEAD] = bag("TESTDEAD"); ua["positions"][ALIVE] = bag("BONK"); practice.put(ua)
cash0 = practice.get(A)["cash"]; h0 = len(practice.get(A)["history"])
def run(chat, token, action, rid):
    pocketq._handle(rid, {"chat": chat, "token": token, "action": action}); return json.load(open(f"{tmp}/q/res-{rid}.json"))
def show(name, ok, extra=""): print(("PASS " if ok else "FAIL ") + name + (f"  [{extra}]" if extra else ""))
r = run(A, DEAD, "check", "c1"); show("check on dead test bag: ok, dead, no price", r.get("ok") and r.get("dead") and r.get("price") is None, str(r))
r = run(A, ALIVE, "check", "c2"); show("check on alive bag: not dead, has live price", r.get("ok") and not r.get("dead") and r.get("price"), str(r)[:90])
r = run(A, ALIVE, "writeoff", "w0"); show("write-off of a bag with a live pool is refused", not r.get("ok") and ALIVE in practice.get(A)["positions"], r.get("text", "")[:80])
r = run(B, DEAD, "writeoff", "x1"); show("cross-user: B cannot write off A's bag", not r.get("ok") and r.get("gone") and DEAD in practice.get(A)["positions"], r.get("text", "")[:60])
r = run(A, "TESTDEAD", "writeoff", "x2"); show("symbol is refused, exact token only", not r.get("ok") and r.get("gone") and DEAD in practice.get(A)["positions"])
r = run(A, DEAD, "writeoff", "w1"); a = practice.get(A)
show("HAPPY PATH: dead test bag written off", r.get("ok") and DEAD not in a["positions"], r.get("text", "").replace("\n", " | ")[:140])
show("cash unchanged (no cash added)", abs(a["cash"] - cash0) < 1e-9, f"{cash0} -> {a['cash']}")
last = a["history"][-1]; show("one -100% 'write-off' row logged in history", len(a["history"]) == h0 + 1 and "write" in json.dumps(last).lower(), json.dumps(last)[:120])
show("other bag untouched", ALIVE in a["positions"])
r = run(A, DEAD, "writeoff", "w2"); show("second attempt: gone, nothing double-logged", not r.get("ok") and r.get("gone") and len(practice.get(A)["history"]) == h0 + 1)
r = run(A, "x" * 400, "writeoff", "w3"); show("garbage token is refused", not r.get("ok"))
import shutil; shutil.rmtree(tmp, ignore_errors=True)
