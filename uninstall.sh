#!/system/bin/sh
# Stop the daemon and drop its state before Magisk removes the module.

STATE=/data/adb/palmguard

if [ -f "$STATE/palmguard.pid" ]; then
    kill "$(cat "$STATE/palmguard.pid")" 2>/dev/null
    sleep 1
fi
# the daemon releases the touch devices when it exits; if it was already gone
# there is nothing held, so nothing else to undo
rm -rf "$STATE"
