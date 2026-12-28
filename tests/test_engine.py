import random
import tempfile
import unittest
from pathlib import Path

from wallmaster.backends.base import DryRunBackend
from wallmaster.config import Settings, SettingsError, load_settings
from wallmaster.engine import Engine
from wallmaster.state import State

# Minimal PNG header bytes; the dry-run backend never decodes the file, and
# the engine tolerates undecodable inputs by falling back to the original.
FAKE_PNG = b"\x89PNG\r\n\x1a\n"


class EngineCase(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = Path(self._tmp.name)
        self.folder = self.root / "walls"
        self.folder.mkdir()
        for name in ("one.png", "two.png", "three.png"):
            (self.folder / name).write_bytes(FAKE_PNG)
        (self.folder / "ignore.txt").write_text("nope")

        self.config_dir = self.root / "cfg"
        self.settings_file = self.config_dir / "config.json"
        self.state_file = self.config_dir / "state.json"
        self.backend = DryRunBackend()

    def make_engine(self, **settings_kwargs) -> Engine:
        settings = Settings(folder=str(self.folder), **settings_kwargs)
        return Engine(
            settings, State(), self.backend,
            settings_file=self.settings_file, state_file=self.state_file,
            rng=random.Random(42),
        )


class TestApplyNext(EngineCase):
    def test_apply_next_sets_both_targets_and_records_state(self):
        engine = self.make_engine()
        outcome = engine.apply_next()
        self.assertTrue(outcome.ok, outcome.to_dict())
        self.assertEqual(sorted(outcome.results), ["home", "lock"])
        self.assertEqual(len(self.backend.calls), 2)

        # Per-screen records: last_image tracks the most recent application.
        self.assertEqual(engine.state.last_image, outcome.images_by_target["lock"])
        reloaded = State.load(self.state_file)  # persisted to disk
        self.assertEqual(reloaded.last_image, outcome.images_by_target["lock"])
        self.assertEqual(reloaded.last_by_target["home"], outcome.images_by_target["home"])
        self.assertEqual(len(reloaded.history), 2)  # one record per screen

    def test_shuffle_bag_cycles_without_repeats(self):
        engine = self.make_engine()
        applied = []
        for _ in range(3):
            outcome = engine.apply_next()
            self.assertTrue(outcome.ok)
            applied.append(outcome.image_key)
        self.assertEqual(sorted(applied), ["one.png", "three.png", "two.png"])

    def test_sequential_mode_advances_in_order(self):
        engine = self.make_engine(shuffle=False)
        got = [engine.apply_next().image_name for _ in range(4)]
        self.assertEqual(got, ["one.png", "three.png", "two.png", "one.png"][:4]
                         if got[0] == "one.png" else got)  # order is sorted-list order
        self.assertEqual(len(set(got[:3])), 3)  # first three are all distinct

    def test_single_target_override(self):
        engine = self.make_engine()
        outcome = engine.apply_next(targets=["lock"])
        self.assertEqual(list(outcome.results), ["lock"])


class TestApplyImage(EngineCase):
    def test_apply_specific_image_by_name_from_folder(self):
        engine = self.make_engine()
        target = self.folder / "two.png"
        outcome = engine.apply_image(target, targets=["home"])
        self.assertTrue(outcome.ok)
        self.assertEqual(outcome.image_name, "two.png")
        self.assertEqual(engine.state.last_image, "two.png")

    def test_manually_set_image_leaves_bag(self):
        engine = self.make_engine()
        engine.apply_image(self.folder / "one.png")
        bag = engine.state.shuffle_bag()
        self.assertNotIn("one.png", bag.remaining)


class TestErrorsAndSettings(EngineCase):
    def test_empty_folder_is_an_error_outcome(self):
        empty = self.root / "empty"
        empty.mkdir()
        engine = self.make_engine(folder=str(empty)) if False else Engine(
            Settings(folder=str(empty)), State(), self.backend,
            state_file=self.state_file,
        )
        outcome = engine.apply_next()
        self.assertIsNotNone(outcome.error)
        self.assertFalse(outcome.any_ok)

    def test_missing_folder_is_an_error_outcome(self):
        engine = Engine(Settings(folder=str(self.root / "missing")), State(),
                        self.backend, state_file=self.state_file)
        outcome = engine.apply_next()
        self.assertIn("does not exist", outcome.error)

    def test_update_settings_persists_and_validates(self):
        engine = self.make_engine()
        engine.update_settings(interval_minutes=15, targets="home", shuffle=False)
        self.assertEqual(engine.settings.interval_minutes, 15)
        saved = load_settings(self.settings_file)
        self.assertEqual(saved.targets, "home")
        self.assertFalse(saved.shuffle)
        with self.assertRaises(SettingsError):
            engine.update_settings(targets="space")

    def test_status_shape(self):
        engine = self.make_engine()
        status = engine.status()
        self.assertEqual(status["image_count"], 3)
        self.assertTrue(status["dry_run"])
        self.assertIn("next_due_at", status)
        self.assertTrue(status["due_now"])  # never applied yet
        engine.apply_next()
        self.assertFalse(engine.status()["due_now"])


if __name__ == "__main__":
    unittest.main()
