"""Draws the app icon in three layers, for the launcher and for PICO's App Identity Configurator.

A strip of floor, the dashed tape of a route across it, and the chair seen from above: what the app shows on a model.

Run:  python tools/icon/make_icon.py          (needs Pillow)
"""

import math
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
RES = HERE.parents[1] / "app/src/main/res"
SIZE, OVER = 1024, 4
N = SIZE * OVER
INK, FLOOR, GRID = (18, 50, 61, 255), (26, 70, 84, 255), (44, 94, 109, 255)
PAPER, CLEAR, STUCK, CORAL = (244, 247, 248, 255), (47, 198, 164, 255), (255, 75, 62, 255), (255, 84, 54, 255)


def layer(fill=(0, 0, 0, 0)):
    im = Image.new("RGBA", (N, N), fill)
    return im, ImageDraw.Draw(im)


def at(x, y):
    """From the unit square of the icon, its middle at zero."""
    return ((x + 0.5) * N, (y + 0.5) * N)


def strip(d, a, b, w, fill):
    """A piece of tape from a to b."""
    (x0, y0), (x1, y1) = a, b
    length = math.hypot(x1 - x0, y1 - y0)
    ux, uy = (x1 - x0) / length, (y1 - y0) / length
    d.polygon([at(x + s * uy * w / 2, y - s * ux * w / 2) for x, y, s in ((x0, y0, 1), (x1, y1, 1), (x1, y1, -1), (x0, y0, -1))], fill=fill)


def background():
    im, d = layer(INK)
    d.rectangle([*at(-0.5, -0.5), *at(0.5, 0.5)], fill=FLOOR)
    for k in range(-2, 3):
        strip(d, (k * 0.2 + 0.1, -0.5), (k * 0.2 + 0.1, 0.5), 0.007, GRID)
        strip(d, (-0.5, k * 0.2 + 0.1), (0.5, k * 0.2 + 0.1), 0.007, GRID)
    # The walls of a doorway, above the chair.
    for s in (-1, 1):
        strip(d, (s * 0.5, -0.20), (s * 0.20, -0.20), 0.055, PAPER)
    return im


def route():
    """The way through the door, in dashes."""
    im, d = layer()
    for y in (-0.36, -0.265, -0.17):
        strip(d, (0, y + 0.033), (0, y - 0.033), 0.05, CLEAR)
    return im


def rounded(d, x0, y0, x1, y1, r, fill):
    d.rounded_rectangle([*at(x0, y0), *at(x1, y1)], radius=r * N, fill=fill)


def chair():
    """Seen from above, driving up the icon: wheels, frame, seat, back and footrests."""
    im, d = layer()
    oy = 0.10
    for s in (-1, 1):
        x = s * 0.145
        rounded(d, x - 0.024, oy - 0.115, x + 0.024, oy + 0.165, 0.024, PAPER)
        rounded(d, s * 0.072 - 0.040, oy - 0.245, s * 0.072 + 0.040, oy - 0.185, 0.014, PAPER)
        strip(d, (s * 0.088, oy - 0.19), (s * 0.088, oy + 0.15), 0.024, CORAL)
    rounded(d, -0.098, oy - 0.105, 0.098, oy + 0.085, 0.028, CORAL)
    rounded(d, -0.098, oy + 0.095, 0.098, oy + 0.140, 0.020, PAPER)
    return im


def small(im, size=SIZE):
    return im.resize((size, size), Image.LANCZOS)


bg, mid, top = background(), route(), chair()
for name, im in (("icon_bg", bg), ("icon_fg2", mid), ("icon_fg3", top)):
    small(im).save(HERE / f"{name}.png", optimize=True)

# The launcher cuts an adaptive icon to its middle two thirds: draw both layers that much smaller in a larger square.
pad = round(N * 18 / 72)
for name, im in (("ic_background", bg), ("ic_foreground", Image.alpha_composite(mid, top))):
    wide = Image.new("RGBA", (N + 2 * pad, N + 2 * pad), FLOOR if name == "ic_background" else (0, 0, 0, 0))
    wide.paste(im, (pad, pad))
    (RES / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    wide.resize((648, 648), Image.LANCZOS).save(RES / "drawable-nodpi" / f"{name}.png", optimize=True)

flat = Image.alpha_composite(Image.alpha_composite(bg, mid), top)
mask = Image.new("L", (N, N), 0)
ImageDraw.Draw(mask).ellipse([0, 0, N - 1, N - 1], fill=255)
flat.putalpha(mask)
small(flat, 512).save(HERE / "icon.png", optimize=True)
