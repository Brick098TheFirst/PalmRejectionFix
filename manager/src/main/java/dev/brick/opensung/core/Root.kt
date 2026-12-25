package dev.brick.opensung.core

import java.io.File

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

    /** Run a command, never throwing: failures come back as a non-zero code. */
    fun run(vararg argv: String): Result = try {
        val process = ProcessBuilder(*argv).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().use { it.readText() }
        Result(process.waitFor(), out)
    } catch (t: Throwable) {
        Result(-1, t.message ?: t.javaClass.simpleName)
    }

    /** Run a shell script as root. */
    fun su(script: String): Result = run("su", "-c", script)

    fun readFile(path: String): String = su("cat '$path' 2>/dev/null").out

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
