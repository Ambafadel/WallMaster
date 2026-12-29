"""Persisted runtime state: last applied images, history, shuffle bags.

State is deliberately *tolerant*: a missing or corrupt state file yields a
fresh state instead of preventing the daemon from starting. (Settings, by
contrast, raise on corruption because silently discarding user choices is
worse there.) History is capped so the file stays small forever.

Since 1.2.0 each screen (home/lock) has its own shuffle bag and its own
last-applied markers, so screens rotating from different folders stay
independent. Pre-1.2 state files (single shared bag) load transparently:
the shared bag becomes the home bag.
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
    bag: dict = field(default_factory=dict)  # legacy ShuffleBag.to_dict() (home mirror)
    # Per-screen state (1.2.0): each screen rotates from its own pool with its
    # own shuffle bag and last-applied markers.
    bags: dict = field(default_factory=dict)  # target -> ShuffleBag.to_dict()
    last_by_target: dict = field(default_factory=dict)  # target -> image key
    last_applied_by_target: dict = field(default_factory=dict)  # target -> ISO time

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
            "bags": {k: dict(v) for k, v in (self.bags or {}).items()},
            "last_by_target": dict(self.last_by_target or {}),
            "last_applied_by_target": dict(self.last_applied_by_target or {}),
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
        last_by_target = data.get("last_by_target")
        last_applied_by_target = data.get("last_applied_by_target")
        bags = data.get("bags")
        return cls(
            last_image=data.get("last_image"),
            last_applied_at=data.get("last_applied_at"),
            history=history[-MAX_HISTORY:],
            bag=data.get("bag") if isinstance(data.get("bag"), dict) else {},
            bags=({str(k): v for k, v in bags.items() if isinstance(v, dict)}
                  if isinstance(bags, dict) else {}),
            last_by_target=({str(k): str(v) for k, v in last_by_target.items()}
                            if isinstance(last_by_target, dict) else {}),
            last_applied_by_target=({str(k): str(v) for k, v in last_applied_by_target.items()}
                                     if isinstance(last_applied_by_target, dict) else {}),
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
        for target in record.targets:
            self.last_by_target[target] = record.image
            self.last_applied_by_target[target] = record.applied_at
        # Global "last image" = most recently applied overall (back-compat);
        # per-screen lasts live in last_by_target.
        self.last_image = record.image
        self.last_applied_at = record.applied_at
        self.history.append(record)
        self.history = self.history[-MAX_HISTORY:]

    def record_target(
        self, target: str, image: str, ok: bool, applied_at: str | None = None
    ) -> ApplyRecord:
        record = ApplyRecord(
            image=image,
            targets=[target],
            applied_at=applied_at or utcnow().isoformat(),
            results={target: ok},
        )
        self.record(record)
        return record

    def shuffle_bag(self, rng=None) -> ShuffleBag:
        return self.bag_for("home", rng=rng)

    def store_bag(self, bag: ShuffleBag) -> None:
        self.store_bag_for("home", bag)

    def bag_for(self, target: str, rng=None) -> ShuffleBag:
        data = (self.bags or {}).get(target)
        if data is None and target == "home":
            data = self.bag  # pre-1.2 state had a single shared bag
        return ShuffleBag.from_dict(data, rng=rng)

    def store_bag_for(self, target: str, bag: ShuffleBag) -> None:
        self.bags = dict(self.bags or {})
        self.bags[target] = bag.to_dict()
        if target == "home":
            self.bag = bag.to_dict()  # keep the legacy mirror in sync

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
