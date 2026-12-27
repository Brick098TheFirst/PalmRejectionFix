#!/system/bin/sh
# Magisk action button.
#
# Prints what opensungd currently does - daemon state, which devices it picked,
# which driver sits behind them and why, how many finger events it has swallowed
# and the tail of the log. Writes the same thing to $STATE/report.txt so it can
# be shared when something does not work. Then makes the daemon match the config
# (starts it when enabled = 1 and it is not running, stops it when enabled = 0).

MODDIR=${0%/*}
STATE=/data/adb/opensung
CONF=$STATE/config.conf
STATUS=$STATE/status
LOG=$STATE/opensungd.log
PIDFILE=$STATE/opensungd.pid

mkdir -p "$STATE"
chmod 700 "$STATE" 2>/dev/null
[ -f "$CONF" ] || cp -f "$MODDIR/config/default.conf" "$CONF"

case "$(getprop ro.product.cpu.abi)" in
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=arm64-v8a ;;
esac
BIN=$MODDIR/bin/$ABI/opensungd
[ -f "$BIN" ] || BIN=$MODDIR/bin/arm64-v8a/opensungd
# installing from a GitHub artifact extract drops the exec bit, so never rely on it
chmod 755 "$BIN" 2>/dev/null

VERSION=$(sed -n 's/^version=//p' "$MODDIR/module.prop" 2>/dev/null)

PID=
[ -f "$PIDFILE" ] && PID=$(cat "$PIDFILE" 2>/dev/null)
RUNNING=no
[ -n "$PID" ] && kill -0 "$PID" 2>/dev/null && RUNNING=yes

ENABLED=1
grep -qE '^[[:space:]]*enabled[[:space:]]*=[[:space:]]*0' "$CONF" && ENABLED=0

echo "opensungd ${VERSION:-?} ($ABI)"
if [ "$RUNNING" = yes ]; then
    echo "daemon: running (pid $PID)"
else
    echo "daemon: not running"
fi
if [ "$ENABLED" = 1 ]; then
    echo "config: enabled = 1 ($CONF)"
else
    echo "config: enabled = 0 - opensungd is switched off ($CONF)"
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
echo "--- pen button and exceptions ---"
getc() { sed -n "s/^[[:space:]]*$1[[:space:]]*=[[:space:]]*//p" "$CONF" 2>/dev/null | tail -1; }
echo "button:   code $(getc pen_button_code) (tap $(getc tap_ms) ms, gaps $(getc multi_gap_ms) ms, hold $(getc hold_ms) ms)"
echo "swipes:   $(getc pen_swipes) (distance $(getc swipe_distance_pct)% of digitiser axis)"
if [ -f "$STATE/foreground" ]; then
    echo "in front: $(cat "$STATE/foreground" 2>/dev/null)"
else
    echo "in front: (unknown - the app publishes this)"
fi
if [ -f "$STATE/exclude" ] && [ -s "$STATE/exclude" ]; then
    echo "exempt:   $(tr '\n' ' ' < "$STATE/exclude")"
else
    echo "exempt:   none for palm rejection"
fi

echo
echo "--- pen cursor ---"
echo "show_touches: $(settings get system show_touches 2>/dev/null)"
IDC=/data/adb/modules/opensung/system/usr/idc
if [ -d "$IDC" ]; then
    echo "pen input files: $(ls "$IDC" 2>/dev/null | tr '\n' ' ')"
else
    echo "pen input files: MISSING - the ROM treats the pen as a mouse, so no hover dot"
fi
STORE=/data/adb/modules/opensung/cursor
ACTIVE=/data/adb/modules/opensung/system/product/overlay/OpensungCursor.apk
echo "cursor variant: $(cat "$STORE/active" 2>/dev/null || echo 'unknown - reinstall the module')"
if [ -f "$ACTIVE" ]; then
    echo "active overlay: $(wc -c < "$ACTIVE") bytes in system/product/overlay"
else
    echo "active overlay: MISSING - no hover dot shape will apply"
fi
echo "to change it: reinstall the module and press Vol+ (light) or Vol- (dark)"

echo
echo "--- companion app (the pen menu) ---"
APP_PKG=com.smileyface.opensung
APK=$MODDIR/app/opensung-manager.apk
APP_V=$(dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1 | cut -d' ' -f1)
if [ -n "$APP_V" ]; then
    echo "app:      installed (versionCode $APP_V)"
else
    echo "app:      NOT installed - there is no pen icon without it"
fi
if [ -f "$APK" ]; then
    echo "in build: app/opensung-manager.apk present"
else
    echo "in build: no app in this module - palm rejection only"
fi
echo "overlay:  $(appops get "$APP_PKG" SYSTEM_ALERT_WINDOW 2>/dev/null | head -1 | sed 's/^SYSTEM_ALERT_WINDOW: //') (SYSTEM_ALERT_WINDOW)"
SVC=$(dumpsys activity services "$APP_PKG" 2>/dev/null | grep -c 'dev.brick.opensung.overlay.HoverService')
if [ "${SVC:-0}" -gt 0 ]; then
    echo "service:  hover service running"
else
    echo "service:  hover service not running"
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
    echo "opensungd ${VERSION:-?} report ($(date 2>/dev/null))"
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
        echo "stopped opensungd (enabled = 0)"
    fi
elif [ "$RUNNING" = no ]; then
    echo
    echo "starting opensungd..."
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

# --- companion app: install it if it is missing, then start its hover service ---
# The Action button is the fastest way to repair a missing app without a reboot.
if [ -f "$APK" ]; then
    if [ -z "$APP_V" ]; then
        echo
        echo "installing Opensung..."
        pm install -r -g "$APK" 2>&1 | tail -2
        if [ -z "$(dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1)" ]; then
            # signature mismatch: a re-signed build cannot update in place
            pm uninstall "$APP_PKG" >/dev/null 2>&1
            pm install -r -g "$APK" 2>&1 | tail -2
        fi
        APP_V=$(dumpsys package "$APP_PKG" 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1 | cut -d' ' -f1)
        if [ -n "$APP_V" ]; then
            echo "installed (versionCode $APP_V)"
        else
            echo "could not install - check that /data/adb/modules/opensung/app/opensung-manager.apk exists"
        fi
    fi
    if [ -n "$APP_V" ]; then
        appops set "$APP_PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null
        appops set "$APP_PKG" START_FOREGROUND allow 2>/dev/null
        echo
        echo "starting the hover service..."
        am start-foreground-service -n "$APP_PKG/dev.brick.opensung.overlay.HoverService" 2>&1 | tail -2
        echo "done - hover the pen over the screen and the icon appears at the edge"
    fi
fi
