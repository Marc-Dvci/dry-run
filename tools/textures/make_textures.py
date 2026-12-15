"""Makes the textures of Dry Run.

    python tools/textures/make_textures.py app/src/main/assets/textures

Drawn here: the soft shadow under a chair, the sky seen from its seat, the shading of a wall from floor to ceiling and
the bathroom tiles. The planks, the oak and the weave start from photographs by Poly Haven (https://polyhaven.com, CC0),
which the script downloads.
"""

import io
import json
import sys
import urllib.request
from pathlib import Path

import numpy as np
from PIL import Image

out = Path(sys.argv[1])

# A rounded box, darkest in the middle and gone at the edge: black, told by its alpha alone.
n = 256
v = np.linspace(-1, 1, n)
x, y = np.meshgrid(v, v)
distance = np.hypot(np.maximum(np.abs(x) - 0.42, 0), np.maximum(np.abs(y) - 0.42, 0)) / 0.58
alpha = np.clip(1 - distance, 0, 1) ** 2.2 * 0.62
shadow = np.zeros((n, n, 4), np.uint8)
shadow[..., 3] = (alpha * 255).round()
Image.fromarray(shadow).save(out / "shadow.png")

# From the zenith at the top, through a pale horizon, to the ground.
stops = [(0.0, (116, 164, 181)), (0.36, (181, 210, 219)), (0.495, (232, 240, 243)), (0.505, (190, 203, 208)), (1.0, (120, 139, 147))]
at = np.linspace(0, 1, 512)
sky = np.stack([np.interp(at, [s for s, _ in stops], [c[i] for _, c in stops]) for i in range(3)], axis=-1)
noise = np.random.default_rng(7).uniform(-0.6, 0.6, (512, 512, 3))
Image.fromarray(np.clip(np.repeat(sky[:, None], 512, axis=1) + noise, 0, 255).round().astype(np.uint8)).save(out / "sky.png")

# How much daylight reaches a wall, from the ceiling (first row) to the floor.
at = np.linspace(1, 0, 256)
light = np.interp(at, [0.0, 0.02, 0.08, 0.22, 0.75, 1.0], [0.42, 0.55, 0.78, 0.95, 1.0, 0.88])
Image.fromarray(np.repeat((light * 255).round().astype(np.uint8)[:, None], 4, axis=1)).save(out / "shade.png")

# Pale square tiles of 25 cm with a darker joint, sixteen to a picture.
n, side = 512, 128
v = np.arange(n) % side
joint = np.minimum(np.minimum(v, side - v)[:, None], np.minimum(v, side - v)[None, :]) < 2
tone = np.repeat(np.repeat(np.random.default_rng(3).uniform(-4, 4, (n // side, n // side)), side, 0), side, 1)
tile = np.stack([c + tone for c in (214.0, 223.0, 226.0)], axis=-1)
tile[joint] = (176, 187, 191)
Image.fromarray(tile.round().astype(np.uint8)).save(out / "tile.png")


def photograph(name: str) -> np.ndarray:
    """The colour picture of a Poly Haven texture, at 1024 x 1024."""

    def get(url: str) -> bytes:
        return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "texture-script"}), timeout=60).read()

    files = json.loads(get(f"https://api.polyhaven.com/files/{name}"))
    return np.asarray(Image.open(io.BytesIO(get(files["Diffuse"]["1k"]["jpg"]["url"]))).convert("RGB"), dtype=float)


def save(picture: np.ndarray, name: str, size: int) -> None:
    Image.fromarray(np.clip(picture, 0, 255).round().astype(np.uint8)).resize((size, size), Image.LANCZOS).save(out / name, quality=88)


# Both woods a little paler than photographed: the app lights them from one side only.
save(255 * (photograph("laminate_floor_02") / 255) ** 0.74, "floor.jpg", 1024)
save(255 * (photograph("oak_veneer_01") / 255) ** 0.80, "oak.jpg", 1024)
# The weave alone, without its blue: the app gives it a colour.
weave = photograph("rough_linen").mean(axis=-1)
weave = 236 + (weave - weave.mean()) * 1.3
save(np.repeat(weave[..., None], 3, axis=-1), "weave.jpg", 512)
