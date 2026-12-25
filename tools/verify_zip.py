#!/usr/bin/env python3
"""Check the packed module zip before it is handed out.

The cursor overlays are not separate files in the zip: they are base64 blocks inside
the packaged customize.sh, which is what lets Magisk install one of them to
/system/product/overlay. That also makes them easy to lose silently - a rename of the
overlay directories once produced a zip with no cursors at all, and nothing failed.
So decode every block back, check it is a real APK, and check the manifest inside it
is a static overlay, which is the only kind Android will ever enable.

Usage: tools/verify_zip.py <zip> [expected-overlay-count]
Exits non-zero and prints what is wrong; silent-ish on success.
"""

from __future__ import annotations

import base64
import io
import re
import sys
import zipfile

REQUIRED = (
    "module.prop",
    "service.sh",
    "action.sh",
    "uninstall.sh",
    "customize.sh",
    "config/default.conf",
    "bin/arm64-v8a/opensungd",
    "bin/armeabi-v7a/opensungd",
)

BLOCK = re.compile(r"base64 -d > '(?P<name>[^']+)' <<'CURSOR_APK_EOF'\n(?P<body>.*?)\nCURSOR_APK_EOF", re.S)


def fail(message: str) -> None:
    print(f"verify: FAILED - {message}")
    raise SystemExit(1)


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print(__doc__)
        return 2
    path = argv[1]
    expected = int(argv[2]) if len(argv) > 2 else None

    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        for required in REQUIRED:
            if required not in names:
                fail(f"{path} is missing {required}")
        customize = archive.read("customize.sh").decode("utf-8", "replace")

    blocks = list(BLOCK.finditer(customize))
    if expected == 0:
        if blocks:
            fail(f"{path} embeds {len(blocks)} overlays but the build says there are none")
    elif not blocks:
        fail(f"{path} carries no pen cursor overlays (customize.sh has no payload)")
    elif expected is not None and len(blocks) != expected:
        fail(f"{path} embeds {len(blocks)} overlays, the build made {expected}")

    shapes = set()
    for match in blocks:
        name = match.group("name")
        try:
            # the payload is wrapped at 76 columns, so drop the newlines first
            payload = re.sub(r"\s+", "", match.group("body"))
            data = base64.b64decode(payload, validate=True)
        except Exception as error:  # noqa: BLE001 - any decode problem is fatal
            fail(f"{name} is not valid base64: {error}")
        if not data.startswith(b"PK\x03\x04"):
            fail(f"{name} decodes to {len(data)} bytes, which is not an APK")
        if len(data) < 500:
            fail(f"{name} is only {len(data)} bytes - too small to be a real overlay")
        try:
            with zipfile.ZipFile(io.BytesIO(data)) as apk:
                inner = set(apk.namelist())
                manifest = apk.read("AndroidManifest.xml")
        except Exception as error:  # noqa: BLE001
            fail(f"{name} is not a readable APK: {error}")
        for part in ("AndroidManifest.xml", "resources.arsc"):
            if part not in inner:
                fail(f"{name} has no {part}")
        # The binary manifest keeps its attribute names and values in a string pool,
        # which aapt2 may store as UTF-8 or as UTF-16, so look for both. isStatic is
        # what makes the overlay usable at all on a read-only partition.
        def present(text: str) -> bool:
            return text.encode() in manifest or text.encode("utf-16-le") in manifest

        if not present("isStatic"):
            fail(f"{name} is not a static overlay - Android would never enable it")
        if not present("opensung.cursor"):
            fail(f"{name} does not declare the opensung.cursor package")
        shapes.add(name)

    if "system/product/overlay/OpensungCursor.apk" not in customize:
        fail("customize.sh never installs system/product/overlay/OpensungCursor.apk")

    print(f"verify: ok {path} - {len(names)} entries, {len(shapes)} static overlays inside")
    print(f"verify: app inside: {'app/opensung-manager.apk' in names}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
