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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Samsung-style Edge panel overlay:
 *  - a thin translucent handle pinned to the chosen side of the screen;
 *  - tap or drag the handle (drag moves it vertically and persists the position);
 *  - tapping slides in a Material/One UI-style panel with Tools (configurable shortcuts)
 *    and Apps pages, a scrim that closes on outside tap, haptics and spring animations.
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
        view.prefsAccent = prefs.menuLook.accent.toInt()
        view.prefsPlate = prefs.menuLook.plate.toInt()
        view.prefsGlyph = prefs.menuLook.glyph.toInt()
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
        // Cancel a pending close animation and rebuild cleanly.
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
 * vertically, and the finish follows the selected menu colour theme.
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

        // Soft backing pill so the handle stays visible on bright wallpapers.
        fillPaint.color = withAlpha(plate, if (pressed || panelOpen) 235 else 185)
        canvas.drawRoundRect(
            RectF(cx - barW / 2f, top, cx + barW / 2f, top + barH),
            barW / 2f,
            barW / 2f,
            fillPaint,
        )

        // Accent line.
        val lineW = 3.2f * density
        fillPaint.color = withAlpha(accent, 255)
        canvas.drawRoundRect(
            RectF(cx - lineW / 2f, top + 6f * density, cx + lineW / 2f, top + barH - 6f * density),
            lineW / 2f,
            lineW / 2f,
            fillPaint,
        )

        // Small handle grip dots.
        fillPaint.color = withAlpha(glyph, 190)
        val dotR = 1.25f * density
        val midY = h / 2f
        canvas.drawCircle(cx, midY - 7f * density, dotR, fillPaint)
        canvas.drawCircle(cx, midY, dotR, fillPaint)
        canvas.drawCircle(cx, midY + 7f * density, dotR, fillPaint)

        if (pressed || panelOpen) {
            strokePaint.color = withAlpha(accent, 120)
            strokePaint.strokeWidth = 1.4f * density
            canvas.drawRoundRect(
                RectF(cx - barW / 2f - 2f * density, top - 2f * density, cx + barW / 2f + 2f * density, top + barH + 2f * density),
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
        AndroidColor.argb(alpha.coerceIn(0, 255), AndroidColor.red(color), AndroidColor.green(color), AndroidColor.blue(color))
}

// --- Compose panel -------------------------------------------------------------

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
    val panelWidth = minOf(392, (configuration.screenWidthDp * 0.48f).toInt()).coerceAtLeast(300).dp
    val plate = Color(prefs.menuLook.plate.toInt())
    val glyph = Color(prefs.menuLook.glyph.toInt())
    val accent = Color(prefs.menuLook.accent.toInt())
    val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
    val right = prefs.edgeSide != "left"
    val scrimAlpha by animateFloatAsState(if (visible) 0.32f else 0f, tween(180), label = "scrim")

    Box(Modifier.fillMaxSize()) {
        // Scrim: clicking outside the panel closes it.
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
                color = plate,
                shape = RoundedCornerShape(
                    topStart = if (right) 28.dp else 0.dp,
                    bottomStart = if (right) 28.dp else 0.dp,
                    topEnd = if (right) 0.dp else 28.dp,
                    bottomEnd = if (right) 0.dp else 28.dp,
                ),
                shadowElevation = 14.dp,
                modifier = Modifier
                    .width(panelWidth)
                    .fillMaxHeight(),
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
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Vertical))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    var tab by remember { mutableIntStateOf(0) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            Icons.Rounded.Swipe,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Edge",
                            color = glyph,
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onOpenManager, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Edge settings", tint = glyph, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Edge panel", tint = glyph, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EdgeTab("Tools", selected = tab == 0, accent = accent, onAccent = onAccent, glyph = glyph) { tab = 0 }
                        EdgeTab("Apps", selected = tab == 1, accent = accent, onAccent = onAccent, glyph = glyph) { tab = 1 }
                    }
                    Spacer(Modifier.height(10.dp))

                    if (tab == 0) {
                        val slots = remember(prefs.edgeSlots) { prefs.edgeSlots.filter { it.type.isNotEmpty() } }
                        if (slots.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "No shortcuts yet.\nAdd some in Opensung Manager → Edge.",
                                    color = glyph.copy(alpha = 0.72f),
                                    textAlign = TextAlign.Center,
                                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                contentPadding = PaddingValues(vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(slots) { _, slot ->
                                    EdgeSlotCell(slot = slot, glyph = glyph, accent = accent, onClick = { onSlot(slot) })
                                }
                            }
                        }
                    } else {
                        val apps by produceState(initialValue = emptyList<AppEntry>()) {
                            value = withContext(Dispatchers.IO) { runCatching { Apps.launchable(context) }.getOrDefault(emptyList()) }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            contentPadding = PaddingValues(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(apps, key = { it.pkg }) { app ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(86.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSlot(Slot(type = "app", value = app.pkg, label = app.label)) }
                                        .padding(horizontal = 2.dp),
                                ) {
                                    AppIcon(app = app, size = 44.dp)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        app.label,
                                        color = glyph,
                                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 12.sp,
                                    )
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
private fun EdgeTab(
    label: String,
    selected: Boolean,
    accent: Color,
    onAccent: Color,
    glyph: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) accent else glyph.copy(alpha = 0.10f),
    ) {
        Text(
            label,
            color = if (selected) onAccent else glyph,
            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun EdgeSlotCell(slot: Slot, glyph: Color, accent: Color, onClick: () -> Unit) {
    val context = LocalContext.current
    val app = remember(slot.type, slot.value) {
        if (slot.type == "app") Apps.entry(context, slot.value) else null
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(86.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
    ) {
        if (slot.type == "app") {
            AppIcon(app = app, size = 44.dp)
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(glyph.copy(alpha = 0.10f)),
            ) {
                Icon(
                    painter = painterResource(edgeGlyph(slot.type)),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(23.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            edgeLabel(slot),
            color = glyph,
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 12.sp,
        )
    }
}

@Composable
private fun AppIcon(app: AppEntry?, size: androidx.compose.ui.unit.Dp) {
    val bitmap = remember(app?.pkg) {
        runCatching { app?.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = app?.label, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Rounded.Apps, contentDescription = app?.label, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(size * 0.72f))
        }
    }
}

private fun edgeGlyph(type: String): Int = when (type) {
    "screenshot", "select" -> R.drawable.ic_screenshot
    "write" -> R.drawable.ic_touch
    "note", "notes" -> R.drawable.ic_pen
    "palm" -> R.drawable.ic_palm
    "menu" -> R.drawable.ic_apps
    "key" -> R.drawable.ic_keyboard
    "magnifier" -> R.drawable.ic_magnifier
    "aircommand" -> R.drawable.ic_aircommand
    "goodlock" -> R.drawable.ic_brush
    else -> R.drawable.ic_apps
}

private fun edgeLabel(slot: Slot): String = when (slot.type) {
    "app" -> slot.label.ifBlank { slot.value }
    "screenshot" -> slot.label.ifBlank { "Screenshot" }
    "select" -> slot.label.ifBlank { "Smart select" }
    "write" -> slot.label.ifBlank { "Screen write" }
    "note" -> slot.label.ifBlank { "Quick note" }
    "notes" -> slot.label.ifBlank { "Opensung note" }
    "palm" -> slot.label.ifBlank { "Palm rejection" }
    "menu" -> slot.label.ifBlank { "Pen menu" }
    "key" -> slot.label.ifBlank { "Key" }
    "magnifier" -> slot.label.ifBlank { "Magnifier" }
    "aircommand" -> slot.label.ifBlank { "Air Command" }
    "goodlock" -> slot.label.ifBlank { "Good Lock" }
    else -> slot.label.ifBlank { slot.type }
}
