package dev.brick.opensung.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Hand-off to Opensung Notes (github.com/Brick098TheFirst/OpensungNotes).
 *
 * The notes app listens for [ACTION_NEW_NOTE] and opens a fresh note immediately,
 * optionally seeding its first page with the image passed in `EXTRA_STREAM`. Keeping
 * the intent explicit and package-scoped means it only ever reaches that app, and
 * the optional image is read through our own FileProvider grant.
 */
object OpensungNotes {

    const val PACKAGE = "com.neddy.nnotes"
    const val ACTION_NEW_NOTE = "com.neddy.nnotes.action.NEW_NOTE"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (t: Throwable) {
        false
    }

    /** Open a blank note, or one whose first page is [image] when supplied. */
    fun openNewNote(
        context: Context,
        image: Uri? = null,
        mime: String? = null,
        title: String? = null,
    ): Boolean {
        val mimeType = mime ?: "image/png"
        val intent = Intent(ACTION_NEW_NOTE).setPackage(PACKAGE).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (image != null) {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, image)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // A custom action is not migrated by the platform: without ClipData the read
                // grant can be dropped and Opensung Notes receives an unreadable URI.
                clipData = ClipData.newUri(context.contentResolver, "Opensung note", image)
            }
            if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_TITLE, title)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            if (image == null) return false
            // Older Opensung Notes builds without the NEW_NOTE action can still receive a shared image.
            val send = Intent(Intent.ACTION_SEND).setPackage(PACKAGE).setType(mimeType).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_STREAM, image)
                if (!title.isNullOrBlank()) putExtra(Intent.EXTRA_TITLE, title)
                clipData = ClipData.newUri(context.contentResolver, "Opensung note", image)
            }
            try {
                context.startActivity(send)
                true
            } catch (t2: Throwable) {
                false
            }
        }
    }
}
