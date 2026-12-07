"""Builds the link-preview image (og.png, 1200x630), favicon and touch icon for pocket.netroverthq.com.
Uses the app's own transparent logo and the same dark palette. All numbers in the phone mock are generic example data."""
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import math, os
RES = "/workspace/netro-pocket/app/app/src/main/res/drawable-nodpi/"
OUT = "/workspace/netro-pocket/site/"; SHOTS = "/workspace/netro-pocket/screens/"
INTER = "/usr/share/fonts/truetype/sand-box/google/Inter/Inter-VariableFont_opsz,wght.ttf"
LOGO = Image.open(RES + "logo_mark.png").convert("RGBA"); CG = Image.open(RES + "cg_mark.png").convert("RGBA")
BG=(13,14,17); CARD=(22,24,29); CARD2=(30,33,40); LINE=(38,42,50); TEXT=(242,242,243); MUTED=(139,143,152); ORANGE=(228,114,35); GREEN=(61,220,151); RED=(255,107,107)
S = 2  # supersample

def font(px, w=400):
    f = ImageFont.truetype(INTER, int(px * S))
    try: f.set_variation_by_axes([min(32, max(14, px)), w])
    except Exception: pass
    return f

def rr(d, xy, r, fill=None, outline=None, width=1):
    d.rounded_rectangle([int(v * S) for v in xy], radius=int(r * S), fill=fill, outline=outline, width=int(width * S) if outline else 0)

def tx(d, xy, s, px, w=400, fill=TEXT, anchor="la"):
    d.text((xy[0] * S, xy[1] * S), s, font=font(px, w), fill=fill, anchor=anchor)

def tw(s, px, w=400): return font(px, w).getlength(s) / S

def logo(im, x, y, w):
    h = int(w * LOGO.height / LOGO.width); g = LOGO.resize((int(w * S), int(h * S)), Image.Resampling.LANCZOS); im.alpha_composite(g, (int(x * S), int(y * S)))

def og():
    W, H = 1200, 630
    im = Image.new("RGBA", (W * S, H * S), BG + (255,)); d = ImageDraw.Draw(im)
    # soft orange glow behind the phone
    glow = Image.new("RGBA", im.size, (0, 0, 0, 0)); gd = ImageDraw.Draw(glow)
    gd.ellipse((760 * S, 120 * S, 1240 * S, 760 * S), fill=ORANGE + (70,)); glow = glow.filter(ImageFilter.GaussianBlur(90 * S)); im.alpha_composite(glow); d = ImageDraw.Draw(im)
    # wordmark
    logo(im, 64, 52, 78); tx(d, (160, 92), "Netro Pocket", 40, 700, TEXT, "lm")
    # tagline, large
    tx(d, (64, 196), "your wallet's trades,", 62, 800, TEXT)
    tx(d, (64, 270), "live in your pocket", 62, 800, ORANGE)
    sub = ["connect your Solana wallet and see your", "real PnL, bags and best trades."]
    for i, s in enumerate(sub): tx(d, (66, 376 + i * 36), s, 27, 500, MUTED)
    # credit marks
    x = 64; y = 512
    t1 = "for Solana Seeker"; w1 = tw(t1, 22, 600) + 44
    rr(d, (x, y, x + w1, y + 52), 26, outline=ORANGE, width=2.5); tx(d, (x + w1 / 2, y + 26), t1, 22, 600, TEXT, "mm")
    x2 = x + w1 + 16; t2 = "Prices by CoinGecko"; w2 = tw(t2, 22, 600) + 44 + 34
    rr(d, (x2, y, x2 + w2, y + 52), 26, fill=CARD, outline=LINE, width=2)
    c = CG.resize((28 * S, 28 * S), Image.Resampling.LANCZOS); im.alpha_composite(c, (int((x2 + 18) * S), int((y + 12) * S))); d = ImageDraw.Draw(im)
    tx(d, (x2 + 18 + 34 + (w2 - 18 - 34 - 22) / 2, y + 26), t2, 22, 600, TEXT, "mm")
    # phone mock (generic example numbers), bleeding off the bottom edge
    px, py, pw, ph = 808, 56, 316, 640
    rr(d, (px - 10, py - 10, px + pw + 10, py + ph + 10), 50, fill=(40, 43, 51)); rr(d, (px - 4, py - 4, px + pw + 4, py + ph + 4), 46, fill=(8, 9, 11))
    scr = Image.new("RGBA", (pw * S, ph * S), BG + (255,)); sd = ImageDraw.Draw(scr)
    def sr(xy, r, **k): sd.rounded_rectangle([int(v * S) for v in xy], radius=int(r * S), **k)
    def st(xy, s, px_, w=400, fill=TEXT, anchor="la"): sd.text((xy[0] * S, xy[1] * S), s, font=font(px_, w), fill=fill, anchor=anchor)
    # status + top bar
    st((22, 18), "9:41", 12, 600, TEXT, "lm"); sr((pw / 2 - 40, 10, pw / 2 + 40, 26), 8, fill=(0, 0, 0))
    g = LOGO.resize((24 * S, 17 * S), Image.Resampling.LANCZOS); scr.alpha_composite(g, (16 * S, 38 * S)); sd = ImageDraw.Draw(scr)
    st((48, 47), "Netro Pocket", 15, 600, TEXT, "lm")
    sr((pw - 118, 34, pw - 16, 60), 13, fill=CARD, outline=LINE, width=int(S)); st((pw - 67, 47), "2net…x7Qe", 11, 500, MUTED, "mm")
    # hero card
    sr((14, 74, pw - 14, 214), 16, fill=CARD)
    st((28, 92), "Total PnL · last 30 days", 12, 400, MUTED); st((28, 112), "+$1,284.50", 33, 800, GREEN)
    st((28, 156), "96 swaps · $41.2K volume", 11.5, 400, MUTED)
    for i, (a, b, col) in enumerate([("Realized", "+$1,284.50", GREEN), ("Unrealized", "+$96.20", GREEN), ("Updated", "just now", TEXT)]):
        xx = 28 + i * 96; st((xx, 178), a, 10.5, 400, MUTED); st((xx, 194), b, 12, 600, col)
    # tiles
    for i, (a, b, c_, col) in enumerate([("Win rate", "58%", "14 of 24 closed", MUTED), ("Open bags", "4", "$2,310.00", MUTED)]):
        x0 = 14 + i * 150; sr((x0, 226, x0 + 144, 306), 16, fill=CARD); st((x0 + 14, 238), a, 11.5, 400, MUTED); st((x0 + 14, 256), b, 23, 800, TEXT); st((x0 + 14, 298), c_, 11, 400, col, "ls")
    # chart
    sr((14, 318, pw - 14, 438), 16, fill=CARD); st((28, 336), "Realized PnL", 12, 400, MUTED, "lm")
    sr((pw - 108, 324, pw - 28, 348), 12, outline=LINE, width=int(S)); sr((pw - 107, 325, pw - 69, 347), 11, fill=(70, 40, 20)); st((pw - 88, 336), "7d", 11, 600, ORANGE, "mm"); st((pw - 49, 336), "30d", 11, 600, TEXT, "mm")
    pts = [0, 40, 25, 110, 80, 170, 150, 240, 330]; cx0, cx1, cy0, cy1 = 30, pw - 30, 360, 424
    xy = [(cx0 + (cx1 - cx0) * i / (len(pts) - 1), cy1 - (cy1 - cy0) * v / max(pts)) for i, v in enumerate(pts)]
    sd.line([(a * S, b * S) for a, b in xy], fill=GREEN, width=int(3.2 * S), joint="curve")
    # bag rows
    for i, (sym, val, pct, col) in enumerate([("ALPHA", "$812.40", "+38.2%", GREEN), ("BETA", "$604.10", "+12.5%", GREEN), ("GAMMA", "$421.60", "-9.8%", RED)]):
        y0 = 450 + i * 64; sr((14, y0, pw - 14, y0 + 56), 14, fill=CARD)
        sd.ellipse(((28) * S, (y0 + 12) * S, (60) * S, (y0 + 44) * S), fill=CARD2); st((44, y0 + 28), sym[:2], 11, 700, ORANGE, "mm")
        st((72, y0 + 20), sym, 13.5, 600, TEXT, "lm"); st((72, y0 + 38), "priced live by CoinGecko", 10, 400, MUTED, "lm")
        st((pw - 28, y0 + 20), val, 13.5, 600, TEXT, "rm"); st((pw - 28, y0 + 38), pct, 11.5, 500, col, "rm")
    mask = Image.new("L", scr.size, 0); ImageDraw.Draw(mask).rounded_rectangle((0, 0, scr.size[0], scr.size[1]), radius=42 * S, fill=255)
    im.paste(scr, (px * S, py * S), mask); d = ImageDraw.Draw(im)
    tx(d, (px + pw / 2, 28), "example data", 13, 500, (170, 174, 182), "mm")
    out = im.convert("RGB").resize((W, H), Image.Resampling.LANCZOS)
    out.save(OUT + "og.png", optimize=True); out.save(SHOTS + "og.png", optimize=True)
    # shrink the palette if the file is heavier than ~280 KB
    if os.path.getsize(OUT + "og.png") > 280_000:
        q = out.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE); q.save(OUT + "og.png", optimize=True); q.save(SHOTS + "og.png", optimize=True)
    print("og.png", os.path.getsize(OUT + "og.png"), "bytes", Image.open(OUT + "og.png").size)

def icons():
    # app-icon style: dark rounded tile with the orange mark, for favicon and iOS home screen
    def tile(n, pad_ratio=0.2, rounded=True):
        im = Image.new("RGBA", (n, n), BG + (255,)); w = int(n * (1 - 2 * pad_ratio)); h = int(w * LOGO.height / LOGO.width)
        im.alpha_composite(LOGO.resize((w, h), Image.Resampling.LANCZOS), ((n - w) // 2, (n - h) // 2)); return im
    t = tile(180); t.convert("RGB").save(OUT + "apple-touch-icon.png", optimize=True)
    t32 = tile(64, 0.12); t32.resize((32, 32), Image.Resampling.LANCZOS).save(OUT + "favicon-32x32.png", optimize=True)
    tile(256, 0.1).save(OUT + "favicon.ico", sizes=[(16, 16), (32, 32), (48, 48)])
    LOGO.save(OUT + "logo.png", optimize=True)
    for f in ("apple-touch-icon.png", "favicon-32x32.png", "favicon.ico", "logo.png"): print(f, os.path.getsize(OUT + f), "bytes")

if __name__ == "__main__": og(); icons()
