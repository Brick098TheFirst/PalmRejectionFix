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
#   4. switch Show touches on, which the hover dot is gated on, then ask which pen
#      cursor to install (dark or light, defaulting to the device's theme) and put
#      that one overlay in system/product/overlay. The overlays themselves are
#      appended to this file by build.sh.
#
# This runs as root inside the Magisk installer, with $MODPATH pointing at the
# module being installed.

OLD_MODULE=/data/adb/modules/palmrejectionfix
OLD_STATE=/data/adb/palmguard
STATE=/data/adb/opensung
APK_NAME=opensung-manager.apk
APP_PKG=com.smileyface.opensung
# what the app used to be called, before 2.7.0
OLD_PKG=dev.brick.opensung
# root can always write here on a device; overridable so the installer can be run
# against a fake module tree in a test
LOCAL_TMP=${LOCAL_TMP:-/data/local/tmp}

installed() { pm list packages 2>/dev/null | grep -qx "package:$APP_PKG"; }

# The screenshot action asks SystemUI for the normal screenshot (flash, thumbnail,
# editor), which only an accessibility service may do. The module enables ours through
# root, appending to whatever the user already has, so no settings dialog ever appears.
enable_screenshot_service() {
    SVC=com.smileyface.opensung/dev.brick.opensung.core.ScreenshotA11yService
    CUR=$(settings get secure enabled_accessibility_services 2>/dev/null)
    [ "$CUR" = "null" ] && CUR=
    case ":$CUR:" in
        *":$SVC:"*) ;;
        *)
            if [ -z "$CUR" ]; then
                settings put secure enabled_accessibility_services "$SVC" 2>/dev/null
            else
                settings put secure enabled_accessibility_services "$CUR:$SVC" 2>/dev/null
            fi
            ;;
    esac
    settings put secure accessibility_enabled 1 2>/dev/null
}

# 2.6 and earlier pointed the daemon at the old app id. The rest of config.conf is the
# user's and stays exactly as it is; only this one value is rewritten.
migrate_app_package() {
    [ -f "$STATE/config.conf" ] || return 0
    sed -i 's/^\([[:space:]]*app_package[[:space:]]*=[[:space:]]*\)dev\.brick\.opensung[[:space:]]*$/\1com.smileyface.opensung/' \
        "$STATE/config.conf" 2>/dev/null
    return 0
}

app_version() {
    dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1 | cut -d' ' -f1
}

# Install the app from here, while the module is being flashed, and not at boot:
# the installer already runs as root with the package manager up, so this is the
# one moment where the install reliably works. `-g` grants every runtime
# permission up front (notifications included) and the two app-ops below are what
# the overlay actually needs, so the user is never shown a permission dialog.
#
# The APK is copied to /data/local/tmp first: installing straight out of /data/adb
# fails on ROMs where pm refuses a package whose SELinux label it does not expect.
# Installing the app must *update* it, not require the user to uninstall it first.
#
# Two things get in the way. A running app cannot be replaced when the new build is
# signed with another key (every CI build is, without a keystore secret), so the running
# copy has to be stopped and removed; and `pm install` can succeed while the package
# manager keeps the old versionCode, which looks exactly like "the flash did nothing".
# So: try, verify against the versionCode this module was built with, and only then
# declare success.
install_app() {
    SRC="$MODPATH/app/$APK_NAME"
    [ -f "$SRC" ] || return 1
    TMP=$LOCAL_TMP/$APK_NAME
    cp -f "$SRC" "$TMP" 2>/dev/null || return 1
    chmod 644 "$TMP" 2>/dev/null

    migrate_app_package
    WANT=$(sed -n 's/^versionCode=//p' "$MODPATH/module.prop" 2>/dev/null | head -1)
    am force-stop "$APP_PKG" >/dev/null 2>&1
    pm install -r -g "$TMP" >/dev/null 2>&1

    GOT=$(app_version)
    if [ -z "$GOT" ] || { [ -n "$WANT" ] && [ "$GOT" != "$WANT" ]; }; then
        # a build signed with a different key cannot update in place; the app keeps
        # nothing of value in its own storage (settings live in /data/adb/opensung)
        pm uninstall "$APP_PKG" >/dev/null 2>&1
        pm install -r -g "$TMP" >/dev/null 2>&1
        GOT=$(app_version)
    fi
    rm -f "$TMP"

    installed || return 1
    if [ -n "$WANT" ] && [ "$GOT" != "$WANT" ]; then
        ui_print "! the app on the tablet reports versionCode ${GOT:-?}, this module built $WANT"
        ui_print "  (install it from app/opensung-manager.apk, or press Action in Magisk)"
    fi
    enable_screenshot_service

    # The app changed its package id in 2.7.0. Leaving the old one behind means two
    # icons, two hover services and a dead one still holding the overlay grant, so it
    # goes - its settings were never in its own storage.
    if pm list packages 2>/dev/null | grep -qx "package:$OLD_PKG"; then
        am force-stop "$OLD_PKG" >/dev/null 2>&1
        pm uninstall "$OLD_PKG" >/dev/null 2>&1
        ui_print "- removed the old $OLD_PKG (renamed to $APP_PKG)"
    fi
    return 0
}

# --- root for the app ---------------------------------------------------------
#
# Magisk keeps its superuser policy in a sqlite database, and the app is part of this
# module: the user granted it root by flashing the module, so asking again with a
# prompt on first launch is noise. Writing the policy for the app's uid means the
# app's `su` calls simply work - and a prompt that nobody answers can no longer hang
# the hover service at boot.
#
# The uid is read from the package manager rather than assumed: it is assigned at
# install time and differs on every device.
MAGISK_DATA=${MAGISK_DATA:-/data/adb/magisk}

# Optional companion apps that also receive root policy: the universal
# Opensung Launcher (com.opensung.launcher) hides the Android tablet taskbar.
EXTRA_PACKAGES="com.opensung.launcher com.opensung.launcher.debug"

app_uid() {
    pm list packages -U 2>/dev/null \
        | awk -v p="package:$1" '$1 == p { for (i = 1; i <= NF; i++) if ($i ~ /^uid:/) { sub("uid:", "", $i); print $i; exit } }'
}

grant_root() {
    [ -d "$MAGISK_DATA" ] || return 1
    # the installer and late_start do not always have /data/adb/magisk on PATH
    MAGISK_BIN=$(command -v magisk 2>/dev/null)
    if [ -z "$MAGISK_BIN" ]; then
        for CANDIDATE in /data/adb/magisk/magisk64 /data/adb/magisk/magisk32 /data/adb/magisk/magisk; do
            [ -x "$CANDIDATE" ] && { MAGISK_BIN=$CANDIDATE; break; }
        done
    fi
    [ -n "$MAGISK_BIN" ] || return 1
    GRANTED=0
    for PKG in "$APP_PKG" $EXTRA_PACKAGES; do
        APP_UID=$(app_uid "$PKG")
        if [ -z "$APP_UID" ]; then
            APP_UID=$(dumpsys package "$PKG" 2>/dev/null | sed -n 's/.*userId=\([0-9]*\).*/\1/p' | head -1)
        fi
        [ -n "$APP_UID" ] || continue
        # policy 2 = allow, until 0 = no expiry, logging on, toast off: the apps make
        # dozens of root calls and the user should not see a notice for each one
        "$MAGISK_BIN" --sqlite "DELETE FROM policies WHERE uid=$APP_UID; INSERT INTO policies (uid, process, policy, until, logging, notification) VALUES ($APP_UID, NULL, 2, 0, 1, 0);" >/dev/null 2>&1 && GRANTED=1
    done
    [ "$GRANTED" = "1" ]
}

# Hide the Android tablet taskbar by default (Android 12L+ / LineageOS).
# Uses standard AOSP/Lineage keys; safe no-op on ROMs without them.
disable_taskbar() {
    settings put secure taskbar_enabled 0 2>/dev/null
    settings put global taskbar_enabled 0 2>/dev/null
    settings put secure taskbar_show_apps_in_app 0 2>/dev/null
    settings put global taskbar_show_apps_in_app 0 2>/dev/null
    C=/system/bin/content
    if $C query --uri content://lineagesettings/system --projection name \
        --where "name='enable_taskbar'" 2>/dev/null | grep -q enable_taskbar; then
        $C update --uri content://lineagesettings/system --bind value:s:0 \
            --where "name='enable_taskbar'" >/dev/null 2>&1
    else
        $C insert --uri content://lineagesettings/system --bind name:s:enable_taskbar \
            --bind value:s:0 >/dev/null 2>&1
    fi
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
disable_taskbar
ui_print "- Android tablet taskbar hidden by default"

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
        if grant_root; then
            ui_print "- Opensung installed, permissions and root granted by the module"
        else
            ui_print "- Opensung installed, permissions granted by root"
            ui_print "  (root access will need one prompt - no Magisk database to write)"
        fi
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
    NAMES=$LOCAL_TMP/opensung.idc.names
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
# The hover dot is a framework resource, so the only thing that can replace it is a
# resource overlay on the `android` package. Both overlays (dark and light) are
# prebuilt APKs vendored from Kruger0/SPenCursorOverlay (MIT); build.sh appends them
# to this file at the end as base64, because they have to be linked against the
# framework's own resources and nothing on the device can do that.
#
# Two details decide whether an overlay works at all:
#
#   * it must be STATIC. An overlay in a read-only partition that targets `android`
#     is immutable, so a non-static one can never be enabled at runtime.
#   * it must live in /system/product/overlay, not /system/overlay.
#
# The colour is chosen here, at install, with the volume keys - there is nothing
# about it in the app. A static overlay cannot be swapped while the system is
# running, so a settings screen could only offer a reboot and pretend; a reinstall is
# the honest way to change it.

# 1 or 2 in ui_night_mode means light or dark; some ROMs only answer `cmd uimode night`
system_is_dark() {
    MODE=$(settings get secure ui_night_mode 2>/dev/null)
    case "$MODE" in
        2) return 0 ;;
        1) return 1 ;;
    esac
    case "$(cmd uimode night 2>/dev/null)" in
        *yes*) return 0 ;;
        *no*) return 1 ;;
    esac
    return 0
}

# Vol+ = light, Vol- = dark, for 30 seconds. The keys are read with getevent, which
# only reports them to root - the installer is root, the screen is still up.
choose_cursor_variant() {
    if system_is_dark; then
        DEFAULT=dark
        THEME="dark"
    else
        DEFAULT=light
        THEME="light"
    fi
    ui_print " "
    ui_print "  --- Pen cursor ---"
    ui_print "  Vol+  light cursor (dark ink, for a white page)"
    ui_print "  Vol-  dark cursor (bright dot, for a dark page)"
    ui_print " "
    ui_print "  Your tablet's theme is $THEME, which is the default."
    ui_print "  Waiting 30s for a key press..."
    ui_print " "
    timeout 30s sh -c '
        while true; do
            SEL=$(/system/bin/getevent -lqc 1 2>/dev/null)
            case "$SEL" in
                *KEY_VOLUMEUP*) exit 10 ;;
                *KEY_VOLUMEDOWN*) exit 11 ;;
            esac
        done
    '
    case "$?" in
        10) CURSOR_VARIANT=light ; ui_print "- pen cursor: light (chosen)" ;;
        11) CURSOR_VARIANT=dark ; ui_print "- pen cursor: dark (chosen)" ;;
        *)  CURSOR_VARIANT=$DEFAULT
            ui_print "- pen cursor: $DEFAULT (no key pressed, following your theme)" ;;
    esac
}

install_cursor_active() {
    STORE="$MODPATH/cursor"
    ACTIVE="$MODPATH/system/product/overlay/OpensungCursor.apk"
    mkdir -p "${ACTIVE%/*}" 2>/dev/null || return 1
    choose_cursor_variant
    SRC="$STORE/$CURSOR_VARIANT.apk"
    if [ ! -f "$SRC" ]; then
        ui_print "! no $CURSOR_VARIANT cursor in this build: the dot will be the stock one"
        return 1
    fi
    cp -f "$SRC" "$ACTIVE" || return 1
    set_perm 0 0 0644 "$ACTIVE"
    # for the Action button and the log: which overlay is on, and the other one is
    # kept next to the module so a reinstall can be undone by hand if wanted
    echo "$CURSOR_VARIANT" > "$STORE/active" 2>/dev/null
    ui_print "- pen cursor installed: system/product/overlay/OpensungCursor.apk ($CURSOR_VARIANT)"
    ui_print "  reinstall the module to change it - a static overlay cannot be reloaded"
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
