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

echo "==> pen cursor overlays"
# The pen cursor is a resource overlay on the framework (tools/make_cursors.py
# explains why nothing else can work). Sources are generated here and compiled with
# the Android SDK's aapt2 when it is available; the APKs then travel inside the
# *packaged* customize.sh as base64, because a module zip may only contain the
# files the release job knows how to repack, and customize.sh is one of them.
if command -v python3 >/dev/null 2>&1; then
    python3 tools/make_cursors.py >/dev/null
fi
if ! sh ci/cursors.sh; then
    if [ -n "${CI:-}" ]; then
        echo "::error::the pen cursor overlays could not be built"
        exit 1
    fi
    echo "    (cursor overlays skipped: no Android SDK here)"
fi
CURSOR_APKS=$(ls build/cursor-apks/*.apk 2>/dev/null | wc -l | tr -d ' ')

# A build without the cursor overlays installs a manager whose only pen cursor is the
# system one, which is exactly the failure this whole change is about - so in CI that
# is an error, not a warning. It has happened before: the overlay directories were
# renamed and the build loop kept matching the old glob, silently producing none.
if [ -n "${CI:-}" ] && [ "$CURSOR_APKS" -eq 0 ]; then
    echo "::error::the build produced no pen cursor overlays - check ci/cursors.sh"
    exit 1
fi

echo "==> packing ${ZIP}"
rm -f "$ZIP"

# Everything goes through a staging directory: the packaged customize.sh differs
# from the one in the repo (it carries the cursor overlays), and keeping that
# difference inside build/ means a build never modifies a tracked file.
STAGE=build/stage
rm -rf "$STAGE"
mkdir -p "$STAGE/bin/arm64-v8a" "$STAGE/bin/armeabi-v7a"
cp -f module.prop service.sh action.sh uninstall.sh "$STAGE"/
cp -rf config "$STAGE"/config
cp -f bin/arm64-v8a/opensungd "$STAGE/bin/arm64-v8a/opensungd"
cp -f bin/armeabi-v7a/opensungd "$STAGE/bin/armeabi-v7a/opensungd"
cp -f customize.sh "$STAGE"/customize.sh
chmod 755 "$STAGE"/*.sh "$STAGE"/bin/*/opensungd 2>/dev/null

# The module carries exactly one app file, app/opensung-manager.apk. Copy it out
# of the Gradle output so `app/` never leaks sources into the zip.
APK_SRC=$(ls -1 manager/build/outputs/apk/release/*.apk 2>/dev/null | head -1)
if [ -n "$APK_SRC" ]; then
    mkdir -p "$STAGE/app"
    cp -f "$APK_SRC" "$STAGE/app/opensung-manager.apk"
    chmod 644 "$STAGE/app/opensung-manager.apk"
elif [ -f app/opensung-manager.apk ]; then
    mkdir -p "$STAGE/app"
    cp -f app/opensung-manager.apk "$STAGE/app/opensung-manager.apk"
fi
if [ -f "$STAGE/app/opensung-manager.apk" ]; then
    echo "    app: $(wc -c < "$STAGE/app/opensung-manager.apk") bytes"
else
    echo "    app: none (module is palm rejection only)"
fi

if [ "$CURSOR_APKS" -gt 0 ]; then
    python3 - "$STAGE/customize.sh" build/cursor-apks <<'PYEMBED'
import base64
import pathlib
import sys

target = pathlib.Path(sys.argv[1])
apks = sorted(pathlib.Path(sys.argv[2]).glob("*.apk"))
lines = [
    "",
    "# --- pen cursor overlays ----------------------------------------------------",
    "# Appended by build.sh, not present in the repo copy.",
    "#",
    "# A resource overlay has to be a compiled APK and nothing on the device can",
    "# compile one, so the build carries them here as base64 and this unpacks them",
    "# into $MODPATH/cursor; customize.sh installs the chosen one as a static",
    "# overlay in system/product/overlay, because only a preinstalled static",
    "# overlay may replace framework resources.",
    "unpack_cursors() {",
    '    DIR="$MODPATH/cursor"',
    '    mkdir -p "$DIR" || return 1',
    '    command -v base64 >/dev/null 2>&1 || return 1',
    '    cd "$DIR" || return 1',
]
for apk in apks:
    blob = base64.b64encode(apk.read_bytes()).decode()
    lines.append("    base64 -d > '%s' <<'CURSOR_APK_EOF'" % apk.name)
    lines += [blob[i:i + 76] for i in range(0, len(blob), 76)]
    lines.append("CURSOR_APK_EOF")
lines += [
    "    chmod 644 ./*.apk 2>/dev/null",
    "    return 0",
    "}",
    "if unpack_cursors; then",
    '    ui_print "- %d pen cursor shapes unpacked"' % len(apks),
    "    install_cursor_active",
    "else",
    '    ui_print "! no pen cursor shapes: the dot will be the stock AOSP one"',
    "fi",
]
target.write_text(target.read_text() + "\n".join(lines) + "\n")
print("    cursors: %d overlays embedded in customize.sh" % len(apks))
PYEMBED
else
    echo "    cursors: none (no Android SDK here; CI embeds them)"
fi

# The release job repacks a fixed file list from the artifacts, and customize.sh is
# on that list, so in CI the payload has to live in the tracked file itself or
# releases would ship without the cursor themes. The runner's tree is disposable;
# locally the tree stays clean.
if [ -n "${CI:-}" ] && [ -f build/cursor-apks/../stage/customize.sh ]; then
    cp -f "$STAGE/customize.sh" customize.sh
    echo "    customize.sh updated in the working tree (CI: releases repack from it)"
fi

MEMBERS="module.prop service.sh action.sh uninstall.sh customize.sh config bin"
[ -f "$STAGE/app/opensung-manager.apk" ] && MEMBERS="$MEMBERS app"

HERE=$(pwd)
if command -v zip >/dev/null 2>&1; then
    ( cd "$STAGE" && zip -q -r "$HERE/$ZIP" $MEMBERS )
else
    python3 - "$ZIP" "$STAGE" $MEMBERS <<'PYZIP'
import os
import sys
import zipfile

out, stage, members = sys.argv[1], sys.argv[2], sys.argv[3:]
files = []
for member in members:
    path = os.path.join(stage, member)
    if os.path.isfile(path):
        files.append(member)
    else:
        for root, _dirs, names in os.walk(path):
            for name in names:
                files.append(os.path.relpath(os.path.join(root, name), stage))
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for name in files:
        st = os.stat(os.path.join(stage, name))
        info = zipfile.ZipInfo(name)
        info.external_attr = (st.st_mode & 0xFFFF) << 16
        info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, open(os.path.join(stage, name), "rb").read())
PYZIP
fi
echo "    $(wc -c < "$ZIP") bytes: $(ls -l "$ZIP" | tr -s ' ' | cut -d' ' -f9)"

# What ships is what the zip holds, not what the staging directory held, so the check
# runs on the packed file: every embedded cursor overlay must decode back to a static
# APK, and the installer must still write it to system/product/overlay.
VERIFY_OUT=$(python3 tools/verify_zip.py "$ZIP" "$CURSOR_APKS" 2>&1) || {
    printf '%s\n' "$VERIFY_OUT"
    rm -f "$ZIP"
    # the reason has to reach the run annotations: runner logs are not always
    # downloadable, and "verification failed" alone does not say what to fix
    REASON=$(printf '%s\n' "$VERIFY_OUT" | tr '\n' ' ' | cut -c1-600)
    echo "::error::the packed module failed verification: $REASON"
    exit 1
}
printf '%s\n' "$VERIFY_OUT"
