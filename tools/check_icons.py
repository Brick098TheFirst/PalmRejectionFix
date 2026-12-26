#!/usr/bin/env python3
"""Check that every vector drawable actually draws inside its canvas.

This exists because a set of icons shipped invisible. Material Symbols draws inside
the SVG box "0 -960 960 960" - above the origin, at negative y - and an Android
<vector> has no viewBox origin, so paths copied across unchanged end up entirely off
the canvas: the drawable is valid, the build is green, and nothing is painted. A
renderer that honours the viewBox (which is how it was checked at the time) shows the
glyph perfectly, so the mistake is invisible until it is on a device.

So: walk each path, apply the transforms of the groups it sits in, and insist that its
bounding box overlaps the viewport and stays inside it.

Usage: tools/check_icons.py [drawable-dir ...]
"""

from __future__ import annotations

import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID = "{http://schemas.android.com/apk/res/android}"

# number of parameters each SVG path command takes
ARGS = {
    "M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Q": 4, "T": 2, "A": 7, "Z": 0,
}

TOKEN = re.compile(r"[MmLlHhVvCcSsQqTtAaZz]|-?\d*\.?\d+(?:[eE][-+]?\d+)?")


def path_points(d: str) -> list[tuple[float, float]]:
    """Every coordinate the path touches, curves included as control points.

    Not a renderer: this only needs a bounding box, so control points approximate
    the curve badly enough to be safe and never optimistically too tight.
    """
    tokens = TOKEN.findall(d)
    points: list[tuple[float, float]] = []
    x = y = 0.0
    start = (0.0, 0.0)
    command = None
    i = 0
    while i < len(tokens):
        token = tokens[i]
        if token.isalpha():
            command = token
            i += 1
        if command is None:
            raise ValueError(f"path starts with a number: {d[:30]}")
        upper, relative = command.upper(), command.islower()
        count = ARGS[upper]
        if upper == "Z":
            x, y = start
            points.append((x, y))
            command = None
            continue
        params = []
        for _ in range(count):
            if i >= len(tokens) or tokens[i].isalpha():
                raise ValueError(f"{command} needs {count} numbers: {d[:30]}")
            params.append(float(tokens[i]))
            i += 1

        def place(px: float, py: float) -> tuple[float, float]:
            return (x + px, y + py) if relative else (px, py)

        if upper == "H":
            x = x + params[0] if relative else params[0]
            points.append((x, y))
        elif upper == "V":
            y = y + params[0] if relative else params[0]
            points.append((x, y))
        elif upper == "A":
            # rx ry rot large sweep x y - only the end point is on the path, but the
            # radii bound it, so add the corners of that box
            ex, ey = place(params[5], params[6])
            rx, ry = abs(params[0]), abs(params[1])
            points += [(ex, ey), (min(x, ex) - rx, min(y, ey) - ry),
                       (max(x, ex) + rx, max(y, ey) + ry)]
            x, y = ex, ey
        else:
            first = place(params[0], params[1])
            points.append(first)
            for k in range(2, count, 2):
                points.append(place(params[k], params[k + 1]))
            x, y = first
            if upper == "M":
                start = (x, y)
                command = "l" if relative else "L"
    return points


def matrix(element: ET.Element) -> tuple[float, float, float, float, float, float]:
    """The group transform, as (a, b, c, d, e, f) in Android's order:
    translate, then rotate about the pivot, then scale about the pivot."""
    def num(name: str, default: float) -> float:
        raw = element.get(ANDROID + name)
        return float(raw) if raw is not None else default

    sx, sy = num("scaleX", 1.0), num("scaleY", 1.0)
    px, py = num("pivotX", 0.0), num("pivotY", 0.0)
    tx, ty = num("translateX", 0.0), num("translateY", 0.0)
    rotation = math.radians(num("rotation", 0.0))

    cos, sin = math.cos(rotation), math.sin(rotation)
    # scale about the pivot
    a, b, c, d = sx * cos, sx * sin, -sy * sin, sy * cos
    e = px - (a * px + c * py)
    f = py - (b * px + d * py)
    # translate afterwards
    return a, b, c, d, e + tx, f + ty


def combine(
    outer: tuple[float, ...], inner: tuple[float, ...]
) -> tuple[float, float, float, float, float, float]:
    a1, b1, c1, d1, e1, f1 = outer
    a2, b2, c2, d2, e2, f2 = inner
    return (
        a1 * a2 + c1 * b2,
        b1 * a2 + d1 * b2,
        a1 * c2 + c1 * d2,
        b1 * c2 + d1 * d2,
        a1 * e2 + c1 * f2 + e1,
        b1 * e2 + d1 * f2 + f1,
    )


IDENTITY = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)


def check(path: Path, problems: list[str]) -> str:
    root = ET.parse(path).getroot()
    vw = float(root.get(ANDROID + "viewportWidth", "0"))
    vh = float(root.get(ANDROID + "viewportHeight", "0"))
    if vw <= 0 or vh <= 0:
        problems.append(f"{path.name}: no viewport")
        return "?"

    xs: list[float] = []
    ys: list[float] = []

    def walk(element: ET.Element, transform: tuple[float, ...]) -> None:
        for child in element:
            if child.tag == "group":
                walk(child, combine(transform, matrix(child)))
            elif child.tag == "path":
                d = child.get(ANDROID + "pathData") or ""
                if not d:
                    problems.append(f"{path.name}: a path has no pathData")
                    continue
                try:
                    points = path_points(d)
                except ValueError as error:
                    problems.append(f"{path.name}: {error}")
                    continue
                a, b, c, dd, e, f = transform
                for px, py in points:
                    xs.append(a * px + c * py + e)
                    ys.append(b * px + dd * py + f)

    walk(root, IDENTITY)
    if not xs:
        problems.append(f"{path.name}: nothing to draw")
        return "empty"

    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    # a glyph that pokes out of the canvas is clipped, which looks like a broken icon;
    # a couple of units of slack keeps hairlines on the edge legal
    if x0 < -2 or y0 < -2 or x1 > vw + 2 or y1 > vh + 2:
        problems.append(
            f"{path.name}: drawing spans ({x0:.0f},{y0:.0f})-({x1:.0f},{y1:.0f}) "
            f"but the canvas is {vw:.0f}x{vh:.0f}"
        )
    else:
        covered = (x1 - x0) * (y1 - y0)
        if covered < 0.02 * vw * vh:
            problems.append(
                f"{path.name}: only {covered / (vw * vh) * 100:.1f} % of the canvas is "
                "covered - the glyph is somewhere else"
            )
    return f"({x0:.0f},{y0:.0f})-({x1:.0f},{y1:.0f})"


def main(argv: list[str]) -> int:
    roots = [Path(p) for p in argv[1:]] or [
        Path(__file__).resolve().parent.parent / "manager/src/main/res/drawable"
    ]
    problems: list[str] = []
    checked = 0
    for root in roots:
        for path in sorted(root.glob("*.xml")):
            if path.name.startswith("ic_launcher_background"):
                continue
            box = check(path, problems)
            print(f"  {path.name:26} {box}")
            checked += 1
    if problems:
        for problem in problems:
            print(f"icons: FAILED - {problem}")
        return 1
    print(f"icons: ok, {checked} drawables inside their canvas")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
