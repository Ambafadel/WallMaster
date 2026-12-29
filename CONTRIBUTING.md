# Contributing to WallMaster

Thanks for helping! Keep changes focused, tested, and documented.

## Quick start

```bash
git clone https://github.com/Ambafadel/WallMaster.git
cd WallMaster
python -m unittest discover -s tests -v   # run the test suite
python -m wallmaster serve --dry-run --port 8000   # try the web panel
```

Python 3.9+ is required. The core has **zero runtime dependencies**; Pillow
(`pip install -e .[pillow]`) is optional and only enables pre-cropping images.

## Guidelines

- Platform-specific code belongs in `wallmaster/backends/` — the engine
  (`wallmaster/engine.py`) must stay platform-agnostic and unit-testable.
  New backends should expose their command-building as pure functions so they
  can be tested without the target OS (see `backends/linux.py`).
- Every behavior change needs a test. Tests use the stdlib `unittest`
  framework and temp directories; they must pass on any OS (use the dry-run
  backend — never touch the real wallpaper in tests).
- Keep the core stdlib-only. New dependencies need a justification in the PR.
- Update `CHANGELOG.md` under **[Unreleased]** and the README if you change
  user-facing behavior, settings, or CLI commands.
- Android changes live in `android/` and use framework APIs only (no AndroidX)
  to keep the build light. See `android/README.md`.

## Bug reports

Use the issue templates. For wallpaper problems always include: OS + version,
desktop environment (Linux), backend selected (`wallmaster status`), and the
exact command you ran.
