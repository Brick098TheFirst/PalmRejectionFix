package dev.brick.opensung.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Everything that touches the WindowManager lives here.
 *
 * Two windows, and the icon stays while the menu is open (it is that menu's toggle):
 *  - the icon, a 48dp translucent disc at the left (or right) edge, vertically
 *    wherever the user put it - by dragging it there, or with the sliders in the app;
 *  - the menu, a rounded Material 3 surface holding up to five shortcuts, which
 *    opens beside the icon and closes on a pick, on the icon, or on its own timer.
 *
 * An overlay that is touchable costs the app underneath its touches in that square, so
 * the two windows are kept as small and as short-lived as they can be: the icon is 48dp
 * and stays (a finger has to be able to find it), the menu is a popup and times out.
 */
class HoverOverlay(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val density = context.resources.displayMetrics.density
    private fun dp(value: Float): Int = (value * density).roundToInt()

    private var prefs = Prefs()

    private var iconView: View? = null
    private var iconParams: WindowManager.LayoutParams? = null

    private var menuView: View? = null
    private var menuParams: WindowManager.LayoutParams? = null

    var onAction: ((Slot) -> Unit)? = null
    var onMenuClosed: (() -> Unit)? = null
    /** The icon was tapped: the service restarts its hide timer from here. */
    var onIconTapped: (() -> Unit)? = null
    /**
     * The icon was dragged somewhere and dropped: edge and vertical fraction, the same
     * two values the sliders in the app write, so a drag and a slider cannot disagree.
     */
    var onIconMoved: ((leftEdge: Boolean, verticalFraction: Float) -> Unit)? = null

    /** True while the icon is under a finger: it must not fade out mid-drag. */
    var iconDragging = false
        private set

    fun update(newPrefs: Prefs) {
        prefs = newPrefs
        // reposition a visible icon immediately
        if (iconView != null) {
            val params = iconParams ?: return
            applyIconPosition(params)
            safely { windowManager.updateViewLayout(iconView, params) }
        }
    }

    val iconVisible: Boolean get() = iconView != null
    val menuVisible: Boolean get() = menuView != null

    // --- icon ---------------------------------------------------------------

    fun showIcon() {
        if (!prefs.iconEnabled || iconView != null) return
        val view = PenIconView(context)
        val params = WindowManager.LayoutParams(
            dp(ICON_SIZE_DP),
            dp(ICON_SIZE_DP),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        applyIconPosition(params)
        attachCutoutMode(params)

        view.setOnClickListener {
            // The pen tapped the icon: open the menu beside it. The icon is NOT
            // removed here - it used to be, and that is what made the button vanish
            // the instant it was pressed with the pen. The service is told about the
            // tap, which restarts its ten-second timer, so pressing the icon and then
            // lifting the pen leaves the button on screen for the full ten seconds.
            onIconTapped?.invoke()
            // tapping it again closes the menu: the icon is a toggle, which is also
            // the only way to dismiss the menu with the pen without picking anything
            if (menuVisible) {
                hideMenu()
                onMenuClosed?.invoke()
            } else {
                showMenu()
            }
        }
        attachDragHandler(view)

        iconView = view
        iconParams = params
        if (!safely { windowManager.addView(view, params) }) {
            iconView = null
            iconParams = null
        }
    }

    /**
     * Drag the icon, drop it, and it stays there.
     *
     * The app has sliders for the edge and the vertical position, but placing a control
     * by describing its position is exactly backwards - you want to move the thing. A
     * drag updates the window live and commits on release; a tap is a tap (the click
     * listener above), which is why a movement below the touch slop is not a drag.
     */
    private fun attachDragHandler(view: View) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var originX = 0
        var originY = 0

        view.setOnTouchListener { touched, event ->
            val params = iconParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = params.x
                    originY = params.y
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!iconDragging && (abs(dx) > slop || abs(dy) > slop)) iconDragging = true
                    if (!iconDragging) return@setOnTouchListener false
                    val bounds = screenBounds()
                    val size = dp(ICON_SIZE_DP)
                    params.x = (originX + dx).roundToInt()
                        .coerceIn(0, (bounds.width - size).coerceAtLeast(0))
                    params.y = (originY + dy).roundToInt()
                        .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
                    safely { windowManager.updateViewLayout(touched, params) }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!iconDragging) return@setOnTouchListener false
                    iconDragging = false
                    commitIconPosition(params)
                    // a drop is an interaction: the icon keeps its full ten seconds
                    onIconTapped?.invoke()
                    true
                }

                else -> false
            }
        }
    }

    /** Turn where the icon was dropped into the prefs the app shows and the daemon keeps. */
    private fun commitIconPosition(params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = dp(ICON_SIZE_DP)
        val top = bounds.top + dp(8f)
        val bottom = bounds.bottom - dp(8f) - size
        val span = (bottom - top).coerceAtLeast(1)
        val fraction = ((params.y - top).toFloat() / span).coerceIn(0f, 1f)
        val leftEdge = params.x + size / 2 < bounds.width / 2
        onIconMoved?.invoke(leftEdge, fraction)
    }

    fun hideIcon() {
        val view = iconView ?: return
        safely { windowManager.removeViewImmediate(view) }
        iconView = null
        iconParams = null
    }

    private fun applyIconPosition(params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = dp(ICON_SIZE_DP)
        val margin = dp(EDGE_MARGIN_DP)
        params.x = if (prefs.leftEdge) margin else bounds.width - size - margin
        val usableTop = bounds.top + dp(8f)
        val usableBottom = bounds.bottom - dp(8f) - size
        val span = (usableBottom - usableTop).coerceAtLeast(1)
        params.y = usableTop + (span * prefs.verticalFraction.coerceIn(0f, 1f)).roundToInt()
    }

    // --- menu ---------------------------------------------------------------

    fun showMenu() {
        hideMenu()
        val items = prefs.slots.filter { it.type.isNotEmpty() }
        if (items.isEmpty()) {
            onMenuClosed?.invoke()
            return
        }

        val card = buildCard(items)
        val width = dp(MENU_WIDTH_DP)
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        attachCutoutMode(params)
        positionMenu(params, width)

        card.setOnTouchListener { _, event ->
            // A touch anywhere else is not a dismissal any more: with the menu opened
            // by the pen, the next thing that happens is usually a finger reaching for
            // the card, and the card used to vanish under it. The touch restarts the
            // timer instead, so the menu still goes away on its own; tapping the icon
            // or picking an entry closes it at once.
            if (event.action == MotionEvent.ACTION_OUTSIDE) onMenuClosed?.invoke()
            false
        }

        menuView = card
        menuParams = params
        if (!safely { windowManager.addView(card, params) }) {
            menuView = null
            menuParams = null
            onMenuClosed?.invoke()
        }
    }

    fun hideMenu() {
        val view = menuView ?: return
        safely { windowManager.removeViewImmediate(view) }
        menuView = null
        menuParams = null
    }

    /**
     * Place the menu next to where the icon was, and keep it inside the usable
     * screen: it must never end up under the status bar, the navigation bar or a
     * display cutout, which is exactly what a naive `y = tapY` does.
     */
    private fun positionMenu(params: WindowManager.LayoutParams, width: Int) {
        val bounds = screenBounds()
        val gap = dp(EDGE_MARGIN_DP)
        params.x = if (prefs.leftEdge) {
            (gap + dp(ICON_SIZE_DP)).coerceAtMost(bounds.width - width - gap)
        } else {
            (bounds.width - width - gap - dp(ICON_SIZE_DP)).coerceAtLeast(gap)
        }

        val rowHeight = dp(MENU_ROW_DP)
        val estimated = rowHeight * prefs.slots.count { it.type.isNotEmpty() } + dp(12f)
        val anchorY = bounds.top + (bounds.height * prefs.verticalFraction).roundToInt()
        val minY = bounds.top + dp(8f)
        val maxY = bounds.bottom - estimated - dp(8f)
        params.y = anchorY.coerceIn(minY, maxY.coerceAtLeast(minY))
    }

    private fun buildCard(items: List<Slot>): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            background = roundedSurface()
            elevation = 6f * density
        }
        items.forEach { slot ->
            card.addView(buildRow(slot))
        }
        return card
    }

    private fun roundedSurface(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 20f * density
        setColor(Color.argb(242, 40, 38, 44))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildRow(slot: Slot): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(16f), 0)
            minimumHeight = dp(MENU_ROW_DP)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(MENU_ROW_DP)
            )
            background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(48, 255, 255, 255)),
                roundedRow(),
                null
            )
        }
        val icon = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        if (slot.type == "app") {
            dev.brick.opensung.core.Apps.entry(context, slot.value)?.icon?.let(icon::setImageDrawable)
        } else {
            icon.setImageDrawable(ScreenshotGlyph(context))
        }
        val label = TextView(context).apply {
            text = if (slot.type == "app") {
                slot.label.ifBlank { slot.value }
            } else {
                "Screenshot"
            }
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        }
        row.addView(icon)
        row.addView(label)

        // consume the touch so an outside-touch dismiss is not triggered by the
        // tap that is meant to pick an item
        row.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                view.performClick()
            }
            true
        }
        row.setOnClickListener {
            hideMenu()
            // closing by picking something is an interaction like any other, so the
            // icon gets its ten seconds from here too
            onMenuClosed?.invoke()
            onAction?.invoke(slot)
        }
        return row
    }

    private fun roundedRow(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 14f * density
        setColor(Color.TRANSPARENT)
    }

    // --- window plumbing ----------------------------------------------------

    private class Bounds(val top: Int, val bottom: Int, val width: Int, val height: Int)

    /**
     * The usable screen area, minus the status bar, the navigation bar and any
     * cutout. On API 30+ this comes from WindowMetrics; the overlay lives in its
     * own window, so it has to ask rather than inherit insets.
     */
    private fun screenBounds(): Bounds {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val full = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.displayCutout()
            )
            return Bounds(
                top = insets.top,
                bottom = full.height() - insets.bottom,
                width = full.width(),
                height = full.height() - insets.top - insets.bottom,
            )
        }
        @Suppress("DEPRECATION")
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val status = dp(24f)
        val nav = dp(48f)
        return Bounds(
            top = status,
            bottom = metrics.heightPixels - nav,
            width = metrics.widthPixels,
            height = metrics.heightPixels - status - nav,
        )
    }

    private fun attachCutoutMode(params: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private inline fun safely(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (t: Throwable) {
        false
    }

    fun destroy() {
        hideMenu()
        hideIcon()
    }

    private companion object {
        const val ICON_SIZE_DP = 48f
        const val EDGE_MARGIN_DP = 8f
        const val MENU_WIDTH_DP = 208f
        const val MENU_ROW_DP = 52f
    }
}
