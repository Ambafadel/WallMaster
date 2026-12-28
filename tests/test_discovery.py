import tempfile
import unittest
from pathlib import Path

from wallmaster.discovery import discover_images, is_supported_image


class TestDiscovery(unittest.TestCase):
    def _make(self, root: Path):
        (root / "b.jpg").write_bytes(b"x")
        (root / "A.PNG").write_bytes(b"x")
        (root / "notes.txt").write_bytes(b"x")
        (root / "noext").write_bytes(b"x")
        sub = root / "sub"
        sub.mkdir()
        (sub / "deep.webp").write_bytes(b"x")

    def test_flat_sorted_case_insensitive(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._make(root)
            found = [p.name for p in discover_images(root)]
            self.assertEqual(found, ["A.PNG", "b.jpg"])  # txt/noext excluded, sorted

    def test_recursive_includes_subfolders(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._make(root)
            found = discover_images(root, recursive=True)
            self.assertEqual(len(found), 3)
            self.assertIn("deep.webp", [p.name for p in found])

    def test_missing_folder_raises(self):
        with self.assertRaises(FileNotFoundError):
            discover_images(Path("/nonexistent/wallmaster-test-folder"))

    def test_file_instead_of_folder_raises(self):
        with tempfile.TemporaryDirectory() as tmp:
            f = Path(tmp) / "a.jpg"
            f.write_bytes(b"x")
            with self.assertRaises(NotADirectoryError):
                discover_images(f)

    def test_is_supported_image(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "x.jpeg"
            p.write_bytes(b"x")
            self.assertTrue(is_supported_image(p))
            self.assertFalse(is_supported_image(Path(tmp) / "missing.jpg"))


if __name__ == "__main__":
    unittest.main()
