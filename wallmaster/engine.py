"""The platform-agnostic rotation engine.

Responsibilities: find images, pick the next one (no-repeat shuffle bag or
sequential), prepare a fitted copy when Pillow is available, hand it to the
platform backend for each requested target, and persist state/settings.

Everything here is unit-testable with the dry-run backend — the engine never
knows *how* a wallpaper is set, only *which* image and *which* targets.
"""

from __future__ import annotations

import random
from dataclasses import dataclass, field
from pathlib import Path

from . import fit as fit_module
from .backends.base import BackendResult, WallpaperBackend
from .config import Settings, SettingsError, resolve_folder_path, save_settings
from .discovery import discover_images
from .scheduler import ShuffleBag, is_due, next_due_at
from .state import State


@dataclass
class ApplyOutcome:
    image_key: str | None = None          # key relative to the wallpaper folder
    image_name: str | None = None         # basename, for display
    results: dict[str, BackendResult] = field(default_factory=dict)
    error: str | None = None

    @property
    def ok(self) -> bool:
        return bool(self.results) and all(r.ok for r in self.results.values())

    @property
    def any_ok(self) -> bool:
        return any(r.ok for r in self.results.values())

    def to_dict(self) -> dict:
        return {
            "ok": self.ok,
            "any_ok": self.any_ok,
            "image": self.image_key,
            "image_name": self.image_name,
            "error": self.error,
            "results": {t: r.to_dict() for t, r in self.results.items()},
        }


class Engine:
    def __init__(
        self,
        settings: Settings,
        state: State,
        backend: WallpaperBackend,
        *,
        settings_file: Path | None = None,
        state_file: Path | None = None,
        rng: random.Random | None = None,
        screen_size: tuple[int, int] = (1920, 1080),
    ) -> None:
        self.settings = settings
        self.state = state
        self.backend = backend
        self.settings_file = Path(settings_file) if settings_file else None
        self.state_file = Path(state_file) if state_file else None
        self._rng = rng or random.Random()
        self.screen_size = screen_size

    # -- folder / images -----------------------------------------------------
    @property
    def folder(self) -> Path:
        return resolve_folder_path(self.settings.folder)

    def images(self) -> list[Path]:
        return discover_images(self.folder, recursive=self.settings.recursive)

    def _key_for(self, image: Path) -> str:
        try:
            return image.resolve().relative_to(self.folder.resolve()).as_posix()
        except ValueError:
            return image.name

    def image_by_key(self, key: str) -> Path | None:
        """Find a discovered image by folder-relative key or bare basename."""
        for path in self.images():
            if self._key_for(path) == key or path.name == key:
                return path
        return None

    # -- picking ---------------------------------------------------------------
    def _bag(self, images: list[Path]) -> ShuffleBag:
        bag = self.state.shuffle_bag(rng=self._rng)
        bag.set_items([self._key_for(p) for p in images])
        return bag

    def pick_next(self, images: list[Path] | None = None) -> Path | None:
        images = self.images() if images is None else images
        if not images:
            return None
        if self.settings.shuffle:
            bag = self._bag(images)
            key = bag.draw(exclude=self.state.last_image)
            self.state.store_bag(bag)
            return self.image_by_key(key) if key else None
        # Sequential: the item after the last applied one (wrapping around).
        keys = [self._key_for(p) for p in images]
        if self.state.last_image in keys:
            nxt = keys[(keys.index(self.state.last_image) + 1) % len(keys)]
        else:
            nxt = keys[0]
        return self.image_by_key(nxt)

    # -- applying ---------------------------------------------------------------
    def _prepared_copy(self, image: Path) -> Path:
        """Return a fitted copy when Pillow is available, else the original."""
        if self.state_file is not None:
            cache_dir = self.state_file.parent / "prepared"
        else:
            cache_dir = Path(".wallmaster") / "prepared"
        safe = self._key_for(image).replace("/", "__")
        dst = cache_dir / f"{Path(safe).stem}_{self.screen_size[0]}x{self.screen_size[1]}.jpg"
        try:
            prepared = fit_module.prepare_image(
                image, dst, mode=self.settings.fit,
                width=self.screen_size[0], height=self.screen_size[1],
            )
        except Exception:
            return image  # corrupt/odd image: let the OS/backend deal with it
        return prepared if prepared is not None else image

    def apply_image(self, image: Path, targets: list[str] | None = None) -> ApplyOutcome:
        target_list = list(targets) if targets is not None else list(self.settings.target_list)
        key = self._key_for(image)
        outcome = ApplyOutcome(image_key=key, image_name=image.name)

        effective = self._prepared_copy(image)
        for target in target_list:
            outcome.results[target] = self.backend.set_wallpaper(effective, target)

        record = self.state.fresh_record(
            image=key,
            targets=target_list,
            results={t: r.ok for t, r in outcome.results.items()},
        )
        self.state.record(record)
        # A manually-set image should not be re-picked immediately by rotation.
        bag = self.state.shuffle_bag(rng=self._rng)
        bag.discard(key)
        self.state.store_bag(bag)
        self._save_state()
        return outcome

    def apply_next(self, targets: list[str] | None = None) -> ApplyOutcome:
        try:
            images = self.images()
        except (FileNotFoundError, NotADirectoryError) as exc:
            return ApplyOutcome(error=str(exc))
        if not images:
            return ApplyOutcome(error=f"no supported images found in {self.folder}")
        image = self.pick_next(images)
        if image is None:
            return ApplyOutcome(error="could not pick an image to apply")
        outcome = self.apply_image(image, targets=targets)
        self._save_state()
        return outcome

    # -- settings / status ---------------------------------------------------------
    def update_settings(self, **changes) -> Settings:
        data = self.settings.to_dict()
        for key, value in changes.items():
            if key in data and value is not None:
                data[key] = value
        new_settings = Settings.from_dict(data)
        errors = new_settings.validate()
        if errors:
            raise SettingsError("; ".join(errors))
        self.settings = new_settings
        if self.settings_file is not None:
            save_settings(self.settings, self.settings_file)
        return self.settings

    def _save_state(self) -> None:
        self.state.save(self.state_file)

    def status(self) -> dict:
        try:
            images = self.images()
            folder_error = None
        except (FileNotFoundError, NotADirectoryError) as exc:
            images, folder_error = [], str(exc)

        upcoming = next_due_at(
            self.state.last_applied_at, self.settings.interval_minutes
        )
        return {
            "backend": self.backend.name,
            "dry_run": self.backend.name == "dry-run",
            "folder": str(self.folder),
            "folder_error": folder_error,
            "image_count": len(images),
            "images": [self._key_for(p) for p in images],
            "settings": self.settings.to_dict(),
            "last_image": self.state.last_image,
            "last_applied_at": self.state.last_applied_at,
            "next_due_at": upcoming.isoformat(),
            "due_now": is_due(self.state.last_applied_at, self.settings.interval_minutes),
            "history": [
                {
                    "image": r.image,
                    "targets": r.targets,
                    "applied_at": r.applied_at,
                    "results": r.results,
                }
                for r in self.state.history[-10:]
            ],
        }
