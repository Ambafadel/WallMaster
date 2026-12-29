import tempfile
import unittest
from pathlib import Path

from wallmaster.state import MAX_HISTORY, ApplyRecord, State


class TestState(unittest.TestCase):
    def test_missing_file_gives_fresh_state(self):
        with tempfile.TemporaryDirectory() as tmp:
            s = State.load(Path(tmp) / "state.json")
            self.assertIsNone(s.last_image)
            self.assertEqual(s.history, [])

    def test_corrupt_file_gives_fresh_state(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "state.json"
            p.write_text("{broken", encoding="utf-8")
            s = State.load(p)
            self.assertIsNone(s.last_image)

    def test_record_and_roundtrip(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "state.json"
            s = State()
            s.record(s.fresh_record("a.jpg", ["home", "lock"], {"home": True, "lock": False}))
            s.record(s.fresh_record("b.jpg", ["lock"], {"lock": True}))
            s.save(p)

            loaded = State.load(p)
            self.assertEqual(loaded.last_image, "b.jpg")
            self.assertIsNotNone(loaded.last_applied_at)
            self.assertEqual(len(loaded.history), 2)
            self.assertEqual(loaded.history[0].image, "a.jpg")
            self.assertFalse(loaded.history[0].results["lock"])

    def test_history_is_capped(self):
        s = State()
        for i in range(MAX_HISTORY + 25):
            s.record(ApplyRecord(image=f"{i}.jpg", targets=["home"], applied_at="2026-01-01T00:00:00+00:00"))
        self.assertEqual(len(s.history), MAX_HISTORY)
        self.assertEqual(s.history[-1].image, f"{MAX_HISTORY + 24}.jpg")

    def test_bag_persists_in_state(self):
        with tempfile.TemporaryDirectory() as tmp:
            import random

            from wallmaster.scheduler import ShuffleBag

            p = Path(tmp) / "state.json"
            s = State()
            bag = ShuffleBag(["a", "b", "c"], rng=random.Random(3))
            bag.draw()
            s.store_bag(bag)
            s.save(p)

            restored = State.load(p).shuffle_bag(rng=random.Random(3))
            self.assertEqual(restored.items, ["a", "b", "c"])
            self.assertEqual(len(restored.remaining), 2)


if __name__ == "__main__":
    unittest.main()
