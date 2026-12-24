package com.ndepetris.coloring.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokePathTest {
    private val points = mutableListOf<Pair<Float, Float>>()

    private fun draw(spacing: Float, vararg finger: Pair<Float, Float>) {
        points.clear()
        val path = StrokePath(spacing) { x, y -> points += x to y }
        path.start(finger[0].first, finger[0].second)
        for ((x, y) in finger.drop(1)) path.moveTo(x, y)
        path.finish()
    }

    @Test
    fun `a tap makes one point`() {
        draw(4f, 10f to 20f)
        assertEquals(listOf(10f to 20f), points)
        draw(4f, 10f to 20f, 10f to 20f)
        assertEquals(listOf(10f to 20f), points)
    }

    @Test
    fun `points are evenly spaced however the finger is reported`() {
        for (step in listOf(1, 5, 10, 50, 100)) {
            draw(4f, *(0..200 step step).map { it.toFloat() to 0f }.toTypedArray())
            assertEquals(51, points.size, "step $step")
            points.forEachIndexed { i, (x, y) ->
                assertEquals(i * 4f, x, 0.01f)
                assertEquals(0f, y)
            }
        }
    }

    @Test
    fun `a coarse circle comes out round and reaches its end`() {
        val finger = (0..24).map { (100 * cos(it * PI / 12)).toFloat() to (100 * sin(it * PI / 12)).toFloat() }
        draw(2f, *finger.toTypedArray())
        for ((x, y) in points) assertTrue(abs(hypot(x, y) - 100) < 2, "$x,$y is off the circle")
        for ((a, b) in points.zipWithNext()) assertEquals(2f, hypot(b.first - a.first, b.second - a.second), 0.1f)
        val (x, y) = points.last()
        assertTrue(hypot(x - 100, y) <= 2.1f, "ended at $x,$y")
    }

    @Test
    fun `a quick stroke with only a start and an end is a full line`() {
        draw(4f, 0f to 0f, 300f to 0f)
        assertEquals(76, points.size)
        assertEquals(300f, points.last().first, 0.01f)
    }
}
