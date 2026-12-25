#!/usr/bin/env python3
"""Generate the pen-cursor resource overlays (RRO) sources.

Why this instead of drawing a cursor ourselves: on Android 12+ the stylus hover
dot is drawn by inputflinger (PointerChoreographer::processStylusHoverEventLocked)
from the framework's Pointer style, and only while Show touches is on. Nothing an
app paints can replace it, be as immediate, or survive the pen being held still.
The way to change it is a resource overlay on the `android` package, which is what
SPenCursorOverlay does and what this does.

One overlay per shape and size, because a <pointer-icon> drawable bakes its size
into the bitmap and its hotspot in dp - there is no runtime size knob. Each one
replaces:

  drawable/pointer_spot_hover.png   the hover cursor, one bitmap per density bucket
                                    so the shape is the same physical size on any
                                    panel
  drawable/pointer_spot_hover_icon  the <pointer-icon> wrapper, with the hotspot
                                    exactly on the shape's centre
  drawable/pointer_spot_touch.png   transparent, so allowing Show touches (which
                                    the hover dot needs) never paints a dot for a
                                    finger
"""
from __future__ import annotations

import math
import struct
import sys
import zlib
from pathlib import Path

SHAPES = ("dot", "ring", "crosshair", "cross", "square")
# dp of the whole glyph; "m" matches the stock AOSP spot closely
SIZES = {"s": 10, "m": 14, "l": 20}
BUCKETS = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
SUPERSAMPLE = 4
# a white glyph is invisible on a white page, which is exactly where a pen cursor
# gets used, so every shape carries a dark halo of HALO_DP around it
OUTLINE = (16, 16, 18, 235)
STROKE_DP = 1.6
HALO_DP = 1.1

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "build/cursors"


# --- geometry ---------------------------------------------------------------
# Every shape is an approximate signed distance in pixel units (negative inside),
# evaluated on a supersampled grid and averaged down, which is all the
# antialiasing a cursor needs.

def _rect(dx: float, dy: float, hx: float, hy: float) -> float:
    ax, ay = abs(dx) - hx, abs(dy) - hy
    outside = math.hypot(max(ax, 0.0), max(ay, 0.0))
    return outside + min(max(ax, ay), 0.0)


def sdf(shape: str, dx: float, dy: float, half: float, stroke: float) -> float:
    if shape == "dot":
        return math.hypot(dx, dy) - (half * 0.62)
    if shape == "ring":
        return abs(math.hypot(dx, dy) - (half * 0.62)) - stroke
    if shape == "crosshair":
        arm, gap, width = half * 0.90, half * 0.26, stroke
        return min(
            _rect(dx - (gap + arm) / 2, dy, (arm - gap) / 2, width),
            _rect(dx + (gap + arm) / 2, dy, (arm - gap) / 2, width),
            _rect(dx, dy - (gap + arm) / 2, width, (arm - gap) / 2),
            _rect(dx, dy + (gap + arm) / 2, width, (arm - gap) / 2),
        )
    if shape == "cross":
        arm, width = half * 0.90, stroke
        return min(_rect(dx, dy, width, arm), _rect(dx, dy, arm, width))
    if shape == "square":
        return abs(max(abs(dx), abs(dy)) - (half * 0.70)) - stroke
    raise SystemExit(f"unknown shape {shape}")


# --- png --------------------------------------------------------------------

def write_png(path: Path, width: int, height: int, rgba: bytearray) -> None:
    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)  # filter: none
        raw += rgba[y * stride:(y + 1) * stride]

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (struct.pack(">I", len(data)) + tag + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(bytes(raw), 9))
        + chunk(b"IEND", b"")
    )


def render(shape: str, px: int, scale: float = 1.0) -> bytes:
    """RGBA bytes for one cursor bitmap, white glyph with a dark halo.

    `scale` is the density factor the bitmap was generated for, so stroke and halo
    stay a constant physical width instead of growing with the shape.
    """
    big = px * SUPERSAMPLE
    half = big / 2.0
    stroke = max(1.0, STROKE_DP * scale * SUPERSAMPLE / 2.0)
    halo = max(1.5, HALO_DP * scale * SUPERSAMPLE)

    acc = [0.0] * (px * px * 4)
    for by in range(big):
        for bx in range(big):
            d = sdf(shape, bx + 0.5 - half, by + 0.5 - half, half, stroke)
            if d < 0.0:
                r, g, b, a = 255.0, 255.0, 255.0, 1.0
            elif d < halo:
                r, g, b = (float(v) for v in OUTLINE[:3])
                a = (OUTLINE[3] / 255.0) * (0.45 + 0.55 * (1.0 - d / halo))
            else:
                continue
            idx = ((by // SUPERSAMPLE) * px + (bx // SUPERSAMPLE)) * 4
            acc[idx] += r * a
            acc[idx + 1] += g * a
            acc[idx + 2] += b * a
            acc[idx + 3] += a
    n = SUPERSAMPLE * SUPERSAMPLE
    out = bytearray(px * px * 4)
    for i in range(0, len(acc), 4):
        a = acc[i + 3] / n
        if a <= 0.0:
            continue
        out[i] = int(min(255, round(acc[i] / n / a)))
        out[i + 1] = int(min(255, round(acc[i + 1] / n / a)))
        out[i + 2] = int(min(255, round(acc[i + 2] / n / a)))
        out[i + 3] = int(min(255, round(a * 255)))
    return bytes(out)


# --- overlay apk sources ----------------------------------------------------

# One package name for every theme: the overlays are alternatives and only one is
# ever installed, so they must not collide in the overlay manager.
MANIFEST = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="opensung.cursor"
    android:versionCode="1"
    android:versionName="1.0">
    <uses-sdk android:minSdkVersion="29" />
    <!--
      A static resource overlay on the framework, nothing else: no code, no permissions.

      isStatic matters: an overlay in a read-only partition that targets `android` is
      immutable, so the overlay manager will never enable a non-static one at runtime.
      The installer places exactly one of these in /system/product/overlay, and it is
      applied while the framework starts.
    -->
    <overlay
        android:targetPackage="android"
        android:priority="99"
        android:isStatic="true" />
    <application android:hasCode="false" />
</manifest>
"""

POINTER_ICON = """<?xml version="1.0" encoding="utf-8"?>
<!-- hotspot is the shape's centre, so the cursor sits exactly under the pen -->
<pointer-icon xmlns:android="http://schemas.android.com/apk/res/android"
    android:bitmap="@drawable/pointer_spot_hover"
    android:hotSpotX="{hotspot}dp"
    android:hotSpotY="{hotspot}dp" />
"""

# Show touches has to be on for the hover dot to exist at all, and the same flag
# paints a dot for every finger. Replacing the touch dot with a transparent PNG
# (it has to stay a bitmap: PointerIcon unwraps a bitmap drawable) removes those.
TRANSPARENT_PX = 4


def apk_name(shape: str, size: str) -> str:
    """File name of one theme: the installer copies the chosen one into place."""
    return f"OpensungCursor-{shape}-{size}.apk"


def build_sources() -> list[Path]:
    if OUT.exists():
        for old in sorted(OUT.rglob("*"), reverse=True):
            if old.is_file():
                old.unlink()
            else:
                old.rmdir()
    made: list[Path] = []
    for shape in SHAPES:
        for size, size_dp in SIZES.items():
            name = apk_name(shape, size)
            root = OUT / name
            res = root / "res"
            res.mkdir(parents=True)
            (root / "AndroidManifest.xml").write_text(MANIFEST)
            (res / "drawable").mkdir()
            (res / "drawable" / "pointer_spot_hover_icon.xml").write_text(
                POINTER_ICON.format(hotspot=size_dp / 2)
            )
            for bucket, scale in BUCKETS.items():
                px = max(6, round(size_dp * scale))
                folder = res / f"drawable-{bucket}"
                folder.mkdir()
                write_png(folder / "pointer_spot_hover.png", px, px,
                          bytearray(render(shape, px, scale)))
                write_png(folder / "pointer_spot_touch.png",
                          TRANSPARENT_PX, TRANSPARENT_PX,
                          bytearray(TRANSPARENT_PX * TRANSPARENT_PX * 4))
            made.append(root)
            print(f"{name}: {size_dp}dp, buckets "
                  + ", ".join(f"{b}={max(6, round(size_dp * s))}px" for b, s in BUCKETS.items()))
    return made


def preview() -> None:
    """One strip of every shape at a readable size, for eyeballing the glyphs."""
    px, pad = 96, 16
    width = len(SHAPES) * (px + pad) + pad
    sheet = bytearray(width * (px + 2 * pad) * 4)
    for i, shape in enumerate(SHAPES):
        tile = render(shape, px, 4.0)
        ox = pad + i * (px + pad)
        for y in range(px):
            for x in range(px):
                src = (y * px + x) * 4
                dst = ((y + pad) * width + ox + x) * 4
                # grey backdrop so a white glyph with a dark halo is visible
                a = tile[src + 3] / 255.0
                for c in range(3):
                    back = 120 if c == 0 else 120
                    sheet[dst + c] = int(tile[src + c] * a + back * (1 - a))
                sheet[dst + 3] = 255
    path = ROOT / "build/cursors-preview.png"
    write_png(path, width, px + 2 * pad, sheet)
    print(f"preview: {path}")


def main() -> int:
    if "--preview" in sys.argv:
        preview()
        return 0
    build_sources()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
