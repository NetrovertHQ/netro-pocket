"""Pure dispatch checks on the LIVE bot code (no Telegram I/O). Fake non-owner chat + owner chat."""
import sys, os, re; sys.path.insert(0, "/home/netro/workspace/copytrade/tg_bot"); os.chdir("/home/netro/workspace/copytrade/tg_bot")
import bot, pocketlink
FAKE, OWNER = 999000111, int(sys.argv[1])
def show(label, out):
    t = out[0][0] if out else None
    t = str(t); codes = re.findall(r"NP-[A-Z2-7]{37}", t)
    print(f"--- {label}: {t[:160]!r}" + (f" | code ok for chat: {pocketlink.verify(codes[0])}" if codes else ""))
show("public /start", bot.dispatch("start", [], FAKE, "Tester", False))
show("public /start pocket", bot.dispatch("start", ["pocket"], FAKE, "Tester", False))
show("public /pocket", bot.dispatch("pocket", [], FAKE, "Tester", False))
show("public /writeoff", bot.dispatch("writeoff", [], FAKE, "Tester", False))
show("public /writeoff XYZ", bot.dispatch("writeoff", ["XYZ"], FAKE, "Tester", False))
show("public /start ref-style other arg", bot.dispatch("start", ["myaccounts"], FAKE, "Tester", False))
show("owner /start", bot.dispatch("start", [], OWNER, "Owner", True))
show("owner /pocket", bot.dispatch("pocket", [], OWNER, "Owner", True))
pub = {c for c, _, _ in bot.PUBLIC_CMDS} | {"start", "help", "paste", "menu", "writeoff", "pocket"}
print("quick_no passes pocket for non-owner:", "pocket" in pub, "| writeoff:", "writeoff" in pub)
print("fake user file created:", os.path.exists(f"practice/users/{FAKE}.json"))
