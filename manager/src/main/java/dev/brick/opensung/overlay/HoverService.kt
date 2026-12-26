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
import dev.brick.opensung.core.Foreground
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Screenshot
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import kotlin.concurrent.thread

/**
 * Keeps the pen icon and the floating menu, and runs the pen-button gestures.
 *
 * One rule decides whether the icon is on screen: it is visible while the pen is in
 * range or for [HIDE_AFTER_MS] after anything last happened - a hover, a tap on the
 * icon, picking a menu entry. Every path feeds the same `lastActivity`, so taking the
 * pen away right after using the menu no longer hides the icon instantly while
 * hovering does something different: there is only one timer.
 *
 * The daemon is still the only thing that knows the pen is up, so its heartbeat is
 * what drives the "in range" part; when the broadcasts stop for
 * [HEARTBEAT_TIMEOUT_MS] the pen is treated as gone and the same timer takes over.
 */
class HoverService : Service() {

    private lateinit var overlay: HoverOverlay
    private val handler = Handler(Looper.getMainLooper())

    private var prefsCache = Prefs()
    private var lastPing = 0L
    private var penNear = false

    /** When anything last happened, in elapsed-realtime-ish millis. */
    private var lastActivity = 0L

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (lastPing > 0 && now - lastPing > HEARTBEAT_TIMEOUT_MS) penNear = false
            updateIcon(now)
            handler.postDelayed(this, TICK_MS)
        }
    }

    /**
     * Per-app exceptions are decided against the app that is in front *now*, so the
     * foreground package is published while the service runs. It only hits root when
     * the app actually changes.
     */
    private val foregroundTick = object : Runnable {
        override fun run() {
            val prefs = prefsCache
            thread(name = "foreground") { Foreground.sync(this@HoverService, prefs) }
            handler.postDelayed(this, FOREGROUND_TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        overlay = HoverOverlay(this)
        overlay.onAction = ::perform
        overlay.onIconTapped = { lastActivity = System.currentTimeMillis() }
        overlay.onMenuClosed = { lastActivity = System.currentTimeMillis() }
        startInForeground()
        handler.post(tick)
        handler.postDelayed(foregroundTick, FOREGROUND_TICK_MS)
        applyPrefs()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HOVER -> {
                val near = intent.getIntExtra(EXTRA_NEAR, 0) == 1
                val now = System.currentTimeMillis()
                lastPing = now
                lastActivity = now
                penNear = near
                if (!near) overlay.hideMenu()
                updateIcon(now)
            }

            ACTION_RELOAD -> applyPrefs()

            ACTION_PENBUTTON -> {
                lastActivity = System.currentTimeMillis()
                Gesture.from(intent.getStringExtra(EXTRA_GESTURE))?.let(::runGesture)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(tick)
        handler.removeCallbacks(foregroundTick)
        overlay.destroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- icon -----------------------------------------------------------------

    /**
     * The whole visibility rule, in one place: the pen is in range, or something
     * happened in the last [HIDE_AFTER_MS]. "Something" is a hover event, a tap on the
     * icon, or the menu closing - so pressing the button with the pen and then taking
     * the pen away keeps it on screen for the full ten seconds before it fades.
     *
     * An open menu does not hide the icon any more: it used to be removed the moment
     * it was tapped, which read as the button disappearing instantly. The menu is
     * placed beside the icon, so both can be on screen.
     */
    private fun updateIcon(now: Long) {
        val keep = penNear || (lastActivity > 0 && now - lastActivity < HIDE_AFTER_MS)
        if (keep) {
            if (!overlay.iconVisible) overlay.showIcon()
        } else if (!overlay.menuVisible && overlay.iconVisible) {
            // the menu owns the screen while it is open; once it closes, the rule
            // above decides and this branch takes the icon away
            overlay.hideIcon()
        }
    }

    /** Re-read the settings after the manager changed them. */
    private fun applyPrefs() {
        thread(name = "prefs") {
            Store.invalidate()
            val prefs = Store.load(this)
            prefsCache = prefs
            handler.post {
                overlay.update(prefs)
                if (!prefs.iconEnabled) {
                    overlay.hideMenu()
                    overlay.hideIcon()
                } else {
                    lastActivity = System.currentTimeMillis()
                    updateIcon(lastActivity)
                }
            }
        }
    }

    // --- actions --------------------------------------------------------------

    /** A tapped menu entry: launch an app, take a screenshot, or send a key. */
    private fun perform(slot: Slot) {
        lastActivity = System.currentTimeMillis()
        when (slot.type) {
            "app" -> if (!Apps.launch(this, slot.value)) {
                toast("Cannot open ${slot.label.ifBlank { slot.value }}")
            }

            "screenshot" -> thread(name = "screenshot") {
                val name = Screenshot.capture(this)
                handler.post { toast(if (name == null) "Screenshot failed" else "Screenshot saved") }
            }

            "key" -> thread(name = "key") {
                PenButton.performSlot(this, slot)
            }
        }
    }

    /** A pen-button gesture, subject to the per-app exceptions. */
    private fun runGesture(gesture: Gesture) {
        thread(name = "pen-button") {
            val prefs = Store.load(this)
            val foreground = Foreground.current(this)
            if (foreground != null && prefs.exemptButton.contains(foreground)) return@thread
            val message = PenButton.perform(this, gesture, prefs)
            if (message != null) handler.post { toast(message) }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // --- foreground service ---------------------------------------------------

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
            .setSmallIcon(R.drawable.ic_pen)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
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
        /** True while the service is alive; the manager shows this instead of guessing. */
        @Volatile
        var isRunning = false

        const val ACTION_HOVER = "dev.brick.opensung.action.HOVER"
        const val ACTION_RELOAD = "dev.brick.opensung.action.RELOAD"
        const val ACTION_PENBUTTON = "dev.brick.opensung.action.PENBUTTON"
        const val EXTRA_NEAR = "near"
        const val EXTRA_GESTURE = "gesture"

        private const val CHANNEL_ID = "hover"
        private const val NOTIFICATION_ID = 41
        private const val TICK_MS = 1000L
        private const val FOREGROUND_TICK_MS = 2000L

        /**
         * The daemon repeats the hover state every 2.5 s while the pen is up
         * (app_heartbeat_ms). Six seconds of silence means it is gone.
         */
        private const val HEARTBEAT_TIMEOUT_MS = 6000L

        /** How long the icon stays after the pen leaves the screen. */
        private const val HIDE_AFTER_MS = 10_000L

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
