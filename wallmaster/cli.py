"""Command-line interface.

Examples:
    wallmaster apply --dry-run
    wallmaster set ~/Pictures/wallpapers/cat.jpg --both
    wallmaster daemon                      # rotate forever (Ctrl-C to stop)
    wallmaster list
    wallmaster status --json
    wallmaster serve --port 8000          # web panel (dry-run by default)
    wallmaster serve --port 8000 --real   # web panel with real applying

Exit codes: 0 success, 1 apply failed on every target, 2 usage / not found.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
from pathlib import Path

from . import __version__
from .backends import get_backend
from .config import (
    SettingsError,
    default_config_dir,
    load_settings,
    resolve_folder_path,
    settings_path,
)
from .engine import ApplyOutcome, Engine
from .scheduler import is_due, parse_dt
from .state import State, state_path


def _add_common(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--config-dir", type=Path, default=None,
                        help="directory holding config.json/state.json (default: platform config dir)")
    parser.add_argument("--folder", default=None, help="override wallpaper folder")
    parser.add_argument("--interval", type=int, default=None, metavar="MINUTES",
                        help="override rotation interval in minutes")
    parser.add_argument("--backend", default=None,
                        choices=["auto", "windows", "macos", "linux", "android", "dry-run"],
                        help="wallpaper backend (default: auto-detect)")
    parser.add_argument("--dry-run", action="store_true",
                        help="do not change the real wallpaper; just report")


def _targets_group(parser: argparse.ArgumentParser) -> None:
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--home", dest="targets", action="store_const", const=["home"],
                       help="apply to the home/desktop screen only")
    group.add_argument("--lock", dest="targets", action="store_const", const=["lock"],
                       help="apply to the lock screen only")
    group.add_argument("--both", dest="targets", action="store_const", const=["home", "lock"],
                       help="apply to both screens (default)")


def build_engine(args: argparse.Namespace) -> Engine:
    config_dir = Path(args.config_dir) if getattr(args, "config_dir", None) else default_config_dir()
    s_file, st_file = settings_path(config_dir), state_path(config_dir)
    settings = load_settings(s_file)
    overrides = {}
    if getattr(args, "folder", None):
        overrides["folder"] = args.folder
    if getattr(args, "interval", None):
        overrides["interval_minutes"] = args.interval
    if overrides:
        settings = type(settings).from_dict({**settings.to_dict(), **overrides})
        errors = settings.validate()
        if errors:
            raise SettingsError("; ".join(errors))
    state = State.load(st_file)

    backend_name = getattr(args, "backend", None)
    if getattr(args, "dry_run", False) or backend_name == "dry-run":
        backend = get_backend("dry-run")
    elif backend_name in (None, "auto"):
        backend = get_backend()
    else:
        backend = get_backend(backend_name)
    # `serve` is dry-run unless --real was given (handled by its own flag).
    if getattr(args, "command", None) == "serve" and not getattr(args, "real", False):
        backend = get_backend("dry-run")

    return Engine(settings, state, backend, settings_file=s_file, state_file=st_file)


def _print_outcome(outcome: ApplyOutcome) -> int:
    if outcome.error:
        print(f"error: {outcome.error}", file=sys.stderr)
        return 2
    print(f"image: {outcome.image_name} ({outcome.image_key})")
    for target, result in outcome.results.items():
        mark = "ok" if result.ok else "FAILED"
        print(f"  [{mark}] {target}: {result.message}")
    return 0 if outcome.any_ok else 1


def cmd_apply(args) -> int:
    engine = build_engine(args)
    return _print_outcome(engine.apply_next(targets=getattr(args, "targets", None)))


def cmd_set(args) -> int:
    engine = build_engine(args)
    image = Path(args.image).expanduser()
    if not image.is_absolute():
        # Allow naming an image inside the configured folder, e.g. `set cat.jpg`.
        in_folder = engine.image_by_key(args.image)
        if in_folder is not None:
            image = in_folder
        elif not image.exists():
            image = resolve_folder_path(engine.settings.folder) / args.image
    if not image.exists() or not image.is_file():
        print(f"error: image not found: {args.image}", file=sys.stderr)
        return 2
    return _print_outcome(engine.apply_image(image, targets=getattr(args, "targets", None)))


def cmd_daemon(args) -> int:
    engine = build_engine(args)
    print(f"WallMaster daemon started (backend={engine.backend.name}, "
          f"interval={engine.settings.interval_minutes}m, folder={engine.folder}). Ctrl-C to stop.")
    try:
        while True:
            if is_due(engine.state.last_applied_at, engine.settings.interval_minutes):
                outcome = engine.apply_next()
                stamp = time.strftime("%H:%M:%S")
                if outcome.error:
                    print(f"[{stamp}] error: {outcome.error}", flush=True)
                else:
                    parts = ", ".join(
                        f"{t}={'ok' if r.ok else 'FAILED'}" for t, r in outcome.results.items()
                    )
                    print(f"[{stamp}] applied {outcome.image_name} ({parts})", flush=True)
            time.sleep(30)
    except KeyboardInterrupt:
        print("\nWallMaster daemon stopped.")
        return 0


def cmd_list(args) -> int:
    engine = build_engine(args)
    try:
        images = engine.images()
    except (FileNotFoundError, NotADirectoryError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2
    print(f"{len(images)} image(s) in {engine.folder}:")
    for i, path in enumerate(images, 1):
        print(f"  {i:>3}. {path.name}")
    return 0


def cmd_status(args) -> int:
    engine = build_engine(args)
    status = engine.status()
    if getattr(args, "json", False):
        print(json.dumps(status, indent=2, ensure_ascii=False))
        return 0
    print(f"backend:      {status['backend']}" + (" (dry-run)" if status["dry_run"] else ""))
    print(f"folder:       {status['folder']}")
    if status["folder_error"]:
        print(f"folder error: {status['folder_error']}")
    print(f"images:       {status['image_count']}")
    print(f"targets:      {status['settings']['targets']}  interval: {status['settings']['interval_minutes']} min"
          f"  shuffle: {status['settings']['shuffle']}")
    print(f"last image:   {status['last_image'] or '-'}")
    print(f"last applied: {status['last_applied_at'] or '-'}")
    print(f"next due:     {status['next_due_at']}  (due now: {status['due_now']})")
    return 0


def cmd_serve(args) -> int:
    from .server import serve

    engine = build_engine(args)
    mode = "REAL backend" if getattr(args, "real", False) else "dry-run (preview)"
    print(f"WallMaster web panel ({mode}) at http://{args.host}:{args.port} — Ctrl-C to stop.")
    try:
        serve(engine, host=args.host, port=args.port)
    except KeyboardInterrupt:
        print("\nstopped.")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="wallmaster",
        description="Automatically change home screen and lock screen wallpapers.",
    )
    parser.add_argument("--version", action="version", version=f"WallMaster {__version__}")
    sub = parser.add_subparsers(dest="command")

    p_apply = sub.add_parser("apply", help="apply the next wallpaper now")
    _add_common(p_apply); _targets_group(p_apply)
    p_apply.set_defaults(func=cmd_apply)

    p_set = sub.add_parser("set", help="apply a specific image now")
    _add_common(p_set); _targets_group(p_set)
    p_set.add_argument("image", help="image path, or a name inside the configured folder")
    p_set.set_defaults(func=cmd_set)

    p_daemon = sub.add_parser("daemon", help="run forever, rotating on schedule")
    _add_common(p_daemon)
    p_daemon.set_defaults(func=cmd_daemon)

    p_list = sub.add_parser("list", help="list images in the wallpaper folder")
    _add_common(p_list)
    p_list.set_defaults(func=cmd_list)

    p_status = sub.add_parser("status", help="show settings, images, and schedule")
    _add_common(p_status)
    p_status.add_argument("--json", action="store_true", help="machine-readable output")
    p_status.set_defaults(func=cmd_status)

    p_serve = sub.add_parser("serve", help="start the web control panel")
    _add_common(p_serve)
    p_serve.add_argument("--host", default="127.0.0.1", help="bind address (default 127.0.0.1)")
    p_serve.add_argument("--port", type=int, default=8000, help="port (default 8000)")
    p_serve.add_argument("--real", action="store_true",
                         help="apply real wallpapers (default is dry-run preview mode)")
    p_serve.set_defaults(func=cmd_serve)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if not getattr(args, "func", None):
        parser.print_help()
        return 2
    try:
        return args.func(args)
    except SettingsError as exc:
        print(f"error: invalid settings: {exc}", file=sys.stderr)
        return 2
    except (FileNotFoundError, NotADirectoryError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
