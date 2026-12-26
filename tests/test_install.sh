#!/bin/sh
# Exercises the installer's pen cursor choice without a device.
#
# The colour is picked with the volume keys while the module flashes, and defaults to
# the tablet's theme after 30 seconds - which is exactly the kind of code that is
# never tested on the device until it silently installs the wrong overlay. So: take
# the *packaged* customize.sh out of the built zip, stub the Android commands it
# talks to, and check which APK ends up in system/product/overlay.
#
# Usage: tests/test_install.sh [module.zip]     (default: the newest opensung-*.zip)

# no `set -u`: the installer expects the variables Magisk provides, and it is not this
# test's business to make it defensive about them

ROOT=$(cd "$(dirname "$0")/.." && pwd)
ZIP=${1:-$(ls -t "$ROOT"/opensung-*.zip 2>/dev/null | head -1)}
[ -f "$ZIP" ] || { echo "install test: no module zip to test - run build.sh first"; exit 1; }

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
python3 - "$ZIP" "$WORK/customize.sh" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    open(sys.argv[2], 'wb').write(z.read('customize.sh'))
PY

failures=0
fail() {
    echo "install test: FAILED - $1"
    failures=$((failures + 1))
}

# one scenario: key press (10 vol+, 11 vol-, 124 timeout) and ui_night_mode, then the
# variant that must end up installed
scenario() {
    KEY=$1
    NIGHT=$2
    EXPECT=$3
    MOD=$WORK/mod
    rm -rf "$MOD"
    mkdir -p "$MOD"

    # the variables Magisk sets before it sources customize.sh
    # shellcheck disable=SC2034  # read by the sourced installer
    MODPATH=$MOD
    MODULE_VERSION=test
    API=36
    ARCH=arm64
    ui_print() { :; }
    set_perm() { :; }
    getprop() { echo arm64-v8a; }
    timeout() { return "$KEY"; }
    settings() {
        # `settings get secure ui_night_mode` answers the theme, `settings put` succeeds
        if [ "$1" = "get" ] && [ "$3" = "ui_night_mode" ]; then
            [ "$NIGHT" = "none" ] || echo "$NIGHT"
            return 0
        fi
        return 0
    }
    cmd() { [ "$NIGHT" = "cmd-yes" ] && echo "Night mode: yes"; return 0; }
    pm() { return 1; }
    appops() { return 0; }
    # shellcheck disable=SC1091  # the installer under test
    . "$WORK/customize.sh" >/dev/null 2>&1

    ACTIVE=$MOD/system/product/overlay/OpensungCursor.apk
    if [ ! -f "$ACTIVE" ]; then
        fail "key=$KEY night=$NIGHT: no overlay was installed"
        return
    fi
    case $EXPECT in
        light) SOURCE=$ROOT/vendor/spencursoroverlay/LightCursor.apk ;;
        *) SOURCE=$ROOT/vendor/spencursoroverlay/DarkCursor.apk ;;
    esac
    if ! cmp -s "$ACTIVE" "$SOURCE"; then
        fail "key=$KEY night=$NIGHT: expected the $EXPECT overlay, got something else"
    fi
    RECORDED=$(cat "$MOD/cursor/active" 2>/dev/null)
    [ "$RECORDED" = "$EXPECT" ] || fail "key=$KEY night=$NIGHT: recorded '$RECORDED', wanted $EXPECT"
    MODE=$(stat -c %a "$ACTIVE" 2>/dev/null)
    [ "$MODE" = "644" ] || fail "key=$KEY night=$NIGHT: overlay mode $MODE, wanted 644"
    [ -f "$MOD/system/usr/idc/sec_e-pen.idc" ] || fail "key=$KEY night=$NIGHT: no pen input file"
}

scenario 10 2 light      # Vol+         -> light, whatever the theme
scenario 11 1 dark       # Vol-         -> dark
scenario 124 1 light     # no key press -> the tablet is light
scenario 124 2 dark      # no key press -> the tablet is dark
scenario 124 none dark   # theme unreadable -> dark, never a coin toss

if [ "$failures" -ne 0 ]; then
    echo "install test: $failures failure(s)"
    exit 1
fi
echo "install test: ok (5 scenarios: volume keys, theme default, permissions)"
