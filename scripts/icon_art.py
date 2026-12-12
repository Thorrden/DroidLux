"""DroidLux icon artwork: the Android robot beside a sitting Tux, drawn as translucent glass layers in the style of
modern liquid-glass icons (gradient fills, lit edges, soft depth, overlaps that show through).

    python scripts/icon_art.py TOP_HEX BOTTOM_HEX OUT.png [SIZE]

The background is a vertical gradient between the two colours, so each icon colour in the app is one call.
"""
import math
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

SS = 4  # supersampling for clean edges

# ---- shapes, in the coordinates of the 1254 px reference drawing ----


def smooth(pts, steps=14):
    """Closed Catmull-Rom curve through pts: rounds every corner like a drawn outline."""
    out, n = [], len(pts)
    for i in range(n):
        p0, p1, p2, p3 = pts[i - 1], pts[i], pts[(i + 1) % n], pts[(i + 2) % n]
        for k in range(steps):
            t = k / steps
            t2, t3 = t * t, t * t * t
            out.append(tuple(0.5 * (2 * p1[j] + (-p0[j] + p2[j]) * t + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * t2
                                    + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * t3) for j in (0, 1)))
    return out


def ellipse(cx, cy, rx, ry, n=96):
    return [(cx + rx * math.cos(2 * math.pi * i / n), cy + ry * math.sin(2 * math.pi * i / n)) for i in range(n)]


def capsule(x, y0, y1, r, n=32):
    """Vertical pill centred on x from y0 to y1."""
    top = [(x + r * math.cos(math.pi + math.pi * i / n), y0 + r + r * math.sin(math.pi + math.pi * i / n)) for i in range(n + 1)]
    bot = [(x + r * math.cos(math.pi * i / n), y1 - r + r * math.sin(math.pi * i / n)) for i in range(n + 1)]
    return top + bot


def rod(a, b, r, n=24):
    """Pill between two points (antennae)."""
    ang = math.atan2(b[1] - a[1], b[0] - a[0])
    pts = [(b[0] + r * math.cos(ang - math.pi / 2 + math.pi * i / n), b[1] + r * math.sin(ang - math.pi / 2 + math.pi * i / n)) for i in range(n + 1)]
    return pts + [(a[0] + r * math.cos(ang + math.pi / 2 + math.pi * i / n), a[1] + r * math.sin(ang + math.pi / 2 + math.pi * i / n)) for i in range(n + 1)]


def rrect(x0, y0, x1, y1, rt, rb, n=12):
    pts = []
    for cx, cy, r, a in ((x1 - rb, y1 - rb, rb, 0), (x0 + rb, y1 - rb, rb, 90), (x0 + rt, y0 + rt, rt, 180), (x1 - rt, y0 + rt, rt, 270)):
        pts += [(cx + r * math.cos(math.radians(a + 90 * k / n)), cy + r * math.sin(math.radians(a + 90 * k / n))) for k in range(n + 1)]
    return pts


def dome(cx, base, rx, ry, n=64, corner=14):
    arc = [(cx + rx * math.cos(math.pi + math.pi * i / n), base - ry * math.sin(math.pi * i / n)) for i in range(n + 1)]
    return [(cx - rx + corner * 0.4, base)] + arc + [(cx + rx - corner * 0.4, base)]


GREEN = ("8CF57A", "22C46A")
NIGHT = ("39425E", "0A0E18")
WHITE = ("FFFFFF", "DCE5F2")
AMBER = ("FFE066", "FF9A1F")
INK = ("2A2F3A", "05070B")

# (name, outline, colours, opacity): drawn back to front
LAYERS = [
    # the robot is one piece of glass: one gradient, one shine, one outline around all its parts
    ("android", [capsule(680, 545, 783, 42), rod((320, 302), (360, 362), 11), rod((550, 302), (510, 362), 11),
                 dome(437, 522, 203, 188), rrect(255, 545, 622, 842, 12, 48), capsule(194, 545, 783, 43),
                 capsule(367, 800, 960, 45), capsule(504, 800, 960, 45)], GREEN, 0.93),
    ("eye_l", ellipse(352, 447, 25, 25), WHITE, 1.0),
    ("eye_r", ellipse(518, 447, 25, 25), WHITE, 1.0),
    ("tux", smooth([(850, 343), (955, 368), (993, 450), (996, 560), (1042, 640), (1097, 722), (1114, 822), (1092, 930),
                    (1000, 986), (850, 996), (700, 986), (602, 930), (578, 830), (602, 722), (660, 640), (706, 560),
                    (707, 450), (745, 368)]), NIGHT, 0.95),
    ("belly", smooth([(842, 588), (908, 618), (962, 700), (986, 800), (976, 902), (930, 950), (842, 962), (752, 950),
                      (706, 902), (696, 800), (720, 700), (776, 618)]), WHITE, 0.97),
    ("teye_l", ellipse(786, 505, 41, 53), WHITE, 1.0),
    ("teye_r", ellipse(895, 505, 40, 53), WHITE, 1.0),
    ("pupil_l", ellipse(782, 513, 19, 33), INK, 1.0),
    ("pupil_r", ellipse(889, 513, 18, 33), INK, 1.0),
    ("foot_l", smooth([(572, 905), (655, 812), (700, 810), (782, 940), (748, 990), (602, 962)]), AMBER, 0.97),
    ("foot_r", smooth([(906, 940), (984, 815), (1022, 812), (1116, 905), (1092, 962), (952, 990)]), AMBER, 0.97),
    ("beak", smooth([(770, 528), (910, 524), (934, 568), (864, 626), (818, 626), (748, 574)], 10), AMBER, 1.0),
]
BOX = (150, 300, 1116, 996)  # bounds of the figures in reference coordinates


def hexrgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def gradient(w, h, c0, c1, diagonal=True):
    """Gradient image from c0 (top-left) to c1 (bottom-right)."""
    small = Image.new("RGB", (64, 64))
    px = small.load()
    a, b = hexrgb(c0), hexrgb(c1)
    for y in range(64):
        for x in range(64):
            t = ((x + y) / 126) if diagonal else y / 63
            px[x, y] = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))
    return small.resize((w, h), Image.BILINEAR)


def render(top, bottom, size=432):
    W = size * SS
    canvas = gradient(W, W, top, bottom, diagonal=False).convert("RGBA")
    # soft light from the upper left, like a lit glass tile
    glow = Image.new("L", (W, W), 0)
    ImageDraw.Draw(glow).ellipse((-W * 0.3, -W * 0.45, W * 0.9, W * 0.55), fill=70)
    canvas = Image.composite(Image.new("RGBA", (W, W), (255, 255, 255, 255)), canvas, glow.filter(ImageFilter.GaussianBlur(W * 0.12)))

    # figures fill about 50 of the 108 dp so every launcher mask keeps them whole
    scale = W * (58 / 108) / (BOX[2] - BOX[0])
    ox = W / 2 - (BOX[0] + BOX[2]) / 2 * scale
    oy = W / 2 - (BOX[1] + BOX[3]) / 2 * scale + W * 0.01

    def mask(shape):
        """A layer's outline, or a list of outlines that form one piece."""
        m = Image.new("L", (W, W), 0)
        d = ImageDraw.Draw(m)
        for pts in (shape if isinstance(shape[0], list) else [shape]):
            d.polygon([(ox + x * scale, oy + y * scale) for x, y in pts], fill=255)
        return m

    # one soft shadow for the whole group grounds it on the background
    group = Image.new("L", (W, W), 0)
    for _, pts, _, _ in LAYERS:
        group = ImageChops.lighter(group, mask(pts))
    shadow = group.filter(ImageFilter.GaussianBlur(W * 0.022))
    shadow = ImageChops.offset(shadow, 0, int(W * 0.018)).point(lambda v: v * 0.35)
    canvas = Image.composite(Image.new("RGBA", (W, W), (5, 10, 30, 255)), canvas, shadow)

    edge = max(2, int(W * 0.006))
    for name, pts, (c0, c1), alpha in LAYERS:
        m = mask(pts)
        bbox = m.getbbox()
        fill = Image.new("RGBA", (W, W), (0, 0, 0, 0))
        g = gradient(bbox[2] - bbox[0], bbox[3] - bbox[1], c0, c1).convert("RGBA")
        fill.paste(g, bbox[:2])
        canvas = Image.composite(fill, canvas, m.point(lambda v: v * alpha))
        # lit upper-left rim and a darker lower-right rim: the bevel of a glass piece
        lit = ImageChops.subtract(m, ImageChops.offset(m, edge, edge)).filter(ImageFilter.GaussianBlur(edge * 0.8))
        dark = ImageChops.subtract(m, ImageChops.offset(m, -edge, -edge)).filter(ImageFilter.GaussianBlur(edge * 0.8))
        light_amt = 0.75 if c0 != WHITE[0] else 0.0
        canvas = Image.composite(Image.new("RGBA", (W, W), (255, 255, 255, 255)), canvas, lit.point(lambda v: v * light_amt))
        canvas = Image.composite(Image.new("RGBA", (W, W), (0, 0, 0, 255)), canvas, dark.point(lambda v: v * 0.22))
        # gloss: a soft sheen across the upper part of each larger piece
        if bbox[3] - bbox[1] > W * 0.06:
            sheen = Image.new("L", (W, W), 0)
            h = bbox[3] - bbox[1]
            ImageDraw.Draw(sheen).ellipse((bbox[0] - h * 0.2, bbox[1] - h * 0.55, bbox[2] + h * 0.1, bbox[1] + h * 0.42), fill=255)
            sheen = ImageChops.multiply(sheen.filter(ImageFilter.GaussianBlur(h * 0.08)), m)
            canvas = Image.composite(Image.new("RGBA", (W, W), (255, 255, 255, 255)), canvas, sheen.point(lambda v: v * 0.16))
    return canvas.convert("RGB").resize((size, size), Image.LANCZOS)


if __name__ == "__main__":
    top, bottom, out = sys.argv[1:4]
    render(top.lstrip("#"), bottom.lstrip("#"), int(sys.argv[4]) if len(sys.argv) > 4 else 432).save(out, optimize=True)
