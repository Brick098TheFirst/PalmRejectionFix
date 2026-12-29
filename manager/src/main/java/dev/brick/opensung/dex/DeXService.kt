package dev.brick.opensung.dex

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.brick.opensung.R
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Foreground
import dev.brick.opensung.core.Root
import dev.brick.opensung.core.Store
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

/**
 * Keeps the Opensung DeX taskbar floating above every app.
 *
 * It is a foreground service with a small `TYPE_APPLICATION_OVERLAY` window anchored to
 * the bottom edge. The window is `FLAG_NOT_FOCUSABLE` so typing still goes to freeform
 * apps; the app drawer / search opens as a real activity when a search is needed.
 */
class DeXService : Service(), LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val vmStore = ViewModelStore()
    private var taskbarView: ComposeView? = null
    private var taskbarParams: WindowManager.LayoutParams? = null
    private var taskbarHeightPx = 0
    private var taskbarVisible = true
    private var windowManager: WindowManager? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = vmStore

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startInForeground()
        showTaskbar()
        // Auto-hide the taskbar when a fullscreen app is in front; show it on the desktop
        // and while a freeform window is active.
        serviceScope.launch {
            while (isActive) {
                val fg = withContext(Dispatchers.IO) {
                    runCatching { Foreground.current(this@DeXService) }.getOrNull()
                }
                setTaskbarVisible(DeXManager.taskbarShouldShow(this@DeXService, fg))
                delay(600)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DEX_EXIT || intent?.action == ACTION_EXIT_NOW) {
            if (intent.action == ACTION_EXIT_NOW) exitDeX() else stopSelf()
            return START_NOT_STICKY
        }
        if (taskbarView == null) showTaskbar()
        return START_NOT_STICKY
    }

    private fun showTaskbar() {
        if (taskbarView != null) return
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val wm = windowManager ?: return
        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@DeXService)
            setViewTreeSavedStateRegistryOwner(this@DeXService)
            setViewTreeViewModelStoreOwner(this@DeXService)
        }
        view.setContent {
            val context = this
            var prefs by remember { mutableStateOf(Store.load(context)) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(900)
                    prefs = Store.load(context)
                }
            }
            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                DeXTaskbar(
                    prefs = prefs,
                    onOpenDrawer = { DeXManager.openDrawer(context) },
                    onLaunch = { app -> launchApp(app) },
                    onHome = { DeXManager.openHome(context) },
                    onBack = {
                        DeXManager.requestTaskbarReveal()
                        runRoot("input keyevent KEYCODE_BACK")
                    },
                    onRecents = {
                        DeXManager.requestTaskbarReveal()
                        runRoot("input keyevent KEYCODE_APP_SWITCH")
                    },
                    onExit = { exitDeX() },
                )
            }
        }
        val heightPx = (74f * resources.displayMetrics.density).toInt()
        taskbarHeightPx = heightPx
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        try {
            wm.addView(view, params)
            taskbarView = view
            taskbarParams = params
            taskbarVisible = true
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        } catch (t: Throwable) {
            stopSelf()
        }
    }

    private fun setTaskbarVisible(visible: Boolean) {
        val view = taskbarView ?: return
        val params = taskbarParams ?: return
        val wm = windowManager ?: return
        if (visible == taskbarVisible) return
        if (visible) {
            params.height = taskbarHeightPx
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            params.height = 1
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { wm.updateViewLayout(view, params) }
        taskbarVisible = visible
    }

    private fun launchApp(app: AppEntry) {
        thread(name = "dex-launch") {
            val result = DeXManager.launchApp(this, app.pkg, app.component, freeform = true)
            if (!result.ok || result.message.isNotEmpty()) {
                mainHandler.post {
                    Toast.makeText(
                        this,
                        result.message.ifBlank { "Could not open ${app.label}" },
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private fun runRoot(script: String) {
        thread(name = "dex-root") { Root.su(script) }
    }

    private fun exitDeX() {
        thread(name = "dex-exit") {
            DeXManager.exitAndRestore(this)
            mainHandler.post { stopSelf() }
        }
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.dex_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = getString(R.string.dex_channel_desc)
                        setShowBadge(false)
                    }
                )
            }
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, DeXHomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val exitIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DeXService::class.java).setAction(ACTION_EXIT_NOW),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val exitAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_power),
            "Exit DeX",
            exitIntent,
        ).build()
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pen)
            .setContentTitle("Opensung DeX")
            .setContentText(getString(R.string.dex_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(exitAction)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onDestroy() {
        isRunning = false
        serviceScope.cancel()
        taskbarView?.let { view ->
            runCatching { windowManager?.removeViewImmediate(view) }
        }
        taskbarView = null
        runCatching { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) }
        runCatching { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP) }
        runCatching { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        vmStore.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        const val ACTION_DEX_EXIT = "dev.brick.opensung.action.DEX_EXIT"
        const val ACTION_EXIT_NOW = "dev.brick.opensung.action.DEX_EXIT_NOW"
        private const val CHANNEL_ID = "opensung_dex"
        private const val NOTIFICATION_ID = 73

        fun start(context: Context) {
            try {
                val intent = Intent(context, DeXService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                // background foreground-service restrictions: manager/DeX home will retry
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, DeXService::class.java)) }
        }
    }
}
