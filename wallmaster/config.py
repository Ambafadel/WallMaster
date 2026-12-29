"""Settings: loading, validation, and persistence.

Settings live in ``config.json`` inside the WallMaster config directory
(``$XDG_CONFIG_HOME/wallmaster`` / ``~/.config/wallmaster`` on Linux/macOS,
``%APPDATA%\\wallmaster`` on Windows, or a directory passed explicitly).
Unknown keys in an existing file are ignored so older/newer files keep
loading; invalid *values* raise :class:`SettingsError` on save.
"""

from __future__ import annotations

import json
import os
from dataclasses import asdict, dataclass, field
from pathlib import Path

VALID_TARGETS = ("home", "lock", "both")
VALID_FITS = ("fill", "fit", "stretch")


class SettingsError(ValueError):
    """Raised when settings are invalid or cannot be parsed."""


def default_config_dir() -> Path:
    """Return the platform config directory for WallMaster."""
    xdg = os.environ.get("XDG_CONFIG_HOME")
    if xdg:
        base = Path(xdg)
    elif os.name == "nt":
        base = Path(os.environ.get("APPDATA", str(Path.home())))
    else:
        base = Path.home() / ".config"
    return base / "wallmaster"


@dataclass
class Settings:
    """User settings for the rotation engine."""

    folder: str = "samples"          # shared fallback wallpaper folder
    home_folder: str = ""            # home-screen folder (empty = use `folder`)
    lock_folder: str = ""            # lock-screen folder (empty = use `folder`)
    interval_minutes: int = 60       # how often to rotate automatically
    targets: str = "both"            # "home", "lock", or "both"
    shuffle: bool = True             # True: no-repeat shuffle; False: sequential
    recursive: bool = False          # scan sub-folders of `folder` too
    fit: str = "fill"                # "fill" (center-crop), "fit", or "stretch"

    def __post_init__(self) -> None:
        # Coerce types coming from JSON / CLI so comparisons stay predictable.
        self.home_folder = str(self.home_folder or "")
        self.lock_folder = str(self.lock_folder or "")
        self.interval_minutes = int(self.interval_minutes)
        self.shuffle = bool(self.shuffle)
        self.recursive = bool(self.recursive)

    # -- derived helpers -------------------------------------------------
    @property
    def target_list(self) -> list[str]:
        if self.targets == "both":
            return ["home", "lock"]
        return [self.targets]

    def validate(self) -> list[str]:
        """Return a list of human-readable problems (empty when valid)."""
        errors: list[str] = []
        if not self.folder or not str(self.folder).strip():
            errors.append("folder must not be empty")
        if self.interval_minutes < 1:
            errors.append("interval_minutes must be at least 1")
        if self.targets not in VALID_TARGETS:
            errors.append(f"targets must be one of {VALID_TARGETS}, got {self.targets!r}")
        if self.fit not in VALID_FITS:
            errors.append(f"fit must be one of {VALID_FITS}, got {self.fit!r}")
        return errors

    # -- (de)serialization ------------------------------------------------
    def to_dict(self) -> dict:
        return asdict(self)

    @classmethod
    def from_dict(cls, data: dict) -> "Settings":
        if not isinstance(data, dict):
            raise SettingsError("settings file must contain a JSON object")
        known = {f.name for f in cls.__dataclass_fields__.values()}  # type: ignore[attr-defined]
        clean = {k: v for k, v in data.items() if k in known}
        try:
            return cls(**clean)
        except (TypeError, ValueError) as exc:
            raise SettingsError(f"invalid settings: {exc}") from exc


def settings_path(config_dir: Path | None = None) -> Path:
    base = Path(config_dir) if config_dir is not None else default_config_dir()
    return base / "config.json"


def load_settings(path: Path | None = None) -> Settings:
    """Load settings; a missing file yields defaults, a corrupt one raises."""
    target = Path(path) if path is not None else settings_path()
    if not target.exists():
        return Settings()
    try:
        data = json.loads(target.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise SettingsError(f"cannot read settings from {target}: {exc}") from exc
    return Settings.from_dict(data)


def save_settings(settings: Settings, path: Path | None = None) -> Path:
    """Validate and persist settings, creating the config dir if needed."""
    errors = settings.validate()
    if errors:
        raise SettingsError("; ".join(errors))
    target = Path(path) if path is not None else settings_path()
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(
        json.dumps(settings.to_dict(), indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    return target


def resolve_folder_path(folder: str, cwd: Path | None = None) -> Path:
    """Resolve a (possibly relative) wallpaper folder to a real path.

    Relative paths are first tried against the current working directory and
    then against the repository root (the folder containing the ``wallmaster``
    package) — this makes the bundled ``samples/`` folder work when running
    from anywhere.
    """
    raw = Path(folder).expanduser()
    if raw.is_absolute():
        return raw
    candidate = (cwd or Path.cwd()) / raw
    if candidate.exists():
        return candidate
    repo_candidate = Path(__file__).resolve().parent.parent / raw
    if repo_candidate.exists():
        return repo_candidate
    return candidate
