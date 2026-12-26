package dev.brick.opensung.core

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import java.io.File

/**
 * The Android screenshot, not a copy of it.
 *
 * `screencap` gives a picture; the user asked for the screenshot they know - the flash,
 * the thumbnail, the editor, the thing that lands in `Pictures/Screenshots`. Only
 * SystemUI can do that, and the only way an app may ask SystemUI to is
 * `GLOBAL_ACTION_TAKE_SCREENSHOT` (Android 14+), which needs an accessibility service.
 *
 * The module enables this service through root (`settings put secure
 * enabled_accessibility_services …`) at install and at every boot, so it never shows the
 * accessibility settings dialog. It watches nothing - it exists for that one action - and
 * the root capture in [Screenshot] stays as the fallback when it is not connected.
 */
class ScreenshotA11yService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    companion object {

        /** The component the enabled-services setting has to contain. */
        const val COMPONENT =
            "com.smileyface.opensung/dev.brick.opensung.core.ScreenshotA11yService"

        @Volatile
        private var instance: ScreenshotA11yService? = null

        val connected: Boolean get() = instance != null

        /**
         * Ask SystemUI for a screenshot. True when the request was accepted, i.e. when
         * the normal screenshot - flash and thumbnail - is on its way.
         */
        fun takeScreenshot(): Boolean {
            val service = instance ?: return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
            return try {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            } catch (t: Throwable) {
                false
            }
        }

        /**
         * Enable the service through root, appending to whatever is already enabled
         * rather than replacing it, so the user's other accessibility services survive.
         */
        fun enable(cacheDir: File?): Boolean {
            val script =
                "cur=\$(settings get secure enabled_accessibility_services 2>/dev/null); " +
                    "[ \"\$cur\" = \"null\" ] && cur=; " +
                    "svc=" + COMPONENT + "; " +
                    "case \":\$cur:\" in " +
                    "*\":\$svc:\"*) ;; " +
                    "*) if [ -z \"\$cur\" ]; then " +
                    "settings put secure enabled_accessibility_services \"\$svc\"; else " +
                    "settings put secure enabled_accessibility_services \"\$cur:\$svc\"; fi ;; " +
                    "esac; " +
                    "settings put secure accessibility_enabled 1"
            return Root.su(script).ok
        }
    }
}
