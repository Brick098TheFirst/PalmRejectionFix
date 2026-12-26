package dev.brick.opensung.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.brick.opensung.R
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Everything that touches the WindowManager lives here.
 *
 * The icon: a 48dp translucent disc, draggable anywhere on screen, and it stays (a finger
 * has to be able to find it).
 *
 * The menu, in one of two shapes:
 *  - **list**, a Material 3 card beside the icon, with labels or icons alone;
 *  - **ring**, one small window per entry arranged around the icon. One window per entry
 *    matters: a single big window would eat every touch in its square, corners included,
 *    while a ring of 56dp windows only takes what it shows.
 *
 * Every appearance is animated - scale, fade or slide - because a control that pops into
 * existence reads as a glitch, and this one appears under a pen.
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

    /** The ring: one window per entry, in slot order. */
    private val ring = ArrayList<Pair<View, WindowManager.LayoutParams>>()

    var onAction: ((Slot) -> Unit)? = null
    var onMenuClosed: (() -> Unit)? = null
    /** The icon was tapped or dropped: the service restarts its hide timer from here. */
    var onIconTapped: (() -> Unit)? = null
    /**
     * The icon was dragged somewhere and dropped: position as two fractions of the usable
     * screen, the same values the sliders in the app write.
     */
    var onIconMoved: ((xFraction: Float, yFraction: Float) -> Unit)? = null

    /** True while the icon is under a finger: it must not fade out mid-drag. */
    var iconDragging = false
        private set

    fun update(newPrefs: Prefs) {
        prefs = newPrefs
        // reposition a visible icon immediately
        val view = iconView
        val params = iconParams
        if (view != null && params != null) {
            applyIconPosition(params)
            safely { windowManager.updateViewLayout(view, params) }
        }
    }

    val iconVisible: Boolean get() = iconView != null
    val menuVisible: Boolean get() = menuView != null || ring.isNotEmpty()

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
            // The pen tapped the icon: open the menu beside it. The icon is NOT removed
            // here - it is that menu's toggle, which is also the only way to dismiss the
            // menu without picking anything.
            onIconTapped?.invoke()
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

    fun hideIcon() {
        val view = iconView ?: return
        safely { windowManager.removeViewImmediate(view) }
        iconView = null
        iconParams = null
    }

    /**
     * Where the icon lives: two fractions of the usable area, so a drag, a slider and a
     * rotation all agree. 0 is the left/top edge, 1 the right/bottom one.
     */
    private fun applyIconPosition(params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = dp(ICON_SIZE_DP)
        val margin = dp(EDGE_MARGIN_DP)
        val minX = margin
        val maxX = (bounds.width - size - margin).coerceAtLeast(minX)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - size - margin).coerceAtLeast(minY)

        params.x = minX + ((maxX - minX) * prefs.xFraction.coerceIn(0f, 1f)).roundToInt()
        params.y = minY + ((maxY - minY) * prefs.yFraction.coerceIn(0f, 1f)).roundToInt()
    }

    /** The icon's centre in screen coordinates, whether or not it is on screen. */
    private fun iconCentre(): Pair<Int, Int> {
        val bounds = screenBounds()
        val size = dp(ICON_SIZE_DP)
        val params = iconParams
        if (params != null) return (params.x + size / 2) to (params.y + size / 2)

        val margin = dp(EDGE_MARGIN_DP)
        val x = margin + ((bounds.width - size - 2 * margin).coerceAtLeast(0) *
            prefs.xFraction.coerceIn(0f, 1f)).roundToInt() + size / 2
        val y = bounds.top + margin + ((bounds.bottom - bounds.top - size - 2 * margin)
            .coerceAtLeast(0) * prefs.yFraction.coerceIn(0f, 1f)).roundToInt() + size / 2
        return x to y
    }

    /**
     * Drag the icon, drop it, and it stays there.
     *
     * A movement past the touch slop is a drag, anything shorter is a tap (the click
     * listener above), and the press itself gives a little: the disc shrinks under the
     * finger and springs back, which is the only feedback an overlay window can give.
     */
    @SuppressLint("ClickableViewAccessibility")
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
                    touched.animate().scaleX(0.9f).scaleY(0.9f)
                        .setDuration(90).start()
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!iconDragging && (abs(dx) > slop || abs(dy) > slop)) {
                        iconDragging = true
                        touched.animate().scaleX(1.05f).scaleY(1.05f)
                            .setDuration(90).start()
                    }
                    if (!iconDragging) return@setOnTouchListener false
                    val bounds = screenBounds()
                    val size = dp(ICON_SIZE_DP)
                    val margin = dp(EDGE_MARGIN_DP)
                    params.x = (originX + dx).roundToInt()
                        .coerceIn(0, (bounds.width - size).coerceAtLeast(0))
                    params.y = (originY + dy).roundToInt()
                        .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
                    safely { windowManager.updateViewLayout(touched, params) }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // spring back whatever happened: a tap that missed the slop, or a
                    // drop that has already committed its own position
                    touched.animate().scaleX(1f).scaleY(1f)
                        .setDuration(160)
                        .setInterpolator(OvershootInterpolator(2.2f))
                        .start()
                    if (!iconDragging) return@setOnTouchListener false
                    iconDragging = false
                    commitIconPosition(params)
                    onIconTapped?.invoke()
                    true
                }

                else -> false
            }
        }
    }

    /** Turn where the icon was dropped into the fractions the app shows and keeps. */
    private fun commitIconPosition(params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = dp(ICON_SIZE_DP)
        val margin = dp(EDGE_MARGIN_DP)
        val minX = margin
        val maxX = (bounds.width - size - margin).coerceAtLeast(minX)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - size - margin).coerceAtLeast(minY)
        val x = ((params.x - minX).toFloat() / (maxX - minX).coerceAtLeast(1)).coerceIn(0f, 1f)
        val y = ((params.y - minY).toFloat() / (maxY - minY).coerceAtLeast(1)).coerceIn(0f, 1f)
        onIconMoved?.invoke(x, y)
    }

    // --- menu ---------------------------------------------------------------

    fun showMenu() {
        hideMenu()
        val items = prefs.slots.filter { it.type.isNotEmpty() }
        if (items.isEmpty()) {
            onMenuClosed?.invoke()
            return
        }
        when (prefs.menuLayout) {
            MenuLayout.RADIAL -> showRing(items)
            MenuLayout.LIST -> showCard(items)
        }
    }

    fun hideMenu() {
        ring.forEach { (view, _) -> safely { windowManager.removeViewImmediate(view) } }
        ring.clear()
        val view = menuView ?: return
        safely { windowManager.removeViewImmediate(view) }
        menuView = null
        menuParams = null
    }

    // --- the list -----------------------------------------------------------

    private fun showCard(items: List<Slot>) {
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
        val onLeft = positionCard(params, width, items.size)

        card.setOnTouchListener { _, event ->
            // A touch anywhere else is not a dismissal: with the menu opened by the pen,
            // the next thing that happens is usually a finger reaching for the card. The
            // touch restarts the timer instead; tapping the icon closes it at once.
            if (event.action == MotionEvent.ACTION_OUTSIDE) onMenuClosed?.invoke()
            false
        }

        menuView = card
        menuParams = params
        if (!safely { windowManager.addView(card, params) }) {
            menuView = null
            menuParams = null
            onMenuClosed?.invoke()
            return
        }
        animateIn(card, onLeft)
    }

    /**
     * Place the card beside the icon on whichever side has room, and keep it inside the
     * usable screen: never under the status bar, the navigation bar or a cutout.
     *
     * @return true when the card ended up on the left of the icon.
     */
    private fun positionCard(
        params: WindowManager.LayoutParams,
        width: Int,
        rows: Int,
    ): Boolean {
        val bounds = screenBounds()
        val gap = dp(EDGE_MARGIN_DP)
        val size = dp(ICON_SIZE_DP)
        val (centreX, centreY) = iconCentre()
        val onLeft = centreX > bounds.width / 2

        params.x = if (onLeft) {
            (centreX - size / 2 - gap - width).coerceAtLeast(gap)
        } else {
            (centreX + size / 2 + gap).coerceAtMost(bounds.width - width - gap)
        }

        val rowHeight = dp(MENU_ROW_DP)
        val estimated = rowHeight * rows + dp(12f)
        // centred on the icon, which is where the eye already is
        val minY = bounds.top + dp(8f)
        val maxY = (bounds.bottom - estimated - dp(8f)).coerceAtLeast(minY)
        params.y = (centreY - estimated / 2).coerceIn(minY, maxY)
        return onLeft
    }

    private fun buildCard(items: List<Slot>): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            background = roundedSurface()
            elevation = 6f * density
        }
        items.forEach { slot -> card.addView(buildRow(slot)) }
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
            setImageDrawable(glyph(slot))
        }
        row.addView(icon)

        // icons alone is a real choice: it is what the ring is, and a five-item card of
        // icons is compact enough to sit near an edge without covering the page
        if (prefs.menuText) {
            val label = TextView(context).apply {
                text = labelFor(slot)
                setTextColor(Color.WHITE)
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(14f) }
            }
            row.addView(label)
        }

        // consume the touch so an outside-touch dismiss is not triggered by the tap that
        // is meant to pick an item
        row.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                view.performClick()
            }
            true
        }
        row.setOnClickListener {
            hideMenu()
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

    // --- the ring -----------------------------------------------------------

    /**
     * One window per entry, evenly spaced around the icon and starting at the top.
     *
     * The ring is as large as the number of entries needs it to be: the circumference has
     * to fit them, so the radius grows with the count instead of squeezing them together.
     */
    private fun showRing(items: List<Slot>) {
        val bounds = screenBounds()
        val size = dp(RING_ITEM_DP)
        val (centreX, centreY) = iconCentre()
        val need = (items.size * (size + dp(6f))) / (2 * Math.PI)
        val radius = need.toInt().coerceAtLeast(dp(RING_RADIUS_DP))
        val start = -Math.PI / 2

        items.forEachIndexed { index, slot ->
            val angle = start + index * (2 * Math.PI / items.size)
            val cx = centreX + (radius * cos(angle)).roundToInt()
            val cy = centreY + (radius * sin(angle)).roundToInt()

            val params = WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT
            )
            params.gravity = Gravity.TOP or Gravity.START
            attachCutoutMode(params)
            params.x = (cx - size / 2).coerceIn(0, (bounds.width - size).coerceAtLeast(0))
            params.y = (cy - size / 2)
                .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))

            val bubble = buildBubble(slot)
            if (safely { windowManager.addView(bubble, params) }) {
                ring += bubble to params
                // a staggered pop: the ring assembles itself instead of appearing
                bubble.alpha = 0f
                bubble.scaleX = 0.4f
                bubble.scaleY = 0.4f
                bubble.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(index * RING_STAGGER_MS)
                    .setDuration(RING_POP_MS)
                    .setInterpolator(OvershootInterpolator(1.8f))
                    .start()
            }
        }

        if (ring.isEmpty()) onMenuClosed?.invoke()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildBubble(slot: Slot): View {
        val bubble = FrameLayout(context).apply {
            background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(64, 255, 255, 255)),
                roundedSurface(28f),
                null
            )
            elevation = 6f * density
        }
        val iconSize = dp(24f)
        val icon = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(glyph(slot))
        }
        bubble.addView(icon)
        bubble.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) view.performClick()
            true
        }
        bubble.setOnClickListener {
            hideMenu()
            onMenuClosed?.invoke()
            onAction?.invoke(slot)
        }
        return bubble
    }

    private fun roundedSurface(radius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        cornerRadius = radius * density
        setColor(Color.argb(242, 40, 38, 44))
    }

    // --- animation ----------------------------------------------------------

    /**
     * Scale, fade or slide, per the user's choice. The spring on scale and slide is
     * deliberate: this window appears under a pen that is still moving.
     */
    private fun animateIn(view: View, fromLeft: Boolean) {
        val duration = 190L
        val spring = PathInterpolator(0.2f, 0f, 0.1f, 1f)
        when (prefs.menuAnimation) {
            MenuAnimation.SCALE -> {
                view.alpha = 0f
                view.scaleX = 0.86f
                view.scaleY = 0.86f
                view.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(duration).setInterpolator(OvershootInterpolator(1.4f)).start()
            }

            MenuAnimation.FADE -> {
                view.alpha = 0f
                view.animate().alpha(1f).setDuration(140L).start()
            }

            MenuAnimation.SLIDE -> {
                view.alpha = 0f
                view.translationX = (if (fromLeft) -1 else 1) * dp(20f).toFloat()
                view.animate().alpha(1f).translationX(0f)
                    .setDuration(duration).setInterpolator(spring).start()
            }
        }
    }

    // --- icons --------------------------------------------------------------

    /** The app's own icon for an app, a Material Symbols glyph for everything else. */
    private fun glyph(slot: Slot): Drawable? {
        if (slot.type == "app") return Apps.entry(context, slot.value)?.icon
        val res = when (slot.type) {
            "screenshot" -> R.drawable.ic_screenshot
            "palm" -> R.drawable.ic_palm
            "menu" -> R.drawable.ic_apps
            "key" -> R.drawable.ic_keyboard
            else -> R.drawable.ic_apps
        }
        return context.getDrawable(res)?.mutate()?.apply { setTint(Color.WHITE) }
    }

    /** What the row says: the app's name, or the action's. */
    private fun labelFor(slot: Slot): String = when (slot.type) {
        "app" -> slot.label.ifBlank { slot.value }
        "screenshot" -> slot.label.ifBlank { "Screenshot" }
        "palm" -> slot.label.ifBlank { "Palm rejection" }
        "menu" -> slot.label.ifBlank { "Pen menu" }
        "key" -> slot.label.ifBlank { "Key" }
        else -> slot.label.ifBlank { slot.type }
    }

    // --- window plumbing ----------------------------------------------------

    private class Bounds(val top: Int, val bottom: Int, val width: Int, val height: Int)

    /**
     * The usable screen area, minus the status bar, the navigation bar and any display
     * cutout. Every position in this file is expressed against it, so a window can never
     * be placed somewhere the system will not draw it.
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
        const val RING_ITEM_DP = 52f
        const val RING_RADIUS_DP = 66f
        const val RING_STAGGER_MS = 40L
        const val RING_POP_MS = 220L
    }
}
