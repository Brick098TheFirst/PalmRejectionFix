package dev.brick.opensung.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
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

    private fun iconSizePx(): Int = dp(prefs.iconSizeDp.coerceIn(40f, 64f))

    private fun haptic(view: View) {
        if (!prefs.menuHaptic) return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private var iconView: View? = null
    private var iconParams: WindowManager.LayoutParams? = null
    private var iconClosing = false
    private var iconGeneration = 0

    private var menuView: View? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var menuClosing = false
    private var menuGeneration = 0

    /** The ring: one window per entry, in slot order. */
    private val ring = ArrayList<Pair<View, WindowManager.LayoutParams>>()

    /** Window-position animators for ring bubbles (slide/drop entries); cancelled on close. */
    private val ringAnimators = ArrayList<Animator>()

    /** A Smart Select image pinned above other apps; independent of the pen menu. */
    private var pinView: View? = null
    private var pinParams: WindowManager.LayoutParams? = null
    private var pinBitmap: Bitmap? = null

    /**
     * How far the icon *window* was nudged so a ring fits. The nudge moves the window, not
     * the view inside it: a 48dp window clips anything drawn outside its bounds, which is
     * why translating the icon never worked - the ring moved and the icon did not.
     */
    private var ringShiftX = 0
    private var ringShiftY = 0

    /** The icon's own position without that nudge: what a drag edits and a drop saves. */
    private var iconHomeX = 0
    private var iconHomeY = 0

    /** The ring as it is drawn now, so a drag can re-lay it out. */
    private var ringRadius = 0
    private var ringCentreX = 0
    private var ringCentreY = 0

    /** The card's shape, so it can be re-placed while the icon is dragged. */
    private var menuColumns = 1
    private var menuRows = 0

    private var lastFollow = 0L

    /** The glide that carries the icon window to its nudged place. */
    private var shiftAnimator: android.animation.ValueAnimator? = null
    private var snapAnimator: ValueAnimator? = null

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
        // reposition and re-skin a visible icon immediately
        val view = iconView
        val params = iconParams
        if (view != null && params != null) {
            (view as? PenIconView)?.let { icon ->
                icon.theme = prefs.buttonTheme
                icon.glowEnabled = prefs.iconGlow
                icon.invalidate()
            }
            applyIconPosition(params)
            safely { windowManager.updateViewLayout(view, params) }
        }
    }

    val iconVisible: Boolean get() = iconView != null && !iconClosing
    val menuVisible: Boolean get() = !menuClosing && (menuView != null || ring.isNotEmpty())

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
        if (!prefs.iconEnabled) return
        val existing = iconView
        if (existing != null) {
            if (!iconClosing) return
            // a fresh hover arrived while the old icon was fading out: finish it now
            iconGeneration++
            existing.animate().cancel()
            safely { windowManager.removeViewImmediate(existing) }
            iconView = null
            iconParams = null
            iconClosing = false
        }
        val view = PenIconView(context).apply {
            theme = prefs.buttonTheme
            glowEnabled = prefs.iconGlow
        }
        val params = WindowManager.LayoutParams(
            iconSizePx(),
            iconSizePx(),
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
        view.alpha = 0f
        view.scaleX = 0.62f
        view.scaleY = 0.62f

        iconView = view
        iconParams = params
        iconClosing = false
        if (!safely { windowManager.addView(view, params) }) {
            iconView = null
            iconParams = null
            return
        }
        val gen = ++iconGeneration
        view.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(ICON_IN_MS)
            .setInterpolator(OvershootInterpolator(1.5f))
            .withLayer()
            .withEndAction { if (gen == iconGeneration) view.alpha = 1f }
            .start()
        if (menuVisible) (view as? PenIconView)?.setMenuOpen(true)
    }

    fun hideIcon(animated: Boolean = true) {
        val view = iconView ?: return
        if (!animated) {
            // force removal even if an idle fade was already on its way out (a screen
            // capture must not catch the icon in the middle of that animation)
            iconGeneration++
            view.animate().cancel()
            safely { windowManager.removeViewImmediate(view) }
            iconView = null
            iconParams = null
            iconClosing = false
            return
        }
        if (iconClosing) return
        iconClosing = true
        val gen = ++iconGeneration
        view.animate().cancel()
        view.animate()
            .alpha(0f).scaleX(0.72f).scaleY(0.72f)
            .setDuration(ICON_OUT_MS)
            .setInterpolator(PathInterpolator(0.3f, 0f, 0.2f, 1f))
            .withLayer()
            .withEndAction {
                if (gen == iconGeneration && iconView === view) {
                    safely { windowManager.removeViewImmediate(view) }
                    iconView = null
                    iconParams = null
                    iconClosing = false
                }
            }
            .start()
    }

    /** Tell the icon view whether the menu is open, for its ring highlight. */
    private fun setIconMenuState(open: Boolean) {
        (iconView as? PenIconView)?.setMenuOpen(open)
    }

    /**
     * Where the icon lives: two fractions of the usable area, so a drag, a slider and a
     * rotation all agree. 0 is the left/top edge, 1 the right/bottom one.
     */
    private fun applyIconPosition(params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = iconSizePx()
        val margin = dp(EDGE_MARGIN_DP)
        val minX = margin
        val maxX = (bounds.width - size - margin).coerceAtLeast(minX)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - size - margin).coerceAtLeast(minY)

        iconHomeX = minX + ((maxX - minX) * prefs.xFraction.coerceIn(0f, 1f)).roundToInt()
        iconHomeY = minY + ((maxY - minY) * prefs.yFraction.coerceIn(0f, 1f)).roundToInt()
        ringShiftX = 0
        ringShiftY = 0
        params.x = iconHomeX
        params.y = iconHomeY
    }

    /** Put the icon window where its own position plus the ring's nudge says. */
    private fun syncIconWindow() {
        val view = iconView ?: return
        val params = iconParams ?: return
        val x = iconHomeX + ringShiftX
        val y = iconHomeY + ringShiftY
        if (params.x == x && params.y == y) return
        params.x = x
        params.y = y
        safely { windowManager.updateViewLayout(view, params) }
    }

    /** The icon's centre in screen coordinates, whether or not it is on screen. */
    private fun iconCentre(): Pair<Int, Int> {
        val bounds = screenBounds()
        val size = iconSizePx()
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
                    snapAnimator?.cancel()
                    snapAnimator = null
                    downX = event.rawX
                    downY = event.rawY
                    originX = params.x
                    originY = params.y
                    haptic(touched)
                    touched.animate().cancel()
                    touched.animate().scaleX(0.9f).scaleY(0.9f)
                        .setDuration(90)
                        .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                        .start()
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
                    val size = iconSizePx()
                    params.x = (originX + dx).roundToInt()
                        .coerceIn(0, (bounds.width - size).coerceAtLeast(0))
                    params.y = (originY + dy).roundToInt()
                        .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
                    // the drag edits the icon's own position: the ring's nudge is folded
                    // away so what you see is what you are dragging
                    shiftAnimator?.cancel()
                    shiftAnimator = null
                    iconHomeX = params.x
                    iconHomeY = params.y
                    ringShiftX = 0
                    ringShiftY = 0
                    safely { windowManager.updateViewLayout(touched, params) }
                    // ... and an open menu moves with it, or it is left behind mid-air
                    if (menuVisible) followIcon(System.currentTimeMillis())
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touched.animate().scaleX(1f).scaleY(1f)
                        .setDuration(160)
                        .setInterpolator(OvershootInterpolator(2.2f))
                        .start()
                    if (!iconDragging) return@setOnTouchListener false
                    iconDragging = false
                    if (!prefs.iconSnapEdges || !snapIconToSide(touched, params)) {
                        commitIconPosition(params)
                        // the last move may have been dropped by the throttle: put the menu on
                        // the icon exactly once more, now the icon has stopped
                        if (menuVisible) {
                            lastFollow = 0
                            followIcon(System.currentTimeMillis())
                        }
                    }
                    onIconTapped?.invoke()
                    true
                }

                else -> false
            }
        }
    }

    /**
     * Optional magnetic drop: settle the icon against the nearer side with a short
     * spring, while an open menu travels with it. Returns false when it is already in
     * place, so the caller falls back to the immediate save path.
     */
    private fun snapIconToSide(view: View, params: WindowManager.LayoutParams): Boolean {
        val bounds = screenBounds()
        val size = iconSizePx()
        val margin = dp(EDGE_MARGIN_DP)
        val centreX = params.x + size / 2
        val targetX = if (centreX < bounds.width / 2) margin
        else (bounds.width - size - margin).coerceAtLeast(margin)
        val targetY = params.y.coerceIn(
            bounds.top + margin,
            (bounds.bottom - size - margin).coerceAtLeast(bounds.top + margin),
        )
        if (targetX == params.x && targetY == params.y) return false
        val fromX = params.x
        val fromY = params.y
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 210L
            interpolator = PathInterpolator(0.2f, 0f, 0.1f, 1f)
            addUpdateListener { anim ->
                val t = anim.animatedFraction
                params.x = (fromX + (targetX - fromX) * t).roundToInt()
                params.y = (fromY + (targetY - fromY) * t).roundToInt()
                iconHomeX = params.x
                iconHomeY = params.y
                ringShiftX = 0
                ringShiftY = 0
                safely { windowManager.updateViewLayout(view, params) }
                if (menuVisible) followIcon(System.currentTimeMillis())
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    snapAnimator = null
                    if (cancelled) return
                    params.x = targetX
                    params.y = targetY
                    iconHomeX = targetX
                    iconHomeY = targetY
                    commitIconPosition(params)
                    if (menuVisible) {
                        lastFollow = 0
                        followIcon(System.currentTimeMillis())
                    }
                }
            })
            start()
        }
        return true
    }

    /** Turn where the icon was dropped into the fractions the app shows and keeps. */
    private fun commitIconPosition(params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = iconSizePx()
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
        // finish any closing animation at once - a reopen is a fresh entrance
        hideMenu(animated = false)
        val items = prefs.slots.filter { it.type.isNotEmpty() }
        if (items.isEmpty()) {
            onMenuClosed?.invoke()
            return
        }
        when (prefs.menuLayout) {
            MenuLayout.RADIAL, MenuLayout.FAN, MenuLayout.ARC -> showRing(items)
            MenuLayout.GRID -> showCard(items, columns = 2)
            MenuLayout.STRIP -> showCard(items, columns = 0)
            MenuLayout.LIST -> showCard(items, columns = 1)
            MenuLayout.CARDS -> showCard(items, columns = 2)
            MenuLayout.COLUMN -> showCard(items, columns = 1)
            MenuLayout.HONEYCOMB -> showCard(items, columns = 3)
            MenuLayout.COMPACT -> showCard(items, columns = 3)
            MenuLayout.DOCK -> showCard(items, columns = 4)
            MenuLayout.PILLS -> showCard(items, columns = 1)
        }
    }

    /**
     * Close the menu. With [animated] the card/bubbles ease out while the windows
     * are still alive, then each window removes itself; a menu is not torn off the
     * screen in one frame. `menuVisible` already reads false the moment this starts,
     * so the service's state machine never waits for an animation.
     */
    fun hideMenu(animated: Boolean = true) {
        val hadCard = menuView != null
        val hadRing = ring.isNotEmpty()
        if (!hadCard && !hadRing) {
            menuClosing = false
            return
        }
        val gen = ++menuGeneration
        menuClosing = true
        setIconMenuState(false)
        cancelRingAnimators()

        if (!animated) {
            ring.forEach { (view, _) ->
                view.animate().cancel()
                safely { windowManager.removeViewImmediate(view) }
            }
            ring.clear()
            menuView?.let { card ->
                card.animate().cancel()
                safely { windowManager.removeViewImmediate(card) }
            }
            menuView = null
            menuParams = null
            shiftAnimator?.cancel()
            shiftAnimator = null
            ringShiftX = 0
            ringShiftY = 0
            syncIconWindow()
            menuClosing = false
            return
        }

        if (hadRing) {
            // the ring pushed the icon window aside to fit; glide it back home
            if (ringShiftX != 0 || ringShiftY != 0) glideShift(0, 0, SHIFT_MS)
        }

        val bubbles = ring.toList()
        bubbles.forEachIndexed { index, (view, _) ->
            view.animate().cancel()
            view.animate()
                .alpha(0f).scaleX(0.45f).scaleY(0.45f)
                .setStartDelay((bubbles.size - 1 - index).coerceAtLeast(0) * RING_EXIT_STAGGER_MS)
                .setDuration(RING_EXIT_MS)
                .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
                .withLayer()
                .withEndAction {
                    safely { windowManager.removeViewImmediate(view) }
                    ring.removeAll { it.first === view }
                    if (gen == menuGeneration && ring.isEmpty() && menuView == null) {
                        menuClosing = false
                    }
                }
                .start()
        }

        val card = menuView
        if (card != null) {
            card.animate().cancel()
            val out = card.animate().alpha(0f)
            val cardCentre = (menuParams?.x ?: 0) + cardWidth(menuColumns, menuRows) / 2
            val onLeft = cardCentre < iconCentre().first
            val towardIcon = if (onLeft) 1 else -1
            when (prefs.menuAnimation) {
                MenuAnimation.SCALE -> out.scaleX(0.9f).scaleY(0.9f)
                MenuAnimation.FADE -> {}
                MenuAnimation.SLIDE -> out.translationX(towardIcon * dp(16f).toFloat())
                MenuAnimation.DROP -> out.translationY(-dp(10f).toFloat())
                MenuAnimation.POP -> out.scaleX(0.82f).scaleY(0.82f)
                MenuAnimation.SPIN -> out.rotation(-45f).scaleX(0.8f).scaleY(0.8f)
                MenuAnimation.FLIP -> {
                    card.cameraDistance = 9000f * density
                    out.rotationY(75f).scaleX(0.86f).scaleY(0.86f)
                }
                MenuAnimation.BOUNCE -> out.translationY(dp(14f).toFloat())
                    .scaleX(1.03f).scaleY(0.86f)
                MenuAnimation.ZOOM -> out.scaleX(1.16f).scaleY(1.16f)
                MenuAnimation.SPIRAL -> out.rotation(65f).scaleX(0.55f).scaleY(0.55f)
                MenuAnimation.SWING -> {
                    card.pivotX = card.width / 2f
                    card.pivotY = 0f
                    out.rotation(if (onLeft) -12f else 12f)
                }
                MenuAnimation.UNFOLD -> {
                    card.pivotX = if (onLeft) card.width.toFloat() else 0f
                    out.scaleX(0.05f)
                }
                MenuAnimation.MIST -> out.scaleX(1.1f).scaleY(1.1f)
                MenuAnimation.TYPEWRITER -> out.translationY(dp(6f).toFloat())
                MenuAnimation.CASCADE -> out.translationY(-dp(22f).toFloat())
                MenuAnimation.ORBIT -> {
                    card.cameraDistance = 9000f * density
                    out.rotation(40f).rotationY(55f).scaleX(0.68f).scaleY(0.68f)
                }
                MenuAnimation.ELASTIC -> out.scaleX(0.5f).scaleY(0.5f)
                MenuAnimation.FLY -> out.translationX(towardIcon * dp(72f).toFloat())
                    .rotation(if (onLeft) 9f else -9f).scaleX(0.8f).scaleY(0.8f)
                MenuAnimation.JELLY -> out.scaleX(1.1f).scaleY(0.84f)
                MenuAnimation.FOLD -> {
                    card.pivotX = card.width / 2f
                    card.pivotY = card.height / 2f
                    out.scaleY(0.04f)
                }
                MenuAnimation.SHATTER -> out.scaleX(0.88f).scaleY(0.88f).rotation(-5f)
                MenuAnimation.RIPPLE -> out.scaleX(1.12f).scaleY(1.12f)
            }
            out.setDuration(CARD_OUT_MS)
                .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
                .withLayer()
                .withEndAction {
                    safely { windowManager.removeViewImmediate(card) }
                    if (menuView === card) {
                        menuView = null
                        menuParams = null
                    }
                    if (gen == menuGeneration && ring.isEmpty() && menuView == null) {
                        menuClosing = false
                    }
                }
                .start()
        } else if (!hadRing) {
            menuClosing = false
        }
    }

    // --- pinned selections --------------------------------------------------

    /**
     * Keep a Smart Select crop floating above the current app, like Samsung's Pin to
     * screen. It is a separate window from the pen menu: dragging the icon, closing the
     * menu, or a finger dismissing the pen menu leaves pinned content alone. The pen
     * drags it, any touch on the small × closes it, and only one pin is kept so the
     * user never has to hunt for a stack of screenshots.
     */
    fun pinImage(path: String) {
        val bounds = screenBounds()
        val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, probe)
        if (probe.outWidth <= 0 || probe.outHeight <= 0) return
        val bitmap = BitmapFactory.decodeFile(path) ?: return
        removePin(animated = false)

        val maxW = minOf(dp(300f), (bounds.width * 0.62f).toInt()).coerceAtLeast(dp(120f))
        val maxH = (bounds.height * 0.58f).toInt().coerceAtLeast(dp(120f))
        val scale = minOf(maxW.toFloat() / bitmap.width, maxH.toFloat() / bitmap.height)
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(dp(72f))
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(dp(72f))

        val card = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(Color.argb(245, 28, 28, 34))
                setStroke(dp(1f), Color.argb(120, 255, 255, 255))
            }
            elevation = 10f * density
            clipToOutline = true
            alpha = 0f
            scaleX = 0.86f
            scaleY = 0.86f
        }
        card.addView(ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        })
        val close = TextView(context).apply {
            text = "×"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(190, 20, 20, 24))
            layoutParams = FrameLayout.LayoutParams(dp(30f), dp(30f), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(6f)
                marginEnd = dp(6f)
            }
            setOnClickListener { removePin(animated = true) }
        }
        card.addView(close)

        val params = WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (bounds.width - w - dp(16f)).coerceAtLeast(0)
            y = bounds.top + dp(88f)
        }
        attachCutoutMode(params)

        var downX = 0f
        var downY = 0f
        var originX = 0
        var originY = 0
        var dragging = false
        card.setOnTouchListener { _, event ->
            if (!isPen(event)) return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = params.x
                    originY = params.y
                    dragging = false
                    card.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > dp(4f) || abs(dy) > dp(4f))) dragging = true
                    if (!dragging) return@setOnTouchListener true
                    params.x = (originX + dx).roundToInt().coerceIn(0, (bounds.width - w).coerceAtLeast(0))
                    params.y = (originY + dy).roundToInt()
                        .coerceIn(bounds.top, (bounds.bottom - h).coerceAtLeast(bounds.top))
                    safely { windowManager.updateViewLayout(card, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    card.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220).setInterpolator(OvershootInterpolator(2.2f)).start()
                    true
                }
                else -> true
            }
        }

        pinView = card
        pinParams = params
        pinBitmap = bitmap
        if (!safely { windowManager.addView(card, params) }) {
            pinView = null
            pinParams = null
            pinBitmap = null
            bitmap.recycle()
            return
        }
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(240)
            .setInterpolator(OvershootInterpolator(1.4f))
            .withLayer()
            .start()
    }

    fun removePin(animated: Boolean = true) {
        val view = pinView ?: return
        pinView = null
        pinParams = null
        val bitmap = pinBitmap
        pinBitmap = null
        view.animate().cancel()
        if (animated) {
            view.animate().alpha(0f).scaleX(0.86f).scaleY(0.86f)
                .setDuration(140)
                .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
                .withEndAction {
                    safely { windowManager.removeViewImmediate(view) }
                    bitmap?.recycle()
                }
                .start()
        } else {
            safely { windowManager.removeViewImmediate(view) }
            bitmap?.recycle()
        }
    }

    // --- plate and glyph colours --------------------------------------------

    /** What a plate is made of, and what reads on it. */
    private class Skin(val plate: Int, val glyph: Int)

    private fun skin(): Skin = prefs.menuLook.let {
        Skin(plate = it.plate.toInt(), glyph = it.glyph.toInt())
    }

    // --- the card shapes ----------------------------------------------------

    /**
     * @param columns 1 for a list, 2 for a grid, 0 for a single strip of icons.
     */
    private fun showCard(items: List<Slot>, columns: Int) {
        menuColumns = columns
        menuRows = items.size
        val card = buildCard(items, columns)
        val width = when {
            columns == 0 -> WindowManager.LayoutParams.WRAP_CONTENT
            prefs.menuLayout == MenuLayout.DOCK -> dp(MENU_WIDTH_DP + 56f)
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
            // A pen touch anywhere else restarts the timer by default - with the menu
            // opened by the pen, the next thing is usually the pen reaching for the
            // card. If the user prefers an outside tap to dismiss, close it instead.
            // A finger is not a pen, so it does nothing at all.
            if (event.action == MotionEvent.ACTION_OUTSIDE && isPen(event)) {
                if (prefs.menuCloseOutside) {
                    hideMenu()
                }
                onMenuClosed?.invoke()
            }
            false
        }

        card.alpha = 0f
        menuView = card
        menuParams = params
        if (!safely { windowManager.addView(card, params) }) {
            menuView = null
            menuParams = null
            onMenuClosed?.invoke()
            return
        }
        setIconMenuState(true)
        // wait for the first layout so the pivot can sit on the icon-facing edge
        card.post { if (menuView === card && !menuClosing) animateCardIn(card, columns, onLeft) }
    }

    /** Width the card will occupy; the strip has no fixed width, the dock is wider. */
    private fun cardWidth(columns: Int, rows: Int): Int = when {
        columns == 0 -> dp(CELL_DP) * rows + dp(12f)
        prefs.menuLayout == MenuLayout.DOCK -> dp(MENU_WIDTH_DP + 56f)
        else -> dp(MENU_WIDTH_DP)
    }

    /** Number of rows the staggered honeycomb layout needs for [rows] entries. */
    private fun honeycombRows(rows: Int): Int {
        var left = rows
        var count = 0
        var wide = true
        while (left > 0) {
            left -= if (wide) 3 else 2
            wide = !wide
            count++
        }
        return count.coerceAtLeast(1)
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
        val size = iconSizePx()
        val (centreX, centreY) = iconCentre()
        val onLeft = centreX > bounds.width / 2

        val width = cardWidth(columns, rows)
        params.x = if (onLeft) {
            (centreX - size / 2 - gap - width).coerceAtLeast(gap)
        } else {
            (centreX + size / 2 + gap).coerceAtMost((bounds.width - width - gap).coerceAtLeast(gap))
        }

        val estimated = when (prefs.menuLayout) {
            MenuLayout.LIST -> dp(MENU_ROW_DP) * rows + dp(12f)
            MenuLayout.PILLS -> dp(MENU_ROW_DP + 6f) * rows + dp(12f)
            MenuLayout.CARDS -> dp(84f) * ((rows + 1) / 2) + dp(12f)
            MenuLayout.COLUMN -> dp(CELL_DP) * rows + dp(12f)
            MenuLayout.HONEYCOMB -> dp(CELL_DP) * honeycombRows(rows) + dp(12f)
            MenuLayout.COMPACT -> dp(CELL_DP) * ((rows + 2) / 3) + dp(12f)
            MenuLayout.DOCK -> dp(CELL_DP) * ((rows + 3) / 4) + dp(12f)
            MenuLayout.STRIP -> dp(CELL_DP) + dp(12f)
            else -> dp(CELL_DP) * ((rows + 1) / 2) + dp(12f)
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
        fun row(gravity: Int = Gravity.CENTER_HORIZONTAL): LinearLayout =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                this.gravity = gravity
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }

        when (prefs.menuLayout) {
            MenuLayout.LIST -> items.forEach { card.addView(buildRow(it)) }
            MenuLayout.PILLS -> items.forEach { card.addView(buildPillRow(it)) }
            MenuLayout.CARDS -> items.chunked(2).forEach { pair ->
                card.addView(row().apply {
                    pair.forEach { addView(buildLabeledCell(it, grow = true)) }
                    if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                })
            }
            MenuLayout.COLUMN -> items.forEach { slot ->
                card.addView(row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(buildCell(slot, grow = true))
                })
            }
            MenuLayout.GRID -> items.chunked(2).forEach { pair ->
                card.addView(row().apply {
                    pair.forEach { addView(buildCell(it, grow = true)) }
                    if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                })
            }
            MenuLayout.COMPACT -> items.chunked(3).forEach { trio ->
                card.addView(row().apply { trio.forEach { addView(buildCell(it, grow = false)) } })
            }
            MenuLayout.DOCK -> items.chunked(4).forEach { quad ->
                card.addView(row().apply { quad.forEach { addView(buildCell(it, grow = false)) } })
            }
            MenuLayout.HONEYCOMB -> {
                var index = 0
                var wide = true
                while (index < items.size) {
                    val take = if (wide) 3 else 2
                    val group = items.subList(index, (index + take).coerceAtMost(items.size))
                    card.addView(row().apply { group.forEach { addView(buildCell(it, grow = false)) } })
                    index += take
                    wide = !wide
                }
            }
            MenuLayout.STRIP -> card.addView(row().apply {
                items.forEach { addView(buildCell(it, grow = false)) }
            })
            else -> items.chunked(2).forEach { pair ->
                card.addView(row().apply {
                    pair.forEach { addView(buildCell(it, grow = true)) }
                    if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                })
            }
        }
        return card
    }

    /** One labelled tile of the Cards shape: icon above a short name. */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildLabeledCell(slot: Slot, grow: Boolean): View {
        val look = skin()
        val app = slot.type == "app"
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(CELL_DP), dp(80f), if (grow) 1f else 0f)
            setPadding(dp(2f), dp(6f), dp(2f), dp(4f))
            background = RippleDrawable(
                ColorStateList.valueOf(ripple(look)),
                rounded(16f * density),
                null
            )
        }
        val side = dp(if (app) CELL_DP - 18f else 30f)
        cell.addView(ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(side, side)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(glyph(slot))
        })
        if (prefs.menuText) {
            cell.addView(TextView(context).apply {
                text = labelFor(slot)
                setTextColor(look.glyph)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2f) }
            })
        }
        cell.setOnTouchListener(penOnly { view -> view.performClick() })
        cell.setOnClickListener { pick(slot) }
        return cell
    }

    /** One rounded pill row of the Pills shape: icon and optional name. */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildPillRow(slot: Slot): View {
        val look = skin()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), 0, dp(14f), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(MENU_ROW_DP)
            ).apply {
                setMargins(dp(2f), dp(3f), dp(2f), dp(3f))
            }
            val tint = if (prefs.menuLook.dark) 30 else 22
            val fill = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(MENU_ROW_DP) / 2f
                setColor(Color.argb(
                    tint,
                    Color.red(look.glyph),
                    Color.green(look.glyph),
                    Color.blue(look.glyph),
                ))
            }
            background = RippleDrawable(ColorStateList.valueOf(ripple(look)), fill, null)
        }
        val icon = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(glyph(slot))
        }
        row.addView(icon)
        if (prefs.menuText) {
            row.addView(TextView(context).apply {
                text = labelFor(slot)
                setTextColor(look.glyph)
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(12f) }
            })
        }
        row.setOnTouchListener(penOnly { view -> view.performClick() })
        row.setOnClickListener { pick(slot) }
        return row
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
                    if (fromPen) {
                        haptic(view)
                        view.animate().cancel()
                        view.animate().scaleX(0.9f).scaleY(0.9f)
                            .setDuration(80)
                            .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                            .start()
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(OvershootInterpolator(2.4f))
                        .start()
                    if (fromPen) onPenClick(view)
                    fromPen = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(OvershootInterpolator(2.4f))
                        .start()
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
     * screen, the **icon window** moves towards the middle to make room and moves back
     * when the ring closes - the ring is never squashed against the edge.
     */
    private fun showRing(items: List<Slot>) {
        val size = dp(RING_ITEM_DP)
        val need = (items.size * (size + dp(6f))) / (2 * Math.PI)
        ringRadius = need.toInt().coerceAtLeast(dp(RING_RADIUS_DP))

        // place the ring before adding anything, so no bubble is ever drawn in a corner
        // for a frame while the geometry is worked out
        computeRingCentre(allowShift = true, smooth = true)

        items.forEachIndexed { index, slot ->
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
            applyRingPosition(index, items.size, params)

            val bubble = buildBubble(slot)
            if (safely { windowManager.addView(bubble, params) }) {
                ring += bubble to params
                animateRingBubbleIn(bubble, params, index, size, items.size)
            }
        }

        if (ring.isEmpty()) {
            onMenuClosed?.invoke()
        } else {
            setIconMenuState(true)
        }
    }

    /**
     * Bring one bubble in, following the chosen animation.
     *
     * A bubble is its own small window, so a view translation would be clipped at the
     * window edge. Slide and drop therefore move the *window* through
     * `updateViewLayout`, while scale and fade only touch the view inside its window.
     */
    private fun animateRingBubbleIn(
        view: View,
        params: WindowManager.LayoutParams,
        index: Int,
        size: Int,
        count: Int,
    ) {
        val delay = index * RING_STAGGER_MS
        val bounds = screenBounds()
        val finalX = params.x
        val finalY = params.y
        val iconX = (ringCentreX - size / 2).coerceIn(0, (bounds.width - size).coerceAtLeast(0))
        val iconY = (ringCentreY - size / 2)
            .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
        view.alpha = 0f

        when (prefs.menuAnimation) {
            MenuAnimation.SCALE -> {
                view.scaleX = 0.25f
                view.scaleY = 0.25f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_POP_MS + 40)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FADE -> {
                view.scaleX = 0.86f
                view.scaleY = 0.86f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay / 2)
                    .setDuration(RING_POP_MS - 20)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SLIDE -> {
                params.x = iconX
                params.y = iconY
                safely { windowManager.updateViewLayout(view, params) }
                view.scaleX = 0.55f
                view.scaleY = 0.55f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
                val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = RING_TRAVEL_MS
                    startDelay = delay
                    interpolator = PathInterpolator(0.2f, 0f, 0.1f, 1f)
                    addUpdateListener { a ->
                        if (menuClosing) return@addUpdateListener
                        val t = a.animatedFraction
                        params.x = (iconX + (finalX - iconX) * t).roundToInt()
                        params.y = (iconY + (finalY - iconY) * t).roundToInt()
                        safely { windowManager.updateViewLayout(view, params) }
                    }
                }
                trackRingAnimator(anim)
                anim.start()
            }

            MenuAnimation.DROP -> {
                val startY = finalY - dp(20f)
                params.y = startY
                safely { windowManager.updateViewLayout(view, params) }
                view.scaleX = 0.7f
                view.scaleY = 0.7f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
                val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = RING_TRAVEL_MS
                    startDelay = delay
                    interpolator = OvershootInterpolator(0.8f)
                    addUpdateListener { a ->
                        if (menuClosing) return@addUpdateListener
                        params.y = (startY + dp(20f) * a.animatedFraction).roundToInt()
                        safely { windowManager.updateViewLayout(view, params) }
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (!menuClosing) {
                                params.y = finalY
                                safely { windowManager.updateViewLayout(view, params) }
                            }
                        }
                    })
                }
                trackRingAnimator(anim)
                anim.start()
            }

            MenuAnimation.POP -> {
                view.scaleX = 0.12f
                view.scaleY = 0.12f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_POP_MS + 110)
                    .setInterpolator(OvershootInterpolator(2.5f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SPIN -> {
                view.rotation = -170f
                view.scaleX = 0.22f
                view.scaleY = 0.22f
                view.animate()
                    .alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 60)
                    .setInterpolator(OvershootInterpolator(1.25f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FLIP -> {
                view.cameraDistance = 8000f * density
                view.rotationY = 90f
                view.scaleX = 0.82f
                view.scaleY = 0.82f
                view.animate()
                    .alpha(1f).rotationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 20)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.BOUNCE -> {
                view.scaleX = 1.08f
                view.scaleY = 0.72f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_POP_MS + 100)
                    .setInterpolator(OvershootInterpolator(2.4f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.ZOOM -> {
                view.scaleX = 1.7f
                view.scaleY = 1.7f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_POP_MS)
                    .setInterpolator(PathInterpolator(0.1f, 0.9f, 0.2f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SPIRAL -> {
                view.rotation = -230f
                view.scaleX = 0.1f
                view.scaleY = 0.1f
                view.animate()
                    .alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 120)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SWING -> {
                view.pivotX = size / 2f
                view.pivotY = 0f
                view.rotation = if (index % 2 == 0) -62f else 62f
                view.scaleX = 0.86f
                view.scaleY = 0.86f
                view.animate()
                    .alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 80)
                    .setInterpolator(OvershootInterpolator(1.7f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.UNFOLD -> {
                view.scaleX = 0.04f
                view.scaleY = 0.86f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.MIST -> {
                view.scaleX = 1.35f
                view.scaleY = 1.35f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay / 2)
                    .setDuration(RING_TRAVEL_MS + 60)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.TYPEWRITER -> {
                view.translationX = dp(8f).toFloat()
                view.scaleX = 0.9f
                view.scaleY = 0.9f
                view.animate()
                    .alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(index * 64L)
                    .setDuration(170)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.CASCADE -> {
                val startY = finalY - dp(42f)
                params.y = startY
                safely { windowManager.updateViewLayout(view, params) }
                view.scaleX = 0.72f
                view.scaleY = 0.72f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(index * 52L)
                    .setDuration(RING_TRAVEL_MS)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
                val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = RING_TRAVEL_MS
                    startDelay = index * 52L
                    interpolator = OvershootInterpolator(1.1f)
                    addUpdateListener { a ->
                        if (menuClosing) return@addUpdateListener
                        params.y = (startY + dp(42f) * a.animatedFraction).roundToInt()
                        safely { windowManager.updateViewLayout(view, params) }
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (!menuClosing) {
                                params.y = finalY
                                safely { windowManager.updateViewLayout(view, params) }
                            }
                        }
                    })
                }
                trackRingAnimator(anim)
                anim.start()
            }

            MenuAnimation.ORBIT -> {
                // Start a third of a turn around the ring and spiral in along the arc.
                val finalAngle = when (prefs.menuLayout) {
                    MenuLayout.FAN -> {
                        val opensLeft = ringCentreX > bounds.width / 2
                        val centre = if (opensLeft) Math.PI else 0.0
                        if (count <= 1) centre else centre - Math.PI / 2 + index * (Math.PI / (count - 1))
                    }
                    MenuLayout.ARC -> if (count <= 1) -Math.PI / 2 else Math.PI + index * (Math.PI / (count - 1))
                    else -> -Math.PI / 2 + index * (2 * Math.PI / count)
                }
                val startAngle = finalAngle - 1.9
                val startX = (ringCentreX + ringRadius * cos(startAngle) - size / 2).roundToInt()
                    .coerceIn(0, (bounds.width - size).coerceAtLeast(0))
                val startY = (ringCentreY + ringRadius * sin(startAngle) - size / 2).roundToInt()
                    .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
                params.x = startX
                params.y = startY
                safely { windowManager.updateViewLayout(view, params) }
                view.rotation = -140f
                view.scaleX = 0.45f
                view.scaleY = 0.45f
                view.animate()
                    .alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 80)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
                val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = RING_TRAVEL_MS + 80
                    startDelay = delay
                    interpolator = PathInterpolator(0.2f, 0f, 0.1f, 1f)
                    addUpdateListener { a ->
                        if (menuClosing) return@addUpdateListener
                        val t = a.animatedFraction
                        params.x = (startX + (finalX - startX) * t).roundToInt()
                        params.y = (startY + (finalY - startY) * t).roundToInt()
                        safely { windowManager.updateViewLayout(view, params) }
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (!menuClosing) {
                                params.x = finalX
                                params.y = finalY
                                safely { windowManager.updateViewLayout(view, params) }
                            }
                        }
                    })
                }
                trackRingAnimator(anim)
                anim.start()
            }

            MenuAnimation.ELASTIC -> {
                view.scaleX = 0.05f
                view.scaleY = 0.05f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 130)
                    .setInterpolator(OvershootInterpolator(4.2f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FLY -> {
                params.x = iconX
                params.y = iconY
                safely { windowManager.updateViewLayout(view, params) }
                view.alpha = 0f
                view.rotation = 35f
                view.scaleX = 0.45f
                view.scaleY = 0.45f
                view.animate()
                    .alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS + 40)
                    .setInterpolator(OvershootInterpolator(0.9f))
                    .withLayer()
                    .start()
                val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = RING_TRAVEL_MS + 40
                    startDelay = delay
                    interpolator = PathInterpolator(0.16f, 1f, 0.3f, 1f)
                    addUpdateListener { a ->
                        if (menuClosing) return@addUpdateListener
                        val t = a.animatedFraction
                        params.x = (iconX + (finalX - iconX) * t).roundToInt()
                        params.y = (iconY + (finalY - iconY) * t).roundToInt()
                        safely { windowManager.updateViewLayout(view, params) }
                    }
                }
                trackRingAnimator(anim)
                anim.start()
            }

            MenuAnimation.JELLY -> {
                view.scaleX = 0.34f
                view.scaleY = 1.5f
                view.rotation = if (index % 2 == 0) -10f else 10f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f).rotation(0f)
                    .setStartDelay(delay)
                    .setDuration(RING_POP_MS + 120)
                    .setInterpolator(OvershootInterpolator(2.8f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FOLD -> {
                view.scaleX = 0.9f
                view.scaleY = 0.04f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(RING_TRAVEL_MS)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SHATTER -> {
                view.rotation = if (index % 2 == 0) -140f else 140f
                view.scaleX = 0.18f
                view.scaleY = 0.18f
                view.animate()
                    .alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(index * 22L)
                    .setDuration(RING_TRAVEL_MS + 40)
                    .setInterpolator(OvershootInterpolator(2.1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.RIPPLE -> {
                view.scaleX = 0.28f
                view.scaleY = 0.28f
                view.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(index * 64L)
                    .setDuration(RING_TRAVEL_MS + 140)
                    .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }
        }
    }

    private fun trackRingAnimator(anim: Animator) {
        ringAnimators += anim
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                ringAnimators.remove(animation)
            }
        })
    }

    /**
     * Where the ring sits, and how far the icon has to move for it to fit.
     *
     * @param allowShift false while the pen is dragging the icon: pushing the icon away
     * from the finger that is holding it would fight the drag, so the ring is allowed to
     * hang off the edge until the drop.
     * @param smooth glide the icon window there instead of putting it there: the window
     * is moved by the window manager, and `updateViewLayout` cannot be animated by the
     * view system, so the glide is a short run of layout updates of its own.
     */
    private fun computeRingCentre(allowShift: Boolean, smooth: Boolean = false) {
        val bounds = screenBounds()
        val size = dp(RING_ITEM_DP)
        val baseX = iconHomeX + iconSizePx() / 2
        val baseY = iconHomeY + iconSizePx() / 2

        val shiftX: Int
        val shiftY: Int
        if (allowShift) {
            val half = ringRadius + size / 2
            val margin = dp(EDGE_MARGIN_DP)
            ringCentreX = clamp(baseX, margin + half, bounds.width - margin - half)
            ringCentreY = clamp(baseY, bounds.top + margin + half, bounds.bottom - margin - half)
            shiftX = ringCentreX - baseX
            shiftY = ringCentreY - baseY
        } else {
            ringCentreX = baseX
            ringCentreY = baseY
            shiftX = 0
            shiftY = 0
        }

        if (smooth && (shiftX != 0 || shiftY != 0 || ringShiftX != 0 || ringShiftY != 0)) {
            glideShift(shiftX, shiftY, SHIFT_MS)
        } else {
            shiftAnimator?.cancel()
            shiftAnimator = null
            ringShiftX = shiftX
            ringShiftY = shiftY
            syncIconWindow()
        }
    }

    /**
     * Glide the icon window from its current nudge to a new one. `updateViewLayout`
     * cannot be handed to the view system's animators, so the window position is
     * stepped frame by frame; this is the same path used for the ring's edge nudge
     * and for putting the icon back when the ring closes.
     */
    private fun glideShift(targetX: Int, targetY: Int, duration: Long) {
        shiftAnimator?.cancel()
        shiftAnimator = null
        val fromX = ringShiftX
        val fromY = ringShiftY
        if (fromX == targetX && fromY == targetY) {
            ringShiftX = targetX
            ringShiftY = targetY
            syncIconWindow()
            return
        }
        shiftAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = PathInterpolator(0.2f, 0f, 0.1f, 1f)
            addUpdateListener { anim ->
                val t = anim.animatedFraction
                ringShiftX = (fromX + (targetX - fromX) * t).roundToInt()
                ringShiftY = (fromY + (targetY - fromY) * t).roundToInt()
                syncIconWindow()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        ringShiftX = targetX
                        ringShiftY = targetY
                        syncIconWindow()
                    }
                    shiftAnimator = null
                }
            })
            start()
        }
    }

    private fun cancelRingAnimators() {
        ringAnimators.toList().forEach { it.cancel() }
        ringAnimators.clear()
    }

    /** Put one bubble at its angle around the current centre. */
    private fun applyRingPosition(index: Int, count: Int, params: WindowManager.LayoutParams) {
        val bounds = screenBounds()
        val size = dp(RING_ITEM_DP)
        val angle = when (prefs.menuLayout) {
            MenuLayout.FAN -> {
                // Half-ring opening towards the screen interior: right-side icons fan left.
                val opensLeft = iconCentre().first > bounds.width / 2
                val centre = if (opensLeft) Math.PI else 0.0
                if (count <= 1) centre else centre - Math.PI / 2 + index * (Math.PI / (count - 1))
            }
            // Arc: a rainbow over the icon (left -> top -> right).
            MenuLayout.ARC -> if (count <= 1) -Math.PI / 2 else Math.PI + index * (Math.PI / (count - 1))
            else -> -Math.PI / 2 + index * (2 * Math.PI / count)
        }
        val cx = ringCentreX + (ringRadius * cos(angle)).roundToInt()
        val cy = ringCentreY + (ringRadius * sin(angle)).roundToInt()
        params.x = (cx - size / 2).coerceIn(0, (bounds.width - size).coerceAtLeast(0))
        params.y = (cy - size / 2)
            .coerceIn(bounds.top, (bounds.bottom - size).coerceAtLeast(bounds.top))
    }

    /** Re-place the open ring: every bubble, and the icon under it. */
    private fun layoutRing(allowShift: Boolean) {
        if (ring.isEmpty()) return
        // the drag owns the positions now; the entrance window animation must stop
        cancelRingAnimators()
        computeRingCentre(allowShift)
        ring.forEachIndexed { index, (view, params) ->
            applyRingPosition(index, ring.size, params)
            safely { windowManager.updateViewLayout(view, params) }
        }
    }

    /**
     * The icon moved: bring the open menu with it.
     *
     * Throttled, because a drag delivers events faster than the window manager wants to
     * hear about them.
     */
    private fun followIcon(now: Long) {
        if (now - lastFollow < FOLLOW_MS) return
        lastFollow = now

        val card = menuView
        val cardParams = menuParams
        if (card != null && cardParams != null) {
            positionCard(cardParams, menuColumns, menuRows)
            safely { windowManager.updateViewLayout(card, cardParams) }
            return
        }
        // while dragging, the ring follows without pushing the icon around
        layoutRing(allowShift = !iconDragging)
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

    /**
     * Scale, fade, slide or drop, per the user's choice - and this time the card grows
     * out of the icon-facing edge, and slides from the icon's side instead of from
     * whichever edge happened to be picked.
     */
    private fun animateCardIn(card: View, columns: Int, onLeft: Boolean) {
        val spring = PathInterpolator(0.2f, 0f, 0.1f, 1f)
        val cardW = card.width.takeIf { it > 0 } ?: cardWidth(columns, menuRows)
        val cardH = card.height.takeIf { it > 0 } ?: dp(CELL_DP)
        card.pivotX = if (onLeft) cardW.toFloat() else 0f
        card.pivotY = (iconCentre().second - (menuParams?.y ?: 0))
            .toFloat().coerceIn(0f, cardH.toFloat())

        when (prefs.menuAnimation) {
            MenuAnimation.SCALE -> {
                card.scaleX = 0.86f
                card.scaleY = 0.86f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS)
                    .setInterpolator(OvershootInterpolator(1.35f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FADE -> {
                card.scaleX = 0.98f
                card.scaleY = 0.98f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_FADE_MS)
                    .setInterpolator(spring)
                    .withLayer()
                    .start()
            }

            MenuAnimation.SLIDE -> {
                // the card is on the left of the icon (onLeft) -> start on its right
                card.translationX = (if (onLeft) 1 else -1) * dp(24f).toFloat()
                card.scaleX = 0.96f
                card.scaleY = 0.96f
                card.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 20)
                    .setInterpolator(spring)
                    .withLayer()
                    .start()
            }

            MenuAnimation.DROP -> {
                card.translationY = -dp(18f).toFloat()
                card.animate().alpha(1f).translationY(0f)
                    .setDuration(CARD_IN_MS + 40)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.POP -> {
                card.scaleX = 0.45f
                card.scaleY = 0.45f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 110)
                    .setInterpolator(OvershootInterpolator(2.3f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SPIN -> {
                card.pivotX = cardW / 2f
                card.pivotY = cardH / 2f
                card.rotation = -75f
                card.scaleX = 0.65f
                card.scaleY = 0.65f
                card.animate().alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 120)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FLIP -> {
                card.cameraDistance = 9000f * density
                card.pivotX = cardW / 2f
                card.pivotY = cardH / 2f
                card.rotationY = if (onLeft) 80f else -80f
                card.scaleX = 0.92f
                card.scaleY = 0.92f
                card.animate().alpha(1f).rotationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 90)
                    .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.BOUNCE -> {
                card.translationY = -dp(30f).toFloat()
                card.scaleX = 1.05f
                card.scaleY = 0.84f
                card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 110)
                    .setInterpolator(OvershootInterpolator(1.9f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.ZOOM -> {
                card.scaleX = 1.3f
                card.scaleY = 1.3f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_FADE_MS + 60)
                    .setInterpolator(PathInterpolator(0.08f, 0.85f, 0.15f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SPIRAL -> {
                card.pivotX = cardW / 2f
                card.pivotY = cardH / 2f
                card.rotation = -150f
                card.scaleX = 0.32f
                card.scaleY = 0.32f
                card.animate().alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 170)
                    .setInterpolator(OvershootInterpolator(1.15f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SWING -> {
                card.pivotX = cardW / 2f
                card.pivotY = 0f
                card.rotation = if (onLeft) -15f else 15f
                card.scaleX = 0.96f
                card.scaleY = 0.96f
                card.animate().alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 120)
                    .setInterpolator(OvershootInterpolator(1.65f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.UNFOLD -> {
                card.pivotX = if (onLeft) cardW.toFloat() else 0f
                card.pivotY = cardH / 2f
                card.scaleX = 0.03f
                card.animate().alpha(1f).scaleX(1f)
                    .setDuration(CARD_IN_MS + 50)
                    .setInterpolator(OvershootInterpolator(0.85f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.MIST -> {
                card.scaleX = 1.14f
                card.scaleY = 1.14f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 130)
                    .setInterpolator(spring)
                    .withLayer()
                    .start()
            }

            MenuAnimation.TYPEWRITER -> {
                card.animate().alpha(1f)
                    .setDuration(CARD_FADE_MS)
                    .setInterpolator(spring)
                    .withLayer()
                    .start()
            }

            MenuAnimation.CASCADE -> {
                card.translationY = -dp(46f).toFloat()
                card.animate().alpha(1f).translationY(0f)
                    .setDuration(CARD_IN_MS + 120)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.ORBIT -> {
                card.cameraDistance = 9000f * density
                card.pivotX = cardW / 2f
                card.pivotY = cardH / 2f
                card.rotation = -85f
                card.rotationY = if (onLeft) 45f else -45f
                card.scaleX = 0.45f
                card.scaleY = 0.45f
                card.animate().alpha(1f).rotation(0f).rotationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 180)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.ELASTIC -> {
                card.scaleX = 0.1f
                card.scaleY = 0.1f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 190)
                    .setInterpolator(OvershootInterpolator(3.6f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FLY -> {
                card.translationX = (if (onLeft) 1 else -1) * dp(92f).toFloat()
                card.rotation = if (onLeft) 10f else -10f
                card.scaleX = 0.84f
                card.scaleY = 0.84f
                card.animate().alpha(1f).translationX(0f).rotation(0f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 90)
                    .setInterpolator(PathInterpolator(0.16f, 1f, 0.3f, 1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.JELLY -> {
                card.pivotX = cardW / 2f
                card.pivotY = cardH / 2f
                card.scaleX = 1.18f
                card.scaleY = 0.78f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 150)
                    .setInterpolator(OvershootInterpolator(3.1f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.FOLD -> {
                card.pivotX = cardW / 2f
                card.pivotY = cardH / 2f
                card.scaleX = 0.92f
                card.scaleY = 0.02f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 80)
                    .setInterpolator(OvershootInterpolator(0.9f))
                    .withLayer()
                    .start()
            }

            MenuAnimation.SHATTER -> {
                card.scaleX = 0.92f
                card.scaleY = 0.92f
                card.rotation = if (onLeft) -4f else 4f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f)
                    .setDuration(CARD_FADE_MS + 40)
                    .setInterpolator(spring)
                    .withLayer()
                    .start()
            }

            MenuAnimation.RIPPLE -> {
                card.scaleX = 0.86f
                card.scaleY = 0.86f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(CARD_IN_MS + 190)
                    .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                    .withLayer()
                    .start()
            }
        }
        animateCardChildren(card, columns)
    }

    /** Rows/cells follow the card in with a short cascade, so the list assembles. */
    private fun animateCardChildren(card: View, columns: Int) {
        val group = card as? ViewGroup ?: return
        val targets = ArrayList<View>()
        when (columns) {
            1 -> for (i in 0 until group.childCount) targets += group.getChildAt(i)
            2 -> for (i in 0 until group.childCount) {
                val row = group.getChildAt(i) as? ViewGroup ?: continue
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    if (child is ImageView || (child is ViewGroup && child.childCount > 0)) {
                        targets += child
                    }
                }
            }

            else -> {
                val row = group.getChildAt(0) as? ViewGroup ?: return
                for (i in 0 until row.childCount) targets += row.getChildAt(i)
            }
        }
        val fadeOnly = prefs.menuAnimation == MenuAnimation.FADE ||
            prefs.menuAnimation == MenuAnimation.MIST
        targets.forEachIndexed { index, child ->
            child.alpha = 0f
            when (prefs.menuAnimation) {
                MenuAnimation.TYPEWRITER -> {
                    child.translationX = if (index % 2 == 0) dp(10f).toFloat() else -dp(10f).toFloat()
                    child.scaleX = 0.94f
                    child.scaleY = 0.94f
                    child.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(20L + index * 62L)
                        .setDuration(170)
                        .setInterpolator(PathInterpolator(0.2f, 0f, 0.1f, 1f))
                        .start()
                }

                MenuAnimation.CASCADE -> {
                    child.translationY = -dp(16f).toFloat()
                    child.scaleX = 0.88f
                    child.scaleY = 0.88f
                    child.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(20L + index * 42L)
                        .setDuration(CHILD_IN_MS + 30)
                        .setInterpolator(OvershootInterpolator(1.4f))
                        .start()
                }

                MenuAnimation.SHATTER -> {
                    child.translationX = (if (index % 2 == 0) 1 else -1) * dp(22f).toFloat()
                    child.translationY = ((index % 3) - 1) * dp(12f).toFloat()
                    child.rotation = if (index % 2 == 0) -14f else 14f
                    child.scaleX = 0.62f
                    child.scaleY = 0.62f
                    child.animate().alpha(1f).translationX(0f).translationY(0f)
                        .rotation(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(10L + index * 18L)
                        .setDuration(CHILD_IN_MS + 70)
                        .setInterpolator(OvershootInterpolator(2.0f))
                        .start()
                }

                MenuAnimation.JELLY -> {
                    child.scaleX = 1.16f
                    child.scaleY = 0.8f
                    child.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setStartDelay(20L + index * 34L)
                        .setDuration(CHILD_IN_MS + 50)
                        .setInterpolator(OvershootInterpolator(2.9f))
                        .start()
                }

                MenuAnimation.ORBIT -> {
                    child.rotation = -110f
                    child.scaleX = 0.3f
                    child.scaleY = 0.3f
                    child.animate().alpha(1f).rotation(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(30L + index * 38L)
                        .setDuration(CHILD_IN_MS + 80)
                        .setInterpolator(OvershootInterpolator(1.5f))
                        .start()
                }

                else -> if (fadeOnly) {
                    child.animate().alpha(1f)
                        .setStartDelay(20L + index * CHILD_STAGGER_MS)
                        .setDuration(CARD_FADE_MS + 60)
                        .start()
                } else {
                    child.scaleX = 0.84f
                    child.scaleY = 0.84f
                    child.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setStartDelay(30L + index * CHILD_STAGGER_MS)
                        .setDuration(CHILD_IN_MS)
                        .setInterpolator(OvershootInterpolator(1.15f))
                        .start()
                }
            }
        }
    }

    // --- icons --------------------------------------------------------------

    /** The app's own icon for an app, a Material Symbols glyph for everything else. */
    private fun glyph(slot: Slot): Drawable? {
        if (slot.type == "app") return Apps.entry(context, slot.value)?.icon
        val res = when (slot.type) {
            "screenshot" -> R.drawable.ic_screenshot
            "select" -> R.drawable.ic_screenshot
            "write" -> R.drawable.ic_touch
            "note" -> R.drawable.ic_pen
            "notes", "notesapp" -> R.drawable.ic_pen
            "palm" -> R.drawable.ic_palm
            "menu" -> R.drawable.ic_apps
            "key" -> R.drawable.ic_keyboard
            "magnifier" -> R.drawable.ic_magnifier
            "aircommand" -> R.drawable.ic_aircommand
            else -> R.drawable.ic_apps
        }
        return context.getDrawable(res)?.mutate()?.apply { setTint(skin().glyph) }
    }

    /** What the row says: the app's name, or the action's. */
    private fun labelFor(slot: Slot): String = when (slot.type) {
        "app" -> slot.label.ifBlank { slot.value }
        "screenshot" -> slot.label.ifBlank { "Screenshot" }
        "select" -> slot.label.ifBlank { "Smart select" }
        "write" -> slot.label.ifBlank { "Screen write" }
        "note" -> slot.label.ifBlank { "Quick note" }
        "notes" -> slot.label.ifBlank { "Opensung note" }
        "notesapp" -> slot.label.ifBlank { "Open Notes" }
        "palm" -> slot.label.ifBlank { "Palm rejection" }
        "menu" -> slot.label.ifBlank { "Pen menu" }
        "key" -> slot.label.ifBlank { "Key" }
        "magnifier" -> slot.label.ifBlank { "Magnifier" }
        "aircommand" -> slot.label.ifBlank { "Air Command" }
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
        hideMenu(animated = false)
        hideIcon(animated = false)
        removePin(animated = false)
    }

    private companion object {
        const val ICON_SIZE_DP = 48f
        const val EDGE_MARGIN_DP = 8f
        const val MENU_WIDTH_DP = 208f
        const val MENU_ROW_DP = 52f
        const val CELL_DP = 60f
        const val RING_ITEM_DP = 52f
        const val RING_RADIUS_DP = 68f
        const val RING_STAGGER_MS = 36L
        const val RING_POP_MS = 220L
        const val RING_TRAVEL_MS = 280L
        const val RING_EXIT_MS = 140L
        const val RING_EXIT_STAGGER_MS = 14L
        const val ICON_IN_MS = 240L
        const val ICON_OUT_MS = 150L
        const val CARD_IN_MS = 230L
        const val CARD_OUT_MS = 150L
        const val CARD_FADE_MS = 170L
        const val CHILD_IN_MS = 210L
        const val CHILD_STAGGER_MS = 26L
        const val FOLLOW_MS = 40L
        const val SHIFT_MS = 220L
    }
}
