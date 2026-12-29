"""Linux backend: GNOME / KDE Plasma / XFCE command-line setters.

Commands are built as argv lists (never through a shell) by the pure
:func:`build_commands` helper, then the first whose binary exists is run.
Desktop detection prefers the session environment variables and falls back
to probing for the tools themselves.

Lock screen notes: GNOME has no separate lock-screen picture command (the
lock screen follows ``picture-uri-dark``/the desktop picture), KDE's
``plasma-apply-wallpaperimage`` sets both desktop and lock screen, and XFCE
follows the desktop image. The result message states what was actually done.
"""

from __future__ import annotations

import os
import shutil
import subprocess
from pathlib import Path

from .base import TARGET_HOME, TARGET_LOCK, BackendResult, WallpaperBackend


def detect_desktop(env: dict | None = None) -> str:
    """Return 'gnome', 'kde', 'xfce', or 'unknown' from session env vars."""
    env = env if env is not None else dict(os.environ)
    haystack = " ".join(
        str(env.get(k, "")) for k in ("XDG_CURRENT_DESKTOP", "DESKTOP_SESSION", "XDG_SESSION_DESKTOP")
    ).lower()
    if "kde" in haystack or "plasma" in haystack:
        return "kde"
    if "xfce" in haystack:
        return "xfce"
    if any(x in haystack for x in ("gnome", "unity", "cinnamon", "budgie", "pantheon")):
        return "gnome"
    return "unknown"


def build_commands(desktop: str, image: Path, target: str) -> list[list[str]]:
    """Candidate argv commands for (desktop, target), most specific first."""
    path = Path(image).resolve()
    uri = path.as_uri()
    gsettings_key = (
        "org.gnome.desktop.background picture-uri-dark"
        if target == TARGET_LOCK
        else "org.gnome.desktop.background picture-uri"
    )
    cmds: dict[str, list[list[str]]] = {
        "gnome": [["gsettings", "set", *gsettings_key.split(), uri]],
        "kde": [["plasma-apply-wallpaperimage", str(path)]],
        "xfce": [
            [
                "xfconf-query",
                "-c",
                "xfce4-desktop",
                "-p",
                "/backdrop/screen0/monitor0/workspace0/last-image",
                "-s",
                str(path),
            ]
        ],
    }
    preferred = cmds.get(desktop, [])
    rest = [c for key, c in cmds.items() if key != desktop]
    ordered: list[list[str]] = []
    for cmd in [*preferred, *rest]:
        if cmd and cmd not in ordered:
            ordered.append(cmd)
    return ordered


def _describe(desktop: str, target: str) -> str:
    if desktop == "gnome":
        return (
            "GNOME lock screen follows the dark desktop picture (picture-uri-dark)"
            if target == TARGET_LOCK
            else "GNOME desktop picture updated via gsettings"
        )
    if desktop == "kde":
        return "KDE wallpaper updated (desktop and lock screen) via plasma-apply-wallpaperimage"
    if desktop == "xfce":
        return "XFCE wallpaper updated via xfconf-query (lock screen follows the desktop image)"
    return "wallpaper updated"


class LinuxBackend(WallpaperBackend):
    name = "linux"

    def set_wallpaper(self, image: Path, target: str) -> BackendResult:
        if target not in (TARGET_HOME, TARGET_LOCK):
            return self._result(False, image, target, f"unknown target: {target!r}")

        desktop = detect_desktop()
        tried: list[str] = []
        for cmd in build_commands(desktop, image, target):
            binary = cmd[0]
            if not shutil.which(binary):
                tried.append(binary)
                continue
            try:
                proc = subprocess.run(cmd, capture_output=True, text=True, timeout=60, check=False)
            except (OSError, subprocess.TimeoutExpired) as exc:
                return self._result(False, image, target, f"{binary} failed: {exc}")
            if proc.returncode == 0:
                return self._result(True, image, target, _describe(desktop, target))
            detail = (proc.stderr or "").strip()[:300]
            return self._result(False, image, target, f"{binary} failed: {detail}")

        missing = ", ".join(sorted(set(tried))) or "no setter found"
        return self._result(
            False,
            image,
            target,
            f"no supported Linux wallpaper tool found (tried: {missing}). "
            "Install gsettings (GNOME), plasma-apply-wallpaperimage (KDE), or xfconf-query (XFCE).",
        )
