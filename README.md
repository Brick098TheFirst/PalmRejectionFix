<img src="docs/images/app-icon.png" width="96" height="96" alt="Opensung Manager">

# Opensung Manager

A Magisk module that **blocks all finger touch input while an S Pen is hovering** over the screen,
plus a full S Pen manager app for custom-ROM Galaxy tablets.

Samsung's stock firmware does this in the touch driver: the moment the pen enters
hover range the panel stops reporting fingers, so a resting palm (or your other
hand) can't draw stray marks while you write. Custom ROMs such as LineageOS ship
the same Wacom digitiser driver but not that behaviour, so the tablet happily
registers palms, forearms and off-hand taps while the pen is in range. This
module puts the behaviour back, without patching `framework.jar`.

It handles both S Pen families:

| Pen | Battery | Air actions | Support |
| --- | --- | --- | --- |
| Passive EMR S Pen (Tab S7 FE, S9 FE, S6 Lite, most "S Pen" accessories) | no | no | yes |
| Bluetooth S Pen (S Pen Pro, Tab S7/S8/S9/S10 S Pens, Galaxy Note pens) | yes | yes | yes |

Tested on: **Samsung Galaxy Tab S7 FE Wi-Fi (SM-T733, `gts7fewifi`) running LineageOS**
(unofficial LineageOS 22/23/24 builds, LineageOS recovery, Magisk root). See
[Compatibility](#compatibility) for other devices.

---

## What's new in 5.0.1

- **Android wallpaper is never changed again.** Removed all `DeXWallpaperSync.sync` /
  `WallpaperManager.setBitmap` calls and SET_WALLPAPER usage from normal DeX entry/exit;
  the DeX wallpaper is drawn only inside Opensung DeX (desktop and behind freeform windows).
  If 5.0 left `/data/adb/opensung/dex_wallpaper_backup.png`, the one-time v6 migration
  restores it and deletes the file.
- **Every exit path shows the blocking Material 3 loading screen.** New `DeXExitActivity`
  (full-screen spinner, back/outside taps blocked) is used by the taskbar Exit button,
  desktop Exit DeX pill, notification Exit action, Quick Settings tile and Win+Q /
  Win+Shift+Q. The taskbar overlay is removed first, then exit restores settings and HOME.
  Manager exit keeps its own blocking spinner.
- **All Apps is now a Windows Start-style panel**: thin left rail (All apps mark, Settings,
  Power/Exit DeX), top search box, alphabetical letter sections, A–Z jump index, compact
  single-line rows with no borders/outlines, arrow keys, hardware type-to-search, Enter/Escape
  and single-line right-click actions.
- **Apps actually open as desktop windows**: after `am start --windowingMode 5`, DeX reads
  `dumpsys activity activities` to verify the task's `mode=freeform`; brand-new windows are
  sized to 66% × 68% and cascaded with `am task resize` so the desktop wallpaper stays
  visible around them. Launch errors fall back to fullscreen with a clear toast. Freeform
  settings now stay enabled across boots (`enable_freeform_support`, `force_resizable_activities`),
  so ROMs that only read them at boot get real windows after the first reboot.
- **More root robustness**: all root shell commands use absolute `/system/bin/...` paths,
  a new `.dex_v6` migration flag, task parsing unit tests (`DeXTaskParserTest`) covering
  dumpsys formats and window bounds, plus the existing grid/script tests.

## What's new in 5.0 — Opensung DeX reform

- **Never changes your default home activity.** DeXHome is launched explicitly and is no
  longer a HOME activity. Home is opened with root/accessibility keys; exiting just
  restores the taskbar and returns to the existing launcher. Legacy 4.x DeX home changes
  are detected and repaired automatically.
- **Root-first DeX.** Enter/exit/repair run as single combined root scripts with a 90 s
  timeout (fixes "Could not enter DeX" timeouts) and snapshot settings with
  `settings list` instead of dozens of slow `settings get` calls. Root launches freeform
  windows, syncs wallpapers, hides/moves the overlay taskbar and intercepts hardware
  Home/Recents keys via the module-enabled accessibility service.
- **Android taskbar always comes back.** Exit, one-time v5 repair, a manual *Repair
  Android taskbar & launcher* button, and every boot force the Lineage
  `content://lineagesettings/system` `enable_taskbar=1` row plus Android
  `taskbar_enabled=1` and `taskbar_show_apps_in_app=1`, and clear the DeX
  `policy_control`. Legacy `dex_env` files are restored before removal.
- **Wallpapers (reverted in 5.0.1).** 5.0 briefly copied the DeX wallpaper to the Android
  system wallpaper; 5.0.1 removed that because it must never change the Android wallpaper.
- **Taskbar auto-hides in fullscreen.** DeX tracks freeform vs fullscreen launches and the
  foreground package; the overlay taskbar slides off in fullscreen apps and returns on the
  desktop, in freeform windows, on Home/Win+Enter, or when a DeX key reveals it.
- **Windows-style All Apps rework.** Narrow left panel with a search box that is not
  auto-focused (no surprise keyboard), alphabetical sections, A–Z jump index, arrow-key
  selection, type-to-search, Enter/Escape and clean single-line right-click actions.
- **Material 3 loading overlay** with a circular spinner while entering, exiting or
  repairing DeX; blocks all input until done.
- **Cleaner UI** with Material 3 Rounded icons (`material-icons-extended`), no dark boxes
  or outlines around apps, minimal menus, and a simplified DeX manager page with a Repair
  button.

## What's new in 4.2

A full overhaul of Opensung DeX after real-device feedback:

- **You can always exit now**: a red **Exit** button on the taskbar, an **Exit DeX** pill on the
  desktop, an **Exit DeX** action in the notification, the manager's DeX page, the Quick Settings
  tile, and **Win+Q / Win+Shift+Q**. Exit restores every saved setting, stops the overlay and
  launches the original launcher explicitly (not just the changed default-home setting).
- **No auto-enter on boot**: the boot receiver now restores any leftover DeX environment/home
  and never starts DeX by itself.
- **Desktop grid starts empty** and is stored as real grid cells (`dexGrid`, empty cells kept).
  Drag an app onto another cell to move or swap it; right-click/long-press for actions.
- **Apps actually open**: replaced the competing click/long-press/right-click/drag handlers with one
  gesture detector, and freeform launch now falls back to a normal launch if the ROM refuses it.
- **Windows-style All Apps panel**: opens as a narrow left panel above the taskbar instead of a
  full-screen sheet, and the keyboard no longer pops up automatically. Tap the search field or
  just type on a hardware keyboard; arrows + Enter and Escape work too.
- **Cleaner UI**: Material 3 Rounded icons everywhere in DeX (material-icons-extended), no dark
  boxes/outlines around desktop icons or app tiles, no clutter titles/descriptions, simplified
  manager DeX page (actions, status, options, wallpaper, shortcuts).
- **System bars**: taskbar hiding and immersive `policy_control` are applied with quoting; DeX
  windows hide status/navigation bars. Exit restores them.

## What's new in 4.1.1

- Fixed LineageOS/AOSP Trebuchet taskbar hiding: Lineage reads `enable_taskbar` from its own
  `content://lineagesettings/system` provider, so Opensung now writes and restores that key
  through `content update`/`insert`/`delete` (as well as the Android system fallback).

## What's new in 4.1

- **Opensung DeX**: a Material 3 desktop experience in a new manager tab, pen-menu action,
  Air Command tile and Quick Settings tile.
- **Hides the Android tablet taskbar** while DeX is active by saving and applying
  `enable_taskbar=0`, `taskbar_enabled=0`, `taskbar_show_apps_in_app=0` and
  `policy_control=immersive.full=*` through the module's root shell, then restoring the
  original values on exit.
- **Windows-like desktop** with an invisible icon grid, drag-to-arrange, right-click /
  long-press actions, keyboard navigation, type-to-search and eight Material wallpapers.
- **Floating DeX taskbar** above freeform windows: Start button, Search pill, pinned and
  recent apps with active indicators, clock, Wi-Fi, battery, Back / Home / Recents and an
  Exit DeX power button.
- **Freeform desktop windows** through `enable_freeform_support` and
  `force_resizable_activities` with automatic fullscreen fallback.
- **Keyboard shortcuts** intercepted globally while DeX is active (Win+Enter, Win+Backspace,
  Win+Tab, Alt+Tab, Win+D, Win+E, Win+/, F1, Win+N, Win+L).
- App label is now **Opensung Manager**, the icon from `USETHISICON.png` is padded into
  the adaptive-icon safe zone, and the Opensung Sketch/Calculator experiments were removed.

## What's new in 4.0

The companion app is now a complete **Opensung Manager** with a Material 3 Expressive UI
and eight pages: **Home**, **DeX**, **Palm**, **Pen**, **Tools**, **Menu**, **Drivers** and **Setup**.

- **16 floating button themes** - Classic, Glass, AMOLED, Neon, One UI, Aurora, Sunset, Ocean,
  Forest, Candy, Gold, Silver, Paper, Ink, Lavender and Cherry, with an optional halo glow.
- **21 menu colour themes** - the original six plus Midnight, Forest, Sunset, Rose, Lavender,
  Gold, Mint, Coffee, Crimson, Arctic, Neon, Cyberpunk, One UI, Sand and Graphite. Turn on
  *Use colour theme in app* to tint the whole manager from the selected theme.
- **22 entrance animations** - the original seven plus Bounce, Zoom, Spiral, Swing, Unfold, Mist,
  Typewriter, Cascade, Orbit, Elastic, Fly, Jelly, Fold, Shatter and Ripple, each applied to the
  card, its children and ring/fan bubbles.
- **S Pen driver centre** - detected pen/touch nodes, kernel driver, pressure/distance/tilt axes,
  battery, charging and magnetic dock state, grab self-test, combined-node count, live counters,
  one-tap **Balanced / Responsive / Drawing / Palm-rejection-only** profiles, and advanced controls
  for hover timeout, pen button code, pen type and gesture timings.
- **Air Command hub** - a full-screen, pen-sized command grid for Smart Select, Screen Write,
  Quick Note, Magnifier, Screenshot, Opensung Notes and the floating pen menu.
- **Magnifier** - captures the screen and lets the pen pan, pinch and zoom from 1x to 6x.
- **More key actions** - Copy, Cut, Paste, Select all, Undo, Redo, Enter, Backspace, Delete,
  Tab, Escape, Search and Assistant alongside the original navigation and media keys.
- **New app icon** from `USETHISICON.png`, padded into the adaptive-icon safe zone, new
  drawables, and a Material 3 Expressive theme with larger shapes, bolder type, spring motion
  and optional theme-tinted palettes.

---

## Install

1. Root with Magisk (KernelSU/APatch work too, they read the same module format).
2. Download `opensung-<version>.zip` from the releases / repo root.
3. Magisk app -> **Modules** -> **Install from storage** -> pick the zip -> reboot.
4. Optional: **Verify** it is doing the right thing (below).

Requires a rooted device (Magisk, KernelSU or APatch) and a kernel that exposes
the S Pen as its own evdev node. Nothing else: no framework patch, no Xposed,
no app, no per-ROM build.

## Verify

The quickest check is the Magisk **Action** button: it prints the daemon state,
which devices were picked, which kernel driver sits behind each of them and why
the daemon classified it that way, what it is blocking right now, how many finger
events have been swallowed, the last 20 log lines - and writes all of it plus
`opensungd -d` and the last 200 log lines to `/data/adb/opensung/report.txt`
so it can be shared as-is. It also starts the daemon if it should be running but
is not.

Everything is also a shell command; no app needed.

```sh
BIN=/data/adb/modules/opensung/bin/arm64-v8a/opensungd

# what did it detect? (every input device, its class, and whether it can be grabbed)
su -c "$BIN -d"

# watch it work (logs "pen hovering -> touch input blocked" / "... restored")
su -c 'tail -f /data/adb/opensung/opensungd.log'

# 20 second self test: hover the pen, tap the screen with a finger, read the summary
su -c "$BIN -t 20"
```

`opensungd -t 20` is the diagnostic to run when something feels wrong. It logs
every pen event the digitiser actually sends, every decision, and finishes with:

```
summary: 2 block(s), 2 release(s), 14 touch event(s) swallowed
         pen device: sec_e-pen, touch device(s): 1
         the block engaged and swallowed finger events: touch input
         was really taken away from the system.
```

14 swallowed events mean 14 finger events were taken off the input stack — the
block is real. `no block happened` means the digitiser never reported the pen in
range (wrong node, or the `pen_node` config is needed). `the block engaged but no
finger event was seen` means fingers are arriving on a node that is not in the
list, which the same output names.

On a healthy T733 the dump looks like this (the pen node is watched for hover and
is never grabbed, the touch node is what gets grabbed):

```
input devices (/dev/input):
  /dev/input/event4   sec_e-pen                  driver=wacom_w90xx      class=PEN
                      pen-like name
                      caps: tool_key tilt  axes=...
                      ok - can grab
                      live state: nothing pressed / not in range
  /dev/input/event11  fts_ts                     driver=fts_ts           class=TOUCH
                      multitouch axes
                      caps: btn_touch multitouch direct  axes=...
                      ok - can grab
                      live state: nothing pressed / not in range

what opensungd would do:
  pen:   sec_e-pen
         driver wacom_w90xx, reports a tool key: proximity is polled from the kernel
  touch: 1 node(s) would be grabbed
```

Every line answers one question: *which* node (`event4`), what the kernel calls it
(`sec_e-pen`), which driver created it (`wacom_w90xx`), why the daemon sorted it
(`pen-like name`), whether it can be grabbed, and what the kernel reports for it
right now. Nothing about the device is hardcoded - a device with different node
names, a different digitiser driver or fingers on a separate controller is picked
up by the same code, and the lines above show exactly what it found.

Then hover the pen: the log alternates, with the reason in brackets, as you move
the pen in and out of range, and finger taps do nothing while it is in range:

```
pen in range: sec_e-pen (tip on the glass) -> fingers blocked on 1 touch node(s)
pen away (no pen events) -> touch restored (14 finger events swallowed)
```

The default log (`log_level = info`) always names the devices, the driver behind
each one, the reason it was chosen and every decision:

```
starting (version 1.3.0, dry-run no, hover idle 400 ms)
pen device: sec_e-pen (/dev/input/event4, driver wacom_w90xx) - pen-like name
touch device: fts_ts (/dev/input/event11, driver fts_ts) - multitouch axes
looked at /dev/input: 1 pen node(s), 1 touch node(s), 0 combined node(s) that need filtering
grab self-test: ok
```

`log_level = debug` adds one line per node in `/dev/input`, including the ones
that are ignored:

```
probe /dev/input/event0 "gpio-keys" [driver gpio-keys] -> OTHER (name looks like keys/a touchpad, not a pen)
probe /dev/input/event4 "sec_e-pen" [driver wacom_w90xx] -> PEN (pen-like name)
```

`log_level = trace` (or `opensungd -t 20`) adds every event the daemon reads from
the pen and the touch nodes, which is what to look at when a ROM reports the pen
in a way nothing else explains.

## The pen menu (Opensung Manager)

The module ships a companion app. It is installed **while the module is being
flashed**, not at boot: the installer runs as root with the package manager up, so
`pm install -g` grants every runtime permission and three `appops` calls hand the
app `SYSTEM_ALERT_WINDOW`, `START_FOREGROUND` and `GET_USAGE_STATS`. That means
**no permission dialogs at all** - not for drawing over other apps, not for
notifications, not for the usage access that tells it which app is in front. Root
can grant all three itself, so the app never asks. (An APK installed by hand
instead of by the module has no such grant and will offer a button for the overlay
one - everything else it can live without.)

**Root is granted the same way, so there is no prompt.** The installer writes the
superuser policy for the app's uid into Magisk's database (`magisk --sqlite`, policy 2 =
allow, no expiry) after reading the uid from the package manager, and `service.sh` writes
it again on every boot - so a reinstall of the app, which changes nothing but the policy
row, cannot leave it asking. Without this the app's first `su` call raised a prompt, and
because the hover service cannot draw without root, that prompt left the icon missing
until somebody answered it. The app itself now also gives up on a root call after 20
seconds instead of hanging on a prompt for ever.

**Flashing updates the app, it does not ask you to reinstall it.** The installer stops the
running app, installs the new build, and then checks the `versionCode` against the one the
module was built with - an install that leaves the old version behind is treated as a
failure and retried from scratch (uninstall, install again). Your settings are never in the
app's storage, so they survive that. One catch worth knowing: without a keystore secret in
CI every build is signed with a throwaway key, so the app cannot be *updated* in place and
the install log says so. Add `ANDROID_KEYSTORE_B64` and `KEYSTORE_PASS` to the repository's
Actions secrets and updates become plain `pm install -r` from then on.

**The menu is up before you touch anything.** `service.sh` starts the hover foreground
service as soon as the boot completes, retrying for a minute (the package manager and the
lock screen are not always ready that early), and the app's own boot receiver starts it
too - whichever gets there first wins and the other is a no-op. Opening the app is not
part of getting the icon.

**What appears:** a pen button where you put it - middle of the right edge to begin with:
a dark disc with a hairline ring and a white Material Symbols pen inside. It stays where
it is, it does not fade, and it is **pen only**.

**Pen only, deliberately.** Every window in the menu ignores fingers: `MotionEvent` tells
a stylus from a hand by its tool type, so a finger on the icon does nothing - it does not
open it, does not drag it, and does not pick anything. The touch is still swallowed,
because an overlay window cannot hand a touch back to the app below; it is swallowed
silently, which is the trade for a menu a resting hand cannot wreck.

**But a finger anywhere makes it all go away.** A menu you cannot dismiss with a finger is
a menu you are stuck with, so the daemon - which reads the touch nodes on every poll anyway -
sends `com.smileyface.opensung.FINGER` the moment it sees a finger land:

```
am broadcast -a com.smileyface.opensung.FINGER -p com.smileyface.opensung -f 0x20
```

One broadcast per new contact, at most every 250 ms, because `am broadcast` costs a process
and the app only needs to know *that* a hand arrived, not where it went. If the menu is
open, both the menu and the icon go, and they stay gone until the pen comes back into
range or the pen button is pressed: the idle timer never resurrects the icon under a
resting hand. Fingers still cannot *use* anything - this only ever dismisses.

It is deliberately the **open menu** that a finger clears. A palm landing while the pen is
writing is a finger contact as well, and hiding the icon on every one of those would take
it away for the whole of a writing session, with only the pen able to bring it back - so a
finger is only listened to when there is a menu on screen to dismiss.

**The menu is a popup, and it does fade.** Ten seconds after the last interaction, or as
soon as you tap the icon again or pick something. A pen touch **outside** the card
restarts that timer instead of closing it. Turn on **Air-command style** in Menu to open
the popup automatically as soon as the S Pen enters hover range. **Snap to side** is an
optional magnetic drop; by default the icon stays exactly wherever the pen puts it.

**Where the icon sits is yours to set, and it is free.** Drag it with the pen: once the
movement passes the touch slop the window follows, and it stays exactly where you drop it
- no edge snapping. The position is two fractions of the usable screen (`xFraction`,
`yFraction`), which is also what the **Across** and **Down** sliders in **Menu** write, so
a drag and a slider can never disagree. A press that does not move is still a tap, and the
disc gives under the pen and springs back.

**An open menu moves with the icon.** Drag the icon with the menu showing and the card
travels with it; a ring re-lays itself out around the icon as it goes, without pushing the
icon away from the pen that is holding it (the edge nudge waits for the drop). Positions
are re-applied through `updateViewLayout` at most every 40 ms, which is faster than the eye
and slower than the event stream.

**Menu style: shape, look, animation.** **Eight** shortcuts, arranged the way you want:

| Setting | Choices | What it changes |
| --- | --- | --- |
| Shape | **List**, **Ring**, **Grid**, **Strip**, **Fan** | a card with names, a ring of bubbles around the icon, a two-column card of icons, a single row of icons, or a half-ring of bubbles opening towards the middle of the screen. Bubble layouts grow with the number of entries, and when they would run off the screen they **move the icon window itself** towards the middle and put it back when the menu closes |
| Button theme | **16 finishes** (Classic, Glass, AMOLED, Neon, One UI, Aurora, Sunset, Ocean, Forest, Candy, Gold, Silver, Paper, Ink, Lavender, Cherry) | the floating pen button's disc, rim, glyph and halo colours |
| Colour theme | **21 palettes** (Dark, Light, Glass, Black, Ocean, Paper, Midnight, Forest, Sunset, Rose, Lavender, Gold, Mint, Coffee, Crimson, Arctic, Neon, Cyberpunk, One UI, Sand, Graphite) | plate, glyph and accent colours for the menu, and optionally the whole manager |
| Labels | on / off | list only: the app's name beside its icon, or the icon alone |
| Animation | **22 styles** (Scale, Fade, Slide, Drop, Pop, Spin, Flip, Bounce, Zoom, Spiral, Swing, Unfold, Mist, Typewriter, Cascade, Orbit, Elastic, Fly, Jelly, Fold, Shatter, Ripple) | entrance and exit motion for the card, its rows and ring/fan bubbles |
| Size | 40–64 dp | the floating icon's diameter; drag, sliders and bubble placement all use the same size |
| Pen haptics | on / off | a light tick when the pen grabs the icon or picks an entry |
| Outside tap | close / keep open | whether a pen touch outside the card dismisses it immediately or just restarts the ten-second timer |

**App icons are bare; system actions get a plate.** An app entry is drawn as the app's own
icon with nothing behind it, because a dark disc under a colourful icon reads as a border.
A system action has no icon of its own, so it gets a plate - the same size as an app icon,
so the two sit together.

Each of the eight entries can be an app **or a system action** - Screenshot, Pen menu, Palm
rejection, or any key action: the menu used to take apps only, which made those impossible
to put in it.

**Screenshot is Android's screenshot now.** The entry (and a pen-button mapping to it)
asks SystemUI for the normal screenshot, so the screen flashes, the thumbnail appears and
you get the editor and the file exactly as if you had pressed the hardware buttons. That
needs an accessibility service, which the module enables with root at install and at every
boot - no dialog, and `Settings -> Screenshot` says which one you are getting. If the
service is ever not connected, the action falls back to a root `screencap` saved through
MediaStore: the same PNG, without the flash.

**Touch, honestly:** an overlay window that accepts touches takes those touches from the
app underneath, so the icon owns a 48dp square while it is visible and the menu owns
whatever it is drawing. Fingers in that area do nothing at all, by design.

**Insets:** the app is edge-to-edge (`targetSdk` 35+ forces it on every modern
ROM), so every screen and every overlay pads itself with `WindowInsets.safeDrawing`
/ `WindowInsets.systemBars + displayCutout`. Nothing is drawn under the status
bar, the gesture bar or a cutout, and the menu is clamped inside the usable area
instead of being placed at a raw `y` that could land under the navigation bar.

### Opensung Manager pages

- **Home** - live pen state, driver, battery, quick switches and the Air Command tool grid.
- **DeX** - enter/exit Opensung DeX, live taskbar/freeform/home status, desktop features, wallpapers,
  DeX settings, keyboard shortcuts and an explanation of the root settings the module applies.
- **Palm** - the original palm-rejection controls, blocking timings, stuck-pen safety and exceptions.
- **Pen** - side-button gestures, button-plus-motion swipes, gesture tuning presets and the draw test.
- **Tools** - all S Pen features in one hub: Smart Select, Screen Write, Quick Note, Air Command,
  Magnifier, Screenshot, Opensung Notes, the pen-button map and hardware capabilities.
- **Menu** - shortcuts, floating button behaviour and position, 16 button themes, 5 shapes,
  21 colour themes and 22 animations.
- **Drivers** - the S Pen driver centre: kernel nodes, axes, battery/dock, profiles, detection tuning
  and live grab counters.
- **Setup** - Material You or colour-theme palettes, show-touches, notes integration, capture status,
  log level, daemon status and credits.

**Air Command** opens a full-screen grid of large pen-friendly tiles: Smart Select, Screen Write,
Quick Note, Screenshot, Magnifier, Pen menu, Opensung Notes, Opensung Manager and Palm rejection.
Assign `Air Command` to a menu shortcut or pen-button gesture to reach it from any app.

**Magnifier** takes one frame of the current screen through root `screencap` and shows it in a
pinch-and-pan viewer from 1x to 6x. The activity window stays translucent until the capture is ready,
so the frame is the app behind it rather than the magnifier itself.

### Opensung DeX

Opensung DeX turns the tablet into a desktop without needing Samsung's One UI:

1. On entry the manager saves the current values of eight platform settings to
   `/data/adb/opensung/dex_env` and then changes them through the module's root shell:
   - `content update --uri content://lineagesettings/system --bind value:s:0 --where "name='enable_taskbar'"`
     disables the LineageOS/AOSP Trebuchet tablet taskbar (Lineage reads its own `lineagesettings`
     provider; the manager also writes `system enable_taskbar=0` as a fallback for ROMs that use it).
   - `settings put secure taskbar_enabled 0` disables the system taskbar used by Pixel/Android 13+ builds.
   - `settings put global taskbar_show_apps_in_app 0` removes the Android 13+ app-icon taskbar in apps.
   - `settings put global policy_control immersive.full=*` hides status and navigation bars.
   - `settings put global enable_freeform_support 1` and
     `settings put global/secure force_resizable_activities 1` enable resizable freeform windows.
   - `cmd package set-home-activity com.smileyface.opensung/dev.brick.opensung.dex.DeXHomeActivity`
     makes the DeX desktop the home screen while the mode is active.
2. The manager starts `DeXService`, a foreground service with a `TYPE_APPLICATION_OVERLAY`
   taskbar anchored to the bottom edge, and opens `DeXHomeActivity`.
3. Apps launch with `am start --windowingMode 5 -n package/activity`; if the ROM refuses
   freeform they open fullscreen and the user is told. Drag a window's title bar to move it
   and resize from its edges.
4. Exit DeX from the manager tab, the taskbar power button, the Quick Settings tile, or the
   desktop right-click menu. Every saved setting and the original default launcher are restored.

**Desktop.** `DeXHomeActivity` draws a Material wallpaper and an invisible grid of app icons
(96×104 dp cells). The grid is **empty by default**; add apps from the All Apps panel
(right-click / long-press → Add to desktop). Positions are stored per cell in `dexGrid`, including
empty cells. Tap opens in a window; drag moves the icon to the hovered cell (swapping if occupied);
right-click or long-press opens clean single-line actions (open window, open fullscreen,
pin/unpin taskbar, add/remove desktop, app info). Arrow keys move the selection, Enter opens,
Delete removes, Menu opens actions, and typing a letter opens All Apps with that letter. An
**Exit DeX** pill is always visible at the top right; right-clicking the desktop offers All apps,
Wallpaper, Opensung Manager and Exit DeX.

**Taskbar.** The overlay taskbar contains the Start/apps button, a Search pill, pinned and recent
apps (with an active-app dot driven by UsageStats), the clock and date, Wi-Fi and battery
indicators, Back / Home / Recents navigation buttons and the Exit DeX power button. It remains
above freeform windows because it is a `TYPE_APPLICATION_OVERLAY` window.

**All Apps & search.** Tapping Start or Search opens `DeXAppDrawerActivity` as a narrow
Windows-style panel on the left edge (372 dp wide), stopping above the taskbar so neither covers
the other. The search field is **not auto-focused**, so the keyboard never pops up until you tap
it; with a hardware keyboard just start typing on the desktop or in the panel. Arrows + Enter
launch, Escape closes, and right-click / long-press gives the same single-line app actions.

**Keyboard shortcuts while DeX is active.** The module-enabled accessibility service requests
key-event filtering and intercepts these combinations in any app:

| Shortcut | Action |
| --- | --- |
| Win + Enter | Home / Opensung DeX desktop |
| Win + Backspace | Back |
| Win + Tab or Alt + Tab | Recent apps / switch windows |
| Win + D | Show the DeX desktop |
| Win + E | Open the app drawer |
| Win + / or F1 | Show the shortcut sheet |
| Win + N | Notification shade |
| Win + L | Lock screen |
| Win + Q or Win + Shift + Q | Exit Opensung DeX |

**Exit & boot (5.0).** Exit from the taskbar Exit button, the desktop Exit DeX pill, the notification
action, the manager DeX page, the Quick Settings tile, or Win+Q / Win+Shift+Q. Exit restores the
saved settings and wallpaper, stops the overlay and returns to the original launcher (the default
home is never changed in 5.0). On boot Opensung restores any stale DeX state and taskbar defaults
instead of auto-entering DeX.

**Compatibility notes.** Taskbar hiding targets the common AOSP/Lineage/Pixel keys listed above;
some vendor ROMs may ignore a key. Freeform depends on the ROM's windowing support; Opensung
falls back to fullscreen launches when it is unavailable. DeX mode is also available as a
Quick Settings tile and as an assignable menu shortcut / pen-button action / Air Command tile.

### Pen cursor

On Android 12+ the stylus hover dot is **not** something an app draws: inputflinger
paints it itself, from the framework's `Pointer` style. `PointerChoreographer` is
explicit about when:

```cpp
pc.updatePointerIcon(mShowTouchesEnabled ? PointerIconStyle::TYPE_SPOT_HOVER
                                         : PointerIconStyle::TYPE_NOT_SPECIFIED);
```

So the dot exists only while *Show touches* is on, and its shape is a framework
resource. An app-painted cursor cannot compete with that: it lags behind the pen,
costs battery, and disappears when the pen is held still (an evdev device that is not
moving emits nothing).

The module therefore does what SPenCursorOverlay does - the approach that works on
this ROM family:

* **The pen is declared a touchscreen.** `system/usr/idc/<pen device>.idc` sets
  `touch.deviceType = touchScreen`. As an external pointer the ROM paints the desktop
  arrow instead; as a stylus it gets the hover dot. The installer reads the device
  names out of `/proc/bus/input/devices`, so nothing is hardcoded.
* **Show touches is switched on**, because the dot is gated on it.
* **The framework drawables are replaced** by a resource overlay on the `android`
  package: the hover dot, the tap dot (made transparent, so the flag never paints a
  dot for a finger) and the mouse arrow.

Two details decide whether that overlay works at all, and both are easy to get wrong:
it must be **static** (`android:isStatic="true"`), and it must live in
**`/system/product/overlay`**. An overlay that targets `android` on a read-only
partition is immutable, so the overlay manager will never enable a non-static one at
runtime - `cmd overlay` cannot switch these. A third detail is why the overlays here
are not built by this repository: an overlay replaces resources **by resource id**, and
those ids only line up when the overlay is linked against the framework's own
`framework-res.apk`. Linked against a plain `android.jar`, the APK installs, the module
flashes and the dot never changes - silently.

So the two overlays (**dark** and **light**) are `Kruger0/SPenCursorOverlay`'s own
built APKs, vendored unmodified in `vendor/spencursoroverlay/` with their MIT licence
and a note on where they came from. A static overlay cannot be swapped while Android is
running, so the colour is not a setting:

```
  --- Pen cursor ---
  Vol+  light cursor (dark ink, for a white page)
  Vol-  dark cursor (bright dot, for a dark page)

  Your tablet's theme is dark, which is the default.
  Waiting 30s for a key press...
```

Press a volume key while the module installs, or do nothing for 30 seconds and it
follows the tablet's own theme. Either way exactly one overlay is installed as
`system/product/overlay/OpensungCursor.apk`. **Reinstall the module to change it** -
that is the only honest way to change a static overlay, and the app says which one is
in instead of pretending it can switch it.

### Pen tools: Smart Select, Screen Write, Quick Note

The floating menu and the pen button share the same action list, so any of these can
be placed on a menu entry or mapped to a pen-button gesture:

* **Smart Select** captures the screen and opens a pen-only crop workspace. Choose
  Rectangle, Oval or Lasso, draw the area with the S Pen, then **Copy** the image,
  **Save** it to `Pictures/Opensung`, **Share** it, or **Pin** it as a draggable card
  above other apps.
* **Screen Write** captures the screen full-bleed and lets you write directly on it
  with a pressure-aware pen, a translucent highlighter, a stroke-aware eraser and an
  eyedropper. There is no editor frame, card, padding or bevel around the image and
  the system bars are hidden: just the screenshot, a small tools button, a small
  close button and a small **Save** button that writes the annotated screenshot to
  `Pictures/Screenshots` through MediaStore. Undo, redo, clear, share, eyedropper,
  palette and pen size live in a compact panel that opens on demand. Fingers never
  draw while the pen tools are open.
* **Quick Note** is integrated with **Opensung Notes**: when the notes app
  (`com.neddy.nnotes`) is installed, the action opens a fresh note there straight away;
  otherwise it opens the built-in blank pen page. The built-in page and Screen Write
  both have a **Notes** button that hands the finished page to Opensung Notes as a new
  note through its `com.neddy.nnotes.action.NEW_NOTE` hand-off intent, and Opensung
  Notes also accepts images shared with `ACTION_SEND`.

Captures use Android's accessibility frame API on Android 11+, falling back to root
`screencap` on older builds or if the service is not connected. Files are written
through a `FileProvider` only for the share sheet, so the app never exposes arbitrary
storage. Pins are owned by the hover service and are independent of the menu icon.

**Air-style button swipes** work on passive EMR pens too: hold the side button and
swipe the pen left, right, up or down across the digitiser. Each swipe fires at most
one action per press; moving half a swipe cancels the Hold action so swipes and holds
do not collide. The daemon handles the gesture timing and the app executes the chosen
action. Turn them off with `pen_swipes = 0` or tune the distance with
`swipe_distance_pct` in `config/default.conf` (Pen → Air-style swipes in the app).

### Pen button
The button is one evdev key, and which key depends on the pen: `BTN_STYLUS` on most
S Pens, `BTN_STYLUS2` on some, `BTN_STYLUS3` on a few, vendor codes on others. You do
not calibrate it and there is nothing to press in advance: the daemon watches every
key the pen sends, treats the known stylus button codes as the button, and *adopts*
the first other key it sees, remembering it in `/data/adb/opensung/button` so it
survives restarts. **Settings → Status** shows what it found
(`BTN_STYLUS2 (0x14c, detected)`), and `pen_button_code = off` turns the button off
if a pen sends something ambiguous.

| Gesture | How it is decided |
| --- | --- |
| Tap | press and release shorter than `tap_ms`, no second tap within `multi_gap_ms` |
| Double tap | two taps within `multi_gap_ms` |
| Triple tap | three taps within `multi_gap_ms` |
| Hold | press held for `hold_ms`, fires without waiting for the release |

The picker is split in two, so nothing has to be hunted for: **System actions** (Android
screenshot, **Pen menu**, **Palm rejection**, and the key actions - back, home, recent
apps, notification shade, play/pause, next/previous track, volume up/down, power menu) and
**Apps** (anything installed, or nothing at all). The timing lives in the
daemon because only it sees the raw evdev clock; the actions live in the app because
launching things needs an app context.

**Pen menu** is the one to map to *Hold*: the menu opens without aiming at the 48dp disc
first, and a second hold closes it. **Palm rejection** flips the same `enabled` key as the
Palm tab, the Quick Settings tile and Magisk's Action button, so none of the four can
disagree - handy for a game or a drawing app that wants fingers for a minute.

### When finger input stops coming back

Two causes are now handled automatically, without turning the screen off:

* **Android's touch state getting stuck.** Raw `EVIOCGRAB` makes Android's InputReader
  miss finger-up events while the block is engaged; if a palm or finger was already
  down when the pen arrived, Android could stay convinced that contact was still down
  after the pen left, so only the separate pen device worked. Pure touch nodes are now
  mirrored through a uinput device (the same mechanism combined pen/finger nodes
  already used): Android only ever sees the mirror, and the filter sends proper slot
  cancel frames when the block engages. If uinput is unavailable the old grab path
  remains as a fallback.
* **A tool bit that stays set.** Some pens/drivers lose the out-of-range report or hold
  `BTN_TOOL_PEN` after the pen is gone. Polling the kernel bit no longer refreshes the
  activity timestamp every loop, so the **stale-pen safety release** (`stale_release_ms`,
  exposed as *Palm -> Stuck-pen safety release*: Auto / 5 s / 15 s / Off) really fires
  after that much genuine pen silence while the tip is up.

**Palm -> Finger input does not come back** still restarts the daemon as a last resort.
Killing the process closes the grabbed evdev device, and the kernel releases the grab -
so the fix needs no protocol, just a restart - and the toast tells you whether it came
back. `service.sh` starts it again at boot either way.

### Quick Settings tile

**Palm rejection** in the notification shade: one tap on, off, matching state either
way. It flips the same `enabled` key through the same code path as the manager and
the Magisk Action button, so none of the three can disagree.

### Draw test

**Pen → Draw test** checks the thing the module exists for, without guessing. Draw with
the pen: the stroke follows, thicker where you press harder on an EMR pen. Then rest your
hand on the screen while the pen hovers - nothing should appear, because the daemon has
the touch node grabbed. A finger touch that does get through is drawn as a red dot and
counted, and the page reads the hover state straight from the running service, so the
count belongs to the moment it happened instead of to a timer. **Zero leaks is the
pass.**

It needs the hover service: with the icon not running, a finger cannot be judged against
the pen, and the page says so instead of quietly reporting a clean zero.

### What the Palm tab controls

Everything there writes one key in `config.conf` and restarts the daemon, so the screen
shows what the daemon is actually running with:

| Row | Key | What it changes |
| --- | --- | --- |
| Palm rejection | `enabled` | master switch; the same key the Quick Settings tile and the Action button flip |
| Pen type | `pen_type` | `auto`, `emr` (no battery) or `bt`; auto decides from the kernel - a pen that reports charging is Bluetooth |
| Finger input returns | `release_ms` | Instant (0), Quick (80), Balanced (auto: 120 ms passive / 300 ms Bluetooth), Sticky (300) |
| Release when the screen is off | `watch_screen` | a pen resting on a sleeping tablet can never eat the touch that wakes it |
| Ignore a docked pen | `skip_while_docked` | a Bluetooth pen charging on the back of the tablet does not block |
| Hover timeout / last block / fingers caught | - | live values from the daemon's status file, for when something feels wrong |
| App exceptions | `exclude` | apps that keep finger input |
| Reset to shipped defaults | - | rewrites `config.conf` from the template; your exceptions are separate files and survive |

Settings adds **Daemon log**: `quiet`, `info`, `debug`, `trace`. Debug lists every
device probe, trace every pen and finger event - the two levels that answer "why did it
not see my pen".

### Per-app exceptions

Two separate lists, because they solve different problems:

* **Palm rejection exceptions** - the daemon keeps hands off while that app is in
  front. For drawing apps that do their own palm rejection and drop strokes when it
  happens twice.
* **Pen button exceptions** - the pen button does nothing while that app is in
  front, so a stray tap while writing cannot launch something.

The app publishes the foreground package to `/data/adb/opensung/foreground` (it has
the usage-stats app-op, so this needs no prompt) and the daemon reads the list from
`/data/adb/opensung/exclude` - two tiny files, checked when the pen arrives, not on
every event.

### What the manager does

The manager is a Material 3 app with an adaptive shell: a **navigation rail** on
tablets, **primary tabs** under a live top app bar on medium widths, and a navigation
bar on compact screens. Pages are grouped into tonal `Surface` cards with centered,
readable widths on wide screens, 48dp+ controls, connected segmented choices and
live status badges. The top bar always shows the running state of palm rejection and
the active pen service.

| Tab | What is in it |
| --- | --- |
| Palm rejection (hand) | a live status hero, pen type, finger-return timing, screen-off and docked-pen safety, live metrics, app exceptions, reset and the stuck-finger rescue |
| Pen (stylus) | pen-button tap/double/triple/hold actions, directional button swipes, live button discovery and the draw test |
| Menu (grid) | the eight floating-menu entries (tap to edit, clear separately), icon visibility, air-command auto-open, snap-to-side, position sliders, shape/look/animation tiles |
| Settings (cog) | theme, Show touches, capture-service status, daemon log level, live status, credits |

The theme follows the system by default and can be forced either way; on Android 12+
it uses Material You dynamic colour, and older tablets get a complete teal/blue
Material palette rather than stock purple. Typography, shapes and motion share one
token set across the tabs, pickers, exceptions screen, draw test and capture editor.

### The hover channel

`opensungd` cannot ask Android "is the pen hovering", and the app cannot read the
pen node, so the daemon pushes it:

```
am broadcast -a com.smileyface.opensung.HOVER -p com.smileyface.opensung \
   --ei near 1 --ei heartbeat 0 --es reason "sec_e-pen (pen bit set)"
```

* every transition, plus a heartbeat every `app_heartbeat_ms` (2.5 s) while the
  pen is up - six seconds of silence and the app hides the icon, so a dead daemon
  never leaves a button nobody answers on screen;
* `FLAG_INCLUDE_STOPPED_PACKAGES`, so the app is woken even if Android stopped it;
* `app_package = off` removes the app from the picture and leaves pure palm
  rejection.

## Configuration

Lives in `/data/adb/opensung/config.conf` (created on first boot, never
overwritten by module updates). `config/default.conf` in this repo is the
template and documents every key. The interesting ones:

| Key | Default | Meaning |
| --- | --- | --- |
| `enabled` | `1` | master switch (the **Action** button applies it: starts/stops the daemon) |
| `watch_screen` | `1` | release the block while the panel is off (DRM `dpms`, else `actual_brightness`) |
| `hover_idle_ms` | `auto` | how long the digitiser may be silent before the pen counts as gone (`auto` = 400 ms when it reports `BTN_TOOL_PEN`, 1500 ms when it only reports ABS values) |
| `pen_type` | `auto` | `auto`, `emr` (passive) or `bt` (battery/Bluetooth pen) |
| `release_ms` | `auto` | how long touch stays blocked after the pen leaves range (`auto` = 120 ms passive, 300 ms Bluetooth) |
| `stale_release_ms` | `auto` | safety release if the digitiser goes silent while blocking (`auto` = 8 s / 12 s, `0` = off) |
| `skip_while_docked` | `1` | Bluetooth pens: no blocking while the pen reports charging (docked) |
| `pen_node` / `touch_node` | `auto` | force device names/paths if auto-detection picks the wrong ones |
| `log_level` | `info` | `quiet`, `info` (devices, drivers, decisions), `debug` (every device probe and why) or `trace` (every event) |
| `pen_swipes` | `1` | hold the side button and swipe the pen left/right/up/down for directional actions |
| `swipe_distance_pct` | `7` | how far across the digitiser axis a directional swipe must travel (2–50%) |

Changes need a restart: reboot, or press **Action** in the Magisk app (it prints
the status and log tail, then starts or stops the daemon to match `enabled`).

### Pen button and exceptions

```
# which key the pen's side button sends: auto, a code, or off. In auto the daemon
# takes the known stylus button codes and adopts the first other key the pen sends
pen_button_code = auto
tap_ms = 250                # longest press still counted as a tap
multi_gap_ms = 350          # longest gap between taps of one double/triple
hold_ms = 600               # press this long = hold (fires immediately)
```

Apps that are in front and listed in `/data/adb/opensung/exclude` (one package per
line, written by the app) keep finger input while the pen hovers. The status file
and the Magisk Action report both show which app is in front and which ones are
exempt, so a rule that is not doing what you expect is one tap away from an answer.

## How it works

There is no per-app trickery here and no framework code is touched.

* The S Pen digitiser is its own evdev device — `sec_e-pen` on Samsung kernels —
  and reports proximity through `BTN_TOOL_PEN` / `BTN_TOOL_RUBBER`, with
  `ABS_PRESSURE` / `ABS_DISTANCE` alongside. (Phones with a pen silo also report
  `SW_PEN_INSERTED`; the module does not need it.)
* Fingers arrive on a completely different device, the touch controller
  (`fts_ts` on the T733, `sec_touchscreen` on other models, …).
* `opensungd` reads the pen node and, the instant the pen is in hover range,
  takes the touch node over with `EVIOCGRAB`. A grabbed evdev node delivers
  events **only** to the process that grabbed it, so the kernel stops handing
  fingers to Android at all — a complete block, not a filter, and it works the
  same on any ROM or Android version.
* The pen node is never grabbed, so writing, pressure levels, the side button
  and the hover cursor keep working normally.
* Devices where that split does not exist are handled too. On some ROMs one
  evdev node carries the pen *and* the fingers (Synaptics "active pen" panels, or
  kernels that forward everything through one digitiser node). `opensungd` spots
  such a node while it works - it reads the touch nodes even when it is not
  blocking, and a node that also emits `BTN_TOOL_PEN`/pen coordinates is marked
  combined and logged:

  ```
  fts_ts (/dev/input/event11) carries both pen and finger input (pen keys seen on the touch node)
  ```

  Grabbing that node would kill the pen, so instead it is grabbed *and mirrored
  through `uinput`*: every pen event is re-injected into a virtual device Android
  reads, while finger contacts are dropped for as long as the pen is in range -
  including a finger that was already down when the pen arrived, which is
  released properly so no key stays stuck. If `/dev/uinput` is unavailable, or
  the node reports no pen *tool key* (in which case a pen tip and a fingertip
  look identical), the node is left alone and the log says exactly that -
  losing the pen is worse than losing the block.
* Several pen nodes are supported: every node that looks like a pen is opened and
  tracked, and the block engages while *any* of them reports the pen in range
  (the log names which one and why). That covers tablets where the digitiser and
  the Bluetooth pen are two separate devices.
* When the pen leaves range, the block is held for `release_ms` (hysteresis, so
  hovering at the edge of range doesn't flap) and then released.
* Where the digitiser reports a tool key (`BTN_TOOL_PEN`, as the T733's
  `wacom_w90xx`/`sec_e-pen` driver does), proximity is **polled from the kernel**
  with `EVIOCGKEY` instead of being inferred from a stream of events. That
  matters because evdev drops unchanged values for devices without
  `INPUT_PROP_DIRECT` — a pen held perfectly still above the glass emits nothing
  at all, and a pen resting above Gboard while a finger taps keys is exactly
  that case. Polling also releases the instant the pen leaves the field.
* "In range" otherwise falls back to `BTN_TOOL_PEN`/`BTN_TOOL_RUBBER`, `BTN_TOUCH`
  and `ABS_PRESSURE` events. Drivers that never report
  proximity go completely silent while the pen is held still, so on those the
  window is widened to `hover_idle_ms` (1500 ms by default) — a 400 ms window
  there used to drop the block while the pen was simply not moving.
* Every event read from a grabbed touch node is counted. That counter is the
  proof the block works: those events never reached Android.

Safety rails, because a stuck grab would mean "no touch at all":

* the block is dropped while the screen is off, so a pen hovering as the tablet
  sleeps can never swallow the touch that wakes it. "Off" comes from the DRM
  connector's `dpms` state, or failing that a backlight's `actual_brightness`,
  and needs two polls in a row. A plain `brightness` of 0 ("screen on, slider at
  minimum"), LED nodes and `/sys/class/graphics/fb0/blank` are **not** trusted:
  on the T733 that fb node reads 1 while the panel is lit, and that single lie
  was enough to make the module run perfectly and block nothing;
* `stale_release_ms` drops the block if the digitiser goes completely silent
  while the pen is not touching the screen (covers a lost "pen left" event after
  suspend or a controller reset);
* a **grab self-test** runs once at every start: it grabs and releases each touch
  node and reports `ok` or `FAILED` in the log and the status file, so "it cannot
  block" is never mistaken for "the pen was never seen";
* whenever the daemon decides *not* to block it records why
  (`not_blocking_because=screen off` / `pen docked`), and `-d`/the Action button
  show it;
* `SIGTERM`/uninstall always release the grab; the daemon re-scans `/dev/input`
  every second so a re-enumerated touchscreen is picked up (and grabbed again)
  and a vanished one is forgotten;
* anything ambiguous in device classification is treated as *pen*, never as
  touch, so a misdetection can never disable the pen.

### Pen type detection

Both pen families write through the same passive EMR digitiser, so hover
detection is identical for both — the battery in an "Air" pen only powers the
Bluetooth radio. Type detection therefore answers "which pen do I have", and it
changes exactly two things: the timing profile (`release_ms`, `stale_release_ms`)
and the docking rule above.

`pen_type = auto` checks, in order:

1. a stylus input device on the **Bluetooth** bus (`BUS_BLUETOOTH`) — a paired
   Air pen that exposes HID;
2. a bonded `S Pen` / `S Pen Pro` entry in `/data/misc/bluedroid/bt_config.conf`;
3. a pen charger/battery node under `/sys/class/power_supply/*` (or a `charg*` /
   `batt*` attribute under `/sys/class/sec/epen/`).

If none of those exist, it assumes the standard passive pen. Detection is
deliberately conservative: on a ROM without Samsung's Bluetooth pen service a
battery pen may look passive, which only means it uses the passive timings.
Force it with `pen_type = bt` if you know better.

## Compatibility

| Device family | Status |
| --- | --- |
| Galaxy Tab S7 FE Wi-Fi (SM-T733) + LineageOS | tested, main target |
| Other Galaxy Tabs with a Wacom EMR digitiser (S6 Lite, S7/S8/S9/S10, Tab A with S Pen, …) | expected to work, auto-detection is name/capability based |
| Galaxy Note phones on custom ROMs | expected to work; hover blocking applies there too |
| Non-Samsung digitiser tablets | not supported (no pen node to watch) |

Useful hints if auto-detection misfires on your tablet: `opensungd -d` prints
every input device with its classification, then set `pen_node` / `touch_node`
in the config to whatever the pen and touchscreen actually are.

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| a **superuser prompt** appears when the icon is used | the module installs the app and grants it root, so this only happens to a hand-installed copy or when Magisk's database was unreadable at install. Flash the module again - `customize.sh` writes the policy, and `service.sh` re-writes it on every boot |
| the icon only appears **after opening the app** | the boot start failed; check `/data/adb/opensung/opensungd.log` for `could not start the hover service`, then `su -c 'am start-foreground-service -n com.smileyface.opensung/dev.brick.opensung.overlay.HoverService'`. A reboot after flashing is required for the first start |
| tapping the icon with a **finger** does nothing | that is the design: the menu is pen only. Use the pen, or map **Pen menu** to a pen-button gesture |
| log says `no opensungd binary for ABI` | the module zip is incomplete / wrong ABI; reinstall |
| log says `cannot set grab on …: Permission denied` | not running as root — check Magisk is active |
| no `pen device:` line | the digitiser node is not present or is named unusually; run `opensungd -d` and set `pen_node` |
| touch stays blocked after the pen is put away | check the log; a grab is always released on `stale_release_ms` at worst. Report the log |
| nothing happens at all | press **Action** and read it: `daemon: not running` → check the log for why; `pen device: (none found)` → set `pen_node`; `touch devices: (none found)` → set `touch_node`; `finger events swallowed: 0` while blocking → fingers arrive on another node, send that output |
| one node is listed for both pen and fingers | that ROM merges the digitiser and the touchscreen into a single evdev node, so grabbing it would kill the pen too — opensungd refuses and says so in the log. Send the `-d` output; this needs event re-injection through `uinput` |
| log says `screen off -> not blocking`, or `not_blocking_because=screen off` | your kernel's dpms/`actual_brightness` lies while the panel is lit; set `watch_screen = 0` (this was a real bug on the T733) |
| status says `grab_selftest=FAILED` | the touch node cannot be grabbed (another process holds it, or SELinux); the log line names the error |
| pen stops drawing | that should be impossible (the pen node is never grabbed); if it happens, stop the daemon (`kill $(cat /data/adb/opensung/opensungd.pid)`) and report the log |

Logs: `/data/adb/opensung/opensungd.log` (rotated to `.log.old` past 512 KB).

### The pen icon does not appear

The icon is drawn by the **Opensung** app, not by the daemon, so first make sure the
service is running (it is started at boot by `service.sh` and by the app's boot
receiver; opening the app is never required). Then work down this list:

1. **Is the app installed?** There is no icon without it. Check with
   `dumpsys package com.smileyface.opensung | grep versionCode`. If it is missing, the
   module build you flashed either predates the app (every release before 2.0.0
   has no `app/` inside) or the install lost a race with the package manager.
2. **Fix it in one tap:** Magisk -> Opensung -> **Action**. The report now prints
   whether the app is installed, whether the overlay app-op is allowed and whether
   the hover service is running, then installs the app if it is missing and starts
   the service.
3. **Manually:** install `opensung-manager-<version>.apk` (sideloading it is fine),
   then tap **Grant overlay** in the app - when the APK is installed by hand instead
   of by the module, nothing has granted `SYSTEM_ALERT_WINDOW` yet.
4. **Does the app work at all?** Fake a hover, no pen needed:

   ```
   su -c 'am broadcast -a com.smileyface.opensung.HOVER -p com.smileyface.opensung --ei near 1 --es reason manual'
   ```

   The icon should appear and stay. If it does, the app is healthy and
   the problem is the other side: the daemon is not running or is not seeing the
   pen (`tail -n 40 /data/adb/opensung/opensungd.log`, then the Action report).
5. **Version skew:** the hover broadcast only exists in the 2.0.0 daemon. A 2.0.0
   app with a 1.3.0 module never receives a hover, so flash the 2.0.0 zip as well.

### The pen cursor does not show

**Settings → Status** answers all of this without a terminal; the Action report prints
the same lines.

1. **Pen input files** must be listed. `missing` means the ROM still sees the pen as a
   mouse, so there is no stylus to draw a dot for: flash the module again.
2. **Pen cursor** must say `dark overlay installed` or `light overlay installed`.
   `no overlay installed` means the installer could not write it: flash again and watch
   the install log for the `pen cursor installed` line.
3. **Show touches** must be on (the app has a switch for it) - the dot is gated on it.
4. A cursor colour change needs a **reinstall** (or at least deleting
   `system/product/overlay/OpensungCursor.apk` and rebooting): a static overlay is only
   read while the framework starts.
5. Wrong colour for your theme? Reinstall and press the other volume key.

### The pen button does nothing

1. **Settings → Status → Pen button**: it reads `auto (no button seen yet)` until the
   pen has sent a key. Press the button once while the pen hovers and it fills in.
2. `off` means `pen_button_code = off` in `config.conf`; set it back to `auto`.
3. If the app in front is in the pen-button exception list, nothing happens on
   purpose.
4. `tail -n 40 /data/adb/opensung/opensungd.log` logs `pen button detected: …` the
   first time it learns a key.

## Uninstall

Remove the module in the Magisk app and reboot. `uninstall.sh` stops the daemon,
which releases the touch devices immediately, and deletes `/data/adb/opensung`.

## Building from source

```
./build.sh            # runs the logic tests, cross-compiles, packs the zip
```

`build.sh` needs [zig](https://ziglang.org) (`ZIG=/path/to/zig ./build.sh`), whose
bundled musl produces the fully static, dependency-free `arm64-v8a` and
`armeabi-v7a` binaries. `tests/test_logic.c` covers the parts that can be tested
without a tablet: evdev record decoding, config parsing, device classification,
the hover state machine, release timing, screen-state and pen-type detection
(run against fixture directories).

## Releases and CI

> `ci/build.yml` is the canonical copy of the workflow. GitHub does not let an
> automated agent push files under `.github/workflows/`, so that file is pasted
> into the editor by hand - and a hand paste can interleave the old and new
> content, which shows up as *"This run likely failed because of a workflow file
> issue"*. If the two differ, `ci/build.yml` is the correct one: replace the whole
> file with it rather than editing in place.

`.github/workflows/build.yml` runs on every push and pull request:

1. `zig` is installed from its pinned PyPI wheel (self-contained, no third-party
   action and no dependency on the runner's zig version);
2. the host logic tests run and the daemon is compiled once with `-Werror`, so a
   new warning fails the build;
3. `./build.sh` cross compiles both ABIs and packs the module zip;
4. the artifacts are checked: static ELF, correct machine type, no dynamic
   loader, and a zip that contains every module file with the exec bits set;
5. the zip is uploaded as a build artifact (30 days);
6. the app job builds `manager/` into `opensung-manager.apk`, aligns and signs it,
   and the package job folds it into the module as `app/opensung-manager.apk` -
   so the single zip you flash also installs the app.

### Publishing a release

Bump `version=` and `versionCode=` in `module.prop`, push, then either:

* **Actions -> Build -> Run workflow** with **release** ticked. It creates the
  tag `v<version>` if it does not exist and publishes the zip as a release asset
  (or uploads to the existing release for that version); or
* push the tag yourself and the same job runs on it.

Nothing has to be downloaded and re-zipped: the release asset is the module.

### Upgrading from Palm Rejection Fix

The project used to be called **Palm Rejection Fix** (`id=palmrejectionfix`,
`/data/adb/palmguard`). Installing opensung migrates it: the old daemon is
stopped, `config.conf` is carried over to `/data/adb/opensung`, and the old
module directory is removed so the two cannot fight over the same input devices.

Layout:

```
module.prop            module metadata
customize.sh           installer: migrate an old install, stage the app
service.sh             late_start service: starts opensungd, installs the app
action.sh              Magisk action button: status + on/off toggle
uninstall.sh           stop the daemon, remove state
config/default.conf    documented configuration template
bin/<abi>/opensungd    the daemon (static, both Android ABIs)
manager/               Opensung: Kotlin + Material 3 Compose app
app/opensung-manager.apk  the built app, copied in by build.sh for the module
src/opensungd.c        the whole daemon, one file
tests/test_logic.c     host tests for the decision logic
build.sh               tests + cross compile + zip
.github/workflows/     CI: build, verify, artifact, release
```

### The app's name and package

The app is **Opensung Manager**, `com.smileyface.opensung`. Up to 2.6.0 it was
`dev.brick.opensung`, which is also still the **namespace of its Kotlin code**, so the
component names keep the old prefix: the hover service is
`com.smileyface.opensung/dev.brick.opensung.overlay.HoverService`. Only the application id
changed - renaming the source packages would have churned every file for no behaviour.

Flashing 2.7.0 or later removes the old app (`pm uninstall dev.brick.opensung`) so you are
not left with two icons and a second hover service holding the overlay grant, and rewrites
a stored `app_package = dev.brick.opensung` in `/data/adb/opensung/config.conf` to the new id. Your
settings live in `/data/adb/opensung/`, not in the app, so neither step loses anything.

### The companion app and the hover channel

`Opensung` draws the pen menu and holds the settings. It cannot read the
pen device itself, so `opensungd` pushes the hover state to it:

```
am broadcast -a com.smileyface.opensung.HOVER -p com.smileyface.opensung \
   --ei near 1 --ei heartbeat 0 --es reason "sec_e-pen (pen bit set)"
```

* one broadcast on every transition, plus a heartbeat every `app_heartbeat_ms`
  (2.5 s) *while the pen is up*, so a daemon that dies makes the icon disappear
  instead of leaving a menu button nobody answers;
* nothing is sent while the pen is away - silence means "no pen";
* `app_package = off` disables the channel completely, leaving pure palm
  rejection with no app involved.

## Credits

* **[Kruger0/SPenCursorOverlay](https://github.com/Kruger0/SPenCursorOverlay)** (MIT) -
  the pen cursor is theirs: the `DarkCursor.apk` and `LightCursor.apk` overlays are
  vendored unmodified in `vendor/spencursoroverlay/` (licence and checksums beside
  them), and so is the approach - declaring the S Pen a touchscreen, replacing the
  framework's pointer drawables with a static overlay, and asking for dark or light
  with the volume keys during the install.
* Material Symbols (Apache License 2.0) for every icon, generated by `tools/make_icons.py`
  and checked by `tools/check_icons.py`, which fails the build if a glyph does not land
  inside its canvas - Material Symbols draws at negative y and a `<vector>` has no
  viewBox origin, so that mistake is invisible rather than broken.

* The LineageOS and `gts7fewifi` maintainers (Bush-cat, Sujant-h) whose kernel
  and device trees the digitiser details were checked against; the pen node
  (`sec_e-pen`), the touch node (`fts_ts`) and the W9021 pen firmware
  (`w9021_gts7xllite.bin`) all come from that tree.
* Samsung, for the EMR digitiser that makes hover detection possible in the
  first place.

## AI disclosure

This module was written with **AI assistance** — the research, the C daemon, the
tests and this README were produced by an AI agent (Arena.ai Agent Mode) working
from the hardware details above, and nothing in it is a copy of closed source. The
launcher icon is **the user's own drawing**, a hand-written vector
(`manager/src/main/res/drawable/ic_launcher_foreground.xml` over a hand-made background),
not generated artwork - an AI-made icon was tried in 2.6.0 and rejected.
Everything is plain, readable source in this repository: read it before you flash
it, and open an issue with the log if it misbehaves on your tablet.
