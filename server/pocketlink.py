"""Netro Pocket link codes (Dec 2026). Short-lived (15 min), chat-bound, HMAC-SHA256 with DASH_SECRET.
Shared by the bot (/start pocket makes a code) and pocketapi.py (checks it). No file writes, no network."""
import base64, hashlib, hmac, os, time

TTL = 15 * 60
PREFIX = "NP-"


def _secret():
    s = os.environ.get("DASH_SECRET", "")
    return s.encode() if len(s) >= 32 else None


def _b32(b): return base64.b32encode(b).decode().rstrip("=")


def _unb32(s): return base64.b32decode(s + "=" * (-len(s) % 8))


def _sig(key, body): return _b32(hmac.new(key, b"pock1|" + body.encode(), hashlib.sha256).digest()[:10])


def make(chat, now=None):
    key = _secret()
    if not key: return None
    exp = int((now or time.time()) + TTL)
    body = _b32(int(chat).to_bytes(8, "big", signed=True) + exp.to_bytes(5, "big"))
    return PREFIX + body + _sig(key, body)


def verify(code, now=None):
    """Chat id (int) for a valid, unexpired code, else None."""
    key = _secret()
    if not key or not isinstance(code, str): return None
    code = code.strip().upper().replace(" ", "")
    if not code.startswith(PREFIX) or len(code) != len(PREFIX) + 21 + 16: return None
    body, sig = code[len(PREFIX):len(PREFIX) + 21], code[len(PREFIX) + 21:]
    if not hmac.compare_digest(sig, _sig(key, body)): return None
    try:
        raw = _unb32(body); chat = int.from_bytes(raw[:8], "big", signed=True); exp = int.from_bytes(raw[8:13], "big")
    except Exception:
        return None
    now = now or time.time()
    if exp < now or exp - now > TTL + 60: return None
    return chat


def command(chat):
    """Bot reply for /pocket and /start pocket: (text, url_buttons, callback_buttons)."""
    import gate
    code = make(chat)
    if not code: return "Netro Pocket linking is down right now. Try again later.", None, None
    return gate.Html("📱 <b>Your Netro Pocket code</b>\n\n<code>" + code + "</code>\n\n"
                     "Tap the code to copy it, then go back to Netro Pocket. It fills in by itself.\n"
                     "Works for 15 minutes. Don't share it, it opens your practice stats."), None, None


if __name__ == "__main__":  # owner/test use on the VPS: python3 pocketlink.py <chat_id>
    import sys
    print(make(int(sys.argv[1])))
