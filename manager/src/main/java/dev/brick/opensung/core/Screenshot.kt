package dev.brick.opensung.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A screenshot taken with root `screencap`, published through MediaStore.
 *
 * Why this way:
 *  - root screencap needs no per-shot permission prompt and works over any app;
 *  - MediaStore insertion means the app owns the file, so it appears in the
 *    gallery immediately with no storage permission and no media-scan broadcast
 *    (that broadcast has been unreliable since Android 10).
 */
object Screenshot {

    /** Returns the name of the saved file, or null on failure. */
    fun capture(context: Context): String? {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = "opensung-$stamp.png"

        // capture to our cache first: screencap writes a PNG (screencap -p)
        val tmp = File(context.cacheDir, name)
        val shot = Root.run("su", "-c", "screencap -p '${tmp.absolutePath}'")
        val bitmap: Bitmap? = if (shot.ok && tmp.length() > 0) {
            BitmapFactory.decodeFile(tmp.absolutePath)
        } else {
            // some su builds drop the flag; retry through sh explicitly
            Root.su("/system/bin/screencap -p '${tmp.absolutePath}'")
            if (tmp.length() > 0) BitmapFactory.decodeFile(tmp.absolutePath) else null
        }

        try {
            if (bitmap == null) return null
            return publish(context, bitmap, name)
        } finally {
            bitmap?.recycle()
            tmp.delete()
        }
    }

    private fun publish(context: Context, bitmap: Bitmap, name: String): String? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/Screenshots"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: return null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            name
        } catch (t: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (ignored: Throwable) {
            }
            null
        }
    }
}
