package dev.brick.opensung.capture

/**
 * Tiny hand-off between the background recogniser thread and the main thread for
 * generated Math Solver ink and transient messages. Keeping it separate from the
 * canvas lets the values survive a configuration change while a solve is in flight.
 */
internal object MathSolverState {
    @Volatile
    var pendingGenerated: List<CaptureCanvasView.Mark>? = null

    @Volatile
    var pendingMessage: String? = null

    /** Page rects of equations already solved; a second pen-down overlapping one of
     *  them (e.g. the user tapping the blue answer) must not re-trigger the solver. */
    val solvedRects: MutableList<android.graphics.RectF> = ArrayList()
}
