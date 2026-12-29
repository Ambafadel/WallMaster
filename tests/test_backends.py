import platform
import tempfile
import unittest
from pathlib import Path

from wallmaster.backends import get_backend
from wallmaster.backends.base import DryRunBackend
from wallmaster.backends.linux import build_commands, detect_desktop
from wallmaster.backends.macos import build_command as macos_build_command
from wallmaster.backends.windows import WindowsBackend


class TestDryRun(unittest.TestCase):
    def test_records_calls_and_succeeds(self):
        backend = DryRunBackend()
        img = Path("cat.jpg")
        r1 = backend.set_wallpaper(img, "home")
        r2 = backend.set_wallpaper(img, "lock")
        self.assertTrue(r1.ok and r2.ok)
        self.assertEqual(backend.calls, [("cat.jpg", "home"), ("cat.jpg", "lock")])
        self.assertEqual(r1.backend, "dry-run")


class TestSelection(unittest.TestCase):
    def test_named_backends(self):
        self.assertEqual(get_backend("dry-run").name, "dry-run")
        self.assertEqual(get_backend("android").name, "android")
        self.assertEqual(get_backend("linux").name, "linux")
        self.assertEqual(get_backend("windows").name, "windows")
        self.assertEqual(get_backend("macos").name, "macos")

    def test_unknown_backend_raises(self):
        with self.assertRaises(ValueError):
            get_backend("amiga")

    def test_android_backend_is_explicitly_unsupported(self):
        result = get_backend("android").set_wallpaper(Path("x.jpg"), "home")
        self.assertFalse(result.ok)
        self.assertIn("WallpaperManager", result.message)


class TestLinuxCommands(unittest.TestCase):
    def test_gnome_home_uses_picture_uri(self):
        cmds = build_commands("gnome", Path("/tmp/cat.jpg"), "home")
        flat = " ".join(cmds[0])
        self.assertIn("gsettings set org.gnome.desktop.background picture-uri", flat)
        self.assertIn("file:///tmp/cat.jpg", flat)

    def test_gnome_lock_uses_dark_variant(self):
        cmds = build_commands("gnome", Path("/tmp/cat.jpg"), "lock")
        self.assertIn("picture-uri-dark", " ".join(cmds[0]))

    def test_kde_command(self):
        cmds = build_commands("kde", Path("/tmp/cat.jpg"), "home")
        self.assertEqual(cmds[0][0], "plasma-apply-wallpaperimage")

    def test_xfce_command(self):
        cmds = build_commands("xfce", Path("/tmp/cat.jpg"), "home")
        self.assertEqual(cmds[0][0], "xfconf-query")
        self.assertIn("/backdrop/screen0/monitor0/workspace0/last-image", cmds[0])

    def test_detect_desktop_from_env(self):
        self.assertEqual(detect_desktop({"XDG_CURRENT_DESKTOP": "KDE"}), "kde")
        self.assertEqual(detect_desktop({"XDG_CURRENT_DESKTOP": "GNOME"}), "gnome")
        self.assertEqual(detect_desktop({"DESKTOP_SESSION": "xfce"}), "xfce")
        self.assertEqual(detect_desktop({}), "unknown")


class TestWrongPlatformGuards(unittest.TestCase):
    def test_windows_backend_off_windows_fails_cleanly(self):
        if platform.system() == "Windows":
            self.skipTest("running on Windows")
        result = WindowsBackend().set_wallpaper(Path("/tmp/x.jpg"), "home")
        self.assertFalse(result.ok)
        self.assertIn("only available on Windows", result.message)

    def test_macos_command_uses_argv_not_shell(self):
        with tempfile.TemporaryDirectory() as tmp:
            img = Path(tmp) / "with space.jpg"
            img.write_bytes(b"x")
            cmd = macos_build_command(img)
            self.assertEqual(cmd[0], "osascript")
            self.assertIn("--", cmd)
            self.assertTrue(cmd[-1].endswith("with space.jpg"))


if __name__ == "__main__":
    unittest.main()
