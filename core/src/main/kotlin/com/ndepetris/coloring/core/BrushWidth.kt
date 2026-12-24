package com.ndepetris.coloring.core

import kotlin.math.min

/** The paintbrush is wide when slow and thin when fast. Distances are in page pixels, so a replay looks the same. */
class BrushWidth(private val widest: Float) {
    private var speed = 0f
    private var width = widest * START

    /** The finger moved this far in this many milliseconds. */
    fun moved(distance: Float, time: Long) {
        if (time > 0) speed += (distance / time - speed) * NEW_SPEED_SHARE
    }

    /** The width at the next point of the stroke. It changes a little at a time, so the edge stays smooth. */
    fun next(): Float {
        val target = widest * (1 - (1 - THINNEST) * min(speed / FAST, 1f))
        width += (target - width) * WIDTH_STEP
        return width
    }

    companion object {
        const val THINNEST = 0.35f

        /** Page pixels per millisecond. A quick swipe crosses the page in about half a second. */
        private const val FAST = 3f
        private const val START = 0.8f
        private const val NEW_SPEED_SHARE = 0.4f
        private const val WIDTH_STEP = 0.12f
    }
}
