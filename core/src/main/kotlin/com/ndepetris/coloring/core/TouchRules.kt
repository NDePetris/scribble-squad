package com.ndepetris.coloring.core

import kotlin.math.hypot
import kotlin.math.max

/**
 * Decides what touches mean. One finger draws and two fingers zoom and move the page.
 * A second finger that lands later is a resting hand, so it is ignored, and so is a palm.
 */
class TouchRules(private val actions: Actions) {
    interface Actions {
        fun startStroke(x: Float, y: Float)
        fun moveStroke(x: Float, y: Float)
        fun finishStroke()
        fun cancelStroke()
        fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float)
    }

    private class Finger(val id: Int, var x: Float, var y: Float)

    private var drawing: Finger? = null
    private var strokeStart = 0L

    /** The fingers of a zoom. After one lifts, the other waits here for a partner and doesn't draw. */
    private val zooming = mutableListOf<Finger>()

    fun down(id: Int, x: Float, y: Float, time: Long, palm: Boolean) {
        if (palm) return
        val finger = Finger(id, x, y)
        val first = drawing
        when {
            first != null -> if (time - strokeStart <= SECOND_FINGER_MS) {
                drawing = null
                actions.cancelStroke()
                zooming += first
                zooming += finger
            }
            zooming.isNotEmpty() -> if (zooming.size < 2) zooming += finger
            else -> {
                drawing = finger
                strokeStart = time
                actions.startStroke(x, y)
            }
        }
    }

    fun move(id: Int, x: Float, y: Float, time: Long, palm: Boolean) {
        val finger = drawing
        if (finger != null) {
            if (finger.id != id) return
            if (palm && time - strokeStart <= SECOND_FINGER_MS) { // A palm lands small and then spreads.
                cancel()
                return
            }
            finger.x = x
            finger.y = y
            actions.moveStroke(x, y)
            return
        }
        val moved = zooming.find { it.id == id } ?: return
        val other = zooming.find { it.id != id }
        val oldX = moved.x
        val oldY = moved.y
        moved.x = x
        moved.y = y
        if (other == null) return
        val factor = apart(x, y, other) / apart(oldX, oldY, other)
        actions.pinch((oldX + other.x) / 2, (oldY + other.y) / 2, (x + other.x) / 2, (y + other.y) / 2, factor)
    }

    fun up(id: Int) {
        if (drawing?.id == id) {
            drawing = null
            actions.finishStroke()
        }
        zooming.removeAll { it.id == id }
    }

    /** The system took the touch away, or it turned out to be a palm. */
    fun cancel() {
        if (drawing != null) actions.cancelStroke()
        drawing = null
        zooming.clear()
    }

    /** Fingers that nearly touch would make the zoom jump, so short distances all count the same. */
    private fun apart(x: Float, y: Float, other: Finger) = max(hypot(x - other.x, y - other.y), CLOSEST_FINGERS)

    companion object {
        const val SECOND_FINGER_MS = 150L
        private const val CLOSEST_FINGERS = 50f
    }
}
