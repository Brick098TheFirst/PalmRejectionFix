package dev.brick.opensung.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * The hover pointer window.
 *
 * One full-screen, not-touchable window that draws the cursor bitmap wherever the
 * pen is. A single window that only invalidates is far cheaper than moving a small
 * window with updateViewLayout sixty times a second, and FLAG_NOT_TOUCHABLE means
 * it cannot steal a touch no matter what is under it.
 */
class PointerLayer(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: PointerView? = null
    private var params: WindowManager.LayoutParams? = null

    val visible: Boolean get() = view != null

    fun setBitmap(bitmap: Bitmap?) {
        view?.cursor = bitmap
    }

    fun show(bitmap: Bitmap?) {
        if (view != null) {
            setBitmap(bitmap)
            return
        }
        val pointer = PointerView(context).apply { cursor = bitmap }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        this.view = pointer
        this.params = params
        try {
            windowManager.addView(pointer, params)
        } catch (t: Throwable) {
            view = null
            this.params = null
        }
    }

    fun hide() {
        val pointer = view ?: return
        try {
            windowManager.removeViewImmediate(pointer)
        } catch (t: Throwable) {
        }
        view = null
        params = null
    }

    fun destroy() = hide()

    fun move(x: Int, y: Int, inRange: Boolean) {
        view?.move(x, y, inRange)
    }

    /** Normalised 0..10000 pen position, straight from the daemon's stream. */
    private class PointerView(context: Context) : View(context) {

        var cursor: Bitmap? = null
            set(value) {
                field = value
                invalidate()
            }

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private var unitX = -1
        private var unitY = -1
        private var inRange = false

        fun move(x: Int, y: Int, near: Boolean) {
            unitX = x
            unitY = y
            inRange = near
            invalidate()
        }

        fun clear() {
            inRange = false
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val bitmap = cursor ?: return
            if (!inRange || unitX < 0 || unitY < 0) return
            val x = unitX / 10000f * width
            val y = unitY / 10000f * height
            canvas.drawBitmap(bitmap, x - bitmap.width / 2f, y - bitmap.height / 2f, paint)
        }

        /* the window is not touchable; this is only here so the view is never a
         * surprise to the system if that ever changes */
        override fun onTouchEvent(event: MotionEvent?): Boolean = false
    }
}
