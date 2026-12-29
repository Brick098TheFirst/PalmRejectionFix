package dev.brick.opensung.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.brick.opensung.overlay.HoverService
import kotlinx.coroutines.delay

/** What the pad has seen so far. */
data class DrawStats(
    /** Strokes made with the pen. */
    val pen: Int = 0,
    /** Touches made with a finger at all. */
    val fingers: Int = 0,
    /**
     * Finger touches that arrived **while the pen was in hover range**. This is the
     * number that has to be zero: the daemon has the touch node grabbed then, so a
     * finger event should not exist. Anything else is palm rejection leaking.
     */
    val leaks: Int = 0,
    /** Latest pressure as a 0..1 fraction, and the peak seen in this session. */
    val pressure: Float = 0f,
    val peakPressure: Float = 0f,
    /** Latest pen tilt in degrees (0 when the digitiser does not report it). */
    val tilt: Float = 0f,
)

/**
 * A place to prove the module works, in twenty seconds instead of a bug report.
 *
 * Draw with the pen: the stroke follows. Then lay a hand on the screen while the pen
 * hovers - nothing should appear. Every finger touch that does arrive while the pen is
 * up is counted, so "it works" and "it leaks a little" stop looking the same.
 *
 * It reads the hover state straight off the running service rather than polling it, so
 * a leak is attributed to the moment it happened and not to a timer. This is a real
 * `View`, not a Compose canvas: it needs the raw `MotionEvent` stream, tool types and
 * pressure, and the point of the page is to measure that stream honestly.
 */
@Composable
fun DrawTestScreen(onBack: () -> Unit) {
    var stats by remember { mutableStateOf(DrawStats()) }
    var pad by remember { mutableStateOf<DrawPad?>(null) }
    var hover by remember { mutableStateOf(HoverService.penInRange) }
    var running by remember { mutableStateOf(HoverService.isRunning) }

    val canvasColor = MaterialTheme.colorScheme.surfaceContainerLowest.toArgb()
    val penColor = MaterialTheme.colorScheme.onSurface.toArgb()

    LaunchedEffect(Unit) {
        while (true) {
            hover = HoverService.penInRange
            running = HoverService.isRunning
            delay(200)
        }
    }

    FullScreenDialog(title = "Draw test", onDismiss = onBack) { modifier ->
        Column(modifier.padding(horizontal = 12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                StatusBadge(
                    text = if (hover) "Pen hovering" else "Pen away",
                    container = if (hover) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    content = if (hover) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusBadge(
                    text = if (running) "Service running" else "Service stopped",
                    container = if (running) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    content = if (running) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                MetricCard("Pen strokes", "${stats.pen}", Modifier.weight(1f))
                MetricCard("Finger touches", "${stats.fingers}", Modifier.weight(1f))
                MetricCard(
                    label = "Leaks",
                    value = if (stats.leaks == 0) "0 ✓" else "${stats.leaks}",
                    valueColor = if (stats.leaks == 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                MetricCard("Pressure", "${(stats.pressure * 100).toInt()}%", Modifier.weight(1f))
                MetricCard("Peak", "${(stats.peakPressure * 100).toInt()}%", Modifier.weight(1f))
                MetricCard("Tilt", "${stats.tilt.toInt()}°", Modifier.weight(1f))
            }
            Note(
                if (!running) {
                    "The hover service is not running, so a finger cannot be judged " +
                        "against the pen. Start it from the warning at the top of the app " +
                        "first. The pen still draws here."
                } else {
                    "Draw with the pen, then rest your hand on the screen with the pen " +
                        "hovering. Red dots are leaks — zero is the pass."
                }
            )
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    1.dp,
                    if (stats.leaks > 0) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 6.dp),
            ) {
                AndroidView(
                    factory = { context ->
                        DrawPad(context).also { view ->
                            view.penInRange = { HoverService.penInRange }
                            view.onStats = { stats = it }
                            pad = view
                        }
                    },
                    update = { view ->
                        view.canvasColor = canvasColor
                        view.penColor = penColor
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                FilledTonalButton(onClick = { pad?.clear() }) { Text("Clear pad") }
            }
        }
    }
}

/**
 * The drawing surface: pen strokes in the text colour and with pressure as thickness,
 * finger touches as red dots.
 */
class DrawPad(context: Context) : View(context) {

    private class Stroke(val path: Path, val width: Float)

    private val penStrokes = mutableListOf<Stroke>()
    private val fingerDots = mutableListOf<Path>()
    private var current: Path? = null
    private var currentWidth = 3f

    private val penPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }

    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(170, 255, 82, 82)
    }

    var canvasColor: Int = Color.BLACK
        set(value) {
            field = value
            invalidate()
        }

    var penColor: Int = Color.WHITE
        set(value) {
            field = value
            penPaint.color = value
            invalidate()
        }

    /** Reads the service's hover state; no polling lag on a leak. */
    var penInRange: () -> Boolean = { false }

    var onStats: ((DrawStats) -> Unit)? = null

    private var counted = DrawStats()

    fun clear() {
        penStrokes.clear()
        fingerDots.clear()
        current = null
        counted = DrawStats()
        onStats?.invoke(counted)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val tool = event.getToolType(0)
        val stylus = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (stylus) {
                    currentWidth = 1.5f + event.pressure.coerceIn(0f, 1f) * 7f
                    current = Path().apply { moveTo(event.x, event.y) }
                    val pressure = event.pressure.coerceIn(0f, 1f)
                    counted = counted.copy(
                        pen = counted.pen + 1,
                        pressure = pressure,
                        peakPressure = maxOf(counted.peakPressure, pressure),
                        tilt = event.orientation * 180f / Math.PI.toFloat(),
                    )
                } else {
                    fingerDown(event.x, event.y)
                }
                report()
            }

            MotionEvent.ACTION_POINTER_DOWN -> fingerDown(event.x, event.y)

            MotionEvent.ACTION_MOVE -> {
                val path = current
                if (stylus && path != null) {
                    for (i in 0 until event.historySize) {
                        path.lineTo(event.getHistoricalX(0, i), event.getHistoricalY(0, i))
                    }
                    path.lineTo(event.x, event.y)
                    val pressure = event.pressure.coerceIn(0f, 1f)
                    counted = counted.copy(
                        pressure = pressure,
                        peakPressure = maxOf(counted.peakPressure, pressure),
                        tilt = event.orientation * 180f / Math.PI.toFloat(),
                    )
                    report()
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                current?.let { penStrokes += Stroke(it, currentWidth) }
                current = null
                invalidate()
            }
        }
        return true
    }

    private fun fingerDown(x: Float, y: Float) {
        val leaked = penInRange()
        fingerDots += Path().apply { addCircle(x, y, 9f, Path.Direction.CW) }
        counted = counted.copy(
            fingers = counted.fingers + 1,
            leaks = counted.leaks + if (leaked) 1 else 0,
        )
        invalidate()
        report()
    }

    private fun report() {
        onStats?.invoke(counted)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(canvasColor)
        fingerDots.forEach { canvas.drawPath(it, fingerPaint) }
        penStrokes.forEach { stroke ->
            penPaint.strokeWidth = stroke.width
            canvas.drawPath(stroke.path, penPaint)
        }
        current?.let { path ->
            penPaint.strokeWidth = currentWidth
            canvas.drawPath(path, penPaint)
        }
    }
}
