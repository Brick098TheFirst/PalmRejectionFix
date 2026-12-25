#!/bin/sh
# Build opensungd for Android and pack the Magisk module zip.
#
# Requires zig (https://ziglang.org) as the cross compiler: it ships musl libc
# for aarch64/arm and produces fully static binaries without an Android NDK.
# Set ZIG=/path/to/zig if it is not on PATH.
set -eu
cd "$(dirname "$0")"

ZIG=${ZIG:-zig}
# unquoted on purpose: ZIG may be a command with arguments ("python3 -m ziglang")
if ! $ZIG version >/dev/null 2>&1; then
    if python3 -c 'import ziglang' >/dev/null 2>&1; then
        ZIG="python3 -m ziglang"
    else
        echo "error: zig not found; set ZIG=/path/to/zig" >&2
        exit 1
    fi
fi

CFLAGS="-std=gnu11 -O2 -Wall -Wextra"
VERSION=$(sed -n 's/^version=//p' module.prop)
ZIP="opensung-${VERSION}.zip"

echo "==> logic tests (host)"
$ZIG cc $CFLAGS -Wno-unused-function -o /tmp/opensungd_test tests/test_logic.c
# Keep the output: a failing check has to be readable from a CI run, and the raw
# runner log is not reachable from everywhere. "::error::" lines become check
# run annotations, which are readable through the API.
if ! /tmp/opensungd_test > /tmp/opensungd_test.log 2>&1; then
    cat /tmp/opensungd_test.log
    echo "host: $(uname -srm), zig: $($ZIG version)"
    grep '^FAIL' /tmp/opensungd_test.log | head -8 | while IFS= read -r line; do
        echo "::error::logic test failed - $line"
    done
    exit 1
fi
tail -n 1 /tmp/opensungd_test.log

echo "==> opensungd arm64-v8a"
mkdir -p bin/arm64-v8a
$ZIG cc $CFLAGS -target aarch64-linux-musl -static -fno-pie -no-pie -s \
    -o bin/arm64-v8a/opensungd src/opensungd.c

echo "==> opensungd armeabi-v7a"
mkdir -p bin/armeabi-v7a
$ZIG cc $CFLAGS -target arm-linux-musleabihf -static -fno-pie -no-pie -s \
    -o bin/armeabi-v7a/opensungd src/opensungd.c

chmod 755 bin/arm64-v8a/opensungd bin/armeabi-v7a/opensungd

echo "==> packing ${ZIP}"
rm -f "$ZIP"
# customize.sh is required (it migrates an old install); the companion app is
# optional, so a build without it is still a valid module
EXTRA=""
[ -f customize.sh ] && EXTRA="$EXTRA customize.sh"

# The module carries exactly one app file, app/opensung-manager.apk. Copy it out
# of the Gradle output so `app/` never leaks sources into the zip.
APK_SRC=$(ls -1 manager/build/outputs/apk/release/*.apk 2>/dev/null | head -1)
if [ -n "$APK_SRC" ]; then
    mkdir -p app
    cp -f "$APK_SRC" app/opensung-manager.apk
    chmod 644 app/opensung-manager.apk
    EXTRA="$EXTRA app/opensung-manager.apk"
    echo "    app: $(wc -c < app/opensung-manager.apk) bytes"
elif [ -f app/opensung-manager.apk ]; then
    EXTRA="$EXTRA app/opensung-manager.apk"
    echo "    app: prebuilt app/opensung-manager.apk"
else
    echo "    app: none (module is palm rejection only)"
fi
if command -v zip >/dev/null 2>&1; then
    zip -q -r "$ZIP" module.prop service.sh uninstall.sh action.sh config bin $EXTRA
else
    python3 - "$ZIP" <<'PY'
import os, stat, sys, zipfile
out = sys.argv[1]
files = ["module.prop", "service.sh", "uninstall.sh", "action.sh"]
for extra in ("customize.sh", os.path.join("app", "opensung-manager.apk")):
    if os.path.isfile(extra):
        files.append(extra)
for base in ("config", "bin"):
    for root, _dirs, names in os.walk(base):
        files += [os.path.join(root, n) for n in names]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for f in files:
        st = os.stat(f)
        info = zipfile.ZipInfo(f)
        info.external_attr = (st.st_mode & 0xFFFF) << 16
        info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, open(f, "rb").read())
PY
fi
echo "    $(wc -c < "$ZIP") bytes: $(ls -l "$ZIP" | tr -s ' ' | cut -d' ' -f9)"
