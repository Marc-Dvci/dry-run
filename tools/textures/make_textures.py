"""Draws the two textures of Dry Run: the soft shadow under a chair and the sky seen from its seat.

    python tools/textures/make_textures.py app/src/main/assets/textures
"""

import sys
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
