"""Windows backend.

Home/desktop wallpaper: ``SystemParametersInfoW(SPI_SETDESKWALLPAPER)`` —
the classic, reliable call.

Lock screen: Windows exposes this only through the WinRT
``Windows.System.UserProfile.LockScreen.SetImageFileAsync`` API, which Python
cannot call directly without extra runtimes. We invoke it through a short
PowerShell snippet (best effort): the image path is passed via an environment
variable to avoid quoting problems. If PowerShell/WinRT is unavailable we
report failure for the lock target instead of pretending success.
"""

from __future__ import annotations

import os
import shutil
import subprocess
from pathlib import Path

from .base import TARGET_HOME, TARGET_LOCK, BackendResult, WallpaperBackend

SPI_SETDESKWALLPAPER = 20
SPIF_UPDATEINIFILE = 0x01
SPIF_SENDWININICHANGE = 0x02

LOCK_SCREEN_PS = r"""
$ErrorActionPreference = 'Stop'
[Windows.Storage.StorageFile, Windows.Storage, ContentType=WindowsRuntime] | Out-Null
[Windows.System.UserProfile.LockScreen, Windows.System.UserProfile, ContentType=WindowsRuntime] | Out-Null
$file = [Windows.Storage.StorageFile]::GetFileFromPathAsync($env:WALLMASTER_IMAGE).GetAwaiter().GetResult()
[Windows.System.UserProfile.LockScreen]::SetImageFileAsync($file).GetAwaiter().GetResult() | Out-Null
Write-Output 'ok'
"""


class WindowsBackend(WallpaperBackend):
    name = "windows"

    def set_wallpaper(self, image: Path, target: str) -> BackendResult:
        if os.name != "nt":
            return self._result(False, image, target, "Windows backend is only available on Windows")
        if target == TARGET_HOME:
            return self._set_desktop(image)
        if target == TARGET_LOCK:
            return self._set_lock(image)
        return self._result(False, image, target, f"unknown target: {target!r}")

    # -- home / desktop ------------------------------------------------------
    def _set_desktop(self, image: Path) -> BackendResult:
        try:
            import ctypes

            user32 = ctypes.windll.user32  # type: ignore[attr-defined]
            # SystemParametersInfoW(uiAction, uiParam, pvParam, fWinIni)
            ok = user32.SystemParametersInfoW(
                SPI_SETDESKWALLPAPER, 0, str(image), SPIF_UPDATEINIFILE | SPIF_SENDWININICHANGE
            )
            if ok:
                return self._result(True, image, TARGET_HOME, "desktop wallpaper updated")
            return self._result(False, image, TARGET_HOME, "SystemParametersInfoW returned 0")
        except Exception as exc:  # ctypes errors, missing symbol, bad path...
            return self._result(False, image, TARGET_HOME, f"failed to set desktop wallpaper: {exc}")

    # -- lock screen -----------------------------------------------------------
    def _set_lock(self, image: Path) -> BackendResult:
        powershell = shutil.which("powershell") or shutil.which("pwsh")
        if not powershell:
            return self._result(False, image, TARGET_LOCK, "PowerShell not found; cannot set lock screen via WinRT")
        env = dict(os.environ)
        env["WALLMASTER_IMAGE"] = str(Path(image).resolve())
        try:
            proc = subprocess.run(
                [powershell, "-NoProfile", "-NonInteractive", "-Command", LOCK_SCREEN_PS],
                capture_output=True,
                text=True,
                timeout=60,
                env=env,
                check=False,
            )
        except (OSError, subprocess.TimeoutExpired) as exc:
            return self._result(False, image, TARGET_LOCK, f"PowerShell lock-screen call failed: {exc}")
        if proc.returncode == 0 and "ok" in (proc.stdout or ""):
            return self._result(True, image, TARGET_LOCK, "lock screen wallpaper updated via WinRT")
        detail = (proc.stderr or proc.stdout or "").strip()[:300]
        return self._result(False, image, TARGET_LOCK, f"WinRT lock-screen call failed: {detail}")
