#!/usr/bin/env python3
"""Cuts the rose-gold emblem out of assets/reference/icon.jpg and writes the Android icon layers.

Needs Pillow. Run from the repository root: python3 tools/make_icon.py
"""
import math
import pathlib

from PIL import Image, ImageDraw, ImageFilter

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
OUT = RES / "drawable-nodpi"
source = Image.open(ROOT / "assets/reference/icon.jpg").convert("RGB")


def rounded(size, radius, inset=0, blur=0.0):
    scale = 4
    w, h = size
    mask = Image.new("L", (w * scale, h * scale), 0)
    i = inset * scale
    ImageDraw.Draw(mask).rounded_rectangle((i, i, w * scale - 1 - i, h * scale - 1 - i), radius=radius * scale, fill=255)
    mask = mask.resize(size, Image.LANCZOS)
    return mask.filter(ImageFilter.GaussianBlur(blur)) if blur else mask


# The whole squircle, rim included, squared up so it never stretches in the interface.
emblem = source.crop((204, 141, 820, 770)).resize((512, 512), Image.LANCZOS).convert("RGBA")
emblem.putalpha(rounded(emblem.size, 124))
OUT.mkdir(parents=True, exist_ok=True)
emblem.save(OUT / "app_emblem.webp", quality=92, method=6)
emblem.save(ROOT / "assets/source-ai-reader-icon.png", optimize=True)

# Adaptive launcher: the face fills the mask and the geometry sits inside the safe zone.
N = 432
face = source.crop((236, 170, 788, 740))
background = face.resize((N, N), Image.LANCZOS).filter(ImageFilter.GaussianBlur(28))
background.save(OUT / "ic_launcher_background.webp", quality=85, method=6)
side = int(N * 0.60)
front = face.resize((side, side), Image.LANCZOS).convert("RGBA")
front.putalpha(rounded(front.size, 36, inset=5, blur=4))
layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
layer.alpha_composite(front, ((N - side) // 2, (N - side) // 2))
layer.save(OUT / "ic_launcher_foreground.webp", quality=92, method=6)


def path(points):
    return "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in points) + "Z"


def ring(points, width):
    cx = sum(p[0] for p in points) / len(points)
    cy = sum(p[1] for p in points) / len(points)
    inner = []
    for x, y in points:
        d = math.hypot(x - cx, y - cy)
        k = (d - width) / d
        inner.append((cx + (x - cx) * k, cy + (y - cy) * k))
    return path(points) + path(inner[::-1])


C = 54.0
hexagon = [(C + 30 * math.cos(math.radians(a)), C + 30 * math.sin(math.radians(a))) for a in range(-90, 270, 60)]
square = [(C - 15, C - 15), (C + 15, C - 15), (C + 15, C + 15), (C - 15, C + 15)]
diamond = [(C, C - 21), (C + 21, C), (C, C + 21), (C - 21, C)]
gem = [(C, C - 11), (C + 4, C - 5), (C, C + 1), (C - 4, C - 5)]
book = [(C - 9, C + 1), (C, C + 4), (C + 9, C + 1), (C + 9, C + 9), (C, C + 12), (C - 9, C + 9)]
shapes = [ring(hexagon, 3), ring(square, 2.6), ring(diamond, 2.4), path(gem), path(book)]
(RES / "drawable/ic_launcher_monochrome.xml").write_text(
    '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" '
    'android:viewportWidth="108" android:viewportHeight="108">\n'
    + "".join(f'    <path android:fillColor="#FFFFFF" android:fillType="evenOdd" android:pathData="{s}"/>\n' for s in shapes)
    + "</vector>\n"
)
