import random
import unittest
from datetime import datetime, timedelta, timezone

from wallmaster.scheduler import ShuffleBag, is_due, next_due_at, parse_dt

NOW = datetime(2026, 12, 28, 12, 0, tzinfo=timezone.utc)


class TestScheduleMath(unittest.TestCase):
    def test_never_applied_is_due_now(self):
        self.assertEqual(next_due_at(None, 60, NOW), NOW)
        self.assertTrue(is_due(None, 60, NOW))

    def test_next_due_is_last_plus_interval(self):
        last = NOW - timedelta(minutes=30)
        self.assertEqual(next_due_at(last, 60, NOW), last + timedelta(minutes=60))
        self.assertFalse(is_due(last, 60, NOW))
        self.assertTrue(is_due(last, 30, NOW))

    def test_iso_string_last_applied(self):
        last = (NOW - timedelta(minutes=61)).isoformat()
        self.assertTrue(is_due(last, 60, NOW))

    def test_parse_dt_invalid(self):
        self.assertIsNone(parse_dt("not-a-date"))
        self.assertIsNone(parse_dt(None))

    def test_invalid_interval_raises(self):
        with self.assertRaises(ValueError):
            next_due_at(None, 0, NOW)


class TestShuffleBag(unittest.TestCase):
    def test_draws_every_item_once_per_cycle(self):
        bag = ShuffleBag(["a", "b", "c"], rng=random.Random(42))
        drawn = [bag.draw() for _ in range(3)]
        self.assertEqual(sorted(drawn), ["a", "b", "c"])
        self.assertEqual(bag.remaining, [])

    def test_exclude_avoided_across_refill(self):
        bag = ShuffleBag(["a", "b"], rng=random.Random(7))
        first = bag.draw()
        second = bag.draw(exclude=first)
        self.assertNotEqual(first, second)
        third = bag.draw(exclude=second)  # forces refill; must avoid `second`
        self.assertEqual(third, first)

    def test_empty_bag_returns_none(self):
        self.assertIsNone(ShuffleBag([]).draw())
        self.assertIsNone(ShuffleBag().draw())

    def test_serialization_roundtrip(self):
        bag = ShuffleBag(["a", "b", "c"], rng=random.Random(1))
        bag.draw()
        restored = ShuffleBag.from_dict(bag.to_dict(), rng=random.Random(1))
        self.assertEqual(restored.items, bag.items)
        self.assertEqual(restored.remaining, bag.remaining)

    def test_set_items_drops_stale_remaining(self):
        bag = ShuffleBag(["a", "b", "c"], remaining=["a", "gone"])
        bag.set_items(["a", "b"])
        self.assertEqual(bag.remaining, ["a"])

    def test_discard(self):
        bag = ShuffleBag(["a", "b"], remaining=["a", "b"])
        bag.discard("a")
        bag.discard("missing")  # no error
        self.assertEqual(bag.remaining, ["b"])


if __name__ == "__main__":
    unittest.main()
