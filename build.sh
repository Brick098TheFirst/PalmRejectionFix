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

echo "==> icons"
# An icon can be perfectly valid XML and draw nothing at all: Material Symbols draws
# at negative y (its box is "0 -960 960 960") and a <vector> has no viewBox origin, so
# paths copied across without the translate land outside the canvas. That shipped once
# - every glyph invisible, build green - so the geometry is checked here.
python3 tools/check_icons.py manager/src/main/res/drawable || {
    echo "::error::an icon draws outside its canvas"
    exit 1
}

echo "==> pen cursor overlays"
# The pen cursor is a resource overlay on the framework, and an overlay only works if
# its resource ids were compiled against the *framework's* resources - linking against
# a plain android.jar produces ids that match nothing and the overlay does nothing at
# all, silently. So the two overlays are vendored as built APKs from
# Kruger0/SPenCursorOverlay (MIT, see vendor/spencursoroverlay/NOTICE.md) and this
# build ships them unchanged. They travel inside the *packaged* customize.sh as
# base64, because a module zip may only contain the files the release job knows how
# to repack, and customize.sh is one of them.
echo "==> config keys"
# A key the daemon does not know is ignored in silence, so a switch in the app would
# simply do nothing. The keys the manager reads and writes have to exist in
# config/default.conf, which is what the daemon's parser is written against.
python3 tools/check_config_keys.py || {
    echo "::error::the app writes a config key the daemon does not have"
    exit 1
}

CURSOR_DIR=vendor/spencursoroverlay
CURSOR_APKS=$(ls "$CURSOR_DIR"/*.apk 2>/dev/null | wc -l | tr -d ' ')

# A build without the cursor overlays installs a manager whose only pen cursor is the
# system one, which is exactly the failure this whole change is about - so in CI that
# is an error, not a warning. It has happened before: the overlay directories were
# renamed and the build loop kept matching the old glob, silently producing none.
if [ "$CURSOR_APKS" -ne 2 ]; then
    echo "::error::expected the two vendored cursor overlays, found $CURSOR_APKS" \
        "in $CURSOR_DIR - the module would install a stock AOSP dot"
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
    python3 - "$STAGE/customize.sh" "$CURSOR_DIR" <<'PYEMBED'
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
    "# The overlays are vendored, prebuilt APKs (Kruger0/SPenCursorOverlay, MIT):",
    "# they have to be linked against the framework's own resources or their ids",
    "# match nothing, which is not something this build can do.",
    "# They travel here as base64 because the release job repacks a fixed file list",
    "# that only contains what this unpacker writes.",
    "unpack_cursors() {",
    '    DIR="$MODPATH/cursor"',
    '    mkdir -p "$DIR" || return 1',
    '    command -v base64 >/dev/null 2>&1 || return 1',
    '    cd "$DIR" || return 1',
]
def target_name(apk):
    """dark.apk / light.apk - what customize.sh asks for by variant."""
    lower = apk.name.lower()
    for variant in ("dark", "light"):
        if variant in lower:
            return variant + ".apk"
    raise SystemExit("unexpected cursor overlay: " + apk.name)


for apk in apks:
    blob = base64.b64encode(apk.read_bytes()).decode()
    lines.append("    base64 -d > '%s' <<'CURSOR_APK_EOF'" % target_name(apk))
    lines += [blob[i:i + 76] for i in range(0, len(blob), 76)]
    lines.append("CURSOR_APK_EOF")
lines += [
    "    chmod 644 ./*.apk 2>/dev/null",
    "    return 0",
    "}",
    "if unpack_cursors; then",
    '    ui_print "- %d pen cursor overlays unpacked (dark, light)"' % len(apks),
    "    install_cursor_active",
    "else",
    '    ui_print "! no pen cursor overlays: the dot will be the stock AOSP one"',
    "fi",
]
target.write_text(target.read_text() + "\n".join(lines) + "\n")
print("    cursors: %d overlays embedded in customize.sh" % len(apks))
PYEMBED
else
    echo "    cursors: none ($CURSOR_DIR is empty)"
fi

# The release job repacks a fixed file list from the artifacts, and customize.sh is
# on that list, so in CI the payload has to live in the tracked file itself or
# releases would ship without the cursor themes. The runner's tree is disposable;
# locally the tree stays clean.
if [ -n "${CI:-}" ] && [ -f "$STAGE/customize.sh" ]; then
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
# The cursor colour is chosen by the installer with the volume keys and a theme
# default; that logic is only exercised on a device unless it is exercised here.
if ! sh tests/test_install.sh "$ZIP"; then
    rm -f "$ZIP"
    echo "::error::the installer chose the wrong pen cursor"
    exit 1
fi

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
