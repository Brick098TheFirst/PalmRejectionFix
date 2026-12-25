#!/system/bin/sh
# Magisk installer hook: runs while the module is being installed.
#
# Two jobs:
#   1. migrate an existing Palm Rejection Fix install to opensung, so the user
#      config and the daemon state survive the rename;
#   2. install the companion app (opensung manager) and give it the two grants
#      it needs, so there is no first-run permission dance.
#
# This runs as root inside the Magisk installer, with $MODPATH pointing at the
# module being installed.

OLD_MODULE=/data/adb/modules/palmrejectionfix
OLD_STATE=/data/adb/palmguard
STATE=/data/adb/opensung
APK_NAME=opensung-manager.apk

ui_print "- opensung ${MODULE_VERSION}"

# --- 1. migrate the old module ------------------------------------------------
if [ -d "$OLD_STATE" ] || [ -d "$OLD_MODULE" ]; then
    ui_print "- migrating an existing Palm Rejection Fix install"
    if [ -f "$OLD_STATE/palmguard.pid" ]; then
        kill "$(cat "$OLD_STATE/palmguard.pid" 2>/dev/null)" 2>/dev/null
        # the daemon releases the touch devices when it exits
        sleep 1
    fi
    mkdir -p "$STATE"
    # keep the user's configuration as it is; it is read-only to the installer
    if [ -f "$OLD_STATE/config.conf" ] && [ ! -f "$STATE/config.conf" ]; then
        cp -f "$OLD_STATE/config.conf" "$STATE/config.conf"
        ui_print "- kept your configuration and settings"
    fi
    rm -rf "$OLD_STATE"
    # the old module must be gone from /data/adb/modules, otherwise two daemons
    # would fight over the same input devices on the next boot
    if [ -d "$OLD_MODULE" ]; then
        rm -rf "$OLD_MODULE"
        ui_print "- removed the old palmrejectionfix module (its config was kept)"
    fi
fi

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null
if [ ! -f "$STATE/config.conf" ]; then
    cp -f "$MODPATH/config/default.conf" "$STATE/config.conf" 2>/dev/null
fi

# --- 2. the companion app -----------------------------------------------------
# It ships inside the module as an APK. Magisk cannot install packages itself,
# so the APK is left in the module directory and service.sh installs it on the
# first boot; doing it there (instead of here) means the package manager is
# already up and the app can be granted its permissions straight away.
if [ -f "$MODPATH/app/$APK_NAME" ]; then
    chmod 644 "$MODPATH/app/$APK_NAME" 2>/dev/null
    ui_print "- opensung manager will be installed on the first boot"
else
    ui_print "- no companion app in this build: palm rejection only"
fi

# --- 3. sanity check on the daemon binary -------------------------------------
case "$(getprop ro.product.cpu.abi)" in
    arm64*) ABI=arm64-v8a ;;
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=arm64-v8a ;;
esac
if [ ! -f "$MODPATH/bin/$ABI/opensungd" ]; then
    ui_print "! this build has no daemon for ABI $ABI"
fi

ui_print "- done, reboot to activate"
