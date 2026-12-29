package dev.brick.opensung.core

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Keeps the Android system wallpaper in step with the selected DeX wallpaper, so the
 * DeX wallpaper is also visible around freeform windows, in recents and behind the
 * system launcher. The original wallpaper is backed up through root before the first
 * change and restored when DeX mode is exited.
 */
object DeXWallpaperSync {

    private const val BACKUP = ModuleConfig.STATE_DIR + "/dex_wallpaper_backup.png"

    fun sync(context: Context, key: String, backupFirst: Boolean): Boolean = runCatching {
        val manager = WallpaperManager.getInstance(context)
        val metrics = context.resources.displayMetrics
        val w = metrics.widthPixels.coerceAtLeast(1)
        val h = metrics.heightPixels.coerceAtLeast(1)
        if (backupFirst) runCatching { backupCurrent(context, manager, w, h) }
        val bitmap = render(DeXWallpaper.from(key), w, h)
        manager.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM)
        bitmap.recycle()
        true
    }.getOrDefault(false)

    fun restore(context: Context): Boolean = runCatching {
        val hasBackup = Root.su("test -f '$BACKUP' && echo yes").out.contains("yes")
        if (!hasBackup) return@runCatching false
        val bytes = Root.readBytes(BACKUP) ?: return@runCatching false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching false
        WallpaperManager.getInstance(context).setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM)
        bitmap.recycle()
        Root.su("rm -f '$BACKUP'")
        true
    }.getOrDefault(false)

    private fun backupCurrent(context: Context, manager: WallpaperManager, w: Int, h: Int) {
        val already = Root.su("test -f '$BACKUP' && echo yes").out.contains("yes")
        if (already) return
        val drawable = manager.drawable ?: return
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        Root.writeBytes(BACKUP, out.toByteArray(), context.cacheDir)
    }

    private fun render(wallpaper: DeXWallpaper, w: Int, h: Int): Bitmap {
        val colors = wallpaper.colors.map { it.toInt() }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors.toIntArray(), null, Shader.TileMode.CLAMP)
        paint.shader = shader
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        val side = min(w, h).toFloat()
        fun circle(color: Int, alpha: Float, cx: Float, cy: Float, radius: Float) {
            paint.color = Color.argb(
                (alpha * 255f).toInt().coerceIn(0, 255),
                Color.red(color),
                Color.green(color),
                Color.blue(color),
            )
            canvas.drawCircle(cx, cy, radius, paint)
        }
        circle(colors[2], 0.42f, w * 0.78f, h * 0.18f, side * 0.52f)
        circle(colors[3], 0.26f, w * 0.18f, h * 0.86f, side * 0.40f)
        circle(colors[1], 0.34f, w * 0.10f, h * 0.10f, side * 0.62f)
        return bitmap
    }
}
