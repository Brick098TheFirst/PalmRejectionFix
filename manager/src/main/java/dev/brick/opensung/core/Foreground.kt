package dev.brick.opensung.core

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/**
 * Which app is in front.
 *
 * Per-app exceptions have to be evaluated when a pen arrives, not when the user
 * opens the settings, so something has to know the foreground package. Root
 * grants the usage-stats app-op at install time, which makes
 * [UsageStatsManager] work without a single prompt, and its event feed is far
 * cheaper than shelling out to dumpsys every second.
 */
object Foreground {

    @Volatile
    private var lastWritten: String? = null
    @Volatile
    private var lastExclude: String? = null

    fun current(context: Context): String? {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val now = System.currentTimeMillis()
        val events = try {
            manager.queryEvents(now - 15_000, now)
        } catch (t: Throwable) {
            return null
        }
        var latest: String? = null
        var latestAt = 0L
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            ) {
                if (event.timeStamp >= latestAt) {
                    latestAt = event.timeStamp
                    latest = event.packageName
                }
            }
        }
        return latest
    }

    /**
     * Publish the current app and the exemption list to the daemon. Both are tiny
     * files in the state dir; they are only written when they actually change.
     */
    /**
     * Publish the foreground app and exceptions to the daemon. Root is only touched
     * when a root shell is already open (foreground app use) or when the caller
     * explicitly allows it from a foreground refresh; background boot services pass
     * the default and therefore never trigger a superuser prompt.
     */
    fun sync(context: Context, prefs: Prefs, allowRoot: Boolean = false): String? {
        val pkg = current(context) ?: ""
        if (!allowRoot && !Root.isActive) return pkg.ifBlank { null }
        val exempt = prefs.exemptPalm.joinToString("\n")
        if (exempt != lastExclude) {
            Root.writeFile(ModuleConfig.EXCLUDE, exempt + "\n", context.cacheDir)
            lastExclude = exempt
        }
        if (pkg != lastWritten) {
            Root.writeFile(ModuleConfig.FOREGROUND, pkg + "\n", context.cacheDir)
            lastWritten = pkg
        }
        return pkg.ifBlank { null }
    }
}
