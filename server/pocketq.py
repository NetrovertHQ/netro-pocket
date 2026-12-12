"""Netro Pocket request queue, run INSIDE the bot process (Dec 2026).
pocketapi.py (separate service) drops signed request files into QDIR; this thread picks them up, so every practice write
happens in the bot process under practice.LOCK, exactly like the matching Telegram command. Actions:
  check          -> read-only: practice.price + practice._is_dead for one bag (the bot's own price path)
  writeoff       -> practice.writeoff(chat, [token]) unchanged (no cash added, fill guards untouched)
  1.4.0 (all through the bot's own functions, so every fill guard stays exactly as in Telegram):
  sell:<pct>     -> practice.sell(chat, [token, pct])           pct 25 / 50 / 100; sell_fill_ok runs inside sell()
  tp:<v> sl:<v>  -> practice._set(chat, token, 'tp'|'sl', v)    v from the bot's own TP_CHOICES / SL_CHOICES
  tpsl:off       -> practice._set(chat, token, 'both', None)
  buyprev:<usd>:<chain> -> practice.buy_request(chat, [token, usd, chain])   gate card + buy_fill_ok, saves a pending buy
  buyok:<pid> / buyno:<pid> -> practice.confirm(chat, 'pb:'|'px:' + pid)      the same Confirm / Cancel as the Telegram buttons
  dw:add dw:stop -> devwatch.add / devwatch.stop (alerts are delivered by the bot on Telegram)
  dw:list        -> devwatch.mine (read-only)
Requests are HMAC-signed with DASH_SECRET (the action string, with its argument, is inside the signature), expire after
60 s, and only ever act on the chat that the server-side link table maps to the signed-in wallet."""
import hashlib, hmac, html, json, os, re, threading, time, traceback
from concurrent.futures import ThreadPoolExecutor

QDIR = os.environ.get("POCKET_QUEUE", "/home/netro/pocket/data/wq")
MAX_AGE = 60
_POOL = ThreadPoolExecutor(max_workers=2, thread_name_prefix="pocketq")
_LOG = [print]
_TAG = re.compile(r"<[^>]+>")
B58RE = re.compile(r"^[1-9A-HJ-NP-Za-km-z]{32,44}$")
SELL_PCTS = (25, 50, 100)


def sig(rid, chat, token, action, ts):
    k = os.environ.get("DASH_SECRET", "")
    if len(k) < 32: return None
    return hmac.new(k.encode(), f"pq1|{rid}|{int(chat)}|{token}|{action}|{int(ts)}".encode(), hashlib.sha256).hexdigest()


def _write(rid, obj):
    p = os.path.join(QDIR, f"res-{rid}.json"); tmp = p + ".tmp"
    with open(tmp, "w") as fh: json.dump(obj, fh)
    os.replace(tmp, p)


def plain(t):
    """Telegram HTML -> plain text for the app."""
    if isinstance(t, (tuple, list)): t = t[0] if t else ""
    return html.unescape(_TAG.sub("", str(t or ""))).strip()


def _held(u, token):
    return bool(u) and token in (u.get("positions") or {})   # exact key only, never the symbol fallback


def _handle(rid, r):
    import practice
    try:
        chat, token, action = int(r["chat"]), str(r["token"]), str(r["action"])
        kind, _, arg = action.partition(":")
        u = practice.get(chat)

        # ---- devwatch (not tied to a practice bag) ----
        if kind == "dw":
            import devwatch
            if arg == "list":
                ws = devwatch.mine(chat)
                return _write(rid, {"ok": True, "mints": [w.get("mint") for w in ws], "max": devwatch.limit(), "on": devwatch.enabled()})
            if not B58RE.match(token): return _write(rid, {"ok": False, "text": "That doesn't look like a Solana token address."})
            if arg == "add":
                t, _cb = devwatch.add(chat, token)
                on = any(w.get("mint") == token for w in devwatch.mine(chat))
                _LOG[0](f"pocket devwatch add ..{str(chat)[-4:]} {'on' if on else 'refused'}")
                return _write(rid, {"ok": on, "on": on, "text": plain(t)})
            if arg == "stop":
                t, _cb = devwatch.stop(chat, token)
                return _write(rid, {"ok": True, "on": False, "text": plain(t)})
            return _write(rid, {"ok": False, "text": "Unknown request."})

        if not u: return _write(rid, {"ok": False, "text": "Start practice in the bot first: send /practice to @netrosignal_bot."})

        # ---- practice buy (copy this trade): preview, then confirm or cancel ----
        if kind == "buyprev":
            usd_s, _, chain = arg.partition(":")
            try: usd = float(usd_s); assert 1 <= usd <= 100000
            except Exception: return _write(rid, {"ok": False, "text": "The amount should be a number, like 25."})
            import gate
            if chain not in gate.ALIAS: return _write(rid, {"ok": False, "text": "Unknown chain."})
            if not (B58RE.match(token) or re.fullmatch(r"0x[0-9a-fA-F]{40}", token)): return _write(rid, {"ok": False, "text": "That token address doesn't look right."})
            txt, _btns, cb = practice.buy_request(chat, [token, f"{usd:g}", chain])
            pid = next((d[3:] for _l, d in (cb or []) if isinstance(d, str) and d.startswith("pb:")), None)
            return _write(rid, {"ok": bool(pid), "pid": pid, "text": plain(txt)})
        if kind in ("buyok", "buyno"):
            if not re.fullmatch(r"[0-9a-f]{8}", arg): return _write(rid, {"ok": False, "text": "That buy expired. Try again."})
            h0 = len(u.get("history") or [])
            res = practice.confirm(chat, ("pb:" if kind == "buyok" else "px:") + arg)
            after = practice.get(chat) or {}
            done = kind == "buyok" and len(after.get("history") or []) > h0
            if kind == "buyok": _LOG[0](f"pocket buy ..{str(chat)[-4:]} {'done' if done else 'refused'}")
            return _write(rid, {"ok": done if kind == "buyok" else True, "text": plain(res), "cash": after.get("cash")})

        # ---- everything below acts on one exact bag the user holds ----
        if not _held(u, token):
            return _write(rid, {"ok": False, "gone": True, "text": "You don't hold that one anymore."})
        p = u["positions"][token]
        if kind == "check":
            q = practice.price(token, p.get("chain"))
            dead = practice._is_dead(token, p)
            return _write(rid, {"ok": True, "price": (q[0] if q and q[0] else None), "dead": bool(dead)})
        if kind == "writeoff":
            text = practice.writeoff(chat, [token])
            after = practice.get(chat) or {}
            done = token not in (after.get("positions") or {})
            _LOG[0](f"pocket writeoff ..{str(chat)[-4:]} {'done' if done else 'refused'}")
            return _write(rid, {"ok": done, "text": text})
        if kind == "sell":
            try: pct = int(arg); assert pct in SELL_PCTS
            except Exception: return _write(rid, {"ok": False, "text": "Pick 25%, 50% or all."})
            h0 = len(u.get("history") or [])
            res = practice.sell(chat, [token, str(pct)])          # sell_fill_ok, depth and price guards run inside
            after = practice.get(chat) or {}
            done = len(after.get("history") or []) > h0
            _LOG[0](f"pocket sell ..{str(chat)[-4:]} {pct}% {'done' if done else 'refused'}")
            return _write(rid, {"ok": done, "text": plain(res), "cash": after.get("cash")})
        if kind in ("tp", "sl", "tpsl"):
            if kind == "tpsl":
                if arg != "off": return _write(rid, {"ok": False, "text": "Unknown request."})
                return _write(rid, {"ok": True, "text": plain(practice._set(chat, token, "both", None))})
            choices = practice.TP_CHOICES if kind == "tp" else practice.SL_CHOICES
            if arg == "off": return _write(rid, {"ok": True, "text": plain(practice._set(chat, token, kind, None))})
            try: v = float(arg); assert int(v) in choices and v == int(v)
            except Exception: return _write(rid, {"ok": False, "text": "Pick one of the preset levels."})
            if not practice.is_tradable_pool(token, p.get("chain")):
                return _write(rid, {"ok": False, "text": plain(practice.dead_bag_msg(token, p))})
            res = practice._set(chat, token, kind, v)
            after = ((practice.get(chat) or {}).get("positions") or {}).get(token) or {}
            return _write(rid, {"ok": after.get(kind) == v, "text": plain(res), "tp": after.get("tp"), "sl": after.get("sl")})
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
