package dev.brick.opensung.overlay

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Reads `opensungd -p` and turns it into pointer positions.
 *
 * The app cannot read /dev/input itself, so it asks the module's daemon for a
 * normalised stream over a root shell: `x y pressure inRange` per report, where
 * x and y are 0..10000. That one long-lived process is the whole cost, and it
 * restarts itself if the daemon binary is replaced by a module update.
 */
class PointerStream(
    private val binary: String,
    private val onPoint: (x: Int, y: Int, pressure: Int, inRange: Boolean) -> Unit,
    private val onDevice: (String) -> Unit,
) {

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var process: Process? = null

    val isRunning: Boolean get() = running && thread?.isAlive == true

    fun start() {
        if (isRunning) return
        running = true
        thread = Thread({ loop() }, "pointer-stream").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try {
            process?.destroy()
        } catch (t: Throwable) {
        }
        process = null
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        while (running) {
            try {
                val proc = ProcessBuilder("su", "-c", "$binary -p")
                    .redirectErrorStream(true)
                    .start()
                process = proc
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    while (running) {
                        val line = reader.readLine() ?: break
                        parse(line)?.let { (x, y, pressure, near) ->
                            onPoint(x, y, pressure, near)
                        }
                        if (line.startsWith("# device ")) onDevice(line.removePrefix("# device ").trim())
                    }
                }
                proc.waitFor()
            } catch (t: Throwable) {
                // root refused, module gone, binary replaced: try again shortly
            }
            process = null
            if (!running) break
            try {
                Thread.sleep(2000)
            } catch (t: InterruptedException) {
                break
            }
        }
    }

    private fun parse(line: String): IntArray4? {
        if (line.isEmpty() || line[0] == '#') return null
        val parts = line.trim().split(' ')
        if (parts.size < 4) return null
        val x = parts[0].toIntOrNull() ?: return null
        val y = parts[1].toIntOrNull() ?: return null
        val pressure = parts[2].toIntOrNull() ?: 0
        val near = parts[3].toIntOrNull() ?: 0
        return IntArray4(x, y, pressure, near == 1)
    }

    /** A tiny quad, to avoid allocating a list per event. */
    private class IntArray4(val x: Int, val y: Int, val pressure: Int, val near: Boolean)

    private operator fun IntArray4.component1() = x
    private operator fun IntArray4.component2() = y
    private operator fun IntArray4.component3() = pressure
    private operator fun IntArray4.component4() = near
}
