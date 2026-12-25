package dev.brick.opensung.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import dev.brick.opensung.MainActivity
import dev.brick.opensung.R
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.Screenshot
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import kotlin.concurrent.thread

/**
 * Keeps the hover icon ready.
 *
 * It does nothing at all - no window, no work - until opensungd says the pen is in
 * range. The heartbeat is what makes it fail safe: if the daemon stops talking,
 * the icon goes away within [HEARTBEAT_TIMEOUT_MS] instead of sitting on screen
 * as a button nobody answers.
 */
class HoverService : Service() {

    private lateinit var overlay: HoverOverlay
    private val handler = Handler(Looper.getMainLooper())
    private var lastPing = 0L
    private var penNear = false

    private val heartbeat = object : Runnable {
        override fun run() {
            val stale = System.currentTimeMillis() - lastPing > HEARTBEAT_TIMEOUT_MS
            if (penNear && stale) {
                penNear = false
                overlay.hideMenu()
                overlay.hideIcon()
            }
            handler.postDelayed(this, HEARTBEAT_TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        overlay = HoverOverlay(this)
        overlay.onAction = ::perform
        overlay.onMenuClosed = { }
        startInForeground()
        handler.postDelayed(heartbeat, HEARTBEAT_TICK_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HOVER -> {
                val near = intent.getIntExtra(EXTRA_NEAR, 0) == 1
                lastPing = System.currentTimeMillis()
                penNear = near
                if (near) {
                    // Store.load() may have to ask root, which must never happen
                    // on the main thread (a Magisk prompt would block the service)
                    thread(name = "prefs") {
                        val prefs = Store.load(this)
                        handler.post {
                            overlay.update(prefs)
                            overlay.showIcon()
                        }
                    }
                } else {
                    overlay.hideMenu()
                    overlay.hideIcon()
                }
            }

            ACTION_RELOAD -> {
                thread(name = "prefs") {
                    val prefs = Store.load(this)
                    handler.post { overlay.update(prefs) }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(heartbeat)
        overlay.destroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** A tapped menu entry: launch an app or take a screenshot. */
    private fun perform(slot: Slot) {
        when (slot.type) {
            "app" -> if (!Apps.launch(this, slot.value)) {
                toast("Cannot open ${slot.label.ifBlank { slot.value }}")
            }

            "screenshot" -> thread(name = "screenshot") {
                val name = Screenshot.capture(this)
                handler.post {
                    toast(if (name == null) "Screenshot failed" else "Screenshot saved")
                }
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.channel_name),
                        NotificationManager.IMPORTANCE_MIN
                    ).apply {
                        description = getString(R.string.channel_desc)
                        setShowBadge(false)
                    }
                )
            }
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Ready for the S Pen")
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(Notification.PRIORITY_MIN)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_HOVER = "dev.brick.opensung.action.HOVER"
        const val ACTION_RELOAD = "dev.brick.opensung.action.RELOAD"
        const val EXTRA_NEAR = "near"

        private const val CHANNEL_ID = "hover"
        private const val NOTIFICATION_ID = 41
        private const val HEARTBEAT_TICK_MS = 1000L

        /**
         * The daemon repeats the hover state every 2.5 s while the pen is up
         * (app_heartbeat_ms). Six seconds of silence means it is gone.
         */
        private const val HEARTBEAT_TIMEOUT_MS = 6000L

        /** Is the overlay permission granted? Without it no window can appear. */
        fun canDraw(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun start(context: Context) {
            try {
                val intent = Intent(context, HoverService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                // starting a foreground service from the background can be refused
                // on Android 12+; the module's service.sh starts it at boot anyway
            }
        }

        fun reload(context: Context) {
            try {
                context.startService(
                    Intent(context, HoverService::class.java).setAction(ACTION_RELOAD)
                )
            } catch (t: Throwable) {
            }
        }
    }
}
