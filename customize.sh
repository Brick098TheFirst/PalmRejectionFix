#!/system/bin/sh
# Magisk installer hook: runs while the module is being installed.
#
# Four jobs:
#   1. migrate an existing Palm Rejection Fix install to opensung, so the user
#      config and the daemon state survive the rename;
#   2. install the companion app (opensung manager) and give it the grants it
#      needs, so there is no first-run permission dance;
#   3. declare the S Pen as a touchscreen, which is what makes the ROM draw a
#      hover dot at all instead of the desktop mouse arrow;
#   4. switch Show touches on, which the hover dot is gated on, and unpack the
#      pen-cursor resource overlays build.sh embeds at the end of this file.
#
# This runs as root inside the Magisk installer, with $MODPATH pointing at the
# module being installed.

OLD_MODULE=/data/adb/modules/palmrejectionfix
OLD_STATE=/data/adb/palmguard
STATE=/data/adb/opensung
APK_NAME=opensung-manager.apk
APP_PKG=dev.brick.opensung

installed() { pm list packages 2>/dev/null | grep -qx "package:$APP_PKG"; }

# Install the app from here, while the module is being flashed, and not at boot:
# the installer already runs as root with the package manager up, so this is the
# one moment where the install reliably works. `-g` grants every runtime
# permission up front (notifications included) and the two app-ops below are what
# the overlay actually needs, so the user is never shown a permission dialog.
#
# The APK is copied to /data/local/tmp first: installing straight out of /data/adb
# fails on ROMs where pm refuses a package whose SELinux label it does not expect.
install_app() {
    SRC="$MODPATH/app/$APK_NAME"
    [ -f "$SRC" ] || return 1
    TMP=/data/local/tmp/$APK_NAME
    cp -f "$SRC" "$TMP" 2>/dev/null || return 1
    chmod 644 "$TMP" 2>/dev/null
    pm install -r -g "$TMP" >/dev/null 2>&1
    if ! installed; then
        # a build signed with a different key cannot update in place; the app keeps
        # nothing of value in its own storage (settings live in /data/adb/opensung)
        pm uninstall "$APP_PKG" >/dev/null 2>&1
        pm install -r -g "$TMP" >/dev/null 2>&1
    fi
    rm -f "$TMP"
    installed
}

ui_print "- Opensung ${MODULE_VERSION}"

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
if [ -f "$MODPATH/app/$APK_NAME" ]; then
    chmod 644 "$MODPATH/app/$APK_NAME" 2>/dev/null
    ui_print "- installing Opensung"
    if install_app; then
        # the three things the app needs, granted by root: draw over apps, keep the
        # overlay service alive, and see which app is in front for the exceptions
        appops set "$APP_PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
        appops set "$APP_PKG" START_FOREGROUND allow 2>/dev/null
        appops set "$APP_PKG" GET_USAGE_STATS allow 2>/dev/null
        ui_print "- Opensung installed, permissions granted by root (no prompts)"
    else
        ui_print "! the app could not be installed from here"
        ui_print "  service.sh retries at boot, or use the module's Action button"
    fi
else
    ui_print "- no companion app in this build: palm rejection only"
fi

# --- 3. the pen has to be a touchscreen, not a mouse --------------------------
#
# On AOSP the hover dot comes from inputflinger (PointerChoreographer), which only
# does anything for a stylus event. A pen that the ROM classifies as an external
# pointer gets a desktop arrow instead, so the device has to be declared as a
# touchscreen in an input device configuration file. The file is named after the
# device, so the names are read from the kernel rather than assumed.
install_pen_idc() {
    IDC_DIR="$MODPATH/system/usr/idc"
    mkdir -p "$IDC_DIR" 2>/dev/null || return 1
    NAMES=/data/local/tmp/opensung.idc.names
    awk -F'"' '/^N: Name=/ {print $2}' /proc/bus/input/devices >"$NAMES" 2>/dev/null
    COUNT=0
    while IFS= read -r NAME; do
        [ -n "$NAME" ] || continue
        LOWER=$(printf '%s' "$NAME" | tr 'A-Z' 'a-z')
        case "$LOWER" in
            *pen*|*stylus*|*wacom*|*digitizer*) ;;
            *) continue ;;
        esac
        SAFE=$(printf '%s' "$NAME" | tr ' /' '__')
        {
            echo "# Opensung: the S Pen is a stylus, not a mouse."
            echo "# As an external pointer the ROM draws the desktop arrow, and the"
            echo "# hover dot (PointerIcon TYPE_SPOT_HOVER) never appears."
            echo "touch.orientationAware = 1"
            echo "touch.deviceType = touchScreen"
        } > "$IDC_DIR/$SAFE.idc"
        COUNT=$((COUNT + 1))
    done < "$NAMES"
    rm -f "$NAMES"
    if [ "$COUNT" -eq 0 ]; then
        # the name every Samsung kernel uses; harmless on a device that has none
        printf 'touch.orientationAware = 1\ntouch.deviceType = touchScreen\n' \
            > "$IDC_DIR/sec_e-pen.idc"
        ui_print "- pen input file written for sec_e-pen (no pen device seen at install time)"
    else
        ui_print "- $COUNT pen input file(s) written: the S Pen is now a stylus, not a mouse"
    fi
}

install_pen_idc

# The hover dot is gated on Show touches: inputflinger uses
#   mShowTouches ? TYPE_SPOT_HOVER : TYPE_NOT_SPECIFIED
# The cursor overlay makes the matching finger dot transparent, so this gives the
# pen dot without painting a dot under every finger.
if settings put system show_touches 1 2>/dev/null; then
    ui_print "- Show touches on (the pen hover dot needs it, finger dots are hidden)"
else
    ui_print "! could not enable Show touches - the pen dot will not appear"
fi

# --- 4. the pen cursor overlay ------------------------------------------------
#
# The hover dot's shape is a framework resource, so it can only be replaced by a
# resource overlay on the `android` package (build.sh embeds one APK per shape and
# size at the end of this file). Two details decide whether it works at all:
#
#   * it must be STATIC. An overlay in a read-only partition that targets `android`
#     is immutable, so a non-static one can never be enabled at runtime.
#   * it must live in /system/product/overlay, not /system/overlay.
#
# Only one is installed; the rest stay in $MODPATH/cursor so the app can swap them
# and ask for a reboot.
install_cursor_active() {
    STORE="$MODPATH/cursor"
    ACTIVE="$MODPATH/system/product/overlay/OpensungCursor.apk"
    mkdir -p "${ACTIVE%/*}" 2>/dev/null || return 1
    CHOICE=dot-m
    [ -f "$STORE/choice" ] && CHOICE=$(cat "$STORE/choice" 2>/dev/null)
    SRC="$STORE/OpensungCursor-$CHOICE.apk"
    [ -f "$SRC" ] || SRC="$STORE/OpensungCursor-dot-m.apk"
    [ -f "$SRC" ] || SRC=$(ls "$STORE"/OpensungCursor-*.apk 2>/dev/null | head -1)
    if [ ! -f "$SRC" ]; then
        ui_print "! no cursor theme to install: the dot will be the stock AOSP one"
        return 1
    fi
    cp -f "$SRC" "$ACTIVE" || return 1
    set_perm 0 0 0644 "$ACTIVE"
    ui_print "- pen cursor: $(basename "$SRC" .apk)"
}

# --- 5. sanity check on the daemon binary -------------------------------------
case "$(getprop ro.product.cpu.abi)" in
    arm64*) ABI=arm64-v8a ;;
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=arm64-v8a ;;
esac
if [ ! -f "$MODPATH/bin/$ABI/opensungd" ]; then
    ui_print "! this build has no daemon for ABI $ABI"
fi

ui_print "- done, reboot to activate"
