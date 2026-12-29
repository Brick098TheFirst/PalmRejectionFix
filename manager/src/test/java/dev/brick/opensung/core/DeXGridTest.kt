package dev.brick.opensung.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DeXGridTest {
    @Test fun addFillsFirstEmptyCellThenAppends() {
        var grid = DeXGrid.add(emptyList(), "a")
        assertEquals(listOf("a"), grid)
        grid = DeXGrid.add(grid, "b")
        assertEquals(listOf("a", "b"), grid)
        grid = DeXGrid.move(grid, 0, 3)
        assertEquals(listOf("", "b", "", "a"), grid)
        grid = DeXGrid.add(grid, "c")
        assertEquals(listOf("c", "b", "", "a"), grid)
        assertEquals(grid, DeXGrid.add(grid, "c"))
    }

    @Test fun moveSwapsOccupiedCellsAndPreservesGaps() {
        val grid = listOf("a", "", "b", "", "c")
        assertEquals(listOf("b", "", "a", "", "c"), DeXGrid.move(grid, 0, 2))
        assertEquals(listOf("c", "", "b", "", "a"), DeXGrid.move(grid, 0, 4))
        assertEquals(listOf("a", "b", "", "", "c"), DeXGrid.move(grid, 2, 1))
        assertEquals(listOf("a", "", "", "", "c", "", "", "", "", "b"), DeXGrid.move(grid, 2, 9))
    }

    @Test fun removeClearsCellAndTrimsTrailingEmpties() {
        assertEquals(listOf("a", "", "c"), DeXGrid.remove(listOf("a", "b", "c"), "b"))
        assertEquals(emptyList<String>(), DeXGrid.remove(listOf("a"), "a"))
        assertEquals(listOf("a", "b"), DeXGrid.remove(listOf("a", "b"), "missing"))
    }
}
