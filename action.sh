#!/system/bin/sh
# Magisk action button.
#
# Prints what palmguard currently does - daemon state, which devices it picked,
# how many finger events it has swallowed and the tail of the log - and makes
# the daemon match the config (starts it when enabled = 1 and it is not
# running, stops it when enabled = 0).

MODDIR=${0%/*}
STATE=/data/adb/palmguard
CONF=$STATE/config.conf
STATUS=$STATE/status
LOG=$STATE/palmguard.log
PIDFILE=$STATE/palmguard.pid

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null
[ -f "$CONF" ] || cp -f "$MODDIR/config/default.conf" "$CONF"

case "$(getprop ro.product.cpu.abi)" in
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=arm64-v8a ;;
esac
BIN=$MODDIR/bin/$ABI/palmguard
[ -f "$BIN" ] || BIN=$MODDIR/bin/arm64-v8a/palmguard
# installing from a GitHub artifact extract drops the exec bit, so never rely on it
chmod 755 "$BIN" 2>/dev/null

VERSION=$(sed -n 's/^version=//p' "$MODDIR/module.prop" 2>/dev/null)

PID=
[ -f "$PIDFILE" ] && PID=$(cat "$PIDFILE" 2>/dev/null)
RUNNING=no
[ -n "$PID" ] && kill -0 "$PID" 2>/dev/null && RUNNING=yes

ENABLED=1
grep -qE '^[[:space:]]*enabled[[:space:]]*=[[:space:]]*0' "$CONF" && ENABLED=0

echo "palmguard ${VERSION:-?} ($ABI)"
if [ "$RUNNING" = yes ]; then
    echo "daemon: running (pid $PID)"
else
    echo "daemon: not running"
fi
if [ "$ENABLED" = 1 ]; then
    echo "config: enabled = 1 ($CONF)"
else
    echo "config: enabled = 0 - palmguard is switched off ($CONF)"
fi

if [ -f "$STATUS" ]; then
    echo
    echo "--- status ---"
    sed -e 's/^\([a-z_]*\)=/\1: /' -e 's/_/ /g' "$STATUS"
else
    echo
    echo "--- status ---"
    echo "no status file yet - the daemon has not run since this boot"
fi

echo
echo "--- input devices ---"
"$BIN" -d 2>&1 | sed -n '/^input devices/,$p'

echo
echo "--- last log lines ($LOG) ---"
if [ -f "$LOG" ]; then
    tail -n 20 "$LOG"
else
    echo "(no log yet)"
fi

# make the daemon match the config
if [ "$ENABLED" = 0 ]; then
    if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
        kill "$PID" 2>/dev/null
        rm -f "$PIDFILE"
        echo
        echo "stopped palmguard (enabled = 0)"
    fi
elif [ "$RUNNING" = no ]; then
    echo
    echo "starting palmguard..."
    "$BIN" -c "$CONF" -s "$STATE" >/dev/null 2>&1 &
    sleep 1
    PID=$(cat "$PIDFILE" 2>/dev/null)
    if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
        echo "started (pid $PID) - the log above was from before this start"
    else
        echo "could not start - run this to see why:"
        echo "  su -c '$BIN -c $CONF -s $STATE -v'"
    fi
fi
