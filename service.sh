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
APP_PKG=dev.brick.opensung
APK=$MODDIR/app/opensung-manager.apk

log() { echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*" >> "$LOG"; }

# The package manager is not always up when late_start runs, and a `pm install`
# that races the boot fails with "Could not access the Package Manager" - the
# app then simply never appears, with nothing in the UI to say why. So the
# install runs in the background: wait for boot_completed, retry, and record the
# outcome either way.
app_version() {
    dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1 | cut -d' ' -f1
}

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
    if [ -z "$V" ]; then
        log "info: installing opensung manager"
        attempt=1
        while [ "$attempt" -le 3 ]; do
            pm install -r -g "$APK" >> "$LOG" 2>&1
            V=$(app_version)
            [ -n "$V" ] && break
            # a build signed with a different key cannot update in place; the app
            # keeps nothing of value in its own storage (settings live in /data/adb)
            log "warning: install attempt $attempt failed, reinstalling from scratch"
            pm uninstall "$APP_PKG" >> "$LOG" 2>&1
            pm install -r -g "$APK" >> "$LOG" 2>&1
            V=$(app_version)
            [ -n "$V" ] && break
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
    am start-foreground-service -n "$APP_PKG/dev.brick.opensung.overlay.HoverService" >> "$LOG" 2>&1
    log "info: hover service requested"
}

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null

# The hover dot only exists while Show touches is on, and the cursor overlay hides
# the finger dot that comes with it, so this is part of the feature, not a change
# made behind the user's back.
settings put system show_touches 1 2>/dev/null

# The chosen cursor theme lives in $MODDIR/cursor; the active one is a static
# overlay in /system/product/overlay that is applied while the framework boots.
# Put it back if it is missing (a module update replaces the directory).
CURSOR_STORE=$MODDIR/cursor
CURSOR_ACTIVE=$MODDIR/system/product/overlay/OpensungCursor.apk
if [ ! -f "$CURSOR_ACTIVE" ]; then
    CHOICE=$(cat "$CURSOR_STORE/choice" 2>/dev/null || echo dot-m)
    mkdir -p "${CURSOR_ACTIVE%/*}" 2>/dev/null
    if cp -f "$CURSOR_STORE/OpensungCursor-$CHOICE.apk" "$CURSOR_ACTIVE" 2>/dev/null; then
        chmod 644 "$CURSOR_ACTIVE"
        log "info: cursor overlay restored ($CHOICE)"
    else
        log "warning: no cursor overlay in this build - the dot will be the stock AOSP one"
    fi
fi
# the overlay has been applied at this boot, so the app no longer needs to ask for one
rm -f "$CURSOR_STORE/pending" 2>/dev/null
log "info: cursor themes: $(ls "$CURSOR_STORE"/OpensungCursor-*.apk 2>/dev/null | wc -l), active: $(basename "$(ls "$CURSOR_ACTIVE" 2>/dev/null)" 2>/dev/null || echo none)"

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
