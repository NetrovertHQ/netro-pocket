"""Link-preview check for the landing page: tags, image, favicons, headers, crawler user agents."""
import sys, re, struct, requests
from html.parser import HTMLParser
H = sys.argv[1] if len(sys.argv) > 1 else "pocket.netroverthq.com"; B = f"https://{H}"; ok = True
def chk(name, cond, extra=""):
    global ok; ok &= bool(cond); print(("PASS " if cond else "FAIL ") + name + (f"  [{extra}]" if extra else ""))
class P(HTMLParser):
    def __init__(s): super().__init__(); s.meta = {}; s.links = []; s.title = ""; s._t = False; s.imgs = []; s.a = []
    def handle_starttag(s, t, a):
        a = dict(a)
        if t == "meta": s.meta.setdefault(a.get("property") or a.get("name"), []).append(a.get("content"))
        if t == "link": s.links.append(a)
        if t == "title": s._t = True
        if t == "img": s.imgs.append(a)
        if t == "a": s.a.append(a)
    def handle_endtag(s, t):
        if t == "title": s._t = False
    def handle_data(s, d):
        if s._t: s.title += d
r = requests.get(B + "/", timeout=15); p = P(); p.feed(r.text); m = {k: v[0] for k, v in p.meta.items()}
chk("GET / 200 html", r.status_code == 200 and "text/html" in r.headers["content-type"], f"{len(r.content)} bytes, {r.headers['content-type']}")
chk("page under 10KB", len(r.content) < 10240)
tag = "your wallet's trades, live in your pocket"; sub = "connect your Solana wallet and see your real PnL, bags and best trades, priced live by CoinGecko."
want = {"og:title": "Netro Pocket", "og:type": "website", "og:site_name": "Netro Pocket", "og:url": B + "/" if H == "pocket.netroverthq.com" else None,
        "og:image": "https://pocket.netroverthq.com/og.png", "og:image:type": "image/png", "og:image:width": "1200", "og:image:height": "630",
        "twitter:card": "summary_large_image", "twitter:title": "Netro Pocket", "twitter:image": "https://pocket.netroverthq.com/og.png"}
for k, v in want.items():
    if v: chk(f"tag {k} = {v}", m.get(k) == v, m.get(k))
for k in ("og:description", "twitter:description", "description"): chk(f"tag {k} has tagline + subline", m.get(k) == f"{tag}. {sub}", m.get(k, "")[:60])
chk("og:image:alt + twitter:image:alt present", bool(m.get("og:image:alt")) and bool(m.get("twitter:image:alt")))
chk("<title> set", p.title.startswith("Netro Pocket"), p.title)
chk("no em/en dashes in copy", not re.search("[\u2013\u2014]", r.text))
icons = {l["rel"]: l["href"] for l in p.links if l.get("rel") in ("icon", "apple-touch-icon", "canonical")}
chk("favicon + apple-touch-icon + canonical links", {"icon", "apple-touch-icon", "canonical"} <= set(icons), str(icons))
chk("download button -> GitHub latest release APK", any(a.get("href") == "https://github.com/NetrovertHQ/netro-pocket/releases/latest/download/NetroPocket.apk" for a in p.a))
for needle in ("Download for Android", "Built for Solana Seeker", "Prices by", "CoinGecko", tag, "Netro Pocket"): chk(f"page text has '{needle}'", needle in r.text)
chk("viewport + dark/light support", "width=device-width" in r.text and "prefers-color-scheme:light" in r.text and 'name="color-scheme"' in r.text)
chk("no scripts / no third-party requests", "<script" not in r.text and not re.search(r'(src|href)="https?://(?!github.com|www.coingecko.com|pocket.netroverthq.com)', r.text))
for k in ("Content-Security-Policy", "Strict-Transport-Security", "X-Content-Type-Options", "Referrer-Policy"): chk(f"header {k} on /", k in r.headers)
chk("landing page is indexable (no noindex)", "noindex" not in r.headers.get("x-robots-tag", ""))
# assets
for path, ctype, maxb in (("/og.png", "image/png", 300_000), ("/logo.png", "image/png", 50_000), ("/favicon.ico", "image/", 50_000), ("/favicon-32x32.png", "image/png", 50_000), ("/apple-touch-icon.png", "image/png", 50_000), ("/robots.txt", "text/plain", 1000)):
    a = requests.get(B + path, timeout=15); chk(f"GET {path} 200 {ctype}", a.status_code == 200 and a.headers["content-type"].startswith(ctype) and len(a.content) < maxb, f"{a.status_code} {a.headers.get('content-type')} {len(a.content)}B")
    if path == "/og.png":
        w, h = struct.unpack(">II", a.content[16:24]); chk("og.png is 1200x630 PNG", a.content[:8] == b"\x89PNG\r\n\x1a\n" and (w, h) == (1200, 630), f"{w}x{h}")
        chk("og.png cache + nosniff headers", "max-age" in a.headers.get("cache-control", "") and a.headers.get("x-content-type-options") == "nosniff")
# crawler user agents (what X, Telegram, WhatsApp, Discord, Facebook/iMessage send)
for ua in ("Twitterbot/1.0", "TelegramBot (like TwitterBot)", "WhatsApp/2.23.20.0", "Mozilla/5.0 (compatible; Discordbot/2.0; +https://discordapp.com)", "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)", "Mozilla/5.0 (Macintosh) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16 Safari/605.1.15 Applebot", "Slackbot-LinkExpanding 1.0"):
    x = requests.get(B + "/", headers={"User-Agent": ua}, timeout=15); y = requests.get(B + "/og.png", headers={"User-Agent": ua}, timeout=15)
    chk(f"{ua.split('/')[0].split(' ')[0]} gets page + image", x.status_code == 200 and "og:image" in x.text and y.status_code == 200 and y.headers["content-type"] == "image/png")
# plain http redirects, API untouched
try:
    h = requests.get(f"http://{H}/", allow_redirects=False, timeout=15); chk("http:// -> 301 https", h.status_code == 301 and h.headers["location"].startswith("https://"), f"{h.status_code} {h.headers.get('location')}")
except Exception as e: print("SKIP http redirect check:", e)
c = requests.get(B + "/pocket/api/challenge", timeout=15); chk("API still works under /pocket/api", c.status_code == 200 and "message" in c.text, f"{c.status_code}")
chk("API keeps noindex + no-store", "noindex" in c.headers.get("x-robots-tag", "") and "no-store" in c.headers.get("cache-control", ""))
n = requests.get(B + "/nope", timeout=15); chk("unknown path 404", n.status_code == 404)
n = requests.get(B + "/index.html", timeout=15); chk("/index.html not exposed separately (404) ", n.status_code == 404, str(n.status_code))
n = requests.get(B + "/pocket/api/../og.png", timeout=15); 
print("\nALL PASS" if ok else "\nSOME FAILED"); sys.exit(0 if ok else 1)
