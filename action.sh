#!/system/bin/sh
# Magisk action button.
#
# Prints what palmguard currently does - daemon state, which devices it picked,
# which driver sits behind them and why, how many finger events it has swallowed
# and the tail of the log. Writes the same thing to $STATE/report.txt so it can
# be shared when something does not work. Then makes the daemon match the config
# (starts it when enabled = 1 and it is not running, stops it when enabled = 0).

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
echo "--- what it decided ---"
if [ -f "$STATUS" ]; then
    getp() { sed -n "s/^$1=//p" "$STATUS" 2>/dev/null; }
    echo "pen:    $(getp pen_device) (driver $(getp pen_driver), $(getp pen_path))"
    echo "        $(getp pen_class) - $(getp pen_class_reason)"
    echo "touch:  $(getp touch_count) node(s): $(getp touch_devices)"
    echo "block:  $(getp state)  $(getp not_blocking_because)"
    echo "        pen in range: $(getp pen_in_range) ($(getp pen_reason))"
    echo "counts: $(getp blocks) blocks, $(getp releases) releases, $(getp swallowed_touch_events) finger events swallowed, $(getp finger_contacts_seen) finger contacts seen"
    echo "grab:   $(getp grab_selftest)"
    if [ "$(getp combined_nodes)" != "0" ] && [ -n "$(getp combined_nodes)" ]; then
        echo "note:   $(getp combined_nodes) node(s) carry pen and fingers together -"
        echo "        those are mirrored through uinput instead of being grabbed"
    fi
else
    echo "(no status file yet)"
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

# keep a copy of all of that, so it can be pasted into a bug report
{
    echo "palmguard ${VERSION:-?} report ($(date 2>/dev/null))"
    echo "abi: $(getprop ro.product.cpu.abi)  device: $(getprop ro.product.device)  rom: $(getprop ro.build.display.id)"
    echo
    [ -f "$STATUS" ] && sed -e 's/^\([a-z_]*\)=/\1: /' -e 's/_/ /g' "$STATUS"
    echo
    "$BIN" -d 2>&1
    echo
    echo "--- log ---"
    [ -f "$LOG" ] && tail -n 200 "$LOG"
} > "$STATE/report.txt" 2>&1
echo
echo "wrote $STATE/report.txt (share this when the module misbehaves)"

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
