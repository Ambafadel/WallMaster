import tempfile
import unittest
from pathlib import Path

from wallmaster.fit import center_crop_box, fit_dimensions, prepare_image


class TestCenterCropBox(unittest.TestCase):
    def test_equal_ratio_keeps_all(self):
        self.assertEqual(center_crop_box(1920, 1080, 1280, 720), (0, 0, 1920, 1080))

    def test_wide_source_crops_left_right(self):
        left, upper, right, lower = center_crop_box(2000, 1000, 1000, 1000)
        self.assertEqual((upper, lower), (0, 1000))
        self.assertEqual(right - left, 1000)
        self.assertEqual(left, (2000 - 1000) // 2)

    def test_tall_source_crops_top_bottom(self):
        left, upper, right, lower = center_crop_box(1000, 2000, 1000, 1000)
        self.assertEqual((left, right), (0, 1000))
        self.assertEqual(lower - upper, 1000)
        self.assertEqual(upper, (2000 - 1000) // 2)

    def test_box_has_target_aspect(self):
        for src, dst in [((3000, 2000), (1920, 1080)), ((900, 1600), (1920, 1080))]:
            left, upper, right, lower = center_crop_box(*src, *dst)
            self.assertAlmostEqual((right - left) / (lower - upper), dst[0] / dst[1], places=2)

    def test_non_positive_raises(self):
        with self.assertRaises(ValueError):
            center_crop_box(0, 100, 100, 100)


class TestFitDimensions(unittest.TestCase):
    def test_fill_covers_box(self):
        w, h = fit_dimensions(1000, 500, 1920, 1080, "fill")
        self.assertGreaterEqual(w, 1920)
        self.assertGreaterEqual(h, 1080)

    def test_fit_inside_box(self):
        w, h = fit_dimensions(1000, 500, 1920, 1080, "fit")
        self.assertLessEqual(w, 1920)
        self.assertLessEqual(h, 1080)
        self.assertAlmostEqual(w / h, 2.0, places=2)

    def test_stretch_exact(self):
        self.assertEqual(fit_dimensions(10, 10, 1920, 1080, "stretch"), (1920, 1080))

    def test_unknown_mode_raises(self):
        with self.assertRaises(ValueError):
            fit_dimensions(10, 10, 100, 100, "bogus")


class TestPrepareImage(unittest.TestCase):
    def test_without_pillow_returns_none(self):
        try:
            import PIL  # noqa: F401
        except ImportError:
            pass
        else:
            self.skipTest("Pillow is installed; tested in test_prepare_with_pillow")
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "x.png"
            src.write_bytes(b"not a real png")
            self.assertIsNone(prepare_image(src, Path(tmp) / "out.jpg"))

    def test_prepare_with_pillow(self):
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow not installed (optional dependency)")
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp) / "in.png"
            Image.new("RGB", (400, 200), (10, 20, 30)).save(src)
            dst = Path(tmp) / "out.jpg"
            result = prepare_image(src, dst, mode="fill", width=200, height=100)
            self.assertEqual(result, dst)
            with Image.open(dst) as out:
                self.assertEqual(out.size, (200, 100))


if __name__ == "__main__":
    unittest.main()
