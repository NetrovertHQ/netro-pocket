"""Run ON the VPS (as root, env from pocket.env). Finds a real active Solana swapper, syncs with walletpnl in a THROWAWAY data dir,
then re-derives 2 swaps and one closed position by hand from the raw transactions and compares. Prints only derived numbers (no RPC URL)."""
import os, sys, json, time, shutil, tempfile
tmp = tempfile.mkdtemp(prefix="pocketverify_"); os.environ["POCKET_DATA"] = tmp; os.environ["POCKET_MAX_TXS"] = "60"
sys.path.insert(0, "/home/netro/pocket")
import walletpnl as W, pocketapi as A
JUP = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
sigs = W.rpc("getSignaturesForAddress", [JUP, {"limit": 40}]) or []
cands = []
for s in sigs:
    if s.get("err"): continue
    tx = W.rpc("getTransaction", [s["signature"], {"encoding": "jsonParsed", "maxSupportedTransactionVersion": 1}])
    if not tx: continue
    k = tx["transaction"]["message"]["accountKeys"][0]; k = k["pubkey"] if isinstance(k, dict) else k
    if k not in cands: cands.append(k)
    if len(cands) >= 14: break
print("candidates:", len(cands))
best = None
for w in cands:
    W.start_sync(w, force=True)
    while W._SYNC[w]["running"]: time.sleep(0.3)
    c = W._load_cache(w); n = len(c.get("swaps", []))
    print(" ", w[:6] + "…", "swaps", n, "err", W._SYNC[w].get("error"))
    if n:
        r_ = W.build(w, A.cg); sc = (r_["tiles"]["closed"], n)
        print("     closed", sc[0], "wins", r_["tiles"]["wins"])
        if best is None or sc > best[1]: best = (w, sc)
w = best[0]; res = W.build(w, A.cg); T = res["tiles"]
print("WALLET", w[:6] + "…", "tiles", {k: T[k] for k in ("realized", "unrealized", "total", "win_rate", "wins", "closed", "swaps", "volume")}, "open", len(res["open"]), "series_len", len(res["series"]), "balances_ok", res["balances_ok"])
c = W._load_cache(w); swaps = c["swaps"]
# --- spot check 1 & 2: recompute two swaps from raw tx with an independent method
pick = ([x for x in swaps if x["qty"] > 0][-1:] + [x for x in swaps if x["qty"] < 0][-1:]) or swaps[-2:]
for s in pick:
    raw = W.rpc("getTransaction", [s["sig"], {"encoding": "jsonParsed", "maxSupportedTransactionVersion": 1}]); m = raw["meta"]
    keys = [k["pubkey"] if isinstance(k, dict) else k for k in raw["transaction"]["message"]["accountKeys"]]
    pre = {(b["owner"], b["mint"]): float(b["uiTokenAmount"]["uiAmountString"] or 0) for b in m["preTokenBalances"]}
    post = {(b["owner"], b["mint"]): float(b["uiTokenAmount"]["uiAmountString"] or 0) for b in m["postTokenBalances"]}
    d = {mint: post.get((o, mint), 0) - pre.get((o, mint), 0) for (o, mint) in set(pre) | set(post) if o == w}
    wsol = d.pop(W.SOL, 0); lam = (m["postBalances"][keys.index(w)] - m["preBalances"][keys.index(w)]) / 1e9 + (m["fee"] / 1e9 if keys.index(w) == 0 else 0)
    stab = sum(v for k, v in d.items() if k in W.STABLES); other = {k: v for k, v in d.items() if k not in W.STABLES and abs(v) > 1e-12}
    (mint, q), = other.items()
    paid_sol = -(lam + wsol); paid_usd = -stab  # positive means paid (buy)
    ok = abs(q - s["qty"]) < 1e-9 and s["mint"] == mint and (abs(paid_sol - s["sol"]) < 1e-6 and abs(paid_usd - s["usd"]) < 1e-4)
    print(("PASS" if ok else "FAIL"), "swap", s["sig"][:8], "hand: qty %.6g sol %.6f usd %.4f" % (q, paid_sol, paid_usd), "| parsed: qty %.6g sol %.6f usd %.4f" % (s["qty"], s["sol"], s["usd"]))
# --- spot check 3: independent average-cost realized PnL per mint vs build()
sol = W.sol_history(A.cg); pos = {}
for s in swaps:
    usd = s["usd"] if s["usd"] else s["sol"] * W.sol_at(sol, s["ts"])
    p = pos.setdefault(s["mint"], [0.0, 0.0, 0.0, 0.0])  # qty, cost, realized, sold_cost
    if s["qty"] > 0: p[0] += s["qty"]; p[1] += usd
    elif p[0] > 0:
        f = min(1, -s["qty"] / p[0]); basis = p[1] * f; got = -usd * min(1, p[0] / -s["qty"]); p[2] += got - basis; p[3] += basis; p[0] -= min(-s["qty"], p[0]); p[1] -= basis
hand_real = round(sum(p[2] for p in pos.values() if p[3] > 0), 2); hand_closed = sum(1 for p in pos.values() if p[3] > 0); hand_wins = sum(1 for p in pos.values() if p[3] > 0 and p[2] > 0)
print(("PASS" if abs(hand_real - T["realized"]) < 0.02 and hand_closed == T["closed"] and hand_wins == T["wins"] else "FAIL"), "realized hand %.2f vs api %.2f; closed %d vs %d; wins %d vs %d" % (hand_real, T["realized"], hand_closed, T["closed"], hand_wins, T["wins"]))
tot = sum(r.get("pnl", 0) for r in res["open"] if r.get("value") is not None)
print(("PASS" if abs(round(tot, 2) - T["unrealized"]) < 0.02 else "FAIL"), "unrealized sum of open rows %.2f vs tile %.2f" % (tot, T["unrealized"]))
print(("PASS" if abs(res["series"][-1]["cum"] - T["realized"]) < 0.05 else "NOTE"), "chart last point %.2f vs realized %.2f" % (res["series"][-1]["cum"], T["realized"]))
print("open rows with CoinGecko price:", sum(1 for r in res["open"] if r.get("price") is not None), "of", len(res["open"]), "| attribution:", res["attribution"])
calls = json.load(open(os.path.join(tmp, "qn_pocket.json")))
print("QN used by this check:", {k: v for k, v in calls.items()})
shutil.rmtree(tmp, ignore_errors=True)
