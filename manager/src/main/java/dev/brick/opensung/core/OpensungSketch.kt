package dev.brick.opensung.core

import android.content.Context
import android.content.Intent

/**
 * Hand-off to Opensung Sketch, the S Pen drawing studio that ships alongside the
 * S Pen Manager. A menu entry or pen-button gesture can open a fresh page directly.
 */
object OpensungSketch {

    const val PACKAGE = "com.opensung.sketch"
    const val ACTION_NEW_SKETCH = "com.opensung.sketch.action.NEW_SKETCH"

    private val PACKAGES = listOf(PACKAGE, "$PACKAGE.debug")

    fun installedPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in PACKAGES) {
            if (runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess) return pkg
        }
        val probes = listOf(
            Intent(ACTION_NEW_SKETCH),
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

    /** Open a new sketch page, or the app's launcher when it has no action handler yet. */
    fun launchNew(context: Context): Boolean {
        val pkg = installedPackage(context) ?: return false
        val fresh = Intent(ACTION_NEW_SKETCH).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(fresh)
            return true
        } catch (t: Throwable) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return false
            return try {
                context.startActivity(launch)
                true
            } catch (t2: Throwable) {
                false
            }
        }
    }
}
