import json
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

from wallmaster.backends.base import DryRunBackend
from wallmaster.config import Settings
from wallmaster.engine import Engine
from wallmaster.server import create_server
from wallmaster.state import State

FAKE_PNG = b"\x89PNG\r\n\x1a\n"


class TestServer(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        root = Path(self._tmp.name)
        self.folder = root / "walls"
        self.folder.mkdir()
        (self.folder / "cat.png").write_bytes(FAKE_PNG)
        (self.folder / "dog.png").write_bytes(FAKE_PNG)
        (root / "secret.txt").write_text("top secret")

        engine = Engine(
            Settings(folder=str(self.folder)), State(), DryRunBackend(),
            settings_file=root / "config.json", state_file=root / "state.json",
        )
        self.server = create_server(engine, host="127.0.0.1", port=0)
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"
        self._thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self._thread.start()
        self.addCleanup(self.server.shutdown)
        self.addCleanup(self.server.server_close)

    def _get(self, path):
        with urllib.request.urlopen(self.base + path, timeout=10) as resp:
            return resp.status, resp.read()

    def _post(self, path, payload):
        req = urllib.request.Request(
            self.base + path,
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=10) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            return exc.code, json.loads(exc.read().decode("utf-8"))

    def test_index_page(self):
        status, body = self._get("/")
        self.assertEqual(status, 200)
        self.assertIn("WallMaster", body.decode("utf-8"))

    def test_status_endpoint(self):
        status, body = self._get("/api/status")
        data = json.loads(body.decode("utf-8"))
        self.assertEqual(status, 200)
        self.assertEqual(data["image_count"], 2)
        self.assertTrue(data["dry_run"])

    def test_apply_endpoint(self):
        code, data = self._post("/api/apply", {"targets": "both"})
        self.assertEqual(code, 200)
        self.assertTrue(data["outcome"]["any_ok"])
        self.assertIn(data["outcome"]["image_name"], {"cat.png", "dog.png"})

    def test_set_specific_image(self):
        code, data = self._post("/api/set", {"image": "dog.png", "targets": ["lock"]})
        self.assertEqual(code, 200)
        self.assertEqual(list(data["outcome"]["results"]), ["lock"])

    def test_set_unknown_image_404_and_bad_target_400(self):
        code, _ = self._post("/api/set", {"image": "nope.png"})
        self.assertEqual(code, 404)
        code, data = self._post("/api/apply", {"targets": "everywhere"})
        self.assertEqual(code, 400)
        self.assertIn("error", data)

    def test_settings_update(self):
        code, data = self._post("/api/settings", {"interval_minutes": 15, "targets": "home"})
        self.assertEqual(code, 200)
        self.assertEqual(data["status"]["settings"]["interval_minutes"], 15)
        self.assertEqual(data["status"]["settings"]["targets"], "home")

    def test_image_serving_and_traversal_blocked(self):
        status, body = self._get("/api/images/cat.png")
        self.assertEqual(status, 200)
        self.assertEqual(body, FAKE_PNG)
        # Traversal attempts are not discovered images -> 404, never the secret.
        for evil in ("/api/images/..%2Fsecret.txt", "/api/images/%2E%2E%2Fsecret.txt"):
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                self._get(evil)
            self.assertEqual(ctx.exception.code, 404)


if __name__ == "__main__":
    unittest.main()
