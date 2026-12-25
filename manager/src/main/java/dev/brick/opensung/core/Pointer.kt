package dev.brick.opensung.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri

/**
 * The hover pointer: either the user's own image or one of five drawn shapes.
 *
 * Samsung's "Pointer" is a small dot that follows the pen above the glass. This
 * does the same from the app side, because the daemon is the only thing that can
 * read the digitiser and the app is the only thing that can draw.
 */
object Pointer {

    /** Build the cursor for the current settings, at the right pixel size. */
    fun bitmap(context: Context, prefs: Prefs): Bitmap? {
        val density = context.resources.displayMetrics.density
        val size = (prefs.pointerSizeDp * density).toInt().coerceIn(8, 512)
        if (prefs.pointerKind == PointerKind.IMAGE) {
            return uploadedImage(size)
        }
        return shape(prefs, size, density)
    }

    fun uploadedImage(size: Int): Bitmap? {
        val bytes = Root.readBytes(ModuleConfig.POINTER_IMAGE) ?: return null
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return Bitmap.createScaledBitmap(decoded, size, size, true)
    }

    /** Store an image the user picked, so it survives a reboot and a reinstall. */
    fun saveImage(context: Context, uri: Uri): Boolean = try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes == null || bytes.isEmpty()) {
            false
        } else if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) {
            false
        } else {
            Root.writeBytes(ModuleConfig.POINTER_IMAGE, bytes, context.cacheDir)
        }
    } catch (t: Throwable) {
        false
    }

    fun clearImage(): Boolean = Root.su("rm -f '${ModuleConfig.POINTER_IMAGE}'").ok

    private fun shape(prefs: Prefs, size: Int, density: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val stroke = (prefs.pointerStrokeDp * density).coerceAtLeast(1f)
        val colour = prefs.pointerColor

        // a dark halo under the glyph keeps it visible on white pages
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke + 2f
            this.color = Color.argb(110, 0, 0, 0)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            this.color = colour
            strokeCap = Paint.Cap.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = colour
        }

        fun ring(radius: Float) {
            canvas.drawCircle(c, c, radius, halo)
            canvas.drawCircle(c, c, radius, paint)
        }

        when (prefs.pointerKind) {
            PointerKind.DOT -> {
                canvas.drawCircle(c, c, size * 0.16f + 1f, halo.apply { style = Paint.Style.FILL })
                canvas.drawCircle(c, c, size * 0.16f, fill)
            }

            PointerKind.RING -> ring(size * 0.42f)

            PointerKind.CROSS -> {
                val arm = size * 0.46f
                listOf(halo, paint).forEach { p ->
                    canvas.drawLine(c - arm, c, c + arm, c, p)
                    canvas.drawLine(c, c - arm, c, c + arm, p)
                }
            }

            PointerKind.CROSSHAIR -> {
                ring(size * 0.40f)
                val inner = size * 0.10f
                val outer = size * 0.30f
                listOf(halo, paint).forEach { p ->
                    canvas.drawLine(c - outer, c, c - inner, c, p)
                    canvas.drawLine(c + inner, c, c + outer, c, p)
                    canvas.drawLine(c, c - outer, c, c - inner, p)
                    canvas.drawLine(c, c + inner, c, c + outer, p)
                }
            }

            PointerKind.SQUARE -> {
                val inset = size * 0.12f
                val rect = RectF(inset, inset, size - inset, size - inset)
                canvas.drawRoundRect(rect, size * 0.10f, size * 0.10f, halo)
                canvas.drawRoundRect(rect, size * 0.10f, size * 0.10f, paint)
            }

            PointerKind.IMAGE -> Unit /* handled by uploadedImage() */
        }
        return bitmap
    }
}
