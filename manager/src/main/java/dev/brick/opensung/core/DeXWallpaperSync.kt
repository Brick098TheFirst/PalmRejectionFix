package dev.brick.opensung.core

import android.app.WallpaperManager
import android.content.Context
import android.graphics.BitmapFactory

/**
 * Opensung DeX 6+ never changes the Android system wallpaper. The DeX wallpaper lives
 * only inside the Opensung DeX desktop / behind its freeform windows.
 *
 * 5.0 briefly copied the DeX wallpaper into the Android system wallpaper and kept a
 * backup at /data/adb/opensung/dex_wallpaper_backup.png before doing so. This helper
 * exists only to restore that backup once after upgrading, then removes it.
 */
object DeXWallpaperSync {

    private const val BACKUP = ModuleConfig.STATE_DIR + "/dex_wallpaper_backup.png"

    fun restoreLegacyBackupIfExists(context: Context): Boolean = runCatching {
        val hasBackup = Root.su("test -f '$BACKUP' && echo yes").out.contains("yes")
        if (!hasBackup) return@runCatching false
        val bytes = Root.readBytes(BACKUP) ?: return@runCatching false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching false
        WallpaperManager.getInstance(context).setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM)
        bitmap.recycle()
        Root.su("rm -f '$BACKUP'")
        true
    }.getOrDefault(false)
}
