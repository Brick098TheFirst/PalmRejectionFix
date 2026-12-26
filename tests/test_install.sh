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
    # the packaged module carries the manager app inside it; a placeholder is enough
    # for the installer's code paths (it never looks at the APK itself)
    mkdir -p "$MOD/app" "$WORK/tmp"
    : > "$MOD/app/opensung-manager.apk"
    LOCAL_TMP=$WORK/tmp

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
    appops() { return 0; }
    am() { return 0; }
    dumpsys() { return 0; }

    # PM_OK=1 pretends the manager app is installed, which is what unlock the
    # root-grant path in the installer
    pm() {
        case "$1" in
            list)
                [ "${PM_OK:-0}" = 1 ] || return 0
                # `pm list packages` is asked both ways: the installer's own check
                # wants the bare line, the uid lookup wants -U
                case " $* " in
                    *" -U "*) echo "package:com.smileyface.opensung uid:10123" ;;
                    *) echo "package:com.smileyface.opensung" ;;
                esac
                return 0
                ;;
            install) [ "${PM_OK:-0}" = 1 ] && return 0 || return 1 ;;
        esac
        return 0
    }
    # the superuser policy write: recorded, never executed
    magisk() { echo "$*" >> "$WORK/magisk.txt"; return 0; }
    # a Magisk device by default; MAGISK_DATA=/nonexistent pretends there is none
    MAGISK_DATA=${MAGISK_DATA:-$WORK/magisk}
    mkdir -p "$MAGISK_DATA" 2>/dev/null || true
    : > "$WORK/magisk.txt"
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

# Without the policy write the app shows a superuser prompt on its first root call,
# and the hover service - which cannot do anything without root - hangs on it. So the
# installer has to write it, for the uid the package manager actually assigned.
PM_OK=1 scenario 124 2 dark
if ! grep -q "INSERT INTO policies" "$WORK/magisk.txt" 2>/dev/null; then
    fail "no superuser policy was written for the app"
else
    grep -q "10123" "$WORK/magisk.txt" || fail "the policy uses the wrong uid"
    grep -q "DELETE FROM policies WHERE uid=10123" "$WORK/magisk.txt" \
        || fail "an existing policy is not replaced first"
    grep -q "VALUES (10123, NULL, 2, 0, 1, 0)" "$WORK/magisk.txt" \
        || fail "the policy is not an allow-forever rule"
fi
# and it must not be attempted on a device without Magisk
rm -f "$WORK/magisk.txt"
MAGISK_DATA=/nonexistent PM_OK=1 scenario 124 2 dark
[ -s "$WORK/magisk.txt" ] && fail "the policy was written on a device with no Magisk"

if [ "$failures" -ne 0 ]; then
    echo "install test: $failures failure(s)"
    exit 1
fi
echo "install test: ok (cursor choice, theme default, permissions, superuser policy)"
