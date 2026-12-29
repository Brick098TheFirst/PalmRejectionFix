package dev.brick.opensung.core

/** Pure grid operations for the Opensung DeX desktop. Empty strings are empty cells. */
object DeXGrid {

    fun add(grid: List<String>, pkg: String): List<String> {
        if (pkg.isEmpty() || pkg in grid) return grid
        val out = grid.toMutableList()
        val empty = out.indexOfFirst { it.isEmpty() }
        if (empty >= 0) out[empty] = pkg else out.add(pkg)
        return out
    }

    fun remove(grid: List<String>, pkg: String): List<String> {
        val out = grid.toMutableList()
        val index = out.indexOf(pkg)
        if (index >= 0) out[index] = ""
        return trim(out)
    }

    /** Move [from] to slot [to]; if [to] is occupied the two icons swap. */
    fun move(grid: List<String>, from: Int, to: Int): List<String> {
        if (from !in grid.indices || to < 0 || from == to) return trim(grid.toMutableList())
        val out = grid.toMutableList()
        while (out.size <= to) out.add("")
        val item = out[from]
        out[from] = out[to]
        out[to] = item
        return trim(out)
    }

    private fun trim(list: MutableList<String>): List<String> {
        while (list.isNotEmpty() && list.last().isEmpty()) list.removeAt(list.lastIndex)
        return list
    }
}
