#!/usr/bin/env python3
"""Check that the app only writes config keys the daemon understands.

The app edits `config.conf` one key at a time, and a typo there is completely silent:
the daemon ignores unknown keys (it logs them at info level, which nobody reads) and
the switch in the UI simply does nothing. So: collect every key the manager reads or
writes, and insist each one exists in config/default.conf - the file the daemon's
parser is written against.

Usage: tools/check_config_keys.py
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULTS = ROOT / "config/default.conf"
UI = ROOT / "manager/src/main/java"

# keys read out of state.config / written through onConfig, e.g.
#   config["release_ms"]        onConfig("release_ms", ...)
READ = re.compile(r'config\[\s*"([a-z_]+)"\s*\]')
WRITE = re.compile(r'onConfig\(\s*"([a-z_]+)"')


def default_keys() -> set[str]:
    keys = set()
    for line in DEFAULTS.read_text().splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        key = line.split("=", 1)[0].strip()
        if key:
            keys.add(key)
    return keys


def main() -> int:
    known = default_keys()
    if not known:
        print("config keys: FAILED - config/default.conf has no keys")
        return 1

    used: dict[str, set[str]] = {}
    for path in sorted(UI.rglob("*.kt")):
        text = path.read_text()
        for pattern in (READ, WRITE):
            for key in pattern.findall(text):
                used.setdefault(key, set()).add(path.name)

    unknown = {key: files for key, files in used.items() if key not in known}
    if unknown:
        for key, files in sorted(unknown.items()):
            print(
                f"config keys: FAILED - '{key}' is used in {', '.join(sorted(files))} "
                "but the daemon has no such key (see config/default.conf)"
            )
        return 1

    print(f"config keys: ok, {len(used)} keys used by the app, all in config/default.conf")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
