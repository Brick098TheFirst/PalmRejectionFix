package dev.brick.opensung.core

import android.content.Context
import android.content.Intent
import dev.brick.opensung.dex.DeXAppDrawerActivity
import dev.brick.opensung.dex.DeXHomeActivity
import dev.brick.opensung.dex.DeXService

/** Wallpapers available on the Opensung DeX desktop. */
enum class DeXWallpaper(
    val key: String,
    val title: String,
    val detail: String,
    val colors: LongArray,
) {
    BLOOM(
        "bloom", "Bloom",
        "Material You purple and pink bloom",
        longArrayOf(0xFF2A1B5E, 0xFF7B3FE4, 0xFFE45FA8, 0xFFFFB86B),
    ),
    MIDNIGHT(
        "midnight", "Midnight",
        "Deep navy with an electric blue glow",
        longArrayOf(0xFF070B1F, 0xFF12245C, 0xFF1F4FA8, 0xFF58A6FF),
    ),
    OCEAN(
        "ocean", "Ocean",
        "Teal water and a soft cyan horizon",
        longArrayOf(0xFF04283A, 0xFF0A5C6E, 0xFF13A8A8, 0xFF7BE8D8),
    ),
    SUNSET(
        "sunset", "Sunset",
        "Warm magenta fading into amber",
        longArrayOf(0xFF3B0A2A, 0xFF9C1B5A, 0xFFE8543F, 0xFFFFC371),
    ),
    FOREST(
        "forest", "Forest",
        "Calm pine green with a mint light",
        longArrayOf(0xFF07221A, 0xFF14523A, 0xFF2E8B57, 0xFFB8F2C9),
    ),
    AURORA(
        "aurora", "Aurora",
        "Violet and teal northern lights",
        longArrayOf(0xFF0B1430, 0xFF3C2A8C, 0xFF1FB6B0, 0xFF8AF7E4),
    ),
    GRAPHITE(
        "graphite", "Graphite",
        "Quiet monochrome for focused work",
        longArrayOf(0xFF111316, 0xFF24272D, 0xFF3E434C, 0xFFB8BFC9),
    ),
    DAYLIGHT(
        "daylight", "Daylight",
        "Soft sky blue and warm cream",
        longArrayOf(0xFFDDEBFF, 0xFFA9CBFF, 0xFFFFE5CF, 0xFFFFF7EC),
    ),
    ;

    companion object {
        fun from(key: String?): DeXWallpaper = entries.firstOrNull { it.key == key } ?: BLOOM
    }
}

/** Live snapshot of the module/root settings that make DeX mode work. */
data class DeXStatus(
    val enabled: Boolean = false,
    val taskbarHidden: Boolean = false,
    val lineageTaskbar: String = "?",
    val enableTaskbar: String = "?",
    val secureTaskbarEnabled: String = "?",
    val taskbarAppsInApp: String = "?",
    val freeformEnabled: Boolean = false,
    val resizableForced: Boolean = false,
    val immersivePolicy: String = "?",
    val homeActivity: String = "",
    val homeIsDex: Boolean = false,
    val envSaved: Boolean = false,
    val overlayRunning: Boolean = false,
) {
    fun taskbarSummary(): String = when {
        taskbarHidden -> "Hidden by Opensung DeX"
        else -> "Visible — enter DeX to hide it"
    }

    fun freeformSummary(): String = if (freeformEnabled && resizableForced) {
        "Freeform windows enabled"
    } else {
        "Not applied yet"
    }
}

data class DeXLaunchResult(val ok: Boolean, val message: String)

/**
 * Opensung DeX controller.
 *
 * The module already grants the manager root. DeX uses that to save then change a
 * handful of platform settings: Lineage's `enable_taskbar`, the AOSP/Pixel
 * `taskbar_enabled` and `taskbar_show_apps_in_app` keys, freeform/resizable support,
 * an immersive `policy_control` and the default home activity. Every original value is
 * written to `/data/adb/opensung/dex_env` before the first change and restored on exit.
 */
object DeXManager {

    const val HOME_COMPONENT = "com.smileyface.opensung/dev.brick.opensung.dex.DeXHomeActivity"
    private const val ENV_FILE = ModuleConfig.STATE_DIR + "/dex_env"

    /** Set while DeX is active so the accessibility service can intercept keyboard shortcuts. */
    @Volatile
    var shortcutsActive: Boolean = false

    /** True only while DeX was entered in this process; stops stale boot launches. */
    @Volatile
    var sessionActive: Boolean = false

    private val recent = ArrayDeque<String>()

    /** Remember an app opened from DeX so the taskbar can list recent windows. */
    @Synchronized
    fun recordLaunch(pkg: String) {
        recent.remove(pkg)
        recent.addFirst(pkg)
        while (recent.size > 8) recent.removeLast()
    }

    @Synchronized
    fun recentSnapshot(): List<String> = recent.toList()

    fun wallpaper(prefs: Prefs): DeXWallpaper = DeXWallpaper.from(prefs.dexWallpaper)

    /** Suggested taskbar pins for the first DeX launch. */
    fun defaultPinned(apps: List<AppEntry>): List<String> {
        val installed = apps.map { it.pkg }.toSet()
        val wanted = listOf(
            "com.android.settings",
            "com.android.chrome",
            "com.android.browser",
            "org.chromium.chrome",
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.deskclock",
            "com.android.gallery3d",
            "com.android.camera2",
        )
        val out = ArrayList<String>()
        for (pkg in wanted) if (pkg in installed && pkg !in out) out.add(pkg)
        for (app in apps) {
            if (out.size >= 5) break
            if (app.pkg !in out) out.add(app.pkg)
        }
        return out.take(5)
    }

    private fun enterScript(prefs: Prefs): String {
        return """
            STATE=${ModuleConfig.STATE_DIR}
            mkdir -p "${'$'}STATE"
            ENVF="${'$'}STATE/dex_env"
            if [ ! -f "${'$'}ENVF" ]; then
              : > "${'$'}ENVF"
              for pair in "system enable_taskbar" "secure taskbar_enabled" "global taskbar_show_apps_in_app" "secure taskbar_show_apps_in_app" "global enable_freeform_support" "global force_resizable_activities" "secure force_resizable_activities" "global policy_control"; do
                set -- ${'$'}pair
                v=${'$'}(settings get "${'$'}1" "${'$'}2" 2>/dev/null)
                printf '%s|%s|%s\n' "${'$'}1" "${'$'}2" "${'$'}v" >> "${'$'}ENVF"
              done
              home=${'$'}(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1)
              printf 'home|-|%s\n' "${'$'}home" >> "${'$'}ENVF"
              lv=${'$'}(content query --uri content://lineagesettings/system --projection value --where "name='enable_taskbar'" 2>/dev/null | sed -n 's/.*value=//p' | head -n 1)
              printf 'lineage|enable_taskbar|%s\n' "${'$'}lv" >> "${'$'}ENVF"
            fi
            # LineageOS / AOSP Trebuchet reads this from its own provider (lineagesettings),
            # not from Android's system table: disable it there first.
            content update --uri content://lineagesettings/system --bind value:s:0 --where "name='enable_taskbar'" >/dev/null 2>&1 || true
            if ! content query --uri content://lineagesettings/system --projection name --where "name='enable_taskbar'" 2>/dev/null | grep -q enable_taskbar; then
              content insert --uri content://lineagesettings/system --bind name:s:enable_taskbar --bind value:s:0 >/dev/null 2>&1 || true
            fi
            settings put system enable_taskbar 0 2>/dev/null || true
            settings put secure taskbar_enabled 0 2>/dev/null || true
            settings put global taskbar_show_apps_in_app 0 2>/dev/null || true
            settings put secure taskbar_show_apps_in_app 0 2>/dev/null || true
            settings put global enable_freeform_support 1 2>/dev/null || true
            settings put global force_resizable_activities 1 2>/dev/null || true
            settings put secure force_resizable_activities 1 2>/dev/null || true
            settings put global policy_control 'immersive.full=*' 2>/dev/null || true
            cmd package set-home-activity $HOME_COMPONENT >/dev/null 2>&1 || cmd package set-home-activity --user 0 $HOME_COMPONENT >/dev/null 2>&1 || true
            echo DEX_OK
        """.trimIndent()
    }

    private fun exitScript(): String = """
        STATE=${ModuleConfig.STATE_DIR}
        ENVF="${'$'}STATE/dex_env"
        if [ -f "${'$'}ENVF" ]; then
          while IFS='|' read -r type key val; do
            [ -z "${'$'}type" ] && continue
            if [ "${'$'}type" = "home" ]; then
              if [ -n "${'$'}val" ] && [ "${'$'}val" != "null" ] && [ "${'$'}val" != "$HOME_COMPONENT" ]; then
                cmd package set-home-activity "${'$'}val" >/dev/null 2>&1 || cmd package set-home-activity --user 0 "${'$'}val" >/dev/null 2>&1 || true
              fi
            elif [ "${'$'}type" = "lineage" ]; then
              if [ -z "${'$'}val" ] || [ "${'$'}val" = "null" ]; then
                content delete --uri content://lineagesettings/system --where "name='${'$'}key'" >/dev/null 2>&1 || true
              else
                content update --uri content://lineagesettings/system --bind value:s:"${'$'}val" --where "name='${'$'}key'" >/dev/null 2>&1 || true
                if ! content query --uri content://lineagesettings/system --projection name --where "name='${'$'}key'" 2>/dev/null | grep -q "${'$'}key"; then
                  content insert --uri content://lineagesettings/system --bind name:s:"${'$'}key" --bind value:s:"${'$'}val" >/dev/null 2>&1 || true
                fi
              fi
            elif [ -n "${'$'}key" ]; then
              if [ -z "${'$'}val" ] || [ "${'$'}val" = "null" ]; then
                settings delete "${'$'}type" "${'$'}key" >/dev/null 2>&1 || true
              else
                settings put "${'$'}type" "${'$'}key" "${'$'}val" >/dev/null 2>&1 || true
              fi
            fi
          done < "${'$'}ENVF"
          rm -f "${'$'}ENVF"
        fi
        echo DEX_OFF
    """.trimIndent()

    /**
     * Save the current platform settings and switch the tablet into Opensung DeX mode.
     * Must be called off the main thread.
     */
    fun enter(context: Context, prefs: Prefs): Boolean {
        val res = Root.su(enterScript(prefs))
        if (!res.out.contains("DEX_OK")) return false
        shortcutsActive = true
        sessionActive = true
        Store.save(context, prefs.copy(dexEnabled = true))
        return true
    }

    /** Restore the saved taskbar, freeform, immersive and home settings. Off the main thread. */
    fun exit(context: Context): Boolean {
        shortcutsActive = false
        sessionActive = false
        val res = Root.su(exitScript())
        Store.save(context, Store.load(context).copy(dexEnabled = false))
        return res.out.contains("DEX_OFF")
    }

    /**
     * On boot, always return to normal Android: never auto-enter DeX. Any leftover
     * dex_env restore file is replayed and the previous launcher is restored.
     */
    fun recoverStaleOnBoot(context: Context) {
        shortcutsActive = false
        sessionActive = false
        val hasEnv = Root.su("test -f $ENV_FILE && echo yes").out.contains("yes")
        if (hasEnv) Root.su(exitScript())
        DeXService.stop(context)
        val prefs = Store.load(context)
        if (prefs.dexEnabled || hasEnv) {
            Store.save(context, prefs.copy(dexEnabled = false))
        }
    }

    /**
     * Re-apply only the environment switches while DeX mode stays active (used when a
     * DeX setting is toggled and on boot if DeX was left on).
     */
    fun applyEnvironment(context: Context, prefs: Prefs): Boolean {
        if (!prefs.dexEnabled) return false
        shortcutsActive = true
        sessionActive = true
        return Root.su(enterScript(prefs)).out.contains("DEX_OK")
    }

    /** Read the current taskbar/freeform/home settings. Off the main thread. */
    fun status(prefs: Prefs): DeXStatus {
        val script = """
            echo "lineage_taskbar=${'$'}(content query --uri content://lineagesettings/system --projection value --where "name='enable_taskbar'" 2>/dev/null | sed -n 's/.*value=//p' | head -n 1)"
            echo "enable_taskbar=${'$'}(settings get system enable_taskbar 2>/dev/null)"
            echo "taskbar_enabled=${'$'}(settings get secure taskbar_enabled 2>/dev/null)"
            echo "taskbar_apps=${'$'}(settings get global taskbar_show_apps_in_app 2>/dev/null)"
            echo "freeform=${'$'}(settings get global enable_freeform_support 2>/dev/null)"
            echo "resizable=${'$'}(settings get global force_resizable_activities 2>/dev/null)"
            echo "policy=${'$'}(settings get global policy_control 2>/dev/null)"
            echo "home=${'$'}(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1)"
            echo "env=${'$'}(test -f $ENV_FILE && echo 1 || echo 0)"
        """.trimIndent()
        val out = Root.su(script).out
        val map = out.lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i) to line.substring(i + 1).trim()
        }.toMap()
        val lineageTaskbar = map["lineage_taskbar"].orEmpty()
        val enableTaskbar = map["enable_taskbar"] ?: "?"
        val secureTaskbar = map["taskbar_enabled"] ?: "?"
        val home = map["home"].orEmpty()
        return DeXStatus(
            enabled = prefs.dexEnabled,
            taskbarHidden = lineageTaskbar == "0" || enableTaskbar == "0" || secureTaskbar == "0",
            lineageTaskbar = lineageTaskbar.ifBlank { "absent" },
            enableTaskbar = enableTaskbar,
            secureTaskbarEnabled = secureTaskbar,
            taskbarAppsInApp = map["taskbar_apps"] ?: "?",
            freeformEnabled = map["freeform"] == "1",
            resizableForced = map["resizable"] == "1",
            immersivePolicy = map["policy"] ?: "?",
            homeActivity = home,
            homeIsDex = home.contains("DeXHomeActivity"),
            envSaved = map["env"] == "1",
            overlayRunning = DeXService.isRunning,
        )
    }

    /** Launch an app from the DeX desktop, taskbar or app drawer. Off the main thread. */
    fun launchApp(context: Context, pkg: String, component: String?, freeform: Boolean, fullscreen: Boolean = false): DeXLaunchResult {
        val comp = component?.takeIf { it.contains('/') } ?: Apps.component(context, pkg)
            ?: return DeXLaunchResult(false, "Cannot find a launcher activity for $pkg")
        val prefs = Store.load(context)
        val useFreeform = freeform && prefs.dexFreeform && !fullscreen
        if (useFreeform) {
            val out = Root.su("am start -f 0x10000000 --windowingMode 5 -n '$comp' 2>&1").out
            if (!amFailed(out)) {
                recordLaunch(pkg)
                return DeXLaunchResult(true, "")
            }
            // Freeform may be disabled on this ROM / build: fall back to a normal launch.
            val fallback = Root.su("am start -f 0x10000000 -n '$comp' 2>&1").out
            if (!amFailed(fallback)) {
                recordLaunch(pkg)
                return DeXLaunchResult(true, "Opened fullscreen — freeform unavailable")
            }
            if (Apps.launch(context, pkg)) {
                recordLaunch(pkg)
                return DeXLaunchResult(true, "Opened fullscreen")
            }
            return DeXLaunchResult(false, "Could not open $pkg")
        }
        val out = Root.su("am start -f 0x10000000 -n '$comp' 2>&1").out
        if (!amFailed(out)) {
            recordLaunch(pkg)
            return DeXLaunchResult(true, "")
        }
        if (Apps.launch(context, pkg)) {
            recordLaunch(pkg)
            return DeXLaunchResult(true, "")
        }
        return DeXLaunchResult(false, "Could not open $pkg")
    }

    private fun amFailed(out: String): Boolean {
        val text = out.trim()
        if (text.isEmpty()) return false
        return text.contains("Error", ignoreCase = true) ||
            text.contains("Exception", ignoreCase = true) ||
            text.contains("Permission Denial", ignoreCase = true) ||
            text.contains("unable to", ignoreCase = true) ||
            text.contains("does not exist", ignoreCase = true) ||
            text.contains("not started", ignoreCase = true)
    }

    fun openDrawer(context: Context, query: String = "") {
        val intent = Intent(context, DeXAppDrawerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (query.isNotBlank()) putExtra(DeXAppDrawerActivity.EXTRA_QUERY, query)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openHome(context: Context) {
        val intent = Intent(context, DeXHomeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { context.startActivity(intent) }
    }

    /** Enter DeX, save prefs, bring up the taskbar overlay and open the desktop. */
    fun enterAndOpen(context: Context, prefs: Prefs): Boolean {
        val ok = enter(context, prefs)
        if (!ok) return false
        DeXService.start(context)
        openHome(context)
        return true
    }

    /** Exit DeX from anywhere: restore settings, stop the overlay and return to the old home. */
    fun exitAndRestore(context: Context) {
        exit(context)
        DeXService.stop(context)
        runCatching { context.sendBroadcast(Intent(DeXService.ACTION_DEX_EXIT).setPackage(context.packageName)) }
        // Bring the restored launcher (or normal Android home) to the front even if the
        // default-home change was slow to take effect.
        Root.su("am start -a android.intent.action.MAIN -c android.intent.category.HOME -f 0x10000000 >/dev/null 2>&1 || true; input keyevent KEYCODE_HOME 2>/dev/null || true")
    }
}
