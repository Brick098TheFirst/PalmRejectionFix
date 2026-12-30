package dev.brick.opensung.core

data class DeXTask(val id: Int, val pkg: String, val mode: String)

/** Pure parser for the `wm size` + filtered `dumpsys activity activities` task query. */
object DeXTaskParser {

    fun parse(output: String): Pair<List<DeXTask>, Pair<Int, Int>> {
        var width = 0
        var height = 0
        val tasks = ArrayList<DeXTask>()
        var section = 0
        for (raw in output.lineSequence()) {
            val line = raw.trim()
            if (line == "DEX_WM") {
                section = 1
                continue
            }
            if (line == "DEX_TASKS") {
                section = 2
                continue
            }
            if (section == 1) {
                val size = Regex("(\\d+)x(\\d+)").find(line) ?: continue
                width = size.groupValues[1].toInt()
                height = size.groupValues[2].toInt()
            } else if (section == 2 && line.startsWith("* Task{")) {
                val id = Regex("#(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val aff = Regex("A=\\d+:([^\\s}]+)").find(line)?.groupValues?.get(1) ?: continue
                val mode = Regex("\\bmode=([^\\s}]+)").find(line)?.groupValues?.get(1).orEmpty()
                tasks.add(DeXTask(id, aff, mode))
            }
        }
        return tasks to (width to height)
    }

    /** Centered, cascading desktop window bounds [left, top, right, bottom] for a new app. */
    fun initialBounds(screenW: Int, screenH: Int, cascade: Int): IntArray {
        val w = screenW.coerceAtLeast(320)
        val h = screenH.coerceAtLeast(320)
        val c = cascade.coerceIn(0, 4)
        val winW = (w * 0.66f).toInt().coerceAtLeast(480).coerceAtMost((w - 80).coerceAtLeast(320))
        val winH = (h * 0.68f).toInt().coerceAtLeast(480).coerceAtMost((h - 120).coerceAtLeast(320))
        val stepX = (w * 0.032f).toInt()
        val stepY = (h * 0.028f).toInt()
        val minLeft = (w * 0.03f).toInt()
        val maxLeft = (w - winW - minLeft).coerceAtLeast(minLeft)
        val minTop = (h * 0.04f).toInt()
        val maxTop = (h - winH - (h * 0.11f).toInt()).coerceAtLeast(minTop)
        val left = ((w - winW) / 2 + c * stepX).coerceIn(minLeft, maxLeft)
        val top = (((h - winH) / 2 * 0.85f).toInt() + c * stepY).coerceIn(minTop, maxTop)
        val right = (left + winW).coerceAtMost(w)
        val bottom = (top + winH).coerceAtMost(h)
        return intArrayOf(left, top, right, bottom)
    }
}
