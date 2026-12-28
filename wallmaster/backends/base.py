"""Backend contract shared by every platform implementation."""

from __future__ import annotations

from abc import ABC, abstractmethod
from dataclasses import dataclass
from pathlib import Path

TARGET_HOME = "home"
TARGET_LOCK = "lock"
VALID_BACKEND_TARGETS = (TARGET_HOME, TARGET_LOCK)


@dataclass
class BackendResult:
    ok: bool
    target: str
    image: str
    message: str = ""
    backend: str = ""

    def to_dict(self) -> dict:
        return {
            "ok": self.ok,
            "target": self.target,
            "image": self.image,
            "message": self.message,
            "backend": self.backend,
        }


class WallpaperBackend(ABC):
    """Sets a wallpaper image for one target (home screen or lock screen)."""

    name = "base"

    def supports(self, target: str) -> bool:
        return target in VALID_BACKEND_TARGETS

    @abstractmethod
    def set_wallpaper(self, image: Path, target: str) -> BackendResult:
        """Apply ``image`` to ``target`` ('home' or 'lock')."""

    def _result(self, ok: bool, image: Path, target: str, message: str = "") -> BackendResult:
        return BackendResult(ok=ok, target=target, image=str(image), message=message, backend=self.name)


class DryRunBackend(WallpaperBackend):
    """Records what *would* happen without touching the real wallpaper.

    Used by the tests, by ``--dry-run``, and by the web preview panel.
    """

    name = "dry-run"

    def __init__(self) -> None:
        self.calls: list[tuple[str, str]] = []  # (image, target)

    def set_wallpaper(self, image: Path, target: str) -> BackendResult:
        self.calls.append((str(image), target))
        return self._result(True, image, target, f"dry-run: would set {target} wallpaper to {image}")
