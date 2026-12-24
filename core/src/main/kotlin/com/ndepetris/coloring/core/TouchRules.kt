package com.ndepetris.coloring.core

import kotlin.math.hypot
import kotlin.math.max

/**
 * Decides what touches mean. One finger draws and two fingers zoom and move the page.
 * A second finger that lands later is a resting hand, so it is ignored, and so is a palm.
 */
class TouchRules(private val actions: Actions) {
    interface Actions {
        fun startStroke(x: Float, y: Float, time: Long)
        fun moveStroke(x: Float, y: Float, time: Long)
        fun finishStroke()
        fun cancelStroke()
        fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float)
    }

    private class Finger(val id: Int, var x: Float, var y: Float) {
        /** The newest position, not yet used to move the page. */
        var nextX = x
        var nextY = y
    }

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
                zooming += Finger(first.id, first.x, first.y)
                zooming += finger
            }
            zooming.isNotEmpty() -> if (zooming.size < 2) zooming += finger
            else -> {
                drawing = finger
                strokeStart = time
                actions.startStroke(x, y, time)
            }
        }
    }

    /** Where a finger is now. Call [sampleDone] once every finger of the same moment has been passed in. */
    fun move(id: Int, x: Float, y: Float, time: Long, palm: Boolean) {
        val finger = drawing
        if (finger?.id == id) {
            when {
                !palm -> if (x != finger.x || y != finger.y) actions.moveStroke(x, y, time)
                time - strokeStart <= SECOND_FINGER_MS -> cancel() // A palm lands small and then spreads.
                else -> { // Keep what the child drew, and ignore the palm from here on.
                    drawing = null
                    actions.finishStroke()
                }
            }
            finger.x = x
            finger.y = y
            return
        }
        val zoomer = zooming.find { it.id == id } ?: return
        if (palm) {
            zooming -= zoomer
        } else {
            zoomer.nextX = x
            zoomer.nextY = y
        }
    }

    /** Moves the page once for both fingers. One finger at a time would hit the zoom and edge limits halfway. */
    fun sampleDone() {
        if (zooming.size == 2 && zooming.any { it.nextX != it.x || it.nextY != it.y }) {
            val (a, b) = zooming
            val factor = apart(a.nextX, a.nextY, b.nextX, b.nextY) / apart(a.x, a.y, b.x, b.y)
            actions.pinch((a.x + b.x) / 2, (a.y + b.y) / 2, (a.nextX + b.nextX) / 2, (a.nextY + b.nextY) / 2, factor)
        }
        for (finger in zooming) {
            finger.x = finger.nextX
            finger.y = finger.nextY
        }
    }

    /** The finger may have moved since its last report, above all in a quick stroke, so the spot where it lifts counts. */
    fun up(id: Int, x: Float, y: Float, time: Long, palm: Boolean) {
        move(id, x, y, time, palm)
        sampleDone()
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

    /** The page is about to move or go away. What was drawn stays. */
    fun finish() {
        if (drawing != null) actions.finishStroke()
        drawing = null
        zooming.clear()
    }

    /** Fingers that nearly touch would make the zoom jump, so short distances all count the same. */
    private fun apart(x1: Float, y1: Float, x2: Float, y2: Float) = max(hypot(x1 - x2, y1 - y2), CLOSEST_FINGERS)

    companion object {
        const val SECOND_FINGER_MS = 150L
        private const val CLOSEST_FINGERS = 50f
    }
}
