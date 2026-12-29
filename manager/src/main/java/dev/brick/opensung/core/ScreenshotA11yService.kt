package dev.brick.opensung.core

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.brick.opensung.dex.DeXHomeActivity
import java.io.File
import kotlin.concurrent.thread

/**
 * The Android screenshot, not a copy of it.
 *
 * `screencap` gives a picture; the user asked for the screenshot they know - the flash,
 * the thumbnail, the editor, the thing that lands in `Pictures/Screenshots`. Only
 * SystemUI can do that, and the only way an app may ask SystemUI to is
 * `GLOBAL_ACTION_TAKE_SCREENSHOT` (Android 14+), which needs an accessibility service.
 * Smart Select and Screen Write instead ask this same service for the pixel frame with
 * `takeScreenshot` (Android 11+), so they do not need a screen-recording consent prompt.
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

    /**
     * Opensung DeX keyboard shortcuts, intercepted globally while DeX mode is active.
     * The accessibility service is the only component that can see keys pressed inside
     * other apps' freeform windows; the module already enables it with root.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!DeXManager.shortcutsActive) return super.onKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
            return super.onKeyEvent(event)
        }
        val meta = event.isMetaPressed
        val alt = event.isAltPressed
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_META_LEFT || key == KeyEvent.KEYCODE_META_RIGHT) {
            DeXManager.requestTaskbarReveal()
            return super.onKeyEvent(event)
        }
        when (key) {
            KeyEvent.KEYCODE_HOME -> {
                DeXManager.openHome(this)
                return true
            }
            KeyEvent.KEYCODE_APP_SWITCH -> {
                DeXManager.requestTaskbarReveal()
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                return true
            }
        }
        if (meta) DeXManager.requestTaskbarReveal()
        when {
            key == KeyEvent.KEYCODE_F1 -> {
                showDeXShortcuts()
                return true
            }
            meta && key == KeyEvent.KEYCODE_ENTER -> {
                DeXManager.openHome(this)
                return true
            }
            meta && key == KeyEvent.KEYCODE_BACK -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                return true
            }
            (meta || alt) && key == KeyEvent.KEYCODE_TAB -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                return true
            }
            meta && key == KeyEvent.KEYCODE_D -> {
                DeXManager.openHome(this)
                return true
            }
            meta && key == KeyEvent.KEYCODE_E -> {
                DeXManager.openDrawer(this)
                return true
            }
            meta && key == KeyEvent.KEYCODE_SLASH -> {
                showDeXShortcuts()
                return true
            }
            meta && key == KeyEvent.KEYCODE_N -> {
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                return true
            }
            meta && key == KeyEvent.KEYCODE_L -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                }
                return true
            }
            meta && key == KeyEvent.KEYCODE_Q -> {
                thread(name = "dex-exit-shortcut") { DeXManager.exitAndRestore(this) }
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    private fun showDeXShortcuts() {
        runCatching {
            startActivity(
                Intent(this, DeXHomeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(DeXHomeActivity.EXTRA_SHOW_SHORTCUTS, true)
            )
        }
    }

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
         * Capture a frame for editing. Unlike SystemUI's screenshot this returns the
         * actual pixels, which Smart Select and Screen Write need. Android 11 (API 30)
         * added this API; the caller handles older versions and a missing service with
         * the root screencap fallback.
         */
        fun captureFrame(onResult: (Bitmap?) -> Unit): Boolean {
            val service = instance ?: return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
            return try {
                // AccessibilityService callbacks are expected on the main thread; the
                // capture request itself came from a background thread in the service.
                Handler(Looper.getMainLooper()).post {
                    try {
                        service.takeScreenshot(
                            Display.DEFAULT_DISPLAY,
                            service.mainExecutor,
                            object : AccessibilityService.TakeScreenshotCallback {
                                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                                    val hardware = Bitmap.wrapHardwareBuffer(
                                        screenshot.hardwareBuffer,
                                        screenshot.colorSpace,
                                    )
                                    // Annotations and masks need software pixels: the hardware
                                    // buffer is read-only for our Canvas.
                                    val frame = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                                    if (frame !== hardware) hardware?.recycle()
                                    screenshot.hardwareBuffer.close()
                                    onResult(frame)
                                }

                                override fun onFailure(errorCode: Int) = onResult(null)
                            },
                        )
                    } catch (t: Throwable) {
                        onResult(null)
                    }
                }
                true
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
