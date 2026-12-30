package dev.brick.opensung.core

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Hand-off to Opensung Good Lock, the Samsung Good Lock-style companion suite.
 * The module grants root to its package alongside the manager, and Good Lock links
 * back here for S Pen tools.
 */
object OpensungGoodLock {

    const val PACKAGE = "com.opensung.goodlock"
    private val PACKAGES = listOf(PACKAGE, "$PACKAGE.debug")

    fun installedPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in PACKAGES) {
            if (runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess) return pkg
        }
        for (pkg in PACKAGES) {
            if (runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() != null) return pkg
        }
        return null
    }

    fun isInstalled(context: Context): Boolean = installedPackage(context) != null

    private val granted = ConcurrentHashMap.newKeySet<String>()

    /**
     * Open Good Lock and make sure Magisk already allows its uid, so its first root
     * call never shows a prompt. The module grants the policy at flash/boot too; this
     * closes the gap right after a fresh Good Lock install without a reboot. The root
     * call happens off the main thread and only because the user just tapped Good Lock.
     */
    fun launch(context: Context): Boolean {
        val pkg = installedPackage(context) ?: return false
        val app = context.applicationContext
        fun start() {
            val intent = app.packageManager.getLaunchIntentForPackage(pkg)
                ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(intent) }
        }
        // No root shell open yet: never start one just to launch an app. The module
        // policy covers Good Lock at boot; after the manager's root refresh (or a
        // foreground pen action) the shell is already open and the policy can be
        // refreshed for a newly installed Good Lock without any prompt.
        if (pkg in granted || !Root.isActive) {
            start()
            return true
        }
        thread(name = "goodlock-grant") {
            grantRoot(app, pkg)
            granted.add(pkg)
            Handler(Looper.getMainLooper()).post { start() }
        }
        return true
    }

    /** Write the Magisk "allow" policy for [pkg]; model follows customize.sh. */
    fun grantRoot(context: Context, pkg: String): Boolean {
        val script = """
            pkg='$pkg'
            uid=${'$'}(pm list packages -U 2>/dev/null | awk -v p="package:${'$'}pkg" '${'$'}1 == p { for (i = 1; i <= NF; i++) if (${'$'}i ~ /^uid:/) { sub("uid:", "", ${'$'}i); print ${'$'}i; exit } }')
            [ -n "${'$'}uid" ] || uid=${'$'}(dumpsys package "${'$'}pkg" 2>/dev/null | sed -n 's/.*userId=\([0-9]*\).*//p' | head -1)
            [ -n "${'$'}uid" ] || exit 1
            M=${'$'}(command -v magisk 2>/dev/null)
            if [ -z "${'$'}M" ]; then
              for c in /data/adb/magisk/magisk64 /data/adb/magisk/magisk32 /data/adb/magisk/magisk; do
                [ -x "${'$'}c" ] && { M=${'$'}c; break; }
              done
            fi
            [ -n "${'$'}M" ] || exit 1
            "${'$'}M" --sqlite "DELETE FROM policies WHERE uid=${'$'}uid; INSERT INTO policies (uid, process, policy, until, logging, notification) VALUES (${'$'}uid, NULL, 2, 0, 1, 0);" >/dev/null 2>&1
        """.trimIndent()
        return runCatching { Root.su(script, timeoutS = 8).ok }.getOrDefault(false)
    }
}
