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
    const val RELEASES_URL = "https://github.com/Brick098TheFirst/OpensungNotes/releases/latest"

    /** Release and debug builds use different application ids; accept either installed one. */
    private val PACKAGES = listOf(PACKAGE, "$PACKAGE.debug")

    fun installedPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in PACKAGES) {
            if (runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess) return pkg
        }
        // Package visibility on Android 11+ can hide a package even when its activity handles the action.
        val probes = listOf(
            Intent(ACTION_NEW_NOTE),
            Intent(Intent.ACTION_SEND).setType("image/png"),
        )
        for (probe in probes) {
            val match = runCatching { pm.queryIntentActivities(probe, 0) }.getOrDefault(emptyList())
                .firstOrNull { it.activityInfo?.packageName?.startsWith(PACKAGE) == true }
            match?.activityInfo?.packageName?.let { return it }
        }
        return null
    }

    fun isInstalled(context: Context): Boolean = installedPackage(context) != null

    /** Version name of the installed Opensung Notes build, or null when absent. */
    fun versionName(context: Context): String? {
        val pkg = installedPackage(context) ?: return null
        return runCatching {
            val info = context.packageManager.getPackageInfo(pkg, 0)
            info.versionName?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /** Open the Opensung Notes app itself on its current note / library screen. */
    fun openApp(context: Context): Boolean {
        val pkg = installedPackage(context) ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(pkg)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Open a blank note, or one whose first page is [image] when supplied. */
    fun openNewNote(
        context: Context,
        image: Uri? = null,
        mime: String? = null,
        title: String? = null,
    ): Boolean {
        val pkg = installedPackage(context) ?: return false
        val mimeType = mime ?: "image/png"
        val intent = Intent(ACTION_NEW_NOTE).setPackage(pkg).apply {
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
            val send = Intent(Intent.ACTION_SEND).setPackage(pkg).setType(mimeType).apply {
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
