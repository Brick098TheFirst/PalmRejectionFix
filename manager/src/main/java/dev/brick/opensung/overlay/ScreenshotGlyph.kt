package dev.brick.opensung.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** A small camera glyph for the screenshot slot, drawn instead of shipped as PNG. */
class ScreenshotGlyph(context: Context) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 235, 235, 240)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val lens = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 235, 235, 240)
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        val inset = 2f * density
        rect.set(
            b.left + inset,
            b.top + inset + b.height() * 0.12f,
            b.right - inset,
            b.bottom - inset
        )
        val bodyRadius = 3f * density
        canvas.drawRoundRect(rect, bodyRadius, bodyRadius, body)
        // the little viewfinder bump
        val bumpW = b.width() * 0.26f
        val bumpH = b.height() * 0.14f
        val bumpLeft = b.left + b.width() * 0.30f
        canvas.drawRect(bumpLeft, b.top + inset - bumpH, bumpLeft + bumpW, b.top + inset, body)
        val r = minOf(rect.width(), rect.height()) * 0.30f
        canvas.drawCircle(rect.centerX(), rect.centerY() + rect.height() * 0.04f, r, lens)
    }

    override fun setAlpha(alpha: Int) {
        body.alpha = alpha
        lens.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        body.colorFilter = colorFilter
        lens.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
