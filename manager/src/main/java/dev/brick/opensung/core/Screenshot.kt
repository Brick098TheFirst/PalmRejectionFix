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
 * A screenshot, the way the tablet already takes one.
 *
 * System first: [ScreenshotA11yService] asks SystemUI to run its own screenshot, so the
 * screen flashes, the thumbnail appears and the file lands wherever the user configured
 * screenshots to go - identical to pressing the hardware combination. Only when that
 * service is not connected does this fall back to root `screencap` plus a MediaStore
 * insert, which produces the same PNG without the system's animation.
 *
 * The root path:
 *
 * Why this way:
 *  - root screencap needs no per-shot permission prompt and works over any app;
 *  - MediaStore insertion means the app owns the file, so it appears in the
 *    gallery immediately with no storage permission and no media-scan broadcast
 *    (that broadcast has been unreliable since Android 10).
 */
object Screenshot {

    /** What happened, for the toast the caller shows. */
    enum class Result { SYSTEM, SAVED, FAILED }

    /**
     * Take a screenshot: the system's own when the accessibility service is connected,
     * a root capture otherwise.
     */
    fun capture(context: Context): Result {
        if (ScreenshotA11yService.takeScreenshot()) return Result.SYSTEM
        // the service may simply not be enabled yet (hand-installed APK, wiped setting);
        // enabling it is a root write, so it is attempted once per failed shot
        if (!ScreenshotA11yService.connected) {
            ScreenshotA11yService.enable(context.cacheDir)
            if (ScreenshotA11yService.takeScreenshot()) return Result.SYSTEM
        }
        return if (captureRoot(context) != null) Result.SAVED else Result.FAILED
    }

    /** Capture the current pixels through root. This does not publish to the gallery. */
    fun rootBitmap(context: Context): Bitmap? {
        val tmp = File(context.cacheDir, "frame-${System.nanoTime()}.png")
        val shot = Root.run("su", "-c", "screencap -p '${tmp.absolutePath}'")
        return try {
            if (!shot.ok || tmp.length() == 0L) {
                // some su builds drop the flag; retry through sh explicitly
                Root.su("/system/bin/screencap -p '${tmp.absolutePath}'")
            }
            if (tmp.length() > 0) BitmapFactory.decodeFile(tmp.absolutePath) else null
        } finally {
            tmp.delete()
        }
    }

    /** Returns the name of the saved file, or null on failure. */
    fun captureRoot(context: Context): String? {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val bitmap = rootBitmap(context) ?: return null
        return try {
            publish(context, bitmap, "opensung-$stamp.png")
        } finally {
            bitmap.recycle()
        }
    }

    fun publish(
        context: Context,
        bitmap: Bitmap,
        name: String,
        folder: String = "Screenshots",
    ): String? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/" + folder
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
