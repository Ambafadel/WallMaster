"""The platform-agnostic rotation engine.

Responsibilities: find images, pick the next one per screen (no-repeat
shuffle bag or sequential — each screen has its OWN pool, bag and
last-applied marker since 1.2.0), prepare a fitted copy when Pillow is
available, hand it to the platform backend for each requested target, and
persist state/settings. A screen with its own folder
(``home_folder``/``lock_folder`` in settings) rotates only from that folder;
otherwise it falls back to the shared ``folder``.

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

ALL_TARGETS = ("home", "lock")


@dataclass
class ApplyOutcome:
    image_key: str | None = None          # first/home image key (back-compat)
    image_name: str | None = None         # basename of image_key, for display
    images_by_target: dict = field(default_factory=dict)  # target -> image key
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
            "images_by_target": dict(self.images_by_target),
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

    # -- folders / images -----------------------------------------------------
    @property
    def folder(self) -> Path:
        """The shared (fallback) wallpaper folder."""
        return resolve_folder_path(self.settings.folder)

    def folder_for_target(self, target: str) -> Path:
        raw = ""
        if target == "home":
            raw = self.settings.home_folder
        elif target == "lock":
            raw = self.settings.lock_folder
        if raw:
            return resolve_folder_path(raw)
        return self.folder

    def images(self) -> list[Path]:
        """Images in the shared/fallback folder (back-compat)."""
        return discover_images(self.folder, recursive=self.settings.recursive)

    def images_for_target(self, target: str) -> list[Path]:
        return discover_images(
            self.folder_for_target(target), recursive=self.settings.recursive
        )

    def _key_for(self, image: Path, folder: Path | None = None) -> str:
        base = folder if folder is not None else self.folder
        try:
            return image.resolve().relative_to(base.resolve()).as_posix()
        except ValueError:
            return image.name

    def image_by_key(self, key: str, target: str | None = None) -> Path | None:
        """Find a discovered image by folder-relative key or bare basename.

        Searches the requested target's pool first, then the other pools, so
        the web panel can set images from any screen's folder.
        """
        pools: list[str] = []
        if target in ALL_TARGETS:
            pools.append(target)
        for candidate in ALL_TARGETS:
            if candidate not in pools:
                pools.append(candidate)
        seen_folders: set[Path] = set()
        for pool_target in pools:
            folder = self.folder_for_target(pool_target)
            if folder in seen_folders:
                continue
            seen_folders.add(folder)
            for path in self.images_for_target(pool_target):
                if self._key_for(path, folder) == key or path.name == key:
                    return path
        return None

    # -- picking (per target) ---------------------------------------------------
    def _bag_for(self, target: str, images: list[Path], folder: Path) -> ShuffleBag:
        bag = self.state.bag_for(target, rng=self._rng)
        bag.set_items([self._key_for(p, folder) for p in images])
        return bag

    def _last_for(self, target: str) -> str | None:
        return self.state.last_by_target.get(target)

    def pick_next_for(
        self, target: str, images: list[Path] | None = None, folder: Path | None = None
    ) -> Path | None:
        folder = folder if folder is not None else self.folder_for_target(target)
        images = self.images_for_target(target) if images is None else images
        if not images:
            return None
        if self.settings.shuffle:
            bag = self._bag_for(target, images, folder)
            key = bag.draw(exclude=self._last_for(target))
            self.state.store_bag_for(target, bag)
            for path in images:
                if self._key_for(path, folder) == key:
                    return path
            return None
        # Sequential: the item after this screen's last applied one (wrapping).
        keys = [self._key_for(p, folder) for p in images]
        last = self._last_for(target)
        nxt = keys[(keys.index(last) + 1) % len(keys)] if last in keys else keys[0]
        for path in images:
            if self._key_for(path, folder) == nxt:
                return path
        return None

    def pick_next(self, images: list[Path] | None = None) -> Path | None:
        """Back-compat: next image for the home screen's pool."""
        return self.pick_next_for("home", images=images)

    # -- applying ---------------------------------------------------------------
    def _prepared_copy(self, image: Path, target: str, folder: Path) -> Path:
        """Return a fitted copy when Pillow is available, else the original."""
        if self.state_file is not None:
            cache_dir = self.state_file.parent / "prepared"
        else:
            cache_dir = Path(".wallmaster") / "prepared"
        safe = self._key_for(image, folder).replace("/", "__")
        dst = cache_dir / f"{Path(safe).stem}_{target}_{self.screen_size[0]}x{self.screen_size[1]}.jpg"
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
        outcome = ApplyOutcome()
        for target in target_list:
            folder = self.folder_for_target(target)
            key = self._key_for(image, folder)
            outcome.images_by_target[target] = key
            effective = self._prepared_copy(image, target, folder)
            outcome.results[target] = self.backend.set_wallpaper(effective, target)
            # A manually-set image should not be re-picked immediately.
            try:
                bag = self._bag_for(target, self.images_for_target(target), folder)
                bag.discard(key)
                self.state.store_bag_for(target, bag)
            except (FileNotFoundError, NotADirectoryError):
                pass

        first_key = outcome.images_by_target.get("home") or next(
            iter(outcome.images_by_target.values()), None
        )
        outcome.image_key = first_key
        outcome.image_name = Path(first_key).name if first_key else image.name

        if outcome.results:
            record = self.state.fresh_record(
                image=first_key or image.name,
                targets=target_list,
                results={t: r.ok for t, r in outcome.results.items()},
            )
            # fresh_record stamps one image for all targets; for a manual set
            # the same file goes to every requested screen, but per-target
            # keys can differ when folders differ — record per target instead
            # when keys differ, else keep a single combined record.
            if len(set(outcome.images_by_target.values())) == 1:
                self.state.record(record)
            else:
                for target in target_list:
                    self.state.record_target(
                        target,
                        outcome.images_by_target[target],
                        outcome.results[target].ok,
                        applied_at=record.applied_at,
                    )
        self._save_state()
        return outcome

    def apply_next(self, targets: list[str] | None = None) -> ApplyOutcome:
        target_list = list(targets) if targets is not None else list(self.settings.target_list)
        outcome = ApplyOutcome()
        errors: list[str] = []

        for target in target_list:
            folder = self.folder_for_target(target)
            try:
                images = self.images_for_target(target)
            except (FileNotFoundError, NotADirectoryError) as exc:
                errors.append(str(exc))
                continue
            if not images:
                errors.append(f"no supported images for {target} in {folder}")
                continue
            image = self.pick_next_for(target, images=images, folder=folder)
            if image is None:
                errors.append(f"could not pick an image for {target}")
                continue
            key = self._key_for(image, folder)
            outcome.images_by_target[target] = key
            effective = self._prepared_copy(image, target, folder)
            result = self.backend.set_wallpaper(effective, target)
            outcome.results[target] = result
            self.state.record_target(target, key, result.ok)

        if outcome.results:
            first_key = outcome.images_by_target.get("home") or next(
                iter(outcome.images_by_target.values()), None
            )
            outcome.image_key = first_key
            outcome.image_name = Path(first_key).name if first_key else None
            if errors:
                outcome.error = "; ".join(errors)  # partial success is reported
        else:
            outcome.error = "; ".join(errors) or "no images available to apply"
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
        pools: dict[str, list[str]] = {}
        pool_errors: dict[str, str | None] = {}
        for target in ALL_TARGETS:
            folder = self.folder_for_target(target)
            try:
                pools[target] = [
                    self._key_for(p, folder) for p in self.images_for_target(target)
                ]
                pool_errors[target] = None
            except (FileNotFoundError, NotADirectoryError) as exc:
                pools[target] = []
                pool_errors[target] = str(exc)

        try:
            shared_images = [self._key_for(p) for p in self.images()]
            shared_error = None
        except (FileNotFoundError, NotADirectoryError) as exc:
            shared_images, shared_error = [], str(exc)

        def _next_for(target: str) -> str:
            return next_due_at(
                self.state.last_applied_by_target.get(target)
                or self.state.last_applied_at,
                self.settings.interval_minutes,
            ).isoformat()

        return {
            "backend": self.backend.name,
            "dry_run": self.backend.name == "dry-run",
            "folder": str(self.folder),
            "folder_error": shared_error,
            "home_folder": str(self.folder_for_target("home")),
            "lock_folder": str(self.folder_for_target("lock")),
            "pool_errors": pool_errors,
            # Back-compat: the shared folder listing.
            "image_count": len(shared_images),
            "images": shared_images,
            "home_images": pools["home"],
            "lock_images": pools["lock"],
            "settings": self.settings.to_dict(),
            "last_image": self.state.last_image,
            "last_home_image": self.state.last_by_target.get("home"),
            "last_lock_image": self.state.last_by_target.get("lock"),
            "last_applied_at": self.state.last_applied_at,
            "next_due_at": next_due_at(
                self.state.last_applied_at, self.settings.interval_minutes
            ).isoformat(),
            "next_due_by_target": {
                "home": _next_for("home"),
                "lock": _next_for("lock"),
            },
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
