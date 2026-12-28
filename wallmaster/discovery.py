"""Discovering wallpaper images inside a folder."""

from __future__ import annotations

from pathlib import Path

SUPPORTED_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".bmp", ".gif"}


def is_supported_image(path: Path) -> bool:
    return path.is_file() and path.suffix.lower() in SUPPORTED_EXTENSIONS


def discover_images(folder: Path, recursive: bool = False) -> list[Path]:
    """Return supported images in ``folder``, sorted by name.

    Raises FileNotFoundError if the folder does not exist and
    NotADirectoryError if it points at a regular file — callers (CLI, web
    panel) turn these into friendly messages. Unreadable entries are skipped.
    """
    folder = Path(folder)
    if not folder.exists():
        raise FileNotFoundError(f"wallpaper folder does not exist: {folder}")
    if not folder.is_dir():
        raise NotADirectoryError(f"wallpaper folder is not a directory: {folder}")

    if recursive:
        candidates = (p for p in folder.rglob("*") if p.is_file())
    else:
        candidates = (p for p in folder.iterdir() if p.is_file())

    images = [p for p in candidates if p.suffix.lower() in SUPPORTED_EXTENSIONS]
    images.sort(key=lambda p: (p.parent.as_posix(), p.name.lower()))
    return images
