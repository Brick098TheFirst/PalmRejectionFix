#!/system/bin/sh
# Stop the daemon and drop its state before Magisk removes the module.

STATE=/data/adb/opensung

if [ -f "$STATE/opensungd.pid" ]; then
    kill "$(cat "$STATE/opensungd.pid")" 2>/dev/null
    sleep 1
fi
# the daemon releases the touch devices when it exits; if it was already gone
# there is nothing held, so nothing else to undo
rm -rf "$STATE"

# the companion app is only useful with the daemon behind it
pm uninstall com.smileyface.opensung >/dev/null 2>&1
pm uninstall dev.brick.opensung >/dev/null 2>&1
