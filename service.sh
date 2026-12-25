#!/system/bin/sh
# Magisk late_start service: run palmguard in the background.
#
# Logs go to /data/adb/palmguard/palmguard.log, the user config lives in
# /data/adb/palmguard/config.conf (created from config/default.conf on first
# boot so that module updates never clobber it).

MODDIR=${0%/*}
STATE=/data/adb/palmguard
CONF=$STATE/config.conf
LOG=$STATE/palmguard.log

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null

[ -f "$CONF" ] || cp -f "$MODDIR/config/default.conf" "$CONF"

# pick the binary that matches the device ABI
case "$(getprop ro.product.cpu.abi)" in
    arm64*) ABI=arm64-v8a ;;
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=$(getprop ro.product.cpu.abilist | cut -d, -f1) ;;
esac

BIN=$MODDIR/bin/$ABI/palmguard
[ -f "$BIN" ] || BIN=$MODDIR/bin/arm64-v8a/palmguard
if [ ! -f "$BIN" ]; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: no palmguard binary for ABI '$ABI'" >> "$LOG"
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
if [ -f "$STATE/palmguard.pid" ]; then
    kill "$(cat "$STATE/palmguard.pid")" 2>/dev/null
    sleep 1
fi

"$BIN" -c "$CONF" -s "$STATE" >/dev/null 2>&1 &
sleep 1
PID=$(cat "$STATE/palmguard.pid" 2>/dev/null)
if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: service.sh started palmguard (pid $PID, $ABI)" >> "$LOG"
else
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] info: service.sh could not start palmguard ($ABI)" >> "$LOG"
fi
