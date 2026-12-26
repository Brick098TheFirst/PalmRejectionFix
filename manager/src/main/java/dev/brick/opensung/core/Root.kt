package dev.brick.opensung.core

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Everything the app does to the module goes through here.
 *
 * The app runs as an ordinary untrusted app: it cannot read /data/adb (root only)
 * and cannot restart the daemon, so each of those is a single `su -c` call. Every
 * entry point is blocking and must be called from a background dispatcher.
 */
object Root {

    data class Result(val code: Int, val out: String) {
        val ok: Boolean get() = code == 0
    }

    /** Is a working root shell available? */
    fun available(): Boolean = run("su", "-c", "id").out.contains("uid=0")

    /**
     * How long a root call may take before it is given up on.
     *
     * A superuser prompt that nobody answers used to hang the caller for ever, and
     * the caller is usually the hover service: no icon, no menu, and nothing in the
     * UI to say why. The module grants root to this app when it installs (and again
     * on every boot), so a prompt should not appear at all - this is the belt for
     * when it does.
     */
    private const val TIMEOUT_S = 20L

    /** Run a command, never throwing: failures come back as a non-zero code. */
    fun run(vararg argv: String): Result = try {
        val process = ProcessBuilder(*argv).redirectErrorStream(true).start()
        // the output has to be drained on its own thread: reading it inline blocks
        // on a process that is waiting for a prompt
        var out = ""
        val reader = Thread {
            out = try {
                process.inputStream.bufferedReader().use { it.readText() }
            } catch (t: Throwable) {
                ""
            }
        }
        reader.isDaemon = true
        reader.start()
        if (!process.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            reader.join(500)
            Result(-1, "timed out after ${TIMEOUT_S}s (a superuser prompt nobody answered?)")
        } else {
            reader.join(500)
            Result(process.exitValue(), out)
        }
    } catch (t: Throwable) {
        Result(-1, t.message ?: t.javaClass.simpleName)
    }

    /** Run a shell script as root. */
    fun su(script: String): Result = run("su", "-c", script)

    fun readFile(path: String): String = su("cat '$path' 2>/dev/null").out

    /** Read a binary file as root (a pointer image, typically). */
    fun readBytes(path: String): ByteArray? = try {
        val process = ProcessBuilder("su", "-c", "cat '$path' 2>/dev/null").start()
        val bytes = process.inputStream.use { it.readBytes() }
        process.waitFor()
        if (bytes.isEmpty()) null else bytes
    } catch (t: Throwable) {
        null
    }

    /** Write binary content as root, through a temp file in our own cache. */
    fun writeBytes(path: String, bytes: ByteArray, cacheDir: File): Boolean {
        val tmp = File(cacheDir, "blob-${System.nanoTime()}.tmp")
        return try {
            tmp.writeBytes(bytes)
            tmp.setReadable(true, false)
            su("cp '${tmp.absolutePath}' '$path' && chmod 600 '$path'").ok
        } catch (t: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }

    /**
     * Write a file as root through a temp file in our own cache: passing the
     * content through the shell would need quoting, a file needs none.
     */
    fun writeFile(path: String, content: String, cacheDir: File): Boolean {
        val tmp = File(cacheDir, "write-${System.nanoTime()}.tmp")
        return try {
            tmp.writeText(content)
            tmp.setReadable(true, false)
            val r = su("cp '${tmp.absolutePath}' '$path' && chmod 600 '$path'")
            r.ok
        } catch (t: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }
}
