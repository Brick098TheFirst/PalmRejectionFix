package dev.brick.opensung.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.brick.opensung.R
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.EdgeShape
import dev.brick.opensung.core.EdgeTheme
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Samsung-style Edge panel overlay:
 *  - a thin translucent handle pinned to the chosen side of the screen;
 *  - tap or drag the handle (drag moves it vertically and persists the position);
 *  - tapping slides in a Material/One UI-style panel with Tools (configurable shortcuts)
 *    and Apps pages, a scrim that closes on outside tap, haptics and spring animations;
 *  - 12 panel shapes and 17 dedicated Edge themes, independent from the pen menu look.
 */
class EdgeOverlay(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val savedStateOwner: SavedStateRegistryOwner,
    private val viewModelOwner: ViewModelStoreOwner,
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())
    private fun dp(v: Float): Int = (v * density).roundToInt()

    private var prefs = Prefs()
    private val prefsState = mutableStateOf(Prefs())
    private val panelVisible = mutableStateOf(false)

    private var handle: EdgeHandleView? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var panel: ComposeView? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelGeneration = 0
    private var panelOpen = false
    private var hidden = false
    private var dragOriginY = 0

    var onSlot: ((Slot) -> Unit)? = null
    var onOpenManager: (() -> Unit)? = null
    /** Called when the handle is dragged to a new vertical position (fraction 0..1). */
    var onPositionChanged: ((Float) -> Unit)? = null

    fun update(newPrefs: Prefs) {
        prefs = newPrefs
        prefsState.value = newPrefs
        if (!prefs.edgeEnabled || hidden) {
            closePanel(animated = false)
            removeHandle()
            return
        }
        ensureHandle()
        applyHandleStyle()
        positionHandle()
    }

    fun setHidden(value: Boolean) {
        if (hidden == value) return
        hidden = value
        if (hidden) {
            closePanel(animated = false)
            removeHandle()
        } else if (prefs.edgeEnabled) {
            ensureHandle()
            positionHandle()
        }
    }

    /** Open the real Edge panel on screen (used by the manager's "Open Edge panel" action). */
    fun showPanel() {
        if (panelOpen || hidden) return
        if (!prefs.edgeEnabled) return
        ensureHandle()
        applyHandleStyle()
        positionHandle()
        openPanel()
    }

    fun destroy() {
        closePanel(animated = false)
        removeHandle()
    }

    // --- handle ---------------------------------------------------------------

    private fun ensureHandle() {
        if (handle != null) return
        val view = EdgeHandleView(context).apply {
            onTap = { openPanel() }
            onDragStart = { dragOriginY = handleParams?.y ?: 0 }
            onDragBy = { dy -> moveHandleTo(dragOriginY + dy) }
            onDragEnd = { commitHandleY(handleParams?.y ?: 0) }
            onHaptic = { v ->
                if (prefs.edgeHaptic) v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        val w = dp(30f)
        val h = dp(prefs.edgeHandleDp)
        val params = WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        // Place it at the saved fraction before the first frame so it never flashes at 0,0.
        val bounds = screenBounds()
        val margin = dp(8f)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - h - margin).coerceAtLeast(minY)
        params.x = if (prefs.edgeSide == "left") 0 else (bounds.width - w).coerceAtLeast(0)
        params.y = minY + ((maxY - minY) * prefs.edgeYFraction.coerceIn(0f, 1f)).roundToInt()
        if (!safely { wm.addView(view, params) }) return
        handle = view
        handleParams = params
        handle?.sideLeft = prefs.edgeSide == "left"
        applyHandleStyle()
        positionHandle()
    }

    private fun applyHandleStyle() {
        val view = handle ?: return
        view.sideLeft = prefs.edgeSide == "left"
        view.prefsAccent = prefs.edgeTheme.accent.toInt()
        view.prefsPlate = prefs.edgeTheme.plate.toInt()
        view.prefsGlyph = prefs.edgeTheme.glyph.toInt()
        view.applyStyle()
    }

    private fun removeHandle() {
        val view = handle ?: return
        handle = null
        handleParams = null
        safely { wm.removeViewImmediate(view) }
    }

    private fun positionHandle() {
        val view = handle ?: return
        val params = handleParams ?: return
        val bounds = screenBounds()
        val w = params.width
        val h = params.height
        val margin = dp(8f)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - h - margin).coerceAtLeast(minY)
        val y = minY + ((maxY - minY) * prefs.edgeYFraction.coerceIn(0f, 1f)).roundToInt()
        params.x = if (prefs.edgeSide == "left") 0 else (bounds.width - w).coerceAtLeast(0)
        params.y = y
        view.sideLeft = prefs.edgeSide == "left"
        safely { wm.updateViewLayout(view, params) }
    }

    private fun moveHandleTo(y: Int) {
        val view = handle ?: return
        val params = handleParams ?: return
        val bounds = screenBounds()
        val margin = dp(8f)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - params.height - margin).coerceAtLeast(minY)
        params.y = y.coerceIn(minY, maxY)
        safely { wm.updateViewLayout(view, params) }
    }

    private fun commitHandleY(y: Int) {
        val bounds = screenBounds()
        val h = dp(prefs.edgeHandleDp)
        val margin = dp(8f)
        val minY = bounds.top + margin
        val maxY = (bounds.bottom - h - margin).coerceAtLeast(minY)
        val fraction = if (maxY > minY) ((y - minY).toFloat() / (maxY - minY)).coerceIn(0f, 1f) else 0.5f
        onPositionChanged?.invoke(fraction)
    }

    // --- panel ----------------------------------------------------------------

    private fun openPanel() {
        if (panelOpen || !prefs.edgeEnabled || hidden) return
        panelGeneration++
        if (panel != null) removePanelWindow()
        panelOpen = true
        handle?.let {
            it.panelOpen = true
            it.onHaptic?.invoke(it)
        }
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(savedStateOwner)
            setViewTreeViewModelStoreOwner(viewModelOwner)
        }
        view.setContent {
            val p by prefsState
            val visible by panelVisible
            EdgePanel(
                prefs = p,
                visible = visible,
                onClose = { closePanel() },
                onSlot = { slot ->
                    closePanel(animated = false)
                    onSlot?.invoke(slot)
                },
                onOpenManager = {
                    closePanel(animated = false)
                    onOpenManager?.invoke()
                },
            )
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (!safely { wm.addView(view, params) }) {
            panelOpen = false
            handle?.panelOpen = false
            return
        }
        panel = view
        panelParams = params
        panelVisible.value = false
        view.post { if (panelOpen && panel === view) panelVisible.value = true }
    }

    private fun closePanel(animated: Boolean = true) {
        if (!panelOpen && panel == null) return
        panelOpen = false
        handle?.panelOpen = false
        val gen = ++panelGeneration
        if (panel == null) return
        panelVisible.value = false
        if (!animated) {
            removePanelWindow()
        } else {
            mainHandler.postDelayed({
                if (gen == panelGeneration && !panelOpen) removePanelWindow()
            }, 230L)
        }
    }

    private fun removePanelWindow() {
        val view = panel ?: return
        panel = null
        panelParams = null
        panelVisible.value = false
        safely { wm.removeViewImmediate(view) }
    }

    // --- window plumbing ------------------------------------------------------

    private class Bounds(val top: Int, val bottom: Int, val width: Int, val height: Int)

    private fun screenBounds(): Bounds {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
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
        wm.defaultDisplay.getRealMetrics(metrics)
        val status = dp(24f)
        val nav = dp(48f)
        return Bounds(status, metrics.heightPixels - nav, metrics.widthPixels, metrics.heightPixels)
    }

    private inline fun safely(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (t: Throwable) {
        false
    }
}

/**
 * The thin line at the edge of the screen. Tapping opens the panel, dragging slides it
 * vertically, and the finish follows the selected Edge theme.
 */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
class EdgeHandleView(context: Context) : View(context) {

    var sideLeft: Boolean = false
    var panelOpen: Boolean = false
        set(value) {
            field = value
            invalidate()
        }
    var onTap: (() -> Unit)? = null
    var onDragStart: (() -> Unit)? = null
    var onDragBy: ((Int) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null
    var onHaptic: ((View) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var accent = AndroidColor.WHITE
    private var plate = AndroidColor.argb(190, 28, 28, 34)
    private var glyph = AndroidColor.WHITE
    private var pressed = false

    private var downRawY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false

    fun applyStyle() {
        accent = prefsAccent
        plate = prefsPlate
        glyph = prefsGlyph
        invalidate()
    }

    // Updated by EdgeOverlay through these fields (set before applyStyle).
    var prefsAccent: Int = AndroidColor.WHITE
    var prefsPlate: Int = AndroidColor.argb(190, 28, 28, 34)
    var prefsGlyph: Int = AndroidColor.WHITE

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val barW = (if (pressed || panelOpen) 9f else 7f) * density
        val barH = h * 0.72f
        val top = (h - barH) / 2f
        val cx = if (sideLeft) barW / 2f + 2f * density else w - barW / 2f - 2f * density

        fillPaint.color = withAlpha(plate, if (pressed || panelOpen) 240 else 195)
        canvas.drawRoundRect(
            RectF(cx - barW / 2f, top, cx + barW / 2f, top + barH),
            barW / 2f,
            barW / 2f,
            fillPaint,
        )

        val lineW = 3.2f * density
        fillPaint.color = withAlpha(accent, 255)
        canvas.drawRoundRect(
            RectF(cx - lineW / 2f, top + 6f * density, cx + lineW / 2f, top + barH - 6f * density),
            lineW / 2f,
            lineW / 2f,
            fillPaint,
        )

        fillPaint.color = withAlpha(glyph, 200)
        val dotR = 1.25f * density
        val midY = h / 2f
        canvas.drawCircle(cx, midY - 7f * density, dotR, fillPaint)
        canvas.drawCircle(cx, midY, dotR, fillPaint)
        canvas.drawCircle(cx, midY + 7f * density, dotR, fillPaint)

        if (pressed || panelOpen) {
            strokePaint.color = withAlpha(accent, 130)
            strokePaint.strokeWidth = 1.4f * density
            canvas.drawRoundRect(
                RectF(
                    cx - barW / 2f - 2f * density,
                    top - 2f * density,
                    cx + barW / 2f + 2f * density,
                    top + barH + 2f * density,
                ),
                barW / 2f + 2f * density,
                barW / 2f + 2f * density,
                strokePaint,
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawY = event.rawY
                dragging = false
                pressed = true
                onHaptic?.invoke(this)
                onDragStart?.invoke()
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downRawY
                if (!dragging && kotlin.math.abs(dy) > slop) dragging = true
                if (dragging) onDragBy?.invoke(dy.roundToInt())
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressed = false
                if (dragging) {
                    onDragEnd?.invoke()
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    onTap?.invoke()
                }
                dragging = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        AndroidColor.argb(
            alpha.coerceIn(0, 255),
            AndroidColor.red(color),
            AndroidColor.green(color),
            AndroidColor.blue(color),
        )
}

// --- Compose panel -------------------------------------------------------------

private data class EdgeItem(
    val key: String,
    val label: String,
    val app: AppEntry?,
    val glyphRes: Int,
    val slot: Slot,
    val onClick: () -> Unit,
)

private data class EdgePalette(
    val plate: Color,
    val plateEnd: Color,
    val glyph: Color,
    val accent: Color,
    val onAccent: Color,
    val dark: Boolean,
)

private fun palette(theme: EdgeTheme) = EdgePalette(
    plate = Color(theme.plate.toInt()),
    plateEnd = Color(theme.plateEnd.toInt()),
    glyph = Color(theme.glyph.toInt()),
    accent = Color(theme.accent.toInt()),
    onAccent = if (Color(theme.accent.toInt()).luminance() > 0.5f) Color.Black else Color.White,
    dark = theme.dark,
)

@Composable
private fun EdgePanel(
    prefs: Prefs,
    visible: Boolean,
    onClose: () -> Unit,
    onSlot: (Slot) -> Unit,
    onOpenManager: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val panelWidth = minOf(400, (configuration.screenWidthDp * 0.5f).toInt()).coerceAtLeast(300).dp
    val theme = prefs.edgeTheme
    val colors = palette(theme)
    val right = prefs.edgeSide != "left"
    val scrimAlpha by animateFloatAsState(if (visible) 0.34f else 0f, tween(180), label = "scrim")

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                )
        )

        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 360f),
                initialOffsetX = { if (right) it else -it },
            ) + fadeIn(tween(160)),
            exit = slideOutHorizontally(
                animationSpec = tween(210),
                targetOffsetX = { if (right) it else -it },
            ) + fadeOut(tween(150)),
            modifier = Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart),
        ) {
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(
                    topStart = if (right) 30.dp else 0.dp,
                    bottomStart = if (right) 30.dp else 0.dp,
                    topEnd = if (right) 0.dp else 30.dp,
                    bottomEnd = if (right) 0.dp else 30.dp,
                ),
                shadowElevation = 16.dp,
                modifier = Modifier
                    .width(panelWidth)
                    .fillMaxHeight(),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    colors.plate,
                                    colors.plateEnd,
                                    colors.accent.copy(alpha = if (colors.dark) 0.16f else 0.10f),
                                )
                            )
                        )
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            // Consume taps on the panel background so they do not fall through
                            // to the scrim behind it and close the panel.
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    androidx.compose.foundation.layout.WindowInsetsSides.Vertical
                                )
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        var tab by remember { mutableIntStateOf(0) }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(colors.accent.copy(alpha = 0.20f)),
                            ) {
                                Icon(
                                    Icons.Rounded.Swipe,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Edge",
                                    color = colors.glyph,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${prefs.edgeShape.title} • ${theme.title}",
                                    color = colors.glyph.copy(alpha = 0.62f),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = onOpenManager, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    Icons.Rounded.Settings,
                                    contentDescription = "Edge settings",
                                    tint = colors.glyph,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Close Edge panel",
                                    tint = colors.glyph,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EdgeTabPill(
                                "Tools",
                                selected = tab == 0,
                                colors = colors,
                                onClick = { tab = 0 },
                            )
                            EdgeTabPill(
                                "Apps",
                                selected = tab == 1,
                                colors = colors,
                                onClick = { tab = 1 },
                            )
                        }
                        Spacer(Modifier.height(10.dp))

                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (tab == 0) {
                                val slots = remember(prefs.edgeSlots) {
                                    prefs.edgeSlots.filter { it.type.isNotEmpty() }
                                }
                                val items = slots.mapIndexed { index, slot ->
                                    val app = remember(slot.type, slot.value) {
                                        if (slot.type == "app") runCatching { Apps.entry(context, slot.value) }.getOrNull()
                                        else null
                                    }
                                    EdgeItem(
                                        key = "slot-$index-${slot.type}-${slot.value}",
                                        label = edgeLabel(slot),
                                        app = app,
                                        glyphRes = edgeGlyph(slot.type),
                                        slot = slot,
                                        onClick = { onSlot(slot) },
                                    )
                                }
                                if (items.isEmpty()) {
                                    EdgeEmpty("No shortcuts yet.\nAdd some in Opensung Manager → Edge.", colors)
                                } else {
                                    EdgeItemsLayout(prefs.edgeShape, items, colors)
                                }
                            } else {
                                val apps by produceState(initialValue = emptyList<AppEntry>()) {
                                    value = withContext(Dispatchers.IO) {
                                        runCatching { Apps.launchable(context) }.getOrDefault(emptyList())
                                    }
                                }
                                if (apps.isEmpty()) {
                                    EdgeEmpty("Loading apps…", colors)
                                } else {
                                    val items = apps.map { app ->
                                        EdgeItem(
                                            key = app.pkg,
                                            label = app.label,
                                            app = app,
                                            glyphRes = R.drawable.ic_apps,
                                            slot = Slot("app", app.pkg, app.label),
                                            onClick = { onSlot(Slot("app", app.pkg, app.label)) },
                                        )
                                    }
                                    EdgeItemsLayout(prefs.edgeShape, items, colors)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EdgeEmpty(text: String, colors: EdgePalette) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = colors.glyph.copy(alpha = 0.72f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun EdgeTabPill(label: String, selected: Boolean, colors: EdgePalette, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) colors.accent else colors.glyph.copy(alpha = 0.11f),
    ) {
        Text(
            label,
            color = if (selected) colors.onAccent else colors.glyph,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
        )
    }
}

// --- the 12 Edge panel shapes --------------------------------------------------

@Composable
private fun EdgeItemsLayout(shape: EdgeShape, items: List<EdgeItem>, colors: EdgePalette) {
    when (shape) {
        EdgeShape.GRID -> LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            gridItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                EdgeGridCell(item, colors, 44.dp, 86.dp)
            }
        }

        EdgeShape.COMPACT -> LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            gridItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                EdgeGridCell(item, colors, 36.dp, 70.dp, labelSize = 10)
            }
        }

        EdgeShape.LIST -> LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            listItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(colors.glyph.copy(alpha = 0.07f))
                        .clickable { item.onClick() }
                        .padding(horizontal = 10.dp),
                ) {
                    EdgeIcon(item, colors, 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        item.label,
                        color = colors.glyph,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        EdgeShape.CARDS -> LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            gridItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.glyph.copy(alpha = 0.08f))
                        .clickable { item.onClick() }
                        .padding(horizontal = 10.dp),
                ) {
                    EdgeIcon(item, colors, 38.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        item.label,
                        color = colors.glyph,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        EdgeShape.PILLS -> LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            listItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.16f))
                        .clickable { item.onClick() }
                        .padding(horizontal = 12.dp),
                ) {
                    EdgeIcon(item, colors, 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        item.label,
                        color = colors.glyph,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        EdgeShape.DOCK -> LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            gridItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.glyph.copy(alpha = 0.07f))
                        .clickable { item.onClick() }
                        .padding(horizontal = 4.dp),
                ) {
                    EdgeIcon(item, colors, 52.dp, plate = true)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        item.label,
                        color = colors.glyph,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        EdgeShape.COVER -> Column(Modifier.fillMaxSize()) {
            val featured = items.first()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(colors.accent.copy(alpha = 0.34f), colors.glyph.copy(alpha = 0.08f))
                        )
                    )
                    .clickable { featured.onClick() }
                    .padding(horizontal = 14.dp),
            ) {
                EdgeIcon(featured, colors, 50.dp, plate = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        featured.label,
                        color = colors.glyph,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Featured shortcut",
                        color = colors.accent,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.accent)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        "Open",
                        color = colors.onAccent,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (items.size > 1) {
                Spacer(Modifier.height(10.dp))
                val rest = items.drop(1)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    gridItemsIndexed(rest, key = { _, it -> it.key }) { _, item ->
                        EdgeGridCell(item, colors, 42.dp, 86.dp)
                    }
                }
            }
        }

        EdgeShape.HONEYCOMB -> LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
        ) {
            var index = 0
            var wide = true
            while (index < items.size) {
                val take = if (wide) 3 else 2
                val group = items.subList(index, (index + take).coerceAtMost(items.size))
                val rowKey = "honey-$index"
                item(key = rowKey) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        group.forEach { item ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .width(84.dp)
                                    .height(88.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(colors.glyph.copy(alpha = 0.07f))
                                    .clickable { item.onClick() }
                                    .padding(4.dp),
                            ) {
                                EdgeIcon(item, colors, 42.dp, plate = true)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    item.label,
                                    color = colors.glyph,
                                    style = MaterialTheme.typography.labelSmall,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                index += take
                wide = !wide
            }
        }

        EdgeShape.STRIP -> LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            lazyItems(items.chunked(2), key = { row -> row.joinToString("|") { it.key } }) { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    pair.forEach { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clip(RoundedCornerShape(19.dp))
                                .background(colors.glyph.copy(alpha = 0.08f))
                                .clickable { item.onClick() }
                                .padding(horizontal = 10.dp),
                        ) {
                            EdgeIcon(item, colors, 32.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                item.label,
                                color = colors.glyph,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        EdgeShape.COLUMN -> LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            listItemsIndexed(items, key = { _, it -> it.key }) { _, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.glyph.copy(alpha = 0.07f))
                        .clickable { item.onClick() }
                        .padding(horizontal = 12.dp),
                ) {
                    EdgeIcon(item, colors, 44.dp, plate = true)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        item.label,
                        color = colors.glyph,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        EdgeShape.CIRCLE -> EdgeCircleLayout(items, colors)

        EdgeShape.MOSAIC -> LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            val rows = ArrayList<Pair<List<EdgeItem>, Boolean>>()
            var index = 0
            var wide = true
            while (index < items.size) {
                val take = when {
                    wide -> 1
                    else -> 2
                }
                rows += items.subList(index, (index + take).coerceAtMost(items.size)) to wide
                index += take
                wide = !wide
            }
            rows.forEach { (group, single) ->
                item(key = "mosaic-" + group.joinToString("|") { it.key }) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    group.forEach { item ->
                        if (single) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(78.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(colors.accent.copy(alpha = 0.26f), colors.glyph.copy(alpha = 0.07f))
                                        )
                                    )
                                    .clickable { item.onClick() }
                                    .padding(horizontal = 14.dp),
                            ) {
                                EdgeIcon(item, colors, 42.dp, plate = true)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    item.label,
                                    color = colors.glyph,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(80.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(colors.glyph.copy(alpha = 0.07f))
                                    .clickable { item.onClick() }
                                    .padding(6.dp),
                            ) {
                                EdgeIcon(item, colors, 38.dp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    item.label,
                                    color = colors.glyph,
                                    style = MaterialTheme.typography.labelSmall,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (!single && group.size == 1) Spacer(Modifier.weight(1f))
                }
                }
            }
        }
    }
}

@Composable
private fun EdgeCircleLayout(items: List<EdgeItem>, colors: EdgePalette) {
    val perPage = 12
    var page by remember { mutableIntStateOf(0) }
    val pages = ((items.size + perPage - 1) / perPage).coerceAtLeast(1)
    val safePage = page.coerceIn(0, pages - 1)
    val visible = items.drop(safePage * perPage).take(perPage)
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val cell = if (visible.size > 8) 58.dp else 68.dp
            val diameter = minOf(maxWidth - 12.dp, maxHeight - 16.dp).coerceAtLeast(150.dp)
            val radius = (diameter - cell) / 2f
            val cx = maxWidth / 2f - cell / 2f
            val cy = maxHeight / 2f - cell / 2f
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(diameter)
                    .clip(CircleShape)
                    .background(colors.glyph.copy(alpha = 0.04f))
            )
            val count = visible.size.coerceAtLeast(1)
            visible.forEachIndexed { index, item ->
                val angle = -PI / 2 + index * (2 * PI / count)
                val x = cx + radius * cos(angle).toFloat()
                val y = cy + radius * sin(angle).toFloat()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .offset(x = x, y = y)
                        .size(cell)
                        .clip(CircleShape)
                        .background(colors.glyph.copy(alpha = 0.10f))
                        .clickable { item.onClick() },
                ) {
                    EdgeIcon(item, colors, if (visible.size > 8) 30.dp else 38.dp, plate = false)
                    if (visible.size <= 6) {
                        Text(
                            item.label,
                            color = colors.glyph.copy(alpha = 0.82f),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 3.dp),
                        )
                    }
                }
            }
        }
        if (pages > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp, top = 2.dp),
            ) {
                Surface(
                    onClick = { page = (safePage - 1 + pages) % pages },
                    shape = CircleShape,
                    color = colors.glyph.copy(alpha = 0.12f),
                ) {
                    Text("‹", color = colors.glyph, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                }
                Text(
                    " ${safePage + 1} / $pages ",
                    color = colors.glyph.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelSmall,
                )
                Surface(
                    onClick = { page = (safePage + 1) % pages },
                    shape = CircleShape,
                    color = colors.glyph.copy(alpha = 0.12f),
                ) {
                    Text("›", color = colors.glyph, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun EdgeGridCell(
    item: EdgeItem,
    colors: EdgePalette,
    iconSize: Dp,
    height: Dp,
    labelSize: Int = 11,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .clickable { item.onClick() }
            .padding(horizontal = 2.dp),
    ) {
        EdgeIcon(item, colors, iconSize)
        Spacer(Modifier.height(4.dp))
        Text(
            item.label,
            color = colors.glyph,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = labelSize.sp, lineHeight = (labelSize + 1).sp),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EdgeIcon(item: EdgeItem, colors: EdgePalette, size: Dp, plate: Boolean = true) {
    if (item.app != null) {
        val bitmap = remember(item.app.pkg) {
            runCatching { item.app.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
        }
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = item.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(size * 0.86f)
                        .clip(RoundedCornerShape(size * 0.28f))
                        .background(colors.glyph.copy(alpha = 0.12f)),
                ) {
                    Icon(
                        Icons.Rounded.Apps,
                        contentDescription = item.label,
                        tint = colors.glyph.copy(alpha = 0.9f),
                        modifier = Modifier.size(size * 0.5f),
                    )
                }
            }
        }
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.30f))
                .background(if (plate) colors.glyph.copy(alpha = 0.11f) else Color.Transparent),
        ) {
            Icon(
                painter = painterResource(item.glyphRes),
                contentDescription = item.label,
                tint = colors.accent,
                modifier = Modifier.size(size * 0.52f),
            )
        }
    }
}

private fun edgeGlyph(type: String): Int = when (type) {
    "screenshot", "select" -> R.drawable.ic_screenshot
    "write" -> R.drawable.ic_touch
    "note", "notes", "notesapp" -> R.drawable.ic_pen
    "palm" -> R.drawable.ic_palm
    "menu" -> R.drawable.ic_apps
    "key" -> R.drawable.ic_keyboard
    "magnifier" -> R.drawable.ic_magnifier
    "aircommand" -> R.drawable.ic_aircommand
    else -> R.drawable.ic_apps
}

private fun edgeLabel(slot: Slot): String = when (slot.type) {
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
