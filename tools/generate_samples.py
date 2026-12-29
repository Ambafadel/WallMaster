"""Generate the bundled sample wallpapers (pure stdlib PNG writer).

Creates simple gradient + sun/moon scenes in ``samples/`` so the app works
out of the box without any downloaded assets. Run: ``python tools/generate_samples.py``
"""

from __future__ import annotations

import math
import struct
import zlib
from pathlib import Path

WIDTH, HEIGHT = 800, 450
OUT_DIR = Path(__file__).resolve().parent.parent / "samples"

# name -> (top color, horizon color, bottom color, accent color, accent center, accent radius)
SCENES = {
    "mountain-dawn.png": ((44, 62, 140), (240, 150, 90), (24, 24, 52), (255, 214, 120), (0.70, 0.52), 52),
    "ocean-dusk.png": ((16, 84, 122), (64, 178, 190), (8, 32, 66), (255, 240, 200), (0.30, 0.40), 44),
    "forest-mist.png": ((18, 64, 48), (120, 180, 140), (10, 36, 28), (220, 245, 215), (0.55, 0.34), 38),
    "desert-noon.png": ((86, 150, 220), (245, 205, 140), (160, 100, 60), (255, 244, 190), (0.78, 0.28), 56),
    "night-city.png": ((10, 10, 42), (70, 60, 140), (12, 12, 30), (230, 235, 255), (0.18, 0.24), 34),
    "purple-hills.png": ((70, 40, 130), (190, 110, 190), (30, 18, 60), (255, 200, 230), (0.45, 0.46), 48),
}


def _lerp(a: tuple, b: tuple, t: float) -> tuple:
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def _chunk(kind: bytes, data: bytes) -> bytes:
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)


def write_png(path: Path, top, horizon, bottom, accent, center, radius) -> None:
    cx, cy = center[0] * WIDTH, center[1] * HEIGHT
    rows = bytearray()
    for y in range(HEIGHT):
        t = y / (HEIGHT - 1)
        base = _lerp(top, horizon, t * 2) if t < 0.5 else _lerp(horizon, bottom, (t - 0.5) * 2)
        # Gentle diagonal waves near the bottom for a "landscape" feel.
        row = bytearray(b"\x00")  # filter type 0
        ridge = HEIGHT * (0.72 + 0.05 * math.sin(y * 0.01))
        for x in range(WIDTH):
            wave = 14 * math.sin(x * 0.012 + y * 0.002)
            col = base
            if y > ridge + wave:
                col = _lerp(bottom, top, 0.25)
            d = math.hypot(x - cx, y - cy)
            if d < radius:
                glow = 1.0 - d / radius
                col = tuple(round(col[i] * (1 - glow * 0.75) + accent[i] * glow * 0.75) for i in range(3))
            row += bytes(col)
        rows += row

    ihdr = struct.pack(">IIBBBBB", WIDTH, HEIGHT, 8, 2, 0, 0, 0)  # 8-bit RGB
    png = b"\x89PNG\r\n\x1a\n" + _chunk(b"IHDR", ihdr) + _chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + _chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def main() -> None:
    for name, spec in SCENES.items():
        out = OUT_DIR / name
        write_png(out, *spec)
        print(f"wrote {out} ({out.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
