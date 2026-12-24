package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DrawingSpeedTest {
    private val speed = DrawingSpeed()
    private val ms = 1_000_000L

    /** A frame that starts at [at], has the canvas drawn 3 ms later, and hands over to the screen after 5 ms. */
    private fun frame(at: Long, total: Long, draws: Boolean = true, reported: Boolean = true) {
        if (draws) speed.drew((at + 3) * ms)
        if (reported) speed.report(at * ms, (at + 5) * ms, total * ms)
    }

    @Test
    fun `33 ms is too slow, and just under is not`() {
        speed.drew(1)
        speed.report(0, 2, 33 * ms - 1)
        speed.drew(101)
        speed.report(100, 102, 33 * ms)
        assertEquals(50.0, speed.percentOnTime)
        assertEquals(33 * ms, speed.slowest)
    }

    @Test
    fun `frames without new paint don't count`() {
        frame(0, 10)
        frame(16, 500, draws = false)
        frame(32, 10)
        assertEquals(2, speed.frames)
        assertEquals(100.0, speed.percentOnTime)
        assertEquals(10 * ms, speed.slowest)
    }

    @Test
    fun `a slow frame isn't mixed up with the next one, which starts before it is shown`() {
        speed.drew(3 * ms)
        speed.drew(19 * ms)
        speed.report(0, 5 * ms, 40 * ms)
        speed.report(16 * ms, 21 * ms, 10 * ms)
        assertEquals(2, speed.frames)
        assertEquals(50.0, speed.percentOnTime)
        assertEquals(0, speed.lost)
    }

    @Test
    fun `a lost report counts as slow, once`() {
        frame(0, 10)
        frame(16, 10, reported = false)
        frame(32, 10)
        frame(48, 10)
        assertEquals(1, speed.lost)
        assertEquals(4, speed.frames)
        assertEquals(75.0, speed.percentOnTime)
    }

    @Test
    fun `the last frames count even when their reports come after drawing stops, and then nothing changes`() {
        speed.drew(3 * ms)
        speed.drew(19 * ms)
        assertEquals(0, speed.frames)
        speed.report(0, 5 * ms, 10 * ms)
        speed.settle()
        assertEquals(2, speed.frames)
        assertEquals(1, speed.lost)
        speed.report(16 * ms, 21 * ms, 10 * ms)
        frame(500, 900, draws = false)
        speed.settle()
        assertEquals(2, speed.frames)
        assertEquals(50.0, speed.percentOnTime)
    }

    @Test
    fun `just under 95 percent is not rounded up`() {
        for (i in 0 until 10_000L) frame(i * 16, if (i < 9_499) 10 else 40)
        assertEquals(94.9, speed.percentOnTime)
    }

    @Test
    fun `restarting forgets frames still waiting for a report`() {
        speed.drew(3 * ms)
        speed.reset()
        speed.report(0, 5 * ms, 10 * ms)
        speed.settle()
        assertEquals(0, speed.frames)
    }

    @Test
    fun `a fill is timed from the finger lifting and isn't a drawing frame`() {
        speed.drew(103 * ms, filledAt = 40 * ms)
        speed.report(100 * ms, 105 * ms, 20 * ms)
        frame(200, 10)
        assertEquals(80 * ms, speed.slowestFill)
        assertEquals(1, speed.frames)
        assertEquals(100.0, speed.percentOnTime)
    }
}
