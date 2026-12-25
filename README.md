# Palm Rejection Fix (S Pen)

A Magisk module that **blocks all finger touch input while an S Pen is hovering** over the screen.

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

## Install

1. Root with Magisk (KernelSU/APatch work too, they read the same module format).
2. Download `PalmRejectionFix-<version>.zip` from the releases / repo root.
3. Magisk app -> **Modules** -> **Install from storage** -> pick the zip -> reboot.
4. Optional: **Verify** it is doing the right thing (below).

Requires a rooted device (Magisk, KernelSU or APatch) and a kernel that exposes
the S Pen as its own evdev node. Nothing else: no framework patch, no Xposed,
no app, no per-ROM build.

## Verify

Everything is a shell command; no app needed.

```sh
# what did it detect?
su -c '/data/adb/modules/palmrejectionfix/bin/arm64-v8a/palmguard -d'

# watch it work (logs "pen hovering -> touch input blocked" / "... restored")
su -c 'tail -f /data/adb/palmguard/palmguard.log'

# see the raw decisions without actually blocking anything
su -c '/data/adb/modules/palmrejectionfix/bin/arm64-v8a/palmguard -n -v'
```

On a healthy T733 the dump looks like this (`PEN` is watched for hover, `TOUCH`
is what gets grabbed; the pen node itself is never grabbed):

```
input devices:
  /dev/input/event4   sec_e-pen                  PEN   tool
  /dev/input/event11  fts_ts                     TOUCH
pen class: passive EMR pen (no Bluetooth S Pen and no pen battery node found)
```

Then hover the pen: the log alternates `pen hovering -> touch input blocked` /
`pen away -> touch input restored` as you move the pen in and out of range, and
finger taps do nothing while the pen is in range.

## Configuration

Lives in `/data/adb/palmguard/config.conf` (created on first boot, never
overwritten by module updates). `config/default.conf` in this repo is the
template and documents every key. The interesting ones:

| Key | Default | Meaning |
| --- | --- | --- |
| `enabled` | `1` | master switch; also toggled by the Magisk **Action** button |
| `pen_type` | `auto` | `auto`, `emr` (passive) or `bt` (battery/Bluetooth pen) |
| `release_ms` | `auto` | how long touch stays blocked after the pen leaves range (`auto` = 120 ms passive, 300 ms Bluetooth) |
| `stale_release_ms` | `auto` | safety release if the digitiser goes silent while blocking (`auto` = 8 s / 12 s, `0` = off) |
| `watch_screen` | `1` | never keep the block up while the screen is off |
| `skip_while_docked` | `1` | Bluetooth pens: no blocking while the pen reports charging (docked) |
| `pen_node` / `touch_node` | `auto` | force device names/paths if auto-detection picks the wrong ones |
| `log_level` | `info` | `quiet`, `info` or `debug` |

Changes need a restart: reboot, or press **Action** in the Magisk app (it prints
the detected devices and toggles the module on/off).

## How it works

There is no per-app trickery here and no framework code is touched.

* The S Pen digitiser is its own evdev device — `sec_e-pen` on Samsung kernels —
  and reports proximity through `BTN_TOOL_PEN` / `BTN_TOOL_RUBBER`, with
  `ABS_PRESSURE` / `ABS_DISTANCE` alongside. (Phones with a pen silo also report
  `SW_PEN_INSERTED`; the module does not need it.)
* Fingers arrive on a completely different device, the touch controller
  (`fts_ts` on the T733, `sec_touchscreen` on other models, …).
* `palmguard` reads the pen node and, the instant the pen is in hover range,
  takes the touch node over with `EVIOCGRAB`. A grabbed evdev node delivers
  events **only** to the process that grabbed it, so the kernel stops handing
  fingers to Android at all — a complete block, not a filter, and it works the
  same on any ROM or Android version.
* The pen node is never grabbed, so writing, pressure levels, the side button
  and the hover cursor keep working normally.
* When the pen leaves range, the block is held for `release_ms` (hysteresis, so
  hovering at the edge of range doesn't flap) and then released.

Safety rails, because a stuck grab would mean "no touch at all":

* the block is dropped while the screen is off, so a pen hovering as the tablet
  sleeps can never swallow the touch that wakes it;
* `stale_release_ms` drops the block if the digitiser goes completely silent
  while the pen is not touching the screen (covers a lost "pen left" event after
  suspend or a controller reset);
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

Useful hints if auto-detection misfires on your tablet: `palmguard -d` prints
every input device with its classification, then set `pen_node` / `touch_node`
in the config to whatever the pen and touchscreen actually are.

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| log says `no palmguard binary for ABI` | the module zip is incomplete / wrong ABI; reinstall |
| log says `cannot set grab on …: Permission denied` | not running as root — check Magisk is active |
| no `pen device:` line | the digitiser node is not present or is named unusually; run `palmguard -d` and set `pen_node` |
| touch stays blocked after the pen is put away | check the log; a grab is always released on `stale_release_ms` at worst. Report the log |
| nothing happens at all | the ROM already implements hover blocking, or the pen node is not what was classified as PEN |
| pen stops drawing | that should be impossible (the pen node is never grabbed); if it happens, stop the daemon (`kill $(cat /data/adb/palmguard/palmguard.pid)`) and report the log |

Logs: `/data/adb/palmguard/palmguard.log` (rotated to `.log.old` past 512 KB).

## Uninstall

Remove the module in the Magisk app and reboot. `uninstall.sh` stops the daemon,
which releases the touch devices immediately, and deletes `/data/adb/palmguard`.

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

`.github/workflows/build.yml` runs on every push and pull request:

1. `zig` is installed from its pinned PyPI wheel (self-contained, no third-party
   action and no dependency on the runner's zig version);
2. the host logic tests run and the daemon is compiled once with `-Werror`, so a
   new warning fails the build;
3. `./build.sh` cross compiles both ABIs and packs the module zip;
4. the artifacts are checked: static ELF, correct machine type, no dynamic
   loader, and a zip that contains every module file with the exec bits set;
5. the zip is uploaded as a build artifact (30 days).

Pushing a `v*` tag additionally publishes a release with the zip attached:

```sh
# bump version= and versionCode= in module.prop first
git tag v1.0.1
git push origin v1.0.1
```

Layout:

```
module.prop            module metadata
service.sh             late_start service: starts palmguard
action.sh              Magisk action button: status + on/off toggle
uninstall.sh           stop the daemon, remove state
config/default.conf    documented configuration template
bin/<abi>/palmguard    the daemon (static, both Android ABIs)
src/palmguard.c        the whole daemon, one file
tests/test_logic.c     host tests for the decision logic
build.sh               tests + cross compile + zip
.github/workflows/     CI: build, verify, artifact, release on tags
```

## Credits

* The LineageOS and `gts7fewifi` maintainers (Bush-cat, Sujant-h) whose kernel
  and device trees the digitiser details were checked against; the pen node
  (`sec_e-pen`), the touch node (`fts_ts`) and the W9021 pen firmware
  (`w9021_gts7xllite.bin`) all come from that tree.
* Samsung, for the EMR digitiser that makes hover detection possible in the
  first place.

## AI disclosure

This module was written with **AI assistance** — the research, the C daemon, the
tests and this README were produced by an AI agent (Arena.ai Agent Mode) working
from the hardware details above, and nothing in it is a copy of closed source.
Everything is plain, readable source in this repository: read it before you flash
it, and open an issue with the log if it misbehaves on your tablet.
