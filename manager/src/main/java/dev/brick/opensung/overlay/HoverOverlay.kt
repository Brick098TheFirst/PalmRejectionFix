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
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Everything that touches the WindowManager lives here.
 *
 * **Pen only.** Every window here ignores fingers: a hand resting on the icon neither
 * opens nor closes anything, because the menu is a pen control. The touch is still
 * consumed - an overlay window cannot pass a touch through - but nothing happens.
 *
 * The icon: a 48dp disc, draggable anywhere on screen, and it stays.
 *
 * The menu, one of four shapes:
 *  - **list**, a card beside the icon, names optional;
 *  - **ring**, one window per entry around the icon. One window per entry matters: a
 *    single window big enough for a ring would eat every touch in its square while a
 *    ring of 56dp windows only takes what it shows;
 *  - **grid**, a two-column card of icons;
 *  - **strip**, one row of icons.
 *
 * App entries are drawn as the app's own icon with no plate behind it - a dark disc under
 * a colourful icon reads as a border, and it looks wrong. System actions have no icon of
 * their own, so they get a plate, sized like an app icon, with a white glyph in it.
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

    /** How far the icon was nudged so a ring fits on screen. Reset when it closes. */
    private var ringShiftX = 0f
    private var ringShiftY = 0f

    var onAction: ((Slot) -> Unit)? = null
    var onMenuClosed: (() -> Unit)? = null
    /** The icon was tapped or dropped: the service restarts its hide timer from here. */
    var onIconTapped: (() -> Unit)? = null
    /**
     * The icon was dragged somewhere and dropped: position as two fractions of the usable
     * screen, the same values the sliders in the app write.
     */
    var onIconMoved: ((xFraction: Float, yFraction: Float) -> Unit)? = null

    /** True while the icon is under the pen: it must not fade out mid-drag. */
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

    // --- input --------------------------------------------------------------

    /**
     * Is this the pen? Everything in this file asks first.
     *
     * A stylus event and a finger event are the same `MotionEvent`; only the tool type
     * tells them apart, and the whole point of this overlay is that the menu is a pen
     * control: the finger must not open it, pick from it, move it or dismiss it.
     */
    private fun isPen(event: MotionEvent): Boolean {
        val tool = event.getToolType(0)
        return tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
    }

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
            // Only ever reached through the touch handler below, which filters fingers.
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
     * Drag the icon with the pen, drop it, and it stays there.
     *
     * A movement past the touch slop is a drag, anything shorter is a tap, and the press
     * itself gives a little: the disc shrinks and springs back, which is the only
     * feedback an overlay window can give.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragHandler(view: View) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var originX = 0
        var originY = 0

        view.setOnTouchListener { touched, event ->
            if (!isPen(event)) {
                // a finger on the icon does nothing at all: no tap, no drag, no dismiss
                return@setOnTouchListener true
            }
            val params = iconParams ?: return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = params.x
                    originY = params.y
                    touched.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!iconDragging && (abs(dx) > slop || abs(dy) > slop)) {
                        iconDragging = true
                        touched.animate().scaleX(1.05f).scaleY(1.05f).setDuration(90).start()
                    }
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
            MenuLayout.GRID -> showCard(items, columns = 2)
            MenuLayout.STRIP -> showCard(items, columns = 0)
            MenuLayout.LIST -> showCard(items, columns = 1)
        }
    }

    fun hideMenu() {
        ring.forEach { (view, _) -> safely { windowManager.removeViewImmediate(view) } }
        ring.clear()
        if (ringShiftX != 0f || ringShiftY != 0f) {
            // the ring pushed the icon aside to fit; it goes back where it belongs
            iconView?.animate()?.translationX(0f)?.translationY(0f)
                ?.setDuration(160)?.start()
            ringShiftX = 0f
            ringShiftY = 0f
        }
        val view = menuView ?: return
        safely { windowManager.removeViewImmediate(view) }
        menuView = null
        menuParams = null
    }

    // --- plate and glyph colours --------------------------------------------

    /** What a plate is made of, and what reads on it. */
    private class Skin(val plate: Int, val glyph: Int)

    private fun skin(): Skin = when (prefs.menuLook) {
        MenuLook.DARK -> Skin(plate = Color.argb(242, 40, 38, 44), glyph = Color.WHITE)
        MenuLook.LIGHT -> Skin(plate = Color.argb(248, 249, 248, 252), glyph = Color.rgb(32, 30, 38))
        MenuLook.GLASS -> Skin(plate = Color.argb(150, 18, 18, 22), glyph = Color.WHITE)
    }

    // --- the card shapes ----------------------------------------------------

    /**
     * @param columns 1 for a list, 2 for a grid, 0 for a single strip of icons.
     */
    private fun showCard(items: List<Slot>, columns: Int) {
        val card = buildCard(items, columns)
        val width = when (columns) {
            0 -> WindowManager.LayoutParams.WRAP_CONTENT
            else -> dp(MENU_WIDTH_DP)
        }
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
        val onLeft = positionCard(params, columns, items.size)

        card.setOnTouchListener { _, event ->
            // A pen touch anywhere else is not a dismissal, it just restarts the timer -
            // with the menu opened by the pen, the next thing is usually the pen reaching
            // for the card. A finger is not a pen, so it does nothing at all.
            if (event.action == MotionEvent.ACTION_OUTSIDE && isPen(event)) onMenuClosed?.invoke()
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
        columns: Int,
        rows: Int,
    ): Boolean {
        val bounds = screenBounds()
        val gap = dp(EDGE_MARGIN_DP)
        val size = dp(ICON_SIZE_DP)
        val (centreX, centreY) = iconCentre()
        val onLeft = centreX > bounds.width / 2

        val cardWidth = if (columns == 0) {
            dp(CELL_DP) * rows + dp(12f)
        } else {
            dp(MENU_WIDTH_DP)
        }
        params.x = if (onLeft) {
            (centreX - size / 2 - gap - cardWidth).coerceAtLeast(gap)
        } else {
            (centreX + size / 2 + gap).coerceAtMost((bounds.width - cardWidth - gap).coerceAtLeast(gap))
        }

        val estimated = when (columns) {
            0 -> dp(CELL_DP) + dp(12f)
            else -> dp(MENU_ROW_DP) * ((rows + columns - 1) / columns) + dp(12f)
        }
        val minY = bounds.top + dp(8f)
        val maxY = (bounds.bottom - estimated - dp(8f)).coerceAtLeast(minY)
        params.y = (centreY - estimated / 2).coerceIn(minY, maxY)
        return onLeft
    }

    private fun buildCard(items: List<Slot>, columns: Int): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            background = plate(20f * density)
            elevation = 6f * density
        }
        when (columns) {
            1 -> items.forEach { card.addView(buildRow(it)) }
            2 -> items.chunked(2).forEach { pair ->
                card.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    pair.forEach { addView(buildCell(it, grow = true)) }
                    if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                })
            }

            else -> card.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                items.forEach { addView(buildCell(it, grow = false)) }
            })
        }
        return card
    }

    private fun plate(cornerRadius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        this.cornerRadius = cornerRadius
        setColor(skin().plate)
    }

    /** One row of the list: icon, optional name, ripple. */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildRow(slot: Slot): View {
        val look = skin()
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
                ColorStateList.valueOf(ripple(look)),
                rounded(14f * density),
                null
            )
        }
        val icon = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(glyph(slot))
        }
        row.addView(icon)

        if (prefs.menuLayout.hasLabels && prefs.menuText) {
            row.addView(TextView(context).apply {
                text = labelFor(slot)
                setTextColor(look.glyph)
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.NORMAL)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(14f) }
            })
        }
        row.setOnTouchListener(penOnly { view -> view.performClick() })
        row.setOnClickListener { pick(slot) }
        return row
    }

    /**
     * One icon of a grid or a strip.
     *
     * An app keeps its own icon and gets no plate behind it - a dark disc under a
     * colourful icon reads as a border. A system action has no icon of its own, so it gets
     * a plate, and that plate is the size of an app icon, which is what makes the two sit
     * together in the same menu.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildCell(slot: Slot, grow: Boolean): View {
        val look = skin()
        val app = slot.type == "app"
        val cell = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(CELL_DP), dp(CELL_DP), if (grow) 1f else 0f)
            if (!app) {
                background = RippleDrawable(
                    ColorStateList.valueOf(ripple(look)),
                    plate(CELL_DP * density / 2f),
                    null
                )
            }
        }
        val side = dp(if (app) CELL_DP - 8f else 24f)
        cell.addView(ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(side, side, Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(glyph(slot))
        })
        cell.setOnTouchListener(penOnly { view -> view.performClick() })
        cell.setOnClickListener { pick(slot) }
        return cell
    }

    private fun ripple(look: Skin): Int = if (look.glyph == Color.WHITE) {
        Color.argb(48, 255, 255, 255)
    } else {
        Color.argb(40, 0, 0, 0)
    }

    private fun rounded(cornerRadius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        this.cornerRadius = cornerRadius
        setColor(Color.TRANSPARENT)
    }

    private fun pick(slot: Slot) {
        hideMenu()
        onMenuClosed?.invoke()
        onAction?.invoke(slot)
    }

    /**
     * A touch listener that only ever answers the pen.
     *
     * It has to consume the event either way (an overlay window cannot hand a touch
     * back), so a finger tap is swallowed deliberately and silently rather than being
     * allowed to fire the item under it.
     */
    private fun penOnly(onPenClick: (View) -> Unit): View.OnTouchListener {
        var fromPen = false
        return View.OnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fromPen = isPen(event)
                    if (fromPen) view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).start()
                    true
                }

                MotionEvent.ACTION_UP -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    if (fromPen) onPenClick(view)
                    fromPen = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    fromPen = false
                    true
                }

                else -> true
            }
        }
    }

    // --- the ring -----------------------------------------------------------

    /**
     * One window per entry, evenly spaced around the icon, starting at the top.
     *
     * Two things make a ring near an edge usable. The radius grows with the entry count,
     * so eight entries are not squeezed together; and when the ring would leave the
     * screen, the *icon* moves towards the middle to make room and slides back when the
     * ring closes - rather than the ring being squashed against the edge.
     */
    private fun showRing(items: List<Slot>) {
        val bounds = screenBounds()
        val size = dp(RING_ITEM_DP)
        val (baseX, baseY) = iconCentre()
        val need = (items.size * (size + dp(6f))) / (2 * Math.PI)
        val radius = need.toInt().coerceAtLeast(dp(RING_RADIUS_DP))
        val half = radius + size / 2
        val margin = dp(EDGE_MARGIN_DP)

        val minX = margin + half
        val maxX = bounds.width - margin - half
        val minY = bounds.top + margin + half
        val maxY = bounds.bottom - margin - half
        val centreX = clamp(baseX, minX, maxX)
        val centreY = clamp(baseY, minY, maxY)

        if (centreX != baseX || centreY != baseY) {
            ringShiftX = (centreX - baseX).toFloat()
            ringShiftY = (centreY - baseY).toFloat()
            iconView?.animate()
                ?.translationX(ringShiftX)
                ?.translationY(ringShiftY)
                ?.setDuration(170)
                ?.setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                ?.start()
        }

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

    /** One bubble of the ring: an app's own icon, or a plate with a system glyph. */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildBubble(slot: Slot): View {
        val look = skin()
        val app = slot.type == "app"
        val bubble = FrameLayout(context).apply {
            if (!app) {
                background = RippleDrawable(
                    ColorStateList.valueOf(ripple(look)),
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(look.plate)
                    },
                    null
                )
                elevation = 6f * density
            }
        }
        val side = dp(if (app) RING_ITEM_DP.toFloat() else 26f)
        bubble.addView(ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(side, side, Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(glyph(slot))
        })
        bubble.setOnTouchListener(penOnly { view -> view.performClick() })
        bubble.setOnClickListener { pick(slot) }
        return bubble
    }

    private fun clamp(value: Int, min: Int, max: Int): Int =
        if (min > max) (min + max) / 2 else value.coerceIn(min, max)

    // --- animation ----------------------------------------------------------

    /** Scale, fade, slide or drop, per the user's choice. */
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

            MenuAnimation.DROP -> {
                view.alpha = 0f
                view.translationY = -dp(18f).toFloat()
                view.animate().alpha(1f).translationY(0f)
                    .setDuration(230L).setInterpolator(OvershootInterpolator(1.2f)).start()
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
        return context.getDrawable(res)?.mutate()?.apply { setTint(skin().glyph) }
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
        const val CELL_DP = 60f
        const val RING_ITEM_DP = 52f
        const val RING_RADIUS_DP = 68f
        const val RING_STAGGER_MS = 40L
        const val RING_POP_MS = 220L
    }
}
