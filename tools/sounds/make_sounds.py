"""Builds the app's two sounds from noise and sine waves, so every sound in the app is original.

    python tools/sounds/make_sounds.py

bump.wav: a padded knock, the footrest meeting a piece of furniture.
roll.wav: two seconds of tyre on floor that loop without a seam; the app sets its volume from the speed.
"""

import wave
from pathlib import Path

import numpy as np

RATE = 48_000
OUT = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "sounds"
rng = np.random.default_rng(7)


def lowpass(x: np.ndarray, cutoff: float) -> np.ndarray:
    """One-pole low-pass filter, run twice for a gentler slope."""
    a = np.exp(-2 * np.pi * cutoff / RATE)
    for _ in range(2):
        y = np.empty_like(x)
        acc = 0.0
        for i, v in enumerate(x):
            acc = (1 - a) * v + a * acc
            y[i] = acc
        x = y
    return x


def write(name: str, x: np.ndarray) -> None:
    x = x / np.max(np.abs(x)) * 0.8
    pcm = (x * 32767).astype("<i2")
    OUT.mkdir(parents=True, exist_ok=True)
    with wave.open(str(OUT / name), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(pcm.tobytes())
    print(f"{name}: {len(x) / RATE:.2f} s")


def bump() -> np.ndarray:
    t = np.arange(int(RATE * 0.32)) / RATE
    body = np.sin(2 * np.pi * (95 - 40 * t) * t) * np.exp(-t * 22)
    knock = lowpass(rng.standard_normal(t.size), 900) * np.exp(-t * 60) * 6
    return body + knock


def roll() -> np.ndarray:
    n = RATE * 2
    hiss = lowpass(rng.standard_normal(n), 420)
    # A faint ripple, the tread passing over the floor about nine times a second.
    t = np.arange(n) / RATE
    tread = 1 + 0.25 * np.sin(2 * np.pi * 9 * t)
    x = hiss * tread
    # Crossfade the end into the start so the loop has no click.
    fade = RATE // 10
    ramp = np.linspace(0, 1, fade)
    x[:fade] = x[:fade] * ramp + x[-fade:] * (1 - ramp)
    return x[: n - fade]


write("bump.wav", bump())
write("roll.wav", roll())
