"""Android backend placeholder for the Python core.

Android has no supported shell/CLI API for end-user apps to set another
app's wallpaper contents blocked for security: the system ``WallpaperManager``
API must be called from inside an Android app. WallMaster therefore ships a
complete native Android app in the ``android/`` directory of this repo;
running this Python backend on Android (e.g. under Termux) returns an
explicit unsupported result pointing there instead of failing obscurely.
"""

from __future__ import annotations

from pathlib import Path

from .base import BackendResult, WallpaperBackend

GUIDANCE = (
    "Android wallpapers must be set from inside an Android app via "
    "WallpaperManager. Use the WallMaster Android app in the android/ "
    "directory of this repository (build it with Android Studio)."
)


class AndroidUnsupportedBackend(WallpaperBackend):
    name = "android"

    def set_wallpaper(self, image: Path, target: str) -> BackendResult:
        return self._result(False, image, target, GUIDANCE)
