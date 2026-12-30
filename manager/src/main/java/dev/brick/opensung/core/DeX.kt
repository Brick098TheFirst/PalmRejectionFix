package dev.brick.opensung.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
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
        else -> "Visible"
    }

    fun freeformSummary(): String = if (freeformEnabled && resizableForced) {
        "Freeform windows enabled"
    } else {
        "Not applied yet"
    }
}

data class DeXLaunchResult(
    val ok: Boolean,
    val message: String = "",
    /** true when the launch really went into a freeform window. */
    val freeform: Boolean = false,
)

/**
 * Opensung DeX controller (v5).
 *
 * Root is the only interface to the system: the module already grants it, so DeX saves
 * and changes platform settings, launches apps into freeform windows and controls
 * taskbar visibility directly. It never changes the user's default home activity.
 *
 * Every original setting is snapshotted into `/data/adb/opensung/dex_env` before entry
 * and restored on exit. Root commands are combined into one script per operation and
 * run with a generous timeout so slow tablets never fail with "could not enter DeX".
 */
object DeXManager {

    /** Legacy home component from 4.x; only used to recognise and undo an old default-home change. */
    const val LEGACY_HOME_COMPONENT = "com.smileyface.opensung/dev.brick.opensung.dex.DeXHomeActivity"
    private const val ENV_FILE = ModuleConfig.STATE_DIR + "/dex_env"
    private const val UPGRADE_FLAG = ModuleConfig.STATE_DIR + "/.dex_v6"
    private const val ROOT_TIMEOUT_S = 90L

    /** Set while DeX is active so the accessibility service can intercept keyboard shortcuts. */
    @Volatile
    var shortcutsActive: Boolean = false

    /** True only while DeX was entered in this process; stops stale launches. */
    @Volatile
    var sessionActive: Boolean = false

    @Volatile
    private var revealUntil: Long = 0L

    private val recent = ArrayDeque<String>()
    private val freeformPackages = HashSet<String>()
    private val stateLock = Any()
    private var freeformLaunchCount = 0

    fun requestTaskbarReveal() {
        revealUntil = SystemClock.uptimeMillis() + 3000L
    }

    /** Whether the floating taskbar should be visible for the foreground package. */
    fun taskbarShouldShow(context: Context, foreground: String?): Boolean = synchronized(stateLock) {
        if (!sessionActive) return false
        if (SystemClock.uptimeMillis() < revealUntil) return true
        if (foreground.isNullOrEmpty()) return true
        if (foreground == context.packageName) return true
        foreground in freeformPackages
    }

    fun markFreeform(pkg: String, freeform: Boolean) = synchronized(stateLock) {
        if (freeform) freeformPackages.add(pkg) else freeformPackages.remove(pkg)
        if (freeform) requestTaskbarReveal()
    }

    fun recordLaunch(pkg: String) = synchronized(stateLock) {
        recent.remove(pkg)
        recent.addFirst(pkg)
        while (recent.size > 8) recent.removeLast()
    }

    fun recentSnapshot(): List<String> = synchronized(stateLock) { recent.toList() }

    fun wallpaper(prefs: Prefs): DeXWallpaper = DeXWallpaper.from(prefs.dexWallpaper)

    /** Suggested taskbar pins for the first DeX launch. The desktop grid starts empty. */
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

    // --- shell builders -------------------------------------------------------

    private fun shellHeader(): String = """
        STATE=${ModuleConfig.STATE_DIR}
        ENVF="${'$'}STATE/dex_env"
        had_env=0
    """.trimIndent()

    /** Restore every entry saved in dex_env (including a legacy home entry). */
    private fun restoreBody(): String = """
        if [ -f "${'$'}ENVF" ]; then
          had_env=1
          while IFS='|' read -r type key val; do
            [ -z "${'$'}type" ] && continue
            if [ "${'$'}type" = "home" ]; then
              if [ -n "${'$'}val" ] && [ "${'$'}val" != "null" ] && [ "${'$'}val" != "$LEGACY_HOME_COMPONENT" ]; then
                /system/bin/cmd package set-home-activity "${'$'}val" >/dev/null 2>&1 || /system/bin/cmd package set-home-activity --user 0 "${'$'}val" >/dev/null 2>&1 || true
              fi
            elif [ "${'$'}type" = "lineage" ]; then
              case "${'$'}key" in
                enable_taskbar) [ -z "${'$'}val" ] || [ "${'$'}val" = "null" ] && val=1 ;;
              esac
              /system/bin/content update --uri content://lineagesettings/system --bind value:s:"${'$'}val" --where "name='${'$'}key'" >/dev/null 2>&1 || true
              if ! /system/bin/content query --uri content://lineagesettings/system --projection name --where "name='${'$'}key'" 2>/dev/null | grep -q "${'$'}key"; then
                /system/bin/content insert --uri content://lineagesettings/system --bind name:s:"${'$'}key" --bind value:s:"${'$'}val" >/dev/null 2>&1 || true
              fi
            elif [ -n "${'$'}key" ]; then
              case "${'$'}key" in
                enable_taskbar|taskbar_enabled|taskbar_show_apps_in_app)
                  [ -z "${'$'}val" ] || [ "${'$'}val" = "null" ] && val=1
                  /system/bin/settings put "${'$'}type" "${'$'}key" "${'$'}val" >/dev/null 2>&1 || true
                  ;;
                enable_freeform_support|force_resizable_activities)
                  # Freeform stays enabled across boots; never restore it off.
                  /system/bin/settings put "${'$'}type" "${'$'}key" 1 >/dev/null 2>&1 || true
                  ;;
                *)
                  if [ -z "${'$'}val" ] || [ "${'$'}val" = "null" ]; then
                    /system/bin/settings delete "${'$'}type" "${'$'}key" >/dev/null 2>&1 || true
                  else
                    /system/bin/settings put "${'$'}type" "${'$'}key" "${'$'}val" >/dev/null 2>&1 || true
                  fi
                  ;;
              esac
            fi
          done < "${'$'}ENVF"
          rm -f "${'$'}ENVF"
        fi
    """.trimIndent()

    private fun forceTaskbarVisible(): String = """
        /system/bin/content update --uri content://lineagesettings/system --bind value:s:1 --where "name='enable_taskbar'" >/dev/null 2>&1 || true
        if ! /system/bin/content query --uri content://lineagesettings/system --projection name --where "name='enable_taskbar'" 2>/dev/null | grep -q enable_taskbar; then
          /system/bin/content insert --uri content://lineagesettings/system --bind name:s:enable_taskbar --bind value:s:1 >/dev/null 2>&1 || true
        fi
        /system/bin/settings put system enable_taskbar 1 >/dev/null 2>&1 || true
        /system/bin/settings put secure taskbar_enabled 1 >/dev/null 2>&1 || true
        /system/bin/settings put global taskbar_show_apps_in_app 1 >/dev/null 2>&1 || true
        /system/bin/settings put secure taskbar_show_apps_in_app 1 >/dev/null 2>&1 || true
    """.trimIndent()

    /** Freeform stays enabled across boots so ROMs that read the setting at boot get it. */
    private fun ensureFreeformEnabled(): String = """
        /system/bin/settings put global enable_freeform_support 1 >/dev/null 2>&1 || true
        /system/bin/settings put global force_resizable_activities 1 >/dev/null 2>&1 || true
        /system/bin/settings put secure force_resizable_activities 1 >/dev/null 2>&1 || true
    """.trimIndent()

    private fun clearOurImmersivePolicy(): String = """
        pc=${'$'}(/system/bin/settings get global policy_control 2>/dev/null)
        case "${'$'}pc" in
          *immersive.full*) /system/bin/settings delete global policy_control >/dev/null 2>&1 || true ;;
        esac
    """.trimIndent()

    private fun fixLegacyHome(otherHome: String): String {
        if (otherHome.isBlank()) return ""
        return """
            cur=${'$'}(/system/bin/cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1)
            case "${'$'}cur" in
              *com.smileyface.opensung*|*"No activity"*|"")
                /system/bin/cmd package set-home-activity '$otherHome' >/dev/null 2>&1 || /system/bin/cmd package set-home-activity --user 0 '$otherHome' >/dev/null 2>&1 || true
                ;;
            esac
        """.trimIndent()
    }

    /** Restore a legacy biome and force the Android taskbar + launcher back to normal. */
    private fun repairScript(otherHome: String): String = listOf(
        shellHeader(),
        restoreBody(),
        forceTaskbarVisible(),
        ensureFreeformEnabled(),
        clearOurImmersivePolicy(),
        fixLegacyHome(otherHome),
        "echo DEX_REPAIRED",
    ).joinToString("\n")

    /** Restore saved settings on exit; only force visible defaults when no snapshot exists. */
    private fun exitScript(otherHome: String): String = """
        ${shellHeader()}
        ${restoreBody()}
        if [ "${'$'}had_env" = "0" ]; then
          ${forceTaskbarVisible()}
          ${clearOurImmersivePolicy()}
        fi
        ${fixLegacyHome(otherHome)}
        echo DEX_OFF
    """.trimIndent()

    /** Snapshot baseline settings and apply DeX mode. Must run after [repairScript]. */
    private fun applyScript(): String = """
        mkdir -p "${'$'}STATE"
        : > "${'$'}ENVF"
        /system/bin/settings list system > "${'$'}STATE/.dex_sys" 2>/dev/null
        /system/bin/settings list secure > "${'$'}STATE/.dex_sec" 2>/dev/null
        /system/bin/settings list global > "${'$'}STATE/.dex_glob" 2>/dev/null
        v=${'$'}(grep '^enable_taskbar=' "${'$'}STATE/.dex_sys" | head -n 1 | cut -d= -f2-); [ -z "${'$'}v" ] && v=null; printf 'system|enable_taskbar|%s\n' "${'$'}v" >> "${'$'}ENVF"
        v=${'$'}(grep '^taskbar_enabled=' "${'$'}STATE/.dex_sec" | head -n 1 | cut -d= -f2-); [ -z "${'$'}v" ] && v=null; printf 'secure|taskbar_enabled|%s\n' "${'$'}v" >> "${'$'}ENVF"
        v=${'$'}(grep '^taskbar_show_apps_in_app=' "${'$'}STATE/.dex_glob" | head -n 1 | cut -d= -f2-); [ -z "${'$'}v" ] && v=null; printf 'global|taskbar_show_apps_in_app|%s\n' "${'$'}v" >> "${'$'}ENVF"
        v=${'$'}(grep '^taskbar_show_apps_in_app=' "${'$'}STATE/.dex_sec" | head -n 1 | cut -d= -f2-); [ -z "${'$'}v" ] && v=null; printf 'secure|taskbar_show_apps_in_app|%s\n' "${'$'}v" >> "${'$'}ENVF"
        v=${'$'}(grep '^policy_control=' "${'$'}STATE/.dex_glob" | head -n 1 | cut -d= -f2-); [ -z "${'$'}v" ] && v=null; printf 'global|policy_control|%s\n' "${'$'}v" >> "${'$'}ENVF"
        rm -f "${'$'}STATE/.dex_sys" "${'$'}STATE/.dex_sec" "${'$'}STATE/.dex_glob"
        lv=${'$'}(/system/bin/content query --uri content://lineagesettings/system --projection value --where "name='enable_taskbar'" 2>/dev/null | sed -n 's/.*value=//p' | head -n 1)
        [ -z "${'$'}lv" ] && lv=null
        printf 'lineage|enable_taskbar|%s\n' "${'$'}lv" >> "${'$'}ENVF"
        /system/bin/content update --uri content://lineagesettings/system --bind value:s:0 --where "name='enable_taskbar'" >/dev/null 2>&1 || true
        if ! /system/bin/content query --uri content://lineagesettings/system --projection name --where "name='enable_taskbar'" 2>/dev/null | grep -q enable_taskbar; then
          /system/bin/content insert --uri content://lineagesettings/system --bind name:s:enable_taskbar --bind value:s:0 >/dev/null 2>&1 || true
        fi
        /system/bin/settings put system enable_taskbar 0 >/dev/null 2>&1 || true
        /system/bin/settings put secure taskbar_enabled 0 >/dev/null 2>&1 || true
        /system/bin/settings put global taskbar_show_apps_in_app 0 >/dev/null 2>&1 || true
        /system/bin/settings put secure taskbar_show_apps_in_app 0 >/dev/null 2>&1 || true
        /system/bin/settings put global enable_freeform_support 1 >/dev/null 2>&1 || true
        /system/bin/settings put global force_resizable_activities 1 >/dev/null 2>&1 || true
        /system/bin/settings put secure force_resizable_activities 1 >/dev/null 2>&1 || true
        /system/bin/settings put global policy_control 'immersive.full=*' >/dev/null 2>&1 || true
        echo DEX_OK
    """.trimIndent()

    // --- helpers --------------------------------------------------------------

    private fun otherHomeComponent(context: Context): String {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val list = runCatching {
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())
        val other = list.firstOrNull { it.activityInfo?.packageName != context.packageName }
            ?: return ""
        return "${other.activityInfo.packageName}/${other.activityInfo.name}"
    }

    // --- public operations (call off the main thread) -------------------------

    /**
     * Enter DeX: normalise any stale/legacy state first, snapshot the sane baseline,
     * apply taskbar hiding + freeform + immersive policy and mark the session active.
     * The default home and Android system wallpaper are never changed.
     */
    @Synchronized
    fun enter(context: Context, prefs: Prefs): Boolean {
        if (sessionActive) return true
        val otherHome = otherHomeComponent(context)
        val script = listOf(repairScript(otherHome), applyScript()).joinToString("\n")
        val res = Root.su(script, ROOT_TIMEOUT_S)
        if (!res.out.contains("DEX_OK")) {
            // Try to roll back anything partially applied.
            Root.su(exitScript(otherHome), ROOT_TIMEOUT_S)
            return false
        }
        synchronized(stateLock) {
            freeformPackages.clear()
            recent.clear()
        }
        shortcutsActive = true
        sessionActive = true
        requestTaskbarReveal()
        Store.save(context, prefs.copy(dexEnabled = true))
        return true
    }

    /** Exit DeX: restore the snapshot (and any legacy 5.0 wallpaper backup) and mark inactive. */
    @Synchronized
    fun exit(context: Context): Boolean {
        shortcutsActive = false
        sessionActive = false
        val res = Root.su(exitScript(otherHomeComponent(context)), ROOT_TIMEOUT_S)
        // Only restores a backup left by 5.0; 6.x never touches the system wallpaper.
        DeXWallpaperSync.restoreLegacyBackupIfExists(context)
        Store.save(context, Store.load(context).copy(dexEnabled = false))
        return res.out.contains("DEX_OFF")
    }

    /** Repair a broken taskbar / legacy default home and return to normal Android. */
    @Synchronized
    fun repairSystem(context: Context, markUpgrade: Boolean = false): Boolean {
        shortcutsActive = false
        sessionActive = false
        val res = Root.su(repairScript(otherHomeComponent(context)), ROOT_TIMEOUT_S)
        DeXService.stop(context)
        DeXWallpaperSync.restoreLegacyBackupIfExists(context)
        runCatching { context.sendBroadcast(Intent(DeXService.ACTION_DEX_EXIT).setPackage(context.packageName)) }
        Store.save(context, Store.load(context).copy(dexEnabled = false))
        if (markUpgrade) Root.su("mkdir -p '${ModuleConfig.STATE_DIR}' && touch '$UPGRADE_FLAG'")
        return res.out.contains("DEX_REPAIRED")
    }

    /** One-time v5 migration: fixes the taskbar/home left broken by 4.x builds. */
    @Synchronized
    fun ensureV6Repair(context: Context) {
        if (sessionActive) return
        val done = Root.su("test -f '$UPGRADE_FLAG' && echo yes").out.contains("yes")
        if (!done) repairSystem(context, markUpgrade = true)
    }

    /** Called on boot: never auto-enter DeX; always restore normal Android and taskbar. */
    @Synchronized
    fun recoverStaleOnBoot(context: Context) {
        repairSystem(context, markUpgrade = true)
    }

    /** Re-apply environment switches without re-snapshotting (e.g. freeform toggle). */
    @Synchronized
    fun applyEnvironment(context: Context, prefs: Prefs): Boolean {
        if (!prefs.dexEnabled) return false
        val res = Root.su(
            listOf(
                shellHeader(),
                """
                /system/bin/settings put global enable_freeform_support 1 >/dev/null 2>&1 || true
                /system/bin/settings put global force_resizable_activities 1 >/dev/null 2>&1 || true
                /system/bin/settings put secure force_resizable_activities 1 >/dev/null 2>&1 || true
                /system/bin/settings put global policy_control 'immersive.full=*' >/dev/null 2>&1 || true
                echo DEX_OK
                """.trimIndent(),
            ).joinToString("\n"),
            ROOT_TIMEOUT_S,
        )
        if (res.out.contains("DEX_OK")) {
            shortcutsActive = true
            sessionActive = true
            return true
        }
        return false
    }

    /** Read the current taskbar/freeform/home settings. */
    fun status(prefs: Prefs): DeXStatus {
        val script = """
            echo "lineage_taskbar=${'$'}(/system/bin/content query --uri content://lineagesettings/system --projection value --where "name='enable_taskbar'" 2>/dev/null | sed -n 's/.*value=//p' | head -n 1)"
            echo "enable_taskbar=${'$'}(/system/bin/settings get system enable_taskbar 2>/dev/null)"
            echo "taskbar_enabled=${'$'}(/system/bin/settings get secure taskbar_enabled 2>/dev/null)"
            echo "taskbar_apps=${'$'}(/system/bin/settings get global taskbar_show_apps_in_app 2>/dev/null)"
            echo "freeform=${'$'}(/system/bin/settings get global enable_freeform_support 2>/dev/null)"
            echo "resizable=${'$'}(/system/bin/settings get global force_resizable_activities 2>/dev/null)"
            echo "policy=${'$'}(/system/bin/settings get global policy_control 2>/dev/null)"
            echo "home=${'$'}(/system/bin/cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1)"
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

    /** Launch an app into a freeform desktop window, with a fullscreen fallback. */
    fun launchApp(
        context: Context,
        pkg: String,
        component: String?,
        freeform: Boolean,
        fullscreen: Boolean = false,
    ): DeXLaunchResult {
        val comp = component?.takeIf { it.contains('/') } ?: Apps.component(context, pkg)
            ?: return DeXLaunchResult(false, "Cannot find a launcher activity for $pkg")
        val prefs = Store.load(context)
        val useFreeform = freeform && prefs.dexFreeform && !fullscreen
        if (useFreeform) {
            val wasFreeform = synchronized(stateLock) { pkg in freeformPackages }
            val res = Root.su("/system/bin/am start -f 0x10200000 --windowingMode 5 -n '$comp' 2>&1")
            if (res.ok && !amFailed(res.out)) {
                val (tasks, screen) = queryTasks(pkg)
                val task = tasks.firstOrNull { it.mode == "freeform" } ?: tasks.firstOrNull()
                if (task == null) {
                    // Could not read task info: trust the freeform request.
                    markFreeform(pkg, true)
                    recordLaunch(pkg)
                    return DeXLaunchResult(true, "", freeform = true)
                }
                if (task.mode == "freeform" || task.mode.isBlank()) {
                    markFreeform(pkg, true)
                    recordLaunch(pkg)
                    if (!wasFreeform) resizeInitial(task.id, screen.first, screen.second)
                    return DeXLaunchResult(true, "", freeform = true)
                }
                // Android accepted the launch but not the freeform mode (ROM without freeform).
                markFreeform(pkg, false)
                recordLaunch(pkg)
                return DeXLaunchResult(true, "Freeform needs a reboot on this ROM — opened fullscreen", freeform = false)
            }
            val fallback = Root.su("/system/bin/am start -f 0x10200000 -n '$comp' 2>&1")
            if (fallback.ok && !amFailed(fallback.out)) {
                markFreeform(pkg, false)
                recordLaunch(pkg)
                return DeXLaunchResult(true, "Freeform needs a reboot on this ROM — opened fullscreen", freeform = false)
            }
            if (Apps.launch(context, pkg)) {
                markFreeform(pkg, false)
                recordLaunch(pkg)
                return DeXLaunchResult(true, "Opened fullscreen", freeform = false)
            }
            return DeXLaunchResult(false, "Could not open $pkg")
        }
        val res = Root.su("/system/bin/am start -f 0x10200000 -n '$comp' 2>&1")
        if (res.ok && !amFailed(res.out)) {
            markFreeform(pkg, false)
            recordLaunch(pkg)
            return DeXLaunchResult(true, "", freeform = false)
        }
        if (Apps.launch(context, pkg)) {
            markFreeform(pkg, false)
            recordLaunch(pkg)
            return DeXLaunchResult(true, "", freeform = false)
        }
        return DeXLaunchResult(false, "Could not open $pkg")
    }

    /**
     * Read the task id/mode and display size for [pkg] from dumpsys. Task headers look
     * like: * Task{4a1c2d3 #12 type=standard A=10164:com.example U=0 mode=freeform ...}
     */
    private fun queryTasks(pkg: String): Pair<List<DeXTask>, Pair<Int, Int>> {
        val script = """
            /system/bin/sleep 0.2 2>/dev/null || true
            echo DEX_WM
            /system/bin/wm size 2>/dev/null
            echo DEX_TASKS
            /system/bin/dumpsys activity activities 2>/dev/null | grep -E '^[[:space:]]*[*] Task[{]' | grep 'A=[0-9]*:$pkg ' | head -n 12
        """.trimIndent()
        return DeXTaskParser.parse(Root.su(script, 30L).out)
    }

    /** Give a brand-new freeform window a desktop-sized, cascading placement. */
    private fun resizeInitial(taskId: Int, screenW: Int, screenH: Int) {
        if (screenW <= 0 || screenH <= 0) return
        val cascade = synchronized(stateLock) { freeformLaunchCount++ % 5 }
        val b = DeXTaskParser.initialBounds(screenW, screenH, cascade)
        Root.su("/system/bin/am task resize $taskId ${b[0]} ${b[1]} ${b[2]} ${b[3]} 2>&1")
    }

    private fun amFailed(out: String): Boolean {
        val text = out.trim()
        if (text.isEmpty()) return false
        return text.contains("Error", ignoreCase = true) ||
            text.contains("Exception", ignoreCase = true) ||
            text.contains("Permission Denial", ignoreCase = true) ||
            text.contains("unable to", ignoreCase = true) ||
            text.contains("does not exist", ignoreCase = true)
    }

    fun openDrawer(context: Context, query: String = "") {
        requestTaskbarReveal()
        val intent = Intent(context, DeXAppDrawerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (query.isNotBlank()) putExtra(DeXAppDrawerActivity.EXTRA_QUERY, query)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openHome(context: Context) {
        requestTaskbarReveal()
        val intent = Intent(context, DeXHomeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { context.startActivity(intent) }
    }

    /** Enter DeX, start the taskbar overlay and open the desktop. */
    fun enterAndOpen(context: Context, prefs: Prefs): Boolean {
        val ok = enter(context, prefs)
        if (!ok) return false
        DeXService.start(context)
        openHome(context)
        return true
    }

    /** Exit DeX from anywhere: restore settings, stop the overlay and go home. */
    fun exitAndRestore(context: Context) {
        exit(context)
        DeXService.stop(context)
        runCatching { context.sendBroadcast(Intent(DeXService.ACTION_DEX_EXIT).setPackage(context.packageName)) }
        Root.su("/system/bin/input keyevent KEYCODE_HOME 2>/dev/null || true")
    }

    /**
     * Show the blocking Material 3 loading screen while exiting: hides the taskbar
     * overlay first, then starts DeXExitActivity which performs the restore and spinner.
     */
    fun startExitFlow(context: Context) {
        DeXService.stop(context)
        val intent = Intent(context, dev.brick.opensung.dex.DeXExitActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        val started = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!started) {
            Thread { exitAndRestore(context.applicationContext) }.start()
        }
    }

}
