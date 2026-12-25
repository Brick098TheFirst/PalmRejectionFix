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

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null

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
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: disabled by config, not starting" >> "$LOG"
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
# The app ships inside the module. Install it here (the package manager is up by
# late_start) and give it the two grants it needs as root, so the user never has
# to hunt through Settings:
#   SYSTEM_ALERT_WINDOW - the hover icon is an overlay window
#   START_FOREGROUND    - lets it keep that window alive as a foreground service
# Then start its hover service, which waits (doing nothing) until opensungd says
# the pen is hovering.
APK=$MODDIR/app/opensung-manager.apk
if [ -f "$APK" ]; then
    INSTALLED=$(dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1)
    if [ -z "$INSTALLED" ]; then
        echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: installing opensung manager" >> "$LOG"
        pm install -r -g "$APK" >> "$LOG" 2>&1
        if [ "$(dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1)" = "" ]; then
            # a build signed with a different key cannot update in place; the app
            # keeps nothing of value in its own storage (settings live in /data/adb)
            echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: re-signing detected, reinstalling the app" >> "$LOG"
            pm uninstall "$APP_PKG" >> "$LOG" 2>&1
            pm install -r -g "$APK" >> "$LOG" 2>&1
        fi
    else
        echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: opensung manager already installed (versionCode $INSTALLED)" >> "$LOG"
    fi
    appops set "$APP_PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
    appops set "$APP_PKG" START_FOREGROUND allow 2>/dev/null
    # the manager edits config.conf and restarts the daemon, so it needs root:
    # user grants it in their root manager once, the module cannot do that for them
    am start-foreground-service -n "$APP_PKG/dev.brick.opensung.overlay.HoverService" >> "$LOG" 2>&1
fi
