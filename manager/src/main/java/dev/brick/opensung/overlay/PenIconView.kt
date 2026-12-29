package dev.brick.opensung.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.PathInterpolator
import dev.brick.opensung.R
import dev.brick.opensung.core.ButtonTheme
import kotlin.math.roundToInt

/**
 * The floating pen button. Its finish comes from [ButtonTheme], so the same disc can
 * be a quiet dark nib, frosted glass, a neon ring, Samsung-blue One UI style, or one
 * of the other fifteen finishes. The glyph uses the theme's own contrast colour.
 */
class PenIconView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val haloSoft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    /** Size + theme the shader was built for; recreated only when either changes. */
    private var shaderKey = ""
    private var glow = 0f
    private var glowAnimator: ValueAnimator? = null

    var theme: ButtonTheme = ButtonTheme.CLASSIC
        set(value) {
            if (field == value) return
            field = value
            shaderKey = ""
            applyGlyphTint()
            invalidate()
        }

    /** Whether themes with a halo draw it while the menu is open. */
    var glowEnabled: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    private val pen = context.getDrawable(R.drawable.ic_pen)?.mutate()?.apply {
        setTint(theme.glyph.toInt())
    }

    init {
        applyGlyphTint()
    }

    private fun applyGlyphTint() {
        pen?.setTint(theme.glyph.toInt())
    }

    /** The menu opened or closed: brighten the ring and grow the halo. */
    fun setMenuOpen(open: Boolean) {
        val target = if (open) 1f else 0f
        if (glow == target) return
        glowAnimator?.cancel()
        glowAnimator = ValueAnimator.ofFloat(glow, target).apply {
            duration = if (open) 260L else 180L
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
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f - 2.2f * density
        if (radius <= 0f) return

        val t = theme
        val base = t.base.toInt()
        val edge = t.edge.toInt()
        val accent = t.accent.toInt()

        val key = "${width}x${height}:${t.key}"
        if (shaderKey != key) {
            shaderKey = key
            disc.shader = when (t) {
                ButtonTheme.CLASSIC, ButtonTheme.AMOLED, ButtonTheme.INK, ButtonTheme.PAPER,
                ButtonTheme.SILVER, ButtonTheme.GLASS -> RadialGradient(
                    cx,
                    cy - radius * 0.35f,
                    radius * 1.5f,
                    intArrayOf(
                        mix(base, edge, 0.55f),
                        base,
                        mix(base, Color.BLACK, 0.35f),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )

                else -> LinearGradient(
                    cx - radius,
                    cy - radius,
                    cx + radius,
                    cy + radius,
                    intArrayOf(mix(edge, Color.WHITE, 0.18f), base, mix(base, Color.BLACK, 0.4f)),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
        }
        canvas.drawCircle(cx, cy, radius, disc)

        // A subtle inner highlight gives every finish a physical, convex edge.
        val ringAlpha = (if (t.darkGlyph()) 90 else 150) + (105 * glow).roundToInt()
        ring.color = withAlpha(mix(accent, Color.WHITE, 0.25f), ringAlpha.coerceIn(0, 255))
        ring.strokeWidth = (1.1f + 0.9f * glow) * density
        canvas.drawCircle(cx, cy, radius - ring.strokeWidth / 2f, ring)

        if (glowEnabled && t.halo && glow > 0.01f) {
            halo.color = withAlpha(accent, (135 * glow).roundToInt().coerceIn(0, 255))
            halo.strokeWidth = 1.4f * density
            canvas.drawCircle(cx, cy, radius + 1.4f * density, halo)
            haloSoft.color = withAlpha(accent, (48 * glow).roundToInt().coerceIn(0, 255))
            haloSoft.strokeWidth = 3.2f * density
            canvas.drawCircle(cx, cy, radius + 3.6f * density, haloSoft)
        }

        val glyph = pen ?: return
        glyph.setAlpha(255)
        val side = (radius * 2f * (0.62f + 0.04f * glow)).toInt()
        val half = side / 2
        glyph.setBounds(
            (cx - half).roundToInt(),
            (cy - half).roundToInt(),
            (cx + half).roundToInt(),
            (cy + half).roundToInt(),
        )
        glyph.draw(canvas)
    }

    private fun ButtonTheme.darkGlyph(): Boolean {
        val g = glyph.toInt()
        return (Color.red(g) + Color.green(g) + Color.blue(g)) < 380
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        fun ch(x: Int, y: Int) = (x + (y - x) * f).roundToInt().coerceIn(0, 255)
        return Color.argb(
            ch(Color.alpha(a), Color.alpha(b)),
            ch(Color.red(a), Color.red(b)),
            ch(Color.green(a), Color.green(b)),
            ch(Color.blue(a), Color.blue(b)),
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyGlyphTint()
        pen?.setAlpha(255)
    }

    override fun onDetachedFromWindow() {
        glowAnimator?.cancel()
        glowAnimator = null
        super.onDetachedFromWindow()
    }
}
