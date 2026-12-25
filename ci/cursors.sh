#!/bin/sh
# Build the pen-cursor resource overlays.
#
# Each one is a tiny APK with no code: a resource overlay on the `android` package
# that replaces the framework's pointer_spot_hover bitmap (and makes
# pointer_spot_touch transparent). That is the only way to change the hover dot,
# because inputflinger draws it from framework resources, not through any app.
#
# Needs the Android SDK build-tools (aapt2, zipalign, apksigner). Ubuntu runners
# and any machine with the SDK have them; on a machine without an SDK this script
# says so and the module is built without cursor themes, which is not fatal (the
# stock AOSP dot still appears).
set -eu
cd "$(dirname "$0")/.."

OUT=build/cursors
APKS=build/cursor-apks
rm -rf "$APKS"
mkdir -p "$APKS"

[ -d "$OUT" ] || { echo "cursors: no sources (run tools/make_cursors.py)"; exit 0; }

SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}
BT=$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)
PLATFORM=$(ls -d "$SDK"/platforms/android-* 2>/dev/null | sort -V | tail -1 || true)
JAR="$PLATFORM/android.jar"

if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ] || [ ! -f "$JAR" ]; then
    echo "cursors: no Android SDK (aapt2 / android.jar) at $SDK"
    if [ -n "${CI:-}" ]; then
        # a CI build must ship the cursor themes: silently dropping them would
        # produce a module whose cursor settings do nothing
        echo "cursors: FAILED - the SDK is required in CI"
        exit 1
    fi
    echo "cursors: skipped, this module will use the stock AOSP dot"
    exit 0
fi
echo "cursors: $(basename "$BT"), $(basename "$PLATFORM")"

KS=build/cursors.keystore
if [ ! -f "$KS" ] && command -v keytool >/dev/null 2>&1; then
    keytool -genkeypair -keystore "$KS" -alias cursor -keyalg RSA -keysize 2048 \
        -validity 10000 -storepass opensung -keypass opensung \
        -dname "CN=opensung cursor overlay" >/dev/null 2>&1 || true
fi
SIGN=""
if [ -f "$KS" ] && [ -x "$BT/apksigner" ]; then SIGN=$BT/apksigner; fi

count=0
for dir in "$OUT"/OpensungCursor-*; do
    [ -d "$dir" ] || continue
    base=$(basename "$dir")      # OpensungCursor-dot-m.apk (the name the installer uses)
    stem=${base%.apk}
    compiled="$APKS/$stem.compiled.zip"
    unsigned="$APKS/$stem.unsigned.apk"
    aligned="$APKS/$stem.aligned.apk"
    "$BT/aapt2" compile --dir "$dir/res" -o "$compiled"
    "$BT/aapt2" link -o "$unsigned" \
        -I "$JAR" \
        --manifest "$dir/AndroidManifest.xml" \
        "$compiled"
    if [ -n "$SIGN" ]; then
        "$BT/zipalign" -p -f 4 "$unsigned" "$aligned"
        "$SIGN" sign --ks "$KS" --ks-pass pass:opensung --key-pass pass:opensung \
            --ks-key-alias cursor --out "$APKS/$base" "$aligned"
    else
        # unsigned overlays still parse on some ROMs, and Android's own test
        # overlays are signed with a throwaway key, so warn rather than fail
        echo "cursors: WARNING no keystore/apksigner - $base will be unsigned"
        cp "$unsigned" "$APKS/$base"
    fi
    rm -f "$compiled" "$unsigned" "$aligned"
    count=$((count + 1))
done
echo "cursors: $count overlays, $(du -sk "$APKS" | cut -f1) KB total"
