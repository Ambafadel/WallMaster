import tempfile
import unittest
from pathlib import Path

from wallmaster.config import (
    Settings,
    SettingsError,
    load_settings,
    resolve_folder_path,
    save_settings,
)


class TestSettings(unittest.TestCase):
    def test_defaults(self):
        s = Settings()
        self.assertEqual(s.folder, "samples")
        self.assertEqual(s.interval_minutes, 60)
        self.assertEqual(s.targets, "both")
        self.assertTrue(s.shuffle)
        self.assertEqual(s.target_list, ["home", "lock"])
        self.assertEqual(s.validate(), [])

    def test_target_list_variants(self):
        self.assertEqual(Settings(targets="home").target_list, ["home"])
        self.assertEqual(Settings(targets="lock").target_list, ["lock"])

    def test_roundtrip(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "config.json"
            original = Settings(folder="/pics", interval_minutes=30, targets="lock",
                                shuffle=False, recursive=True, fit="fit")
            save_settings(original, path)
            loaded = load_settings(path)
            self.assertEqual(loaded, original)

    def test_missing_file_gives_defaults(self):
        with tempfile.TemporaryDirectory() as tmp:
            loaded = load_settings(Path(tmp) / "nope.json")
            self.assertEqual(loaded, Settings())

    def test_unknown_keys_ignored(self):
        s = Settings.from_dict({"targets": "home", "future_option": 123})
        self.assertEqual(s.targets, "home")

    def test_invalid_save_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(SettingsError):
                save_settings(Settings(targets="everywhere"), Path(tmp) / "c.json")

    def test_validate_reports_problems(self):
        errors = Settings(folder="", interval_minutes=0, targets="x", fit="y").validate()
        self.assertGreaterEqual(len(errors), 4)

    def test_corrupt_file_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "config.json"
            path.write_text("{not json", encoding="utf-8")
            with self.assertRaises(SettingsError):
                load_settings(path)

    def test_resolve_folder_finds_bundled_samples(self):
        resolved = resolve_folder_path("samples", cwd=Path(tempfile.gettempdir()))
        self.assertTrue(resolved.exists(), resolved)
        self.assertEqual(resolved.name, "samples")


if __name__ == "__main__":
    unittest.main()
