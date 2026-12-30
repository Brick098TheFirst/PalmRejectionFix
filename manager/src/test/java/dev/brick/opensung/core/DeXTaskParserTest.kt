package dev.brick.opensung.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeXTaskParserTest {

    private val sample = """
        DEX_WM
        Physical size: 1600x2560
        Override size: 1600x2400
        DEX_TASKS
        * Task{4a1c2d3 #12 type=standard A=10164:com.example.app U=0 visible=true mode=freeform translucent=false sz=2}
        * Task{4a1c2d3 #13 type=standard A=10164:com.example.app U=0 visible=false mode=fullscreen translucent=false sz=1}
        * Task{4a1c2d3 #3 type=home A=1000:com.android.launcher3 U=0 visible=false mode=fullscreen translucent=false sz=1}
    """.trimIndent()

    @Test fun parsesSizeAndTaskHeaders() {
        val (tasks, size) = DeXTaskParser.parse(sample)
        assertEquals(1600, size.first)
        assertEquals(2400, size.second)
        assertEquals(3, tasks.size)
        assertEquals(DeXTask(12, "com.example.app", "freeform"), tasks[0])
        assertEquals("fullscreen", tasks[1].mode)
        assertEquals(DeXTask(3, "com.android.launcher3", "fullscreen"), tasks[2])
    }

    @Test fun taskWithoutModeIsStillParsedWithEmptyMode() {
        val (tasks, _) = DeXTaskParser.parse(
            "DEX_WM\nPhysical size: 1000x1000\nDEX_TASKS\n" +
                "* Task{aa #7 type=standard A=100:com.x U=0 visible=true}\n"
        )
        assertEquals(1, tasks.size)
        assertEquals("", tasks[0].mode)
    }

    @Test fun initialBoundsAreOnScreenAndCascade() {
        val b0 = DeXTaskParser.initialBounds(2560, 1600, 0)
        val b2 = DeXTaskParser.initialBounds(2560, 1600, 2)
        for (b in listOf(b0, b2)) {
            assertTrue(b[0] >= 0 && b[1] >= 0)
            assertTrue(b[2] <= 2560 && b[3] <= 1600)
            assertTrue(b[2] - b[0] >= 480)
            assertTrue(b[3] - b[1] >= 480)
        }
        assertTrue(b2[0] > b0[0])
        assertTrue(b2[1] > b0[1])
        // small screen still clamps to the display
        val small = DeXTaskParser.initialBounds(360, 640, 4)
        assertTrue(small[0] >= 0 && small[2] <= 360)
    }
}
