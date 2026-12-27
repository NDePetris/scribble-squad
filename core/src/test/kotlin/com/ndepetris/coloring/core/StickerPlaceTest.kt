package com.ndepetris.coloring.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals

class StickerPlaceTest {
    private val place = StickerPlace(500f, 500f, 200f)

    private fun StickerPlace.pull(fromX: Float, fromY: Float, toX: Float, toY: Float) = pulled(fromX, fromY, toX, toY, least = 10f)

    /** From a corner around the middle by so many degrees. */
    private fun StickerPlace.turn(degrees: Float): StickerPlace {
        val turn = degrees * Math.PI.toFloat() / 180
        return pull(x + 100, y, x + 100 * cos(turn), y + 100 * sin(turn))
    }

    @Test
    fun `the corner follows the finger`() {
        val bigger = place.pull(610f, 610f, 660f, 660f)
        assertEquals(300f, bigger.width, 0.01f)
        assertEquals(0f, bigger.angle)
        assertEquals(500f to 500f, bigger.x to bigger.y)
        assertEquals(120f, place.pull(610f, 610f, 570f, 570f).width, 0.01f)
        assertEquals(place, place.pull(610f, 610f, 610f, 610f))
    }

    @Test
    fun `the width stays between the limits`() {
        assertEquals(StickerPlace.SMALLEST, place.pull(610f, 610f, 501f, 501f).width)
        assertEquals(StickerPlace.LARGEST, place.pull(610f, 610f, 5000f, 5000f).width)
    }

    @Test
    fun `it turns around its middle and snaps upright`() {
        assertEquals(30f, place.turn(30f).angle, 0.01f)
        assertEquals(200f, place.turn(30f).width, 0.01f)
        assertEquals(0f, place.turn(4f).angle)
        assertEquals(6f, place.turn(6f).angle, 0.01f)
        assertEquals(0f, place.copy(angle = 40f).turn(-37f).angle)
        assertEquals(-150f, place.copy(angle = 170f).turn(40f).angle, 0.01f)
        assertEquals(0f, place.pull(610f, 500f, 500f, 505f).angle, "too close to the middle to have a direction")
    }

    @Test
    fun `every direction has one number`() {
        for ((angle, expected) in listOf(0f to 0f, 180f to -180f, -180f to -180f, 190f to -170f, -190f to 170f, 725f to 5f, -725f to -5f)) {
            assertEquals(expected, StickerPlace.normal(angle))
        }
        assertEquals(100 * sqrt(2f), place.reach, 0.01f)
    }
}
