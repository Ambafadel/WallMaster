"""Scheduling math and the no-repeat shuffle bag.

The shuffle bag guarantees every image is shown once before any repeat —
unlike plain ``random.choice``, which can repeat the same wallpaper twice
in a row and starve others forever. The bag's remaining items are persisted
in the state file so a restart does not reshuffle mid-cycle.
"""

from __future__ import annotations

import random
from datetime import datetime, timedelta, timezone


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


def parse_dt(value: str | None) -> datetime | None:
    if not value:
        return None
    try:
        dt = datetime.fromisoformat(value)
    except ValueError:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt


def next_due_at(
    last_applied_at: str | datetime | None, interval_minutes: int, now: datetime | None = None
) -> datetime:
    """When the next automatic rotation is due.

    If nothing was ever applied, the next rotation is due immediately.
    """
    if interval_minutes < 1:
        raise ValueError("interval_minutes must be at least 1")
    current = now or utcnow()
    if isinstance(last_applied_at, str):
        last_applied_at = parse_dt(last_applied_at)
    if last_applied_at is None:
        return current
    return last_applied_at + timedelta(minutes=interval_minutes)


def is_due(
    last_applied_at: str | datetime | None, interval_minutes: int, now: datetime | None = None
) -> bool:
    current = now or utcnow()
    return current >= next_due_at(last_applied_at, interval_minutes, current)


class ShuffleBag:
    """Draw items without replacement; refill (reshuffled) when empty."""

    def __init__(
        self,
        items: list[str] | None = None,
        remaining: list[str] | None = None,
        rng: random.Random | None = None,
    ) -> None:
        self._items: list[str] = list(dict.fromkeys(items or []))  # de-dup, keep order
        self._remaining: list[str] = [i for i in (remaining or []) if i in self._items]
        self._rng = rng or random.Random()

    @property
    def items(self) -> list[str]:
        return list(self._items)

    @property
    def remaining(self) -> list[str]:
        return list(self._remaining)

    def set_items(self, items: list[str]) -> None:
        """Adopt a new item set, keeping still-valid remaining entries."""
        self._items = list(dict.fromkeys(items))
        self._remaining = [i for i in self._remaining if i in self._items]

    def draw(self, exclude: str | None = None) -> str | None:
        """Pop a random item. ``exclude`` (the last shown) is avoided when
        possible, including right after a refill, so cycles never repeat
        the same image back-to-back when there is an alternative."""
        if not self._items:
            return None
        if not self._remaining:
            self._remaining = list(self._items)
        candidates = [i for i in self._remaining if i != exclude] or self._remaining
        choice = self._rng.choice(candidates)
        self._remaining.remove(choice)
        return choice

    def discard(self, item: str) -> None:
        """Remove ``item`` from the remaining pool if present (manual picks)."""
        if item in self._remaining:
            self._remaining.remove(item)

    def to_dict(self) -> dict:
        return {"items": list(self._items), "remaining": list(self._remaining)}

    @classmethod
    def from_dict(cls, data: dict | None, rng: random.Random | None = None) -> "ShuffleBag":
        data = data or {}
        if not isinstance(data, dict):
            return cls(rng=rng)
        return cls(
            items=list(data.get("items") or []),
            remaining=list(data.get("remaining") or []),
            rng=rng,
        )
