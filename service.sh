#!/system/bin/sh
# Magisk late_start service: run opensungd in the background.
#
# Logs go to /data/adb/opensung/opensungd.log, the user config lives in
# /data/adb/opensung/config.conf (created from config/default.conf on first
# boot so that module updates never clobber it).

MODDIR=${0%/*}
STATE=/data/adb/opensung
CONF=$STATE/config.conf
LOG=$STATE/opensungd.log
APP_PKG=com.smileyface.opensung
APK=$MODDIR/app/opensung-manager.apk

log() { echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*" >> "$LOG"; }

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

# See customize.sh: the screenshot action is SystemUI's own screenshot, which only an
# accessibility service may request, and the module enables ours through root. Done again
# at boot because a reboot re-reads the setting and a wiped one would silently fall back
# to a root capture.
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

# Starting a foreground service from a root shell works, but not while the user is
# still locked or the package manager is not ready yet - both are normal this early in
# a boot. So: retry, and say so in the log if it never takes. Without this the pen menu
# only appears once the app has been opened by hand.
start_hover_service() {
    n=0
    OUT=""
    while [ "$n" -lt 12 ]; do
        OUT=$(am start-foreground-service --user 0 -n "$APP_PKG/dev.brick.opensung.overlay.HoverService" 2>&1)
        case "$OUT" in
            *Error*|*Exception*|*"not allowed"*|*locked*) ;;
            *)
                log "info: hover service started"
                return 0
                ;;
        esac
        sleep 5
        n=$((n + 1))
    done
    log "warning: could not start the hover service ($OUT) - open the app once"
    return 1
}

# The package manager is not always up when late_start runs, and a `pm install`
# that races the boot fails with "Could not access the Package Manager" - the
# app then simply never appears, with nothing in the UI to say why. So the
# install runs in the background: wait for boot_completed, retry, and record the
# outcome either way.
install_app() {
    if [ ! -f "$APK" ]; then
        log "warning: this module build has no app/opensung-manager.apk (palm rejection only)"
        return
    fi
    n=0
    while [ "$(getprop sys.boot_completed)" != 1 ] && [ "$n" -lt 60 ]; do
        sleep 2
        n=$((n + 1))
    done
    V=$(app_version)
    WANT=$(sed -n 's/^versionCode=//p' "$MODDIR/module.prop" 2>/dev/null | head -1)
    # the module carries the version it was built with: an install that leaves an older
    # one behind is a failed update, not a success
    if [ -z "$V" ] || { [ -n "$WANT" ] && [ "$V" != "$WANT" ]; }; then
        log "info: installing opensung manager (want versionCode ${WANT:-?}, have ${V:-none})"
        attempt=1
        while [ "$attempt" -le 3 ]; do
            # a running app cannot be replaced when the new build is signed with another
            # key, which every CI build is without a keystore secret
            am force-stop "$APP_PKG" >> "$LOG" 2>&1
            pm install -r -g "$APK" >> "$LOG" 2>&1
            V=$(app_version)
            [ -n "$V" ] && { [ -z "$WANT" ] || [ "$V" = "$WANT" ]; } && break
            log "warning: install attempt $attempt left versionCode ${V:-none}, reinstalling from scratch"
            pm uninstall "$APP_PKG" >> "$LOG" 2>&1
            pm install -r -g "$APK" >> "$LOG" 2>&1
            V=$(app_version)
            [ -n "$V" ] && { [ -z "$WANT" ] || [ "$V" = "$WANT" ]; } && break
            sleep 5
            attempt=$((attempt + 1))
        done
    fi
    if [ -n "$V" ]; then
        log "info: opensung manager installed (versionCode $V)"
    else
        log "error: could not install opensung manager - flash again, or install app/opensung-manager.apk by hand"
        return
    fi
    # the icon is a system overlay window and has to outlive the activity
    appops set "$APP_PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
    appops set "$APP_PKG" START_FOREGROUND allow 2>/dev/null
    appops set "$APP_PKG" GET_USAGE_STATS allow 2>/dev/null
    enable_screenshot_service
    if grant_root; then
        log "info: root granted to $APP_PKG (no prompt)"
    else
        log "warning: could not write the Magisk policy for $APP_PKG - the app will ask once"
    fi
    start_hover_service
}

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null
migrate_app_package
disable_taskbar

# The hover dot only exists while Show touches is on, and the cursor overlay hides
# the finger dot that comes with it, so this is part of the feature, not a change
# made behind the user's back.
settings put system show_touches 1 2>/dev/null

# The cursor overlay is a static one in /system/product/overlay, chosen at install and
# applied while the framework boots. Nothing swaps it here: a static overlay cannot be
# reloaded without a reboot, which is why the colour is picked at install and not in
# the app.
CURSOR_STORE=$MODDIR/cursor
CURSOR_ACTIVE=$MODDIR/system/product/overlay/OpensungCursor.apk
if [ ! -f "$CURSOR_ACTIVE" ]; then
    VARIANT=$(cat "$CURSOR_STORE/active" 2>/dev/null || echo dark)
    mkdir -p "${CURSOR_ACTIVE%/*}" 2>/dev/null
    if cp -f "$CURSOR_STORE/$VARIANT.apk" "$CURSOR_ACTIVE" 2>/dev/null; then
        chmod 644 "$CURSOR_ACTIVE"
        log "info: cursor overlay restored ($VARIANT)"
    else
        log "warning: no cursor overlay in this build - the dot will be the stock AOSP one"
    fi
fi
log "info: cursor overlay: $(basename "$CURSOR_ACTIVE" 2>/dev/null || echo none) ($(cat "$CURSOR_STORE/active" 2>/dev/null || echo unknown))"

[ -f "$CONF" ] || cp -f "$MODDIR/config/default.conf" "$CONF"

# pick the binary that matches the device ABI
case "$(getprop ro.product.cpu.abi)" in
    arm64*) ABI=arm64-v8a ;;
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=$(getprop ro.product.cpu.abilist | cut -d, -f1) ;;
esac

BIN=$MODDIR/bin/$ABI/opensungd
[ -f "$BIN" ] || BIN=$MODDIR/bin/arm64-v8a/opensungd
if [ ! -f "$BIN" ]; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: no opensungd binary for ABI '$ABI'" >> "$LOG"
    exit 0
fi
chmod 755 "$BIN" 2>/dev/null

# record the input device inventory once per boot: it is the first thing needed
# to explain why a hover did or did not block, and the Action button shows it
"$BIN" -d >> "$LOG" 2>&1

if grep -qE '^[[:space:]]*enabled[[:space:]]*=[[:space:]]*0' "$CONF" 2>/dev/null; then
    log "info: disabled by config, not starting"
    install_app &
    exit 0
fi

# stop an instance from a previous service run, if any
if [ -f "$STATE/opensungd.pid" ]; then
    kill "$(cat "$STATE/opensungd.pid")" 2>/dev/null
    sleep 1
fi

"$BIN" -c "$CONF" -s "$STATE" >/dev/null 2>&1 &
sleep 1
PID=$(cat "$STATE/opensungd.pid" 2>/dev/null)
if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: service.sh started opensungd (pid $PID, $ABI)" >> "$LOG"
else
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: service.sh could not start opensungd ($ABI)" >> "$LOG"
fi

# --- companion app -------------------------------------------------------------
# The app ships inside the module as app/opensung-manager.apk. Installing it is a
# background job (see install_app above), so a slow package manager delays the
# app instead of failing it, and the daemon - which is what actually blocks
# fingers - is never held up behind an install.
install_app &
