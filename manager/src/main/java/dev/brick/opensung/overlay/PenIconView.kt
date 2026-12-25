package dev.brick.opensung.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import dev.brick.opensung.R

/**
 * The floating icon: the Opensung pen on a translucent disc.
 *
 * It is always on screen now (and hides ten seconds after the pen leaves), so it
 * has to look deliberate rather than ghostly: a soft dark disc with a hairline
 * ring keeps the white pen legible over both a light web page and a dark one.
 */
class PenIconView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(104, 22, 22, 26)
        style = Paint.Style.FILL
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(46, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private val pen = context.getDrawable(R.drawable.ic_pen)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f - 2f * density

        canvas.drawCircle(cx, cy, radius, disc)
        canvas.drawCircle(cx, cy, radius - 0.5f * density, ring)

        val glyph = pen ?: return
        val side = (radius * 2f * 0.60f).toInt()
        val half = side / 2
        glyph.setBounds(
            (cx - half).toInt(),
            (cy - half).toInt(),
            (cx + half).toInt(),
            (cy + half).toInt()
        )
        glyph.draw(canvas)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pen?.setAlpha(255)
    }
}
