"""Netro Pocket request queue, run INSIDE the bot process (Dec 2026).
pocketapi.py (separate service) drops signed request files into QDIR; this thread picks them up, so every practice write
happens in the bot process under practice.LOCK, exactly like a /writeoff command. Actions:
  check    -> read-only: practice.price + practice._is_dead for one bag (the bot's own price path)
  writeoff -> practice.writeoff(chat, [token]) unchanged (no cash added, fill guards untouched)
Requests are HMAC-signed with DASH_SECRET, expire after 60 s, and only touch an exact token key in that chat's own bags."""
import hashlib, hmac, json, os, threading, time, traceback
from concurrent.futures import ThreadPoolExecutor

QDIR = os.environ.get("POCKET_QUEUE", "/home/netro/pocket/data/wq")
MAX_AGE = 60
_POOL = ThreadPoolExecutor(max_workers=2, thread_name_prefix="pocketq")
_LOG = [print]


def sig(rid, chat, token, action, ts):
    k = os.environ.get("DASH_SECRET", "")
    if len(k) < 32: return None
    return hmac.new(k.encode(), f"pq1|{rid}|{int(chat)}|{token}|{action}|{int(ts)}".encode(), hashlib.sha256).hexdigest()


def _write(rid, obj):
    p = os.path.join(QDIR, f"res-{rid}.json"); tmp = p + ".tmp"
    with open(tmp, "w") as fh: json.dump(obj, fh)
    os.replace(tmp, p)


def _handle(rid, r):
    import practice
    try:
        chat, token, action = int(r["chat"]), str(r["token"]), r["action"]
        u = practice.get(chat)
        if not u or token not in (u.get("positions") or {}):  # exact key only, never the symbol fallback
            return _write(rid, {"ok": False, "gone": True, "text": "You don't hold that one anymore."})
        p = u["positions"][token]
        if action == "check":
            q = practice.price(token, p.get("chain"))
            dead = practice._is_dead(token, p)
            return _write(rid, {"ok": True, "price": (q[0] if q and q[0] else None), "dead": bool(dead)})
        if action == "writeoff":
            text = practice.writeoff(chat, [token])
            after = practice.get(chat) or {}
            done = token not in (after.get("positions") or {})
            _LOG[0](f"pocket writeoff ..{str(chat)[-4:]} {'done' if done else 'refused'}")
            return _write(rid, {"ok": done, "text": text})
        _write(rid, {"ok": False, "text": "Unknown request."})
    except Exception:
        _LOG[0]("pocketq error: " + traceback.format_exc().strip().splitlines()[-1])
        try: _write(rid, {"ok": False, "text": "Something went wrong. Try again in a minute."})
        except Exception: pass


def _scan():
    now = time.time()
    for name in os.listdir(QDIR):  # drop answers nobody collected
        if name.startswith("res-"):
            try:
                fp = os.path.join(QDIR, name)
                if now - os.path.getmtime(fp) > 300: os.remove(fp)
            except OSError: pass
    for name in sorted(os.listdir(QDIR)):
        if not (name.startswith("req-") and name.endswith(".json")): continue
        src = os.path.join(QDIR, name); work = src[:-5] + ".work"
        try: os.rename(src, work)  # claim it (atomic), so nothing runs twice
        except OSError: continue
        try:
            with open(work) as fh: r = json.load(fh)
        except Exception: r = None
        finally:
            try: os.remove(work)
            except OSError: pass
        if not isinstance(r, dict): continue
        rid = str(r.get("id", ""))
        if not rid.isalnum() or len(rid) > 40: continue
        try:
            good = sig(rid, r["chat"], r["token"], r["action"], r["ts"])
            if not good or not hmac.compare_digest(good, str(r.get("sig", ""))): continue
            if abs(time.time() - float(r["ts"])) > MAX_AGE: continue
        except Exception:
            continue
        _POOL.submit(_handle, rid, r)


def _loop():
    while True:
        try:
            if os.path.isdir(QDIR): _scan()
        except Exception:
            _LOG[0]("pocketq loop error: " + traceback.format_exc().strip().splitlines()[-1])
        time.sleep(1)


def start(log=print):
    _LOG[0] = log
    t = threading.Thread(target=_loop, daemon=True, name="pocketq"); t.start()
    log("pocketq: watching for Netro Pocket requests")
    return t
