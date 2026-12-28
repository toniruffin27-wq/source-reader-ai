#!/usr/bin/env python3
"""Builds the Source A.I Reader icon from geometry: SVG master plus Android vector layers.

Run from the repository root: python3 tools/make_icon.py
"""
import math
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
C = 256.0

GOLD_LIGHT = ["#FFFBE6", "#F8E3A6", "#E3B95F"]
GOLD_MID = ["#F6DC98", "#D9A648", "#A9702A"]
GOLD_DARK = ["#C08A3A", "#8A5521", "#5E3513"]
PLATE = [(0, "#FFF7D8"), (0.18, "#F3D68E"), (0.42, "#CB9440"), (0.55, "#9C6527"), (0.72, "#DDB05A"), (1, "#8A5420")]
RIM = [(0, "#8F5A24"), (0.45, "#5B3314"), (1, "#FFEFC0")]
RECESS = [(0, "#120821"), (0.42, "#34103A"), (0.7, "#7A2440"), (1, "#C65A2C")]


def rot(p, deg):
    a = math.radians(deg)
    x, y = p[0] - C, p[1] - C
    return (C + x * math.cos(a) - y * math.sin(a), C + x * math.sin(a) + y * math.cos(a))


def poly(points):
    return "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in points) + "Z"


def rounded(x, y, size, r):
    k = r * 0.4477
    e = x + size
    f = y + size
    return (f"M{x + r},{y}L{e - r},{y}C{e - k:.2f},{y} {e},{y + k:.2f} {e},{y + r}L{e},{f - r}C{e},{f - k:.2f} {e - k:.2f},{f} {e - r},{f}"
            f"L{x + r},{f}C{x + k:.2f},{f} {x},{f - k:.2f} {x},{f - r}L{x},{y + r}C{x},{y + k:.2f} {x + k:.2f},{y} {x + r},{y}Z")


def shade(normal_deg):
    """Facets facing the light at upper left are bright, those facing away are dark."""
    light = math.cos(math.radians(normal_deg - 235))
    return GOLD_LIGHT if light > 0.35 else GOLD_MID if light > -0.35 else GOLD_DARK


def facet(points, normal_deg, span=None):
    """Fills a face with metal. `span` borrows the gradient of a larger face so patches stay seamless."""
    colours = shade(normal_deg)
    xs, ys = [p[0] for p in span or points], [p[1] for p in span or points]
    return (poly(points), (min(xs), min(ys), max(xs), max(ys)), list(zip((0, 0.5, 1), colours)))


def flat(points, colour):
    return (poly(points), None, colour)


def side_facets(base, k, outer, inner, part=None):
    """One side of a square ring as two chiselled faces, optionally only between two x positions."""
    mid = (outer + inner) / 2
    out = []
    for a, b, flip in ((outer, mid, 0), (mid, inner, 180)):
        whole = [(C - a, C - a), (C + a, C - a), (C + b, C - b), (C - b, C - b)]
        points = whole if part is None else [(part[0], C - a), (part[1], C - a), (part[1], C - b), (part[0], C - b)]
        turn = base + 90 * k
        if part is None and flip == 0:
            # A solid underlay keeps the background from showing through the seam between faces.
            under = [(C - outer + 2, C - outer + 2), (C + outer - 2, C - outer + 2), (C + inner + 2, C - inner - 2), (C - inner - 2, C - inner - 2)]
            out.append(flat([rot(p, turn) for p in under], "#C08A3A"))
        out.append(facet([rot(p, turn) for p in points], turn - 90 + flip, [rot(p, turn) for p in whole]))
    return out


def motif():
    shapes = []
    outer, inner = 138.0, 113.0
    gap = "#1A0A22"
    for base in (0, 45):
        for k in range(4):
            shapes += side_facets(base, k, outer, inner)
    # Weave: at every other crossing one band passes over the other, with a thin shadow either side.
    centre = (outer + inner) / 2
    offset = centre * math.tan(math.radians(22.5))
    half = (outer - inner) / 2 * (1 + 1 / math.sin(math.radians(45))) - 4
    for base in (0, 45):
        for k in range(4):
            x = C + offset
            # The band underneath runs at 45 degrees, so the slit follows it and never spills onto the recess.
            reach, cross = (outer - inner) / 2 + 3.5, (outer - inner) / 2 / math.sin(math.radians(45))
            shadow = [(x - reach - cross, C - centre - reach), (x - reach + cross, C - centre - reach), (x + reach + cross, C - centre + reach), (x + reach - cross, C - centre + reach)]
            shapes.append(flat([rot(p, base + 90 * k) for p in shadow], gap))
            shapes += side_facets(base, k, outer, inner, (x - half - 1, x + half + 1))

    # The open book: two pages meeting at a spine, each cut into facets, below a rising diamond.
    def mirror(points):
        return [(2 * C - x, y) for x, y in points][::-1]
    left = [
        ([(170, 236), (252, 266), (252, 334), (170, 300)], 215),
        ([(170, 236), (212, 251), (170, 300)], 255),
        ([(170, 307), (252, 341), (252, 353), (170, 319)], 60),
    ]
    for points, normal in left:
        shapes.append(facet(points, normal))
        shapes.append(facet(mirror(points), 180 - normal + (70 if normal == 215 else 0)))
    top, bottom, wing = 148, 254, 34
    middle = 194
    shapes.append(facet([(C, top), (C, middle), (C - wing, middle)], 225))
    shapes.append(facet([(C, top), (C + wing, middle), (C, middle)], 315))
    shapes.append(facet([(C - wing, middle), (C, middle), (C, bottom)], 150))
    shapes.append(facet([(C, middle), (C + wing, middle), (C, bottom)], 30))
    return shapes


def octagon(radius):
    return [rot((C + radius, C), 22.5 + 45 * i) for i in range(8)]


def scaled(shapes, s, dx, dy):
    import re
    def tr(path):
        out, axis = [], 0
        for token in re.findall(r"[A-Za-z]|-?\d+(?:\.\d+)?", path):
            if token.isalpha():
                out.append(token)
                axis = 0
            else:
                v = float(token) * s + (dy if axis % 2 else dx)
                out.append(("," if axis % 2 else (" " if out and not out[-1].isalpha() else "")) + f"{v:.3f}".rstrip("0").rstrip("."))
                axis += 1
        return "".join(out)
    return [(tr(d), None if g is None else (g[0] * s + dx, g[1] * s + dy, g[2] * s + dx, g[3] * s + dy), c) for d, g, c in shapes]


def svg(shapes, size):
    defs, body = [], []
    for i, (d, g, c) in enumerate(shapes):
        if g is None:
            body.append(f'<path d="{d}" fill="{c}"/>')
        else:
            stops = "".join(f'<stop offset="{o}" stop-color="{col}"/>' for o, col in c)
            defs.append(f'<linearGradient id="g{i}" gradientUnits="userSpaceOnUse" x1="{g[0]:.2f}" y1="{g[1]:.2f}" x2="{g[2]:.2f}" y2="{g[3]:.2f}">{stops}</linearGradient>')
            body.append(f'<path d="{d}" fill="url(#g{i})"/>')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {size} {size}" role="img" aria-label="Source A.I Reader">\n<defs>\n' + "\n".join(defs) + "\n</defs>\n" + "\n".join(body) + "\n</svg>\n")


def vector(shapes, size, dp):
    out = [f'<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" android:width="{dp}dp" android:height="{dp}dp" android:viewportWidth="{size}" android:viewportHeight="{size}">']
    for d, g, c in shapes:
        if g is None:
            out.append(f'    <path android:fillColor="{c}" android:pathData="{d}"/>')
        else:
            stops = "".join(f'<item android:offset="{o}" android:color="{col}"/>' for o, col in c)
            out.append(f'    <path android:pathData="{d}"><aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{g[0]:.2f}" android:startY="{g[1]:.2f}" android:endX="{g[2]:.2f}" android:endY="{g[3]:.2f}">{stops}</gradient></aapt:attr></path>')
    return "\n".join(out) + "\n</vector>\n"


recess = [
    (poly(octagon(226)), (60, 40, 450, 470), RIM),
    (poly(octagon(216)), (256, 50, 256, 462), RECESS),
]
plate = [
    (rounded(8, 8, 496, 116), (40, 0, 470, 512), [(0, "#FFF9E0"), (0.5, "#B67C32"), (1, "#5B3314")]),
    (rounded(17, 17, 478, 108), (30, 10, 482, 502), PLATE),
]
emblem = plate + recess + motif()

(ROOT / "assets/source-ai-reader-icon.svg").write_text(svg(emblem, 512))
(RES / "drawable/app_emblem.xml").write_text(vector(emblem, 512, 48))
SCALE = 80 / 512
SHIFT = (108 - 80) / 2
(RES / "drawable/ic_launcher_foreground.xml").write_text(vector(scaled(recess + motif(), SCALE, SHIFT, SHIFT), 108, 108))
(RES / "drawable/ic_launcher_background.xml").write_text(vector([("M0,0L108,0L108,108L0,108Z", (4, 0, 104, 108), PLATE)], 108, 108))
mono = [(d, None, "#FFFFFF") for d, g, c in motif() if g is not None]
(RES / "drawable/ic_launcher_monochrome.xml").write_text(vector(scaled(mono, SCALE, SHIFT, SHIFT), 108, 108))
(RES / "mipmap-anydpi-v26").mkdir(exist_ok=True)
(RES / "mipmap-anydpi-v26/ic_launcher.xml").write_text(
    '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n    <background android:drawable="@drawable/ic_launcher_background"/>\n'
    '    <foreground android:drawable="@drawable/ic_launcher_foreground"/>\n    <monochrome android:drawable="@drawable/ic_launcher_monochrome"/>\n</adaptive-icon>\n')
