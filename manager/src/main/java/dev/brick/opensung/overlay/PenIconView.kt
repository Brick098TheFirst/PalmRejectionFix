package dev.brick.opensung.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.PathInterpolator
import dev.brick.opensung.R
import kotlin.math.roundToInt

/**
 * The floating icon: the Opensung pen on a translucent, softly shaded disc.
 *
 * It is always on screen now (and hides ten seconds after the pen leaves), so it
 * has to look deliberate rather than ghostly: a dark disc with a hairline ring and a
 * white Material Symbols pen inside keeps the icon legible over both a light web page
 * and a dark one. While the menu is open the ring brightens with a small outer halo,
 * so the pen has a clear anchor point even when a ring of bubbles surrounds it.
 */
class PenIconView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(64, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }

    /** Size the disc shader was built for; recreated only when the view is resized. */
    private var shaderSize = ""
    private var glow = 0f
    private var glowAnimator: ValueAnimator? = null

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

    /** The menu opened or closed: brighten the ring and grow a subtle halo. */
    fun setMenuOpen(open: Boolean) {
        val target = if (open) 1f else 0f
        if (glow == target) return
        glowAnimator?.cancel()
        glowAnimator = ValueAnimator.ofFloat(glow, target).apply {
            duration = if (open) 240L else 180L
            interpolator = PathInterpolator(0.2f, 0f, 0.1f, 1f)
            addUpdateListener { anim ->
                glow = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f - 2f * density

        // a shaded top-lit disc reads as a physical button instead of a flat hole
        val key = "${width}x${height}"
        if (shaderSize != key) {
            shaderSize = key
            disc.shader = RadialGradient(
                cx,
                cy - radius * 0.35f,
                radius * 1.5f,
                intArrayOf(
                    Color.argb(235, 82, 82, 96),
                    Color.argb(205, 30, 30, 38),
                    Color.argb(185, 14, 14, 18),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, radius, disc)

        val ringAlpha = (64 + 112 * glow).roundToInt().coerceIn(0, 255)
        ring.color = Color.argb(ringAlpha, 255, 255, 255)
        ring.strokeWidth = (1f + 0.5f * glow) * density
        canvas.drawCircle(cx, cy, radius - ring.strokeWidth / 2f, ring)

        if (glow > 0.01f) {
            halo.color = Color.argb((110 * glow).roundToInt(), 255, 255, 255)
            canvas.drawCircle(cx, cy, radius + 0.8f * density, halo)
        }

        val glyph = pen ?: return
        glyph.setAlpha(255)
        val side = (radius * 2f * (0.62f + 0.03f * glow)).toInt()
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

    override fun onDetachedFromWindow() {
        glowAnimator?.cancel()
        glowAnimator = null
        super.onDetachedFromWindow()
    }
}
