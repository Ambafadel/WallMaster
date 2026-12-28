"""Image fitting math (pure) + optional Pillow-based preparation.

``center_crop_box`` / ``fit_dimensions`` are pure arithmetic so they can be
unit-tested on any machine. ``prepare_image`` uses Pillow when it is
installed and returns ``None`` otherwise, letting the engine fall back to
applying the original file.
"""

from __future__ import annotations

from pathlib import Path


def _require_positive(name: str, value: int) -> None:
    if value <= 0:
        raise ValueError(f"{name} must be positive, got {value}")


def center_crop_box(
    src_w: int, src_h: int, dst_w: int, dst_h: int
) -> tuple[int, int, int, int]:
    """Largest centered rectangle of ``src`` with the ``dst`` aspect ratio.

    Returns ``(left, upper, right, lower)`` like Pillow's ``Image.crop``.
    """
    for n, v in (("src_w", src_w), ("src_h", src_h), ("dst_w", dst_w), ("dst_h", dst_h)):
        _require_positive(n, v)

    src_ratio = src_w / src_h
    dst_ratio = dst_w / dst_h

    if src_ratio > dst_ratio:  # source too wide -> crop left/right
        crop_w = int(round(src_h * dst_ratio))
        left = (src_w - crop_w) // 2
        return (left, 0, left + crop_w, src_h)
    if src_ratio < dst_ratio:  # source too tall -> crop top/bottom
        crop_h = int(round(src_w / dst_ratio))
        upper = (src_h - crop_h) // 2
        return (0, upper, src_w, upper + crop_h)
    return (0, 0, src_w, src_h)


def fit_dimensions(
    src_w: int, src_h: int, max_w: int, max_h: int, mode: str = "fill"
) -> tuple[int, int]:
    """Output dimensions for a fit mode, without ever upscaling beyond need.

    - ``fill``: scale so the image covers ``max_w x max_h`` (then center-crop).
    - ``fit``: scale so the image fits *inside* ``max_w x max_h``.
    - ``stretch``: exactly ``max_w x max_h``.
    """
    for n, v in (("src_w", src_w), ("src_h", src_h), ("max_w", max_w), ("max_h", max_h)):
        _require_positive(n, v)
    if mode not in ("fill", "fit", "stretch"):
        raise ValueError(f"unknown fit mode: {mode!r} (expected fill, fit, or stretch)")
    if mode == "stretch":
        return (max_w, max_h)

    scale_x = max_w / src_w
    scale_y = max_h / src_h
    scale = max(scale_x, scale_y) if mode == "fill" else min(scale_x, scale_y)
    return (max(1, round(src_w * scale)), max(1, round(src_h * scale)))


def prepare_image(
    src: Path,
    dst: Path,
    mode: str = "fill",
    width: int = 1920,
    height: int = 1080,
) -> Path | None:
    """Write a fitted copy of ``src`` to ``dst``. Returns None w/o Pillow."""
    try:
        from PIL import Image  # type: ignore[import-not-found]
    except ImportError:
        return None

    src = Path(src)
    dst = Path(dst)
    dst.parent.mkdir(parents=True, exist_ok=True)

    with Image.open(src) as img:
        img = img.convert("RGB")
        out_w, out_h = fit_dimensions(img.width, img.height, width, height, mode)
        if mode == "fill":
            resized = img.resize((out_w, out_h), Image.LANCZOS)
            box = center_crop_box(resized.width, resized.height, width, height)
            fitted = resized.crop(box)
        elif mode == "fit":
            # Letterbox onto a black canvas of the exact target size.
            canvas = Image.new("RGB", (width, height), (0, 0, 0))
            resized = img.resize((out_w, out_h), Image.LANCZOS)
            canvas.paste(resized, ((width - out_w) // 2, (height - out_h) // 2))
            fitted = canvas
        else:  # stretch
            fitted = img.resize((width, height), Image.LANCZOS)

        fitted.save(dst, format="JPEG", quality=90)
    return dst
