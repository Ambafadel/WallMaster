"""macOS backend.

Sets the desktop picture through Finder via AppleScript. The image path is
passed as ``argv`` (``osascript ... -- /path``) so spaces/quotes in file names
cannot break the script.

Note: modern macOS does not expose a separate public API for the lock-screen
picture — the login/lock screen follows the desktop picture. We therefore
apply the same image for the ``lock`` target and say so in the message.
"""

from __future__ import annotations

import shutil
import subprocess
from pathlib import Path

from .base import TARGET_HOME, TARGET_LOCK, BackendResult, WallpaperBackend

DESKTOP_SCRIPT = 'tell application "Finder" to set desktop picture to POSIX file (item 1 of argv)'


def build_command(image: Path) -> list[str]:
    return ["osascript", "-e", DESKTOP_SCRIPT, "--", str(Path(image).resolve())]


class MacOSBackend(WallpaperBackend):
    name = "macos"

    def set_wallpaper(self, image: Path, target: str) -> BackendResult:
        import platform

        if platform.system() != "Darwin":
            return self._result(False, image, target, "macOS backend is only available on macOS")
        if target not in (TARGET_HOME, TARGET_LOCK):
            return self._result(False, image, target, f"unknown target: {target!r}")
        if not shutil.which("osascript"):
            return self._result(False, image, target, "osascript not found on this system")
        try:
            proc = subprocess.run(
                build_command(Path(image)), capture_output=True, text=True, timeout=60, check=False
            )
        except (OSError, subprocess.TimeoutExpired) as exc:
            return self._result(False, image, target, f"osascript failed: {exc}")
        if proc.returncode == 0:
            note = (
                "desktop picture updated (macOS lock screen follows the desktop picture)"
                if target == TARGET_LOCK
                else "desktop picture updated"
            )
            return self._result(True, image, target, note)
        detail = (proc.stderr or "").strip()[:300]
        return self._result(False, image, target, f"osascript failed: {detail}")
