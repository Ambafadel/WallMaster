"""Web control panel: a dependency-free HTTP server (stdlib only).

Serves the static UI from ``wallmaster/web/`` and a small JSON API:

    GET  /api/status                 settings, images, schedule, history
    GET  /api/images/<key>           image bytes from the configured folder
    POST /api/apply        {targets?}        apply the next wallpaper
    POST /api/set          {image, targets?} apply a specific image
    POST /api/settings     {field: value}    update + persist settings

Safety: image keys must match a *discovered* image and are resolved inside
the configured folder (no path traversal). Bodies are size-capped. The CLI
runs this panel in dry-run mode unless ``--real`` is passed, so opening the
panel can never silently change your wallpaper.
"""

from __future__ import annotations

import base64
import binascii
import json
import mimetypes
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import unquote, urlparse

from .config import SettingsError
from .discovery import SUPPORTED_EXTENSIONS
from .engine import Engine

WEB_DIR = Path(__file__).resolve().parent / "web"
MAX_BODY_BYTES = 64 * 1024
MAX_UPLOAD_BODY_BYTES = 32 * 1024 * 1024  # base64 JSON uploads
MAX_UPLOAD_FILE_BYTES = 15 * 1024 * 1024  # decoded image size
SETTING_FIELDS = (
    "folder", "home_folder", "lock_folder", "interval_minutes",
    "targets", "shuffle", "recursive", "fit",
)


def _targets_from(payload: dict, default: list[str]) -> list[str]:
    raw = payload.get("targets", default)
    if isinstance(raw, str):
        raw = [raw]
    if not isinstance(raw, list) or not raw:
        raise ValueError("targets must be 'home', 'lock', 'both', or a list of them")
    out: list[str] = []
    for item in raw:
        if item == "both":
            out += ["home", "lock"]
        elif item in ("home", "lock"):
            out.append(item)
        else:
            raise ValueError(f"invalid target: {item!r}")
    return list(dict.fromkeys(out))


class WallMasterServer(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, address, engine: Engine):
        self.engine = engine
        self.lock = threading.Lock()
        super().__init__(address, _Handler)


class _Handler(BaseHTTPRequestHandler):
    server: WallMasterServer

    # -- helpers -------------------------------------------------------------
    def log_message(self, fmt, *args):  # keep the console quiet
        pass

    def _send(self, code: int, body: bytes, content_type: str) -> None:
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body:
            self.wfile.write(body)

    def _json(self, code: int, payload: dict) -> None:
        self._send(code, json.dumps(payload, ensure_ascii=False).encode("utf-8"), "application/json; charset=utf-8")

    def _read_json(self, max_bytes: int = MAX_BODY_BYTES) -> dict:
        length = int(self.headers.get("Content-Length") or 0)
        if length < 0 or length > max_bytes:
            raise ValueError("request body too large")
        raw = self.rfile.read(length) if length else b"{}"
        data = json.loads(raw.decode("utf-8") or "{}")
        if not isinstance(data, dict):
            raise ValueError("JSON body must be an object")
        return data

    def _static(self, filename: str, content_type: str) -> None:
        path = (WEB_DIR / filename).resolve()
        if not path.is_file():
            self._json(404, {"error": "asset not found"})
            return
        self._send(200, path.read_bytes(), content_type)

    # -- routing ---------------------------------------------------------------
    def do_GET(self):  # noqa: N802 (http.server naming)
        route = urlparse(self.path).path
        engine = self.server.engine
        try:
            if route == "/":
                return self._static("index.html", "text/html; charset=utf-8")
            if route == "/style.css":
                return self._static("style.css", "text/css; charset=utf-8")
            if route == "/app.js":
                return self._static("app.js", "application/javascript; charset=utf-8")
            if route == "/api/status":
                with self.server.lock:
                    return self._json(200, engine.status())
            if route.startswith("/api/images/"):
                key = unquote(route[len("/api/images/"):])
                return self._serve_image(engine, key)
            return self._json(404, {"error": "not found"})
        except Exception as exc:  # never leak a stack trace to the browser
            return self._json(500, {"error": str(exc)})

    def do_POST(self):  # noqa: N802
        route = urlparse(self.path).path
        engine = self.server.engine
        try:
            if route == "/api/upload":
                payload = self._read_json(MAX_UPLOAD_BODY_BYTES)
                return self._handle_upload(payload)
            payload = self._read_json()
            if route == "/api/apply":
                targets = _targets_from(payload, engine.settings.target_list)
                with self.server.lock:
                    outcome = engine.apply_next(targets=targets)
                code = 200 if outcome.any_ok else (400 if outcome.error else 502)
                return self._json(code, {"outcome": outcome.to_dict(), "status": engine.status()})
            if route == "/api/set":
                image_name = str(payload.get("image") or "")
                if not image_name:
                    return self._json(400, {"error": "image is required"})
                targets = _targets_from(payload, engine.settings.target_list)
                with self.server.lock:
                    image = engine.image_by_key(image_name)
                    if image is None:
                        return self._json(404, {"error": f"image not found: {image_name}"})
                    outcome = engine.apply_image(image, targets=targets)
                code = 200 if outcome.any_ok else 502
                return self._json(code, {"outcome": outcome.to_dict(), "status": engine.status()})
            if route == "/api/settings":
                changes = {k: payload[k] for k in SETTING_FIELDS if k in payload}
                with self.server.lock:
                    engine.update_settings(**changes)
                    status = engine.status()
                return self._json(200, {"status": status})
            return self._json(404, {"error": "not found"})
        except (ValueError, SettingsError) as exc:
            return self._json(400, {"error": str(exc)})
        except Exception as exc:
            return self._json(500, {"error": str(exc)})

    def _handle_upload(self, payload: dict) -> None:
        """Save a base64-encoded image into the shared or per-screen folder.

        The filename is reduced to a bare basename (no traversal), the
        extension must be a supported image type, and the decoded size is
        capped — the browser drag-and-drop uploader uses this endpoint.
        """
        engine = self.server.engine
        filename = Path(str(payload.get("filename") or "")).name
        if not filename:
            return self._json(400, {"error": "filename is required"})
        if Path(filename).suffix.lower() not in SUPPORTED_EXTENSIONS:
            return self._json(400, {"error": f"unsupported image type: {filename}"})
        try:
            raw = base64.b64decode(str(payload.get("data") or ""), validate=True)
        except (ValueError, binascii.Error):
            return self._json(400, {"error": "data must be valid base64"})
        if not raw or len(raw) > MAX_UPLOAD_FILE_BYTES:
            return self._json(400, {"error": "image is empty or larger than 15 MB"})

        kind = str(payload.get("target") or "shared")
        with self.server.lock:
            folder = engine.folder_for_target(kind) if kind in ("home", "lock") else engine.folder
            folder.mkdir(parents=True, exist_ok=True)
            dst = folder / filename
            counter = 1
            stem, suffix = Path(filename).stem, Path(filename).suffix
            while dst.exists():
                dst = folder / f"{stem}_{counter}{suffix}"
                counter += 1
            dst.write_bytes(raw)
            status = engine.status()
        return self._json(200, {"ok": True, "filename": dst.name, "status": status})

    def _serve_image(self, engine: Engine, key: str) -> None:
        # Only serve files that discovery actually found in the folder: this
        # inherently blocks "../" traversal and sibling-folder snooping.
        image = engine.image_by_key(key) if key else None
        if image is None:
            return self._json(404, {"error": "image not found"})
        resolved = image.resolve()
        try:
            resolved.relative_to(engine.folder.resolve())
        except ValueError:
            return self._json(404, {"error": "image not found"})
        content_type = mimetypes.guess_type(resolved.name)[0] or "application/octet-stream"
        self._send(200, resolved.read_bytes(), content_type)


def create_server(engine: Engine, host: str = "127.0.0.1", port: int = 8000) -> WallMasterServer:
    return WallMasterServer((host, port), engine)


def serve(engine: Engine, host: str = "127.0.0.1", port: int = 8000) -> None:
    server = create_server(engine, host=host, port=port)
    try:
        server.serve_forever(poll_interval=0.25)
    finally:
        server.server_close()
