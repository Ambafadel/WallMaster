"""Persisted runtime state: last applied image, history, shuffle bag.

State is deliberately *tolerant*: a missing or corrupt state file yields a
fresh state instead of preventing the daemon from starting. (Settings, by
contrast, raise on corruption because silently discarding user choices is
worse there.) History is capped so the file stays small forever.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

from .config import default_config_dir
from .scheduler import ShuffleBag, parse_dt, utcnow

MAX_HISTORY = 50


def state_path(config_dir: Path | None = None) -> Path:
    base = Path(config_dir) if config_dir is not None else default_config_dir()
    return base / "state.json"


@dataclass
class ApplyRecord:
    image: str
    targets: list[str]
    applied_at: str  # ISO-8601 UTC
    results: dict[str, bool] = field(default_factory=dict)  # target -> success


@dataclass
class State:
    last_image: str | None = None
    last_applied_at: str | None = None
    history: list[ApplyRecord] = field(default_factory=list)
    bag: dict = field(default_factory=dict)  # ShuffleBag.to_dict()

    # -- serialization -----------------------------------------------------
    def to_dict(self) -> dict:
        return {
            "last_image": self.last_image,
            "last_applied_at": self.last_applied_at,
            "history": [
                {
                    "image": r.image,
                    "targets": list(r.targets),
                    "applied_at": r.applied_at,
                    "results": dict(r.results),
                }
                for r in self.history
            ],
            "bag": dict(self.bag or {}),
        }

    @classmethod
    def from_dict(cls, data: dict) -> "State":
        if not isinstance(data, dict):
            return cls()
        history: list[ApplyRecord] = []
        for item in data.get("history") or []:
            if isinstance(item, dict) and item.get("image"):
                history.append(
                    ApplyRecord(
                        image=str(item["image"]),
                        targets=[str(t) for t in item.get("targets") or []],
                        applied_at=str(item.get("applied_at") or ""),
                        results={str(k): bool(v) for k, v in (item.get("results") or {}).items()},
                    )
                )
        return cls(
            last_image=data.get("last_image"),
            last_applied_at=data.get("last_applied_at"),
            history=history[-MAX_HISTORY:],
            bag=data.get("bag") if isinstance(data.get("bag"), dict) else {},
        )

    # -- persistence ---------------------------------------------------------
    @classmethod
    def load(cls, path: Path | None = None) -> "State":
        target = Path(path) if path is not None else state_path()
        if not target.exists():
            return cls()
        try:
            return cls.from_dict(json.loads(target.read_text(encoding="utf-8")))
        except (OSError, json.JSONDecodeError):
            return cls()

    def save(self, path: Path | None = None) -> Path:
        target = Path(path) if path is not None else state_path()
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(
            json.dumps(self.to_dict(), indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
        return target

    # -- mutation ------------------------------------------------------------
    def record(self, record: ApplyRecord) -> None:
        self.last_image = record.image
        self.last_applied_at = record.applied_at
        self.history.append(record)
        self.history = self.history[-MAX_HISTORY:]

    def shuffle_bag(self, rng=None) -> ShuffleBag:
        return ShuffleBag.from_dict(self.bag, rng=rng)

    def store_bag(self, bag: ShuffleBag) -> None:
        self.bag = bag.to_dict()

    # -- convenience -----------------------------------------------------------
    @property
    def last_applied_dt(self):
        return parse_dt(self.last_applied_at)

    def fresh_record(self, image: str, targets: list[str], results: dict[str, bool]) -> ApplyRecord:
        return ApplyRecord(
            image=image,
            targets=list(targets),
            applied_at=utcnow().isoformat(),
            results=dict(results),
        )
