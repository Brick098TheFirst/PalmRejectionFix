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
 * has to look deliberate rather than ghostly: a dark disc with a hairline ring and a
 * white Material Symbols pen inside keeps the icon legible over both a light web page
 * and a dark one.
 */
class PenIconView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 26, 26, 30)
        style = Paint.Style.FILL
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(64, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    /**
     * The glyph is a Material Symbols vector with a black fill, and the disc under it
     * is a dark translucent circle: untinted, the pen is a black shape on a dark
     * surface, which on a dark page is not there at all - the "transparent icon". The
     * overlay sits over other apps, so white is the only fill that works over both a
     * white web page and a dark one.
     */
    private val pen = context.getDrawable(R.drawable.ic_pen)?.mutate()?.apply {
        setTint(Color.WHITE)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f - 2f * density

        canvas.drawCircle(cx, cy, radius, disc)
        canvas.drawCircle(cx, cy, radius - 0.5f * density, ring)

        val glyph = pen ?: return
        glyph.setAlpha(255)
        val side = (radius * 2f * 0.62f).toInt()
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
