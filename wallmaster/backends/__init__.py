"""Platform backend selection."""

from __future__ import annotations

import platform

from .base import TARGET_HOME, TARGET_LOCK, BackendResult, DryRunBackend, WallpaperBackend
from .linux import LinuxBackend, build_commands as linux_build_commands, detect_desktop
from .macos import MacOSBackend
from .windows import WindowsBackend
from .android import AndroidUnsupportedBackend

__all__ = [
    "TARGET_HOME",
    "TARGET_LOCK",
    "BackendResult",
    "DryRunBackend",
    "WallpaperBackend",
    "LinuxBackend",
    "MacOSBackend",
    "WindowsBackend",
    "AndroidUnsupportedBackend",
    "get_backend",
    "linux_build_commands",
    "detect_desktop",
]


def get_backend(name: str | None = None) -> WallpaperBackend:
    """Return a backend instance.

    ``name`` may be ``windows``, ``macos``/``darwin``, ``linux``,
    ``android``, or ``dry-run``/``none``. With no name the backend is chosen
    from the current platform.
    """
    key = (name or "").strip().lower()
    if key in ("dry-run", "dryrun", "none"):
        return DryRunBackend()
    if key == "windows":
        return WindowsBackend()
    if key in ("macos", "mac", "darwin"):
        return MacOSBackend()
    if key == "linux":
        return LinuxBackend()
    if key == "android":
        return AndroidUnsupportedBackend()
    if key:
        raise ValueError(f"unknown backend: {name!r}")

    system = platform.system()
    if system == "Windows":
        return WindowsBackend()
    if system == "Darwin":
        return MacOSBackend()
    if system == "Linux":
        # Termux on Android also reports Linux; detect it so users get the
        # pointer to the native app instead of a confusing desktop error.
        import os
        import sys

        if os.environ.get("TERMUX_VERSION") or "termux" in sys.executable:
            return AndroidUnsupportedBackend()
        return LinuxBackend()
    return DryRunBackend()
