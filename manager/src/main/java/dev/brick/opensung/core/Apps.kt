package dev.brick.opensung.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

data class AppEntry(
    val pkg: String,
    val label: String,
    val icon: Drawable?,
    /** "package/activity" of the launcher entry, used by Opensung DeX freeform launch. */
    val component: String = "",
)

/** The installed apps the pen menu and Opensung DeX can launch. */
object Apps {

    fun launchable(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val self = context.packageName
        return resolved
            .asSequence()
            .filter { it.activityInfo != null && it.activityInfo.packageName != self }
            .distinctBy { it.activityInfo.packageName }
            .map { ri ->
                val ai = ri.activityInfo
                AppEntry(
                    pkg = ai.packageName,
                    label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(ai.packageName),
                    icon = runCatching { ri.loadIcon(pm) }.getOrNull(),
                    component = "${ai.packageName}/${ai.name}",
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun entry(context: Context, pkg: String): AppEntry? {
        val pm = context.packageManager
        return try {
            val info = pm.getApplicationInfo(pkg, 0)
            val launch = pm.getLaunchIntentForPackage(pkg)
            val component = launch?.component?.let { "${it.packageName}/${it.className}" }.orEmpty()
            AppEntry(pkg, pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info), component)
        } catch (t: Throwable) {
            null
        }
    }

    /** Resolve the launcher component of a package, e.g. for a freeform `am start -n`. */
    fun component(context: Context, pkg: String): String? {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return null
        val comp = intent.component ?: return null
        return "${comp.packageName}/${comp.className}"
    }

    fun launch(context: Context, pkg: String): Boolean {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }
}
