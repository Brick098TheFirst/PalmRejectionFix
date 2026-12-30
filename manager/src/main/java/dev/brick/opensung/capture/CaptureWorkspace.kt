package dev.brick.opensung.capture

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.brick.opensung.BuildConfig
import dev.brick.opensung.core.OpensungNotes
import dev.brick.opensung.core.Screenshot
import dev.brick.opensung.core.ScreenshotA11yService
import dev.brick.opensung.core.Store
import dev.brick.opensung.overlay.HoverService
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Shared entry point for Smart Select, Screen Write, Quick Note and pin-to-screen.
 *
 * The daemon tells the app that a gesture happened; this object deals with the Android
 * part. The bitmap comes from Android's accessibility screenshot API where possible,
 * otherwise root screencap. Everything is saved into an app-private cache first, so a
 * sharing chooser reads a stable file through FileProvider rather than a descriptor the
 * overlay service might delete. Capture itself never requires a Magisk prompt: a
 * persistent root shell is only needed by the fallback route.
 */
object CaptureWorkspace {
    const val SELECT = "select"
    const val WRITE = "write"
    const val NOTE = "note"

    private val capturing = AtomicBoolean(false)

    /** Start an action on a new task; failures come back as a toast, not a dead menu. */
    fun launch(context: Context, mode: String, onDone: (() -> Unit)? = null) {
        val appContext = context.applicationContext
        if (!capturing.compareAndSet(false, true)) {
            onDone?.invoke()
            return
        }
        thread(name = "capture") {
            if (ScreenshotA11yService.captureFrame { frame ->
                    thread(name = "capture-save") {
                        // Android returns a null/error for displays it cannot capture;
                        // root remains a real fallback rather than a blank editor.
                        saveAndOpen(
                            appContext,
                            frame ?: Screenshot.rootBitmap(appContext),
                            mode,
                            onDone,
                        )
                    }
                }) {
                return@thread
            }
            val frame = Screenshot.rootBitmap(appContext)
            saveAndOpen(appContext, frame, mode, onDone)
        }
    }

    /** Create a page without a screenshot: handwritten notes live separately from images. */
    fun launchNote(context: Context, onDone: (() -> Unit)? = null) {
        val appContext = context.applicationContext
        // Default integration: Quick Note is a new note in Opensung Notes when it is
        // installed. The built-in pen page stays as the fallback (or when turned off).
        if (Store.load(appContext).quickNoteInNotes && OpensungNotes.isInstalled(appContext)) {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())
            if (OpensungNotes.openNewNote(appContext, title = "Quick note $stamp")) {
                onDone?.invoke()
                return
            }
        }
        if (!capturing.compareAndSet(false, true)) {
            onDone?.invoke()
            return
        }
        thread(name = "note") {
            val metrics = appContext.resources.displayMetrics
            val width = metrics.widthPixels.coerceAtLeast(1)
            val height = metrics.heightPixels.coerceAtLeast(1)
            val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            page.eraseColor(0xFFF9F8F4.toInt())
            saveAndOpen(appContext, page, NOTE, onDone)
        }
    }

    /**
     * Decode an action from a menu slot or gesture. All actions use this same workspace,
     * so their save/pin/share behaviour cannot drift between the floating menu and the
     * Pen tab.
     */
    fun launch(
        context: Context,
        action: dev.brick.opensung.core.Slot,
        onDone: (() -> Unit)? = null,
    ) {
        when (action.type) {
            SELECT -> launch(context, SELECT, onDone)
            WRITE -> launch(context, WRITE, onDone)
            NOTE -> launchNote(context, onDone)
            "notes" -> {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())
                if (!OpensungNotes.openNewNote(context, title = "Opensung note $stamp")) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(context, "Opensung Notes is not installed", Toast.LENGTH_SHORT).show()
                    }
                }
                onDone?.invoke()
            }
            "notesapp" -> {
                if (!OpensungNotes.openApp(context)) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(context, "Opensung Notes is not installed", Toast.LENGTH_SHORT).show()
                    }
                }
                onDone?.invoke()
            }
            else -> onDone?.invoke()
        }
    }

    private fun saveAndOpen(
        context: Context,
        bitmap: Bitmap?,
        mode: String,
        onDone: (() -> Unit)?,
    ) {
        val file = try {
            if (bitmap == null) null else writePng(context, bitmap, "source")
        } catch (t: Throwable) {
            null
        } finally {
            bitmap?.recycle()
            capturing.set(false)
        }
        if (file == null) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(context, "Could not capture the screen", Toast.LENGTH_SHORT).show()
                onDone?.invoke()
            }
            return
        }
        onDone?.invoke()
        val editorMode = when (mode) {
            SELECT -> SELECT
            NOTE -> NOTE
            else -> WRITE
        }
        try {
            context.startActivity(
                Intent(context, CaptureActivity::class.java)
                    .putExtra(CaptureActivity.EXTRA_MODE, editorMode)
                    .putExtra(CaptureActivity.EXTRA_SOURCE, file.absolutePath)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        } catch (t: Throwable) {
            Toast.makeText(context, "Could not open the capture tools", Toast.LENGTH_SHORT).show()
        }
    }

    /** Save the rendered image into Pictures/<folder>; no storage permission is needed. */
    fun save(context: Context, bitmap: Bitmap, folder: String = "Opensung"): Boolean = try {
        val name = "opensung-${
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        }.png"
        Screenshot.publish(context, bitmap, name, folder = folder) != null
    } catch (t: Throwable) {
        false
    }

    /** Save the rendered image as a real new note in Opensung Notes. */
    fun saveToNotes(context: Context, bitmap: Bitmap, baseTitle: String? = null): Boolean = try {
        val image = uri(context, writePng(context, bitmap, "note"))
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())
        val title = "${baseTitle?.takeIf { it.isNotBlank() } ?: "Opensung note"} $stamp"
        OpensungNotes.openNewNote(context, image, "image/png", title)
    } catch (t: Throwable) {
        false
    }

    /** Copy image content, which Android can paste into compatible chat and note apps. */
    fun copy(context: Context, bitmap: Bitmap): Boolean = try {
        val uri = writePng(context, bitmap, "copy")
        val public = uri(context, uri)
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        manager.setPrimaryClip(ClipData.newUri(context.contentResolver, "Pen selection", public))
        true
    } catch (t: Throwable) {
        false
    }

    fun share(context: Context, bitmap: Bitmap): Boolean = try {
        val image = uri(context, writePng(context, bitmap, "share"))
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, image)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newUri(context.contentResolver, "Pen capture", image) }
        context.startActivity(
            Intent.createChooser(send, "Share pen capture").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (t: Throwable) {
        false
    }

    /** Hand the selected image to the same window owner as the pen menu. */
    fun pin(context: Context, bitmap: Bitmap): Boolean = try {
        val image = writePng(context, bitmap, "pinned")
        context.startService(
            Intent(context, HoverService::class.java)
                .setAction(HoverService.ACTION_PIN)
                .putExtra(HoverService.EXTRA_PATH, image.absolutePath),
        )
        true
    } catch (t: Throwable) {
        false
    }

    private fun writePng(context: Context, bitmap: Bitmap, reason: String): File {
        val folder = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(folder, "$reason-${System.nanoTime()}.png")
        FileOutputStream(file).use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw IllegalStateException("PNG compression failed")
            }
        }
        file.deleteOnExit()
        return file
    }

    private fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(
        context,
        "${BuildConfig.APPLICATION_ID}.files",
        file,
    )
}
