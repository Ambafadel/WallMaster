"""1.2.0 parity tests: separate home/lock pools in the Python core."""

import base64
import json
import random
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

from wallmaster.backends.base import DryRunBackend
from wallmaster.config import Settings, load_settings, save_settings
from wallmaster.engine import Engine
from wallmaster.scheduler import ShuffleBag
from wallmaster.server import create_server
from wallmaster.state import State

FAKE_PNG = b"\x89PNG\r\n\x1a\n"


class TestSeparatePools(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        root = Path(self._tmp.name)
        self.shared = root / "shared"
        self.home = root / "home"
        self.lock = root / "lock"
        for folder in (self.shared, self.home, self.lock):
            folder.mkdir()
        (self.shared / "shared.png").write_bytes(FAKE_PNG)
        (self.home / "house1.png").write_bytes(FAKE_PNG)
        (self.home / "house2.png").write_bytes(FAKE_PNG)
        (self.lock / "lock1.png").write_bytes(FAKE_PNG)
        (self.lock / "lock2.png").write_bytes(FAKE_PNG)
        self.backend = DryRunBackend()
        self.state_file = root / "state.json"

    def engine(self, **kw) -> Engine:
        return Engine(Settings(folder=str(self.shared), **kw), State(), self.backend,
                      state_file=self.state_file, rng=random.Random(3))

    def test_settings_separate_folders_roundtrip(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "config.json"
            s = Settings(folder="/shared", home_folder="/h", lock_folder="/l")
            save_settings(s, path)
            loaded = load_settings(path)
            self.assertEqual((loaded.home_folder, loaded.lock_folder), ("/h", "/l"))
        self.assertEqual(Settings().home_folder, "")
        self.assertEqual(Settings().lock_folder, "")

    def test_apply_next_picks_from_each_screens_own_pool(self):
        engine = self.engine(home_folder=str(self.home), lock_folder=str(self.lock))
        outcome = engine.apply_next(targets=["home", "lock"])
        self.assertTrue(outcome.ok, outcome.to_dict())
        self.assertIn(outcome.images_by_target["home"], {"house1.png", "house2.png"})
        self.assertIn(outcome.images_by_target["lock"], {"lock1.png", "lock2.png"})
        self.assertEqual(engine.state.last_by_target["home"], outcome.images_by_target["home"])
        self.assertEqual(engine.state.last_by_target["lock"], outcome.images_by_target["lock"])

    def test_lock_falls_back_to_shared_folder(self):
        engine = self.engine(home_folder=str(self.home))  # lock_folder empty
        outcome = engine.apply_next(targets=["lock"])
        self.assertEqual(outcome.images_by_target["lock"], "shared.png")

    def test_status_reports_pools_and_lasts(self):
        engine = self.engine(home_folder=str(self.home), lock_folder=str(self.lock))
        status = engine.status()
        self.assertEqual(status["home_images"], ["house1.png", "house2.png"])
        self.assertEqual(status["lock_images"], ["lock1.png", "lock2.png"])
        engine.apply_next()
        status = engine.status()
        self.assertIsNotNone(status["last_home_image"])
        self.assertIsNotNone(status["last_lock_image"])
        self.assertIn("home", status["next_due_by_target"])


class TestPerTargetBags(unittest.TestCase):
    def test_bags_persist_per_target(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "state.json"
            state = State()
            home_bag = ShuffleBag(["h1", "h2"], rng=random.Random(1))
            home_bag.draw()
            lock_bag = ShuffleBag(["l1", "l2", "l3"], rng=random.Random(1))
            lock_bag.draw()  # remaining goes 3 -> 2 after the refill+draw
            state.store_bag_for("home", home_bag)
            state.store_bag_for("lock", lock_bag)
            state.save(path)

            loaded = State.load(path)
            self.assertEqual(loaded.bag_for("home").items, ["h1", "h2"])
            self.assertEqual(len(loaded.bag_for("home").remaining), 1)
            self.assertEqual(loaded.bag_for("lock").items, ["l1", "l2", "l3"])
            self.assertEqual(len(loaded.bag_for("lock").remaining), 2)


class TestUploadEndpoint(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        root = Path(self._tmp.name)
        self.folder = root / "walls"
        self.folder.mkdir()
        engine = Engine(Settings(folder=str(self.folder)), State(), DryRunBackend(),
                        state_file=root / "state.json",
                        settings_file=root / "config.json")
        self.server = create_server(engine, host="127.0.0.1", port=0)
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.shutdown)
        self.addCleanup(self.server.server_close)

    def _post(self, payload):
        req = urllib.request.Request(
            self.base + "/api/upload",
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=10) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            return exc.code, json.loads(exc.read().decode("utf-8"))

    def test_upload_saves_image(self):
        code, data = self._post({
            "filename": "cat.png",
            "data": base64.b64encode(FAKE_PNG).decode("ascii"),
        })
        self.assertEqual(code, 200)
        self.assertEqual(data["filename"], "cat.png")
        self.assertEqual((self.folder / "cat.png").read_bytes(), FAKE_PNG)

    def test_upload_traversal_name_is_sanitized(self):
        code, data = self._post({
            "filename": "../../evil.png",
            "data": base64.b64encode(FAKE_PNG).decode("ascii"),
        })
        self.assertEqual(code, 200)
        self.assertEqual(data["filename"], "evil.png")
        self.assertTrue((self.folder / "evil.png").exists())

    def test_upload_rejects_bad_extension_and_bad_base64(self):
        code, _ = self._post({
            "filename": "x.exe",
            "data": base64.b64encode(b"MZ").decode("ascii"),
        })
        self.assertEqual(code, 400)
        code, _ = self._post({"filename": "x.png", "data": "!!!not-base64!!!"})
        self.assertEqual(code, 400)


if __name__ == "__main__":
    unittest.main()
