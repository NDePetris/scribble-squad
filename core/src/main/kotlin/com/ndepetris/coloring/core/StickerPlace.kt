package com.ndepetris.coloring.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** Where a sticker lies: its middle and width in page pixels, and how far it is turned to the right, in degrees. */
data class StickerPlace(val x: Float, val y: Float, val width: Float, val angle: Float = 0f) {
    /** From the middle to a corner. */
    val reach get() = width * HALF_ROOT_2

    /**
     * What a finger does that took hold beside a corner and went on to another spot. Away from the middle makes the
     * sticker bigger, and around the middle turns it. Close to upright, it snaps. The [least] distance from the middle
     * is where the direction starts to count, because a tiny step there would be a big turn.
     */
    fun pulled(fromX: Float, fromY: Float, toX: Float, toY: Float, least: Float): StickerPlace {
        if (fromX == toX && fromY == toY) return this
        val from = hypot(fromX - x, fromY - y)
        val to = hypot(toX - x, toY - y)
        val width = ((reach + to - from) / HALF_ROOT_2).coerceIn(SMALLEST, LARGEST)
        if (from < least || to < least) return copy(width = width)
        val turn = atan2(toY - y, toX - x) - atan2(fromY - y, fromX - x)
        val angle = normal(angle + turn * 180 / PI.toFloat())
        return copy(width = width, angle = if (abs(angle) <= SNAP) 0f else angle)
    }

    companion object {
        /** Saved stickers keep these widths, so the limits may only ever get wider. */
        const val SMALLEST = 96f
        const val LARGEST = 768f
        private const val SNAP = 5f
        private val HALF_ROOT_2 = sqrt(0.5f)

        /** The same direction, from -180 up to 180 degrees. */
        fun normal(angle: Float): Float {
            val rest = angle % 360
            return if (rest >= 180) rest - 360 else if (rest < -180) rest + 360 else rest
        }
    }
}
