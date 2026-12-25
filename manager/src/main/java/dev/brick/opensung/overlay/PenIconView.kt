package dev.brick.opensung.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * The hover icon: a very translucent disc with a pen nib on it, drawn rather than
 * loaded from a drawable so it stays crisp at any density and has no assets.
 *
 * Samsung's floating icon is a saturated black/white pencil that is always on
 * screen. This one only exists while the pen is hovering, so it is deliberately
 * faint: at rest it should read as a hint, not as furniture.
 */
class PenIconView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(72, 32, 32, 36) // ~28 % black
        style = Paint.Style.FILL
    }
    private val nibPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val nib = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f - 2f * density

        canvas.drawCircle(cx, cy, radius, discPaint)

        // a nib: a slim triangle over a short barrel
        val half = radius * 0.30f
        val tipY = cy + radius * 0.46f
        val shoulderY = cy - radius * 0.10f
        val topY = cy - radius * 0.52f

        nib.reset()
        nib.moveTo(cx, tipY)
        nib.lineTo(cx - half, shoulderY)
        nib.lineTo(cx + half, shoulderY)
        nib.close()
        canvas.drawPath(nib, nibPaint)

        canvas.drawLine(cx, topY, cx, shoulderY, bodyPaint)
    }
}
