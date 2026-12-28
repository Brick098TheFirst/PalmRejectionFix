package dev.brick.opensung.capture

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure geometries for the vector ink layer.
 *
 * Kept out of [CaptureCanvasView] so the Math Solver/handwriting/eraser rules can be
 * unit-tested on the JVM without an Android framework. Coordinates are page pixels.
 */
object InkUnits {
    /** Points of a polyline, simplified with Ramer-Douglas-Peucker (squared tolerance). */
    fun simplify(points: List<CaptureCanvasView.Sample>, tolerance: Float): List<CaptureCanvasView.Sample> {
        if (points.size <= 2) return points
        val sq = tolerance * tolerance
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.add(0 to points.size - 1)
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            var maxDist = 0f
            var index = -1
            val a = points[start]
            val b = points[end]
            for (i in start + 1 until end) {
                val p = points[i]
                val d = if (b.x == a.x && b.y == a.y) {
                    hypot(p.x - a.x, p.y - a.y)
                } else {
                    lineDistance(a.x, a.y, b.x, b.y, p.x, p.y)
                }
                if (d > maxDist) {
                    maxDist = d
                    index = i
                }
            }
            if (index >= 0 && maxDist * maxDist > sq) {
                keep[index] = true
                stack.add(start to index)
                stack.add(index to end)
            }
        }
        val out = ArrayList<CaptureCanvasView.Sample>()
        for (i in points.indices) if (keep[i]) out.add(points[i])
        return out
    }

    fun lineDistance(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val them = hypot(dx, dy)
        if (them < 1e-6f) return hypot(px - ax, py - ay)
        return abs(dx * (py - ay) - dy * (px - ax)) / them
    }

    /**
     * Erase [points] by a circular eraser with centre ([cx], [cy]) and radius [radius]
     * in page pixels. Returns the surviving pieces: an untouched stroke comes back
     * identical, a touched one is split around the erased segment so partial-stroke
     * erasing works (Samsung Notes' erase-by-area instead of whole-stroke deletion).
     */
    fun erasePieces(
        points: List<CaptureCanvasView.Sample>,
        cx: Float,
        cy: Float,
        radius: Float,
    ): List<List<CaptureCanvasView.Sample>> {
        if (points.isEmpty()) return emptyList()
        // Single sample (tap/dot): either gone or kept whole.
        if (points.size == 1) {
            val p = points[0]
            return if (hypot(p.x - cx, p.y - cy) <= radius) emptyList() else listOf(points)
        }
        var untouched = true
        for (p in points) {
            if (hypot(p.x - cx, p.y - cy) <= radius) {
                untouched = false
                break
            }
        }
        if (untouched) {
            // Check segment-to-circle distance for straight jumps too.
            for (i in 1 until points.size) {
                if (segmentDistance(cx, cy, points[i - 1].x, points[i - 1].y, points[i].x, points[i].y) <= radius) {
                    untouched = false
                    break
                }
            }
        }
        if (untouched) return listOf(points)

        val pieces = ArrayList<List<CaptureCanvasView.Sample>>()
        var current = ArrayList<CaptureCanvasView.Sample>()
        for (i in points.indices) {
            val p = points[i]
            val inside = hypot(p.x - cx, p.y - cy) <= radius
            if (!inside) {
                if (current.isEmpty() && i > 0) {
                    // Re-enter the circle boundary where the stroke crosses it: keep a
                    // point just outside so the surviving piece meets the cut cleanly.
                    val prev = points[i - 1]
                    val boundary = boundaryPoint(prev, p, cx, cy, radius)
                    if (boundary != null) current.add(boundary)
                }
                current.add(p)
            } else {
                if (current.isNotEmpty()) {
                    val prev = points[i - 1]
                    val boundary = boundaryPoint(p, prev, cx, cy, radius)
                    if (boundary != null) current.add(boundary)
                    if (current.size >= 2) pieces.add(current)
                    current = ArrayList()
                }
            }
        }
        if (current.isNotEmpty()) {
            if (current.size >= 2 || hypot(current[0].x - cx, current[0].y - cy) > radius) {
                pieces.add(current)
            }
        }
        return pieces.filter { it.isNotEmpty() }
    }

    /** Distance from a circle centre to the segment a-b. */
    fun segmentDistance(cx: Float, cy: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-9f) return hypot(cx - ax, cy - ay)
        val t = (((cx - ax) * dx + (cy - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(cx - (ax + dx * t), cy - (ay + dy * t))
    }

    /** Point on segment from [outside] into [inside] at exactly [radius] from centre. */
    private fun boundaryPoint(
        insideOrPrev: CaptureCanvasView.Sample,
        other: CaptureCanvasView.Sample,
        cx: Float,
        cy: Float,
        radius: Float,
    ): CaptureCanvasView.Sample? {
        // Solve |a + t(b-a) - c|^2 = r^2 for t in [0,1], return the root nearest 0
        // (the point just outside the circle).
        val ax = insideOrPrev.x - cx
        val ay = insideOrPrev.y - cy
        val bx = other.x - cx
        val by = other.y - cy
        val dx = bx - ax
        val dy = by - ay
        val a = dx * dx + dy * dy
        if (a < 1e-9f) return null
        val b = 2f * (ax * dx + ay * dy)
        val c = ax * ax + ay * ay - radius * radius
        val disc = b * b - 4f * a * c
        if (disc < 0f) return null
        val root = (-b - kotlin.math.sqrt(disc)) / (2f * a)
        val t = root.coerceIn(0f, 1f)
        return CaptureCanvasView.Sample(
            insideOrPrev.x + dx * t,
            insideOrPrev.y + dy * t,
            insideOrPrev.pressure,
        )
    }

    /** Bounding box of a stroke, or null when empty. */
    fun bounds(points: List<CaptureCanvasView.Sample>): FloatArray? {
        if (points.isEmpty()) return null
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (p in points) {
            l = min(l, p.x)
            t = min(t, p.y)
            r = max(r, p.x)
            b = max(b, p.y)
        }
        return floatArrayOf(l, t, r, b)
    }
}
