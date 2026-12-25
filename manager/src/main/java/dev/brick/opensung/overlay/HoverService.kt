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
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Pointer
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Screenshot
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import kotlin.concurrent.thread

/**
 * Keeps the pen icon on screen, draws the hover pointer and runs the pen button.
 *
 * The icon is visible all the time - that is what the user asked for, and it is
 * what makes it a predictable target. It hides [HIDE_AFTER_MS] after the pen
 * stops hovering, so it is out of the way while fingers are drawing, and it comes
 * straight back on the next hover.
 *
 * The daemon is still the only thing that knows the pen is up, so its heartbeat is
 * what drives that: when the broadcasts stop for [HEARTBEAT_TIMEOUT_MS] the pen is
 * treated as gone and the hide timer starts. A dead daemon therefore leaves the
 * screen clean within ten seconds.
 */
class HoverService : Service() {

    private lateinit var overlay: HoverOverlay
    private lateinit var pointer: PointerLayer
    private val handler = Handler(Looper.getMainLooper())

    private var stream: PointerStream? = null
    private var prefsCache = Prefs()
    private var penName = ""

    private var lastPing = 0L
    private var penNear = false

    private val hideAfterHover = Runnable {
        overlay.hideMenu()
        overlay.hideIcon()
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            val stale = System.currentTimeMillis() - lastPing > HEARTBEAT_TIMEOUT_MS
            if (penNear && stale) {
                // the pen left without a "not near" broadcast, or the daemon died
                penNear = false
                scheduleHide()
            }
            handler.postDelayed(this, HEARTBEAT_TICK_MS)
        }
    }

    /**
     * Per-app exceptions are decided against the app that is in front *now*, so the
     * foreground package has to be published while the service runs. It only hits
     * root when the app actually changes.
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
        pointer = PointerLayer(this)
        overlay.onAction = ::perform
        startInForeground()
        handler.postDelayed(heartbeat, HEARTBEAT_TICK_MS)
        handler.postDelayed(foregroundTick, FOREGROUND_TICK_MS)
        // the icon is part of the furniture: show it as soon as the service runs
        if (canDraw(this)) {
            showIcon()
            syncPointer()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HOVER -> {
                val near = intent.getIntExtra(EXTRA_NEAR, 0) == 1
                lastPing = System.currentTimeMillis()
                penNear = near
                if (near) {
                    if (!overlay.iconVisible) showIcon() else cancelHide()
                } else {
                    // the pen left: close the menu at once, fade the icon out later
                    overlay.hideMenu()
                    scheduleHide()
                }
            }

            ACTION_RELOAD -> applyPrefs()

            ACTION_PENBUTTON -> {
                Gesture.from(intent.getStringExtra(EXTRA_GESTURE))?.let(::runGesture)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(heartbeat)
        handler.removeCallbacks(hideAfterHover)
        handler.removeCallbacks(foregroundTick)
        stopStream()
        pointer.destroy()
        overlay.destroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- icon -----------------------------------------------------------------

    private fun scheduleHide() {
        handler.removeCallbacks(hideAfterHover)
        handler.postDelayed(hideAfterHover, HIDE_AFTER_MS)
    }

    private fun cancelHide() {
        handler.removeCallbacks(hideAfterHover)
    }

    /** Show the icon now, unless the user switched it off. */
    private fun showIcon() {
        cancelHide()
        thread(name = "prefs") {
            val prefs = Store.load(this)
            prefsCache = prefs
            handler.post {
                overlay.update(prefs)
                if (prefs.iconEnabled) overlay.showIcon()
            }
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
                if (prefs.iconEnabled) {
                    if (!overlay.iconVisible) overlay.showIcon()
                } else {
                    overlay.hideMenu()
                    overlay.hideIcon()
                }
                syncPointerNow(prefs)
            }
        }
    }

    // --- pointer --------------------------------------------------------------

    private fun syncPointer() {
        thread(name = "pointer") {
            Store.invalidate()
            val prefs = Store.load(this)
            prefsCache = prefs
            val bitmap = if (prefs.pointerEnabled) Pointer.bitmap(this, prefs) else null
            handler.post { syncPointerNow(prefs, bitmap) }
        }
    }

    private fun syncPointerNow(prefs: Prefs, bitmap: android.graphics.Bitmap? = null) {
        if (!prefs.pointerEnabled || !canDraw(this)) {
            stopStream()
            pointer.hide()
            return
        }
        val image = bitmap ?: Pointer.bitmap(this, prefs)
        if (!pointer.visible) pointer.show(image) else pointer.setBitmap(image)
        startStream()
    }

    private fun startStream() {
        if (stream?.isRunning == true) return
        val newStream = PointerStream(
            binary = ModuleConfig.binary(),
            onPoint = { x, y, _, inRange ->
                handler.post { pointer.move(x, y, inRange) }
            },
            onDevice = { name -> penName = name },
        )
        newStream.start()
        stream = newStream
    }

    private fun stopStream() {
        stream?.stop()
        stream = null
    }

    // --- actions --------------------------------------------------------------

    /** A tapped menu entry: launch an app or take a screenshot. */
    private fun perform(slot: Slot) {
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
            .setContentText("Pen menu ready")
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
        private const val HEARTBEAT_TICK_MS = 1000L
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
