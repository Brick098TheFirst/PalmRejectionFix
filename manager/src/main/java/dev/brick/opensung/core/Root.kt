package dev.brick.opensung.core

import android.util.Base64
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Everything the app does to the module goes through here.
 *
 * The app runs as an ordinary untrusted app: it cannot read /data/adb (root only)
 * and cannot restart the daemon, so each of those is a root command.
 *
 * A root shell is opened once and kept alive, and every command is written to it.
 * Spawning a fresh `su` process per read/write meant a whole screen refresh could
 * start a dozen of them - and on a setup where Magisk had not persisted the
 * grant (a sideloaded APK, or a module install whose policy write failed), that
 * was a superuser prompt per call. One persistent shell asks at most once; if
 * access is refused, [RETRY_COOLDOWN_MS] passes before another prompt is even
 * considered, so a refresh cannot turn into a prompt storm either.
 *
 * Every entry point is blocking and must be called from a background dispatcher.
 */
object Root {

    data class Result(val code: Int, val out: String) {
        val ok: Boolean get() = code == 0
    }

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

    /** After a refused/timed-out shell, wait this long before prompting again. */
    private const val RETRY_COOLDOWN_MS = 30_000L

    private const val MARK = "__OPENSUNG_DONE_"
    private const val EOF = "\u0000__OPENSUNG_EOF__"

    private val lock = Any()

    private class Session(process: Process) {
        val input = BufferedWriter(OutputStreamWriter(process.outputStream))
        val lines = LinkedBlockingQueue<String>()
    }

    private var process: Process? = null
    private var session: Session? = null
    private var token = 0L
    private var deniedUntil = 0L

    /** True only when a root shell is already open; never starts or prompts for root. */
    val isActive: Boolean
        get() = synchronized(lock) { session != null && process?.isAlive == true }

    /** Run one command in the persistent shell. Caller must not hold [lock]. */
    fun su(script: String, timeoutS: Long = TIMEOUT_S): Result =
        synchronized(lock) { shellLocked(script, timeoutS) }

    /** Run a command, never throwing: failures come back as a non-zero code. */
    fun run(vararg argv: String): Result {
        // `su -c <script>` and a bare `su` both belong in the persistent shell;
        // anything else is a plain local process (nothing else is used today).
        if (argv.isNotEmpty() && argv[0] == "su") {
            val script = when {
                argv.size >= 3 && argv[1] == "-c" -> argv[2]
                argv.size == 1 -> "id"
                else -> null
            }
            if (script != null) return su(script)
        }
        return try {
            val p = ProcessBuilder(*argv).redirectErrorStream(true).start()
            var out = ""
            val reader = Thread {
                out = try {
                    p.inputStream.bufferedReader().use { it.readText() }
                } catch (t: Throwable) {
                    ""
                }
            }
            reader.isDaemon = true
            reader.start()
            if (!p.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                reader.join(500)
                Result(-1, "timed out after ${TIMEOUT_S}s")
            } else {
                reader.join(500)
                Result(p.exitValue(), out)
            }
        } catch (t: Throwable) {
            Result(-1, t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * Is a working root shell available?
     *
     * While a refusal is in its cooldown this answers false without starting a
     * new `su`, so merely opening the app again does not bring the prompt back.
     */
    fun available(): Boolean {
        if (inCooldown()) return false
        return su("id").out.contains("uid=0")
    }

    /**
     * Forget a previous refusal and try to open a shell again. Called explicitly
     * from Advanced -> Setup -> Refresh, never from an automatic refresh.
     */
    fun retry() = synchronized(lock) {
        deniedUntil = 0L
        closeLocked()
    }

    fun readFile(path: String): String = su("cat '$path' 2>/dev/null").out

    /** Read a binary file as root (a pointer image, typically). */
    fun readBytes(path: String): ByteArray? = try {
        val encoded = su("base64 '$path' 2>/dev/null").out
        if (encoded.isBlank()) null else Base64.decode(encoded, Base64.DEFAULT)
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
            // Write next to the destination, then rename: the daemon must never read
            // half a config or menu file while the app is saving it.
            val staging = "$path.tmp-${System.nanoTime()}"
            val r = su(
                "cp '${tmp.absolutePath}' '$staging' && chmod 600 '$staging' && " +
                    "mv -f '$staging' '$path'",
            )
            if (!r.ok) su("rm -f '$staging' 2>/dev/null")
            r.ok
        } catch (t: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }

    // --- persistent shell -----------------------------------------------------

    private fun inCooldown(): Boolean = deniedUntil != 0L && System.currentTimeMillis() < deniedUntil

    private fun denyLocked() {
        deniedUntil = System.currentTimeMillis() + RETRY_COOLDOWN_MS
    }

    private fun closeLocked() {
        session = null
        val p = process
        process = null
        try {
            p?.destroyForcibly()
        } catch (_: Throwable) {
        }
    }

    private fun startLocked(): Session? {
        val current = session
        val p = process
        if (current != null && p != null && p.isAlive) return current
        closeLocked()
        val started = try {
            ProcessBuilder("su").redirectErrorStream(true).start()
        } catch (t: Throwable) {
            denyLocked()
            return null
        }
        val s = Session(started)
        val reader = Thread {
            try {
                BufferedReader(InputStreamReader(started.inputStream)).use { input ->
                    while (true) {
                        val line = input.readLine() ?: break
                        s.lines.put(line)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                s.lines.offer(EOF)
            }
        }
        reader.isDaemon = true
        reader.name = "root-shell"
        reader.start()
        process = started
        session = s
        return s
    }

    private fun shellLocked(script: String, timeoutS: Long): Result {
        if (inCooldown()) return Result(-1, "root access not granted")
        val s = startLocked() ?: return Result(-1, "could not start a root shell")
        token++
        val id = token
        val mark = "$MARK${id}__"
        try {
            s.input.write(script)
            if (!script.endsWith("\n")) s.input.write("\n")
            // The marker carries the exit status of the script; the leading newline
            // means it always starts a line of its own even if the script did not
            // end with one.
            s.input.write("printf '\\n$mark%d\\n' \"\$?\"\n")
            s.input.flush()
        } catch (t: Throwable) {
            closeLocked()
            denyLocked()
            return Result(-1, t.message ?: "root shell write failed")
        }

        val out = StringBuilder()
        val deadline = System.nanoTime() + timeoutS * 1_000_000_000L
        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) {
                closeLocked()
                denyLocked()
                return Result(-1, "timed out after ${timeoutS}s (a superuser prompt nobody answered?)")
            }
            val line = try {
                s.lines.poll(remaining, TimeUnit.NANOSECONDS)
            } catch (t: Throwable) {
                null
            } ?: continue
            if (line === EOF) {
                closeLocked()
                denyLocked()
                return Result(-1, "root shell closed before answering (superuser access denied?)")
            }
            if (line.startsWith(mark)) {
                deniedUntil = 0L
                val code = line.substring(mark.length).trim().toIntOrNull() ?: -1
                // drop the single newline the marker's printf added
                if (out.isNotEmpty() && out[out.length - 1] == '\n') out.setLength(out.length - 1)
                return Result(code, out.toString())
            }
            out.append(line).append('\n')
        }
    }
}
