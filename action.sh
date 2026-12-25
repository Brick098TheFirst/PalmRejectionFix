#!/system/bin/sh
# Magisk action button: show what palmguard detected and toggle it on/off.

MODDIR=${0%/*}
STATE=/data/adb/palmguard
CONF=$STATE/config.conf

mkdir -p "$STATE"
[ -f "$CONF" ] || cp -f "$MODDIR/config/default.conf" "$CONF"

case "$(getprop ro.product.cpu.abi)" in
    armeabi*) ABI=armeabi-v7a ;;
    *) ABI=arm64-v8a ;;
esac
BIN=$MODDIR/bin/$ABI/palmguard
[ -f "$BIN" ] || BIN=$MODDIR/bin/arm64-v8a/palmguard
# installing from a GitHub artifact extract drops the exec bit, so never rely on it
chmod 755 "$BIN" 2>/dev/null

if grep -qE '^[[:space:]]*enabled[[:space:]]*=[[:space:]]*0' "$CONF"; then
    NEW=1
    echo "palmguard is OFF -> turning ON"
else
    NEW=0
    echo "palmguard is ON -> turning OFF"
fi

if grep -qE '^[[:space:]]*enabled[[:space:]]*=' "$CONF"; then
    sed -i -E "s/^[[:space:]]*enabled[[:space:]]*=.*/enabled = $NEW/" "$CONF"
else
    echo "enabled = $NEW" >> "$CONF"
fi

"$BIN" -d

if [ -f "$STATE/palmguard.pid" ]; then
    kill "$(cat "$STATE/palmguard.pid")" 2>/dev/null
    sleep 1
fi

if [ "$NEW" = "1" ]; then
    "$BIN" -c "$CONF" -s "$STATE" >/dev/null 2>&1 &
    echo "palmguard restarted"
else
    echo "palmguard stopped (enabled = 0 in $CONF)"
fi
