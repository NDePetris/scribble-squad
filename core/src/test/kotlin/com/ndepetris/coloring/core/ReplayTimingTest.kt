package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReplayTimingTest {
    @Test
    fun `replays last three to thirty seconds`() {
        assertEquals(3_000, ReplayTiming(listOf(0)).length)
        assertEquals(3_000, ReplayTiming(List(4) { 200 }).length)
        assertEquals(12_000, ReplayTiming(List(12) { 1_000 }).length)
        assertEquals(30_000, ReplayTiming(List(5_000) { 900 }).length)
        assertEquals(30_000, ReplayTiming(listOf(10_000_000)).length)
        assertEquals(3_000, ReplayTiming(emptyList()).length)
    }

    @Test
    fun `every step comes in order, and all are done at the end`() {
        for (durations in listOf(listOf(0), listOf(500, 0, 9, 90_000, 0), List(3_000) { it % 700 }, List(20) { 0 })) {
            val timing = ReplayTiming(durations)
            var last = 0L
            for (time in 0..timing.length) {
                val done = timing.done(time)
                val within = timing.within(time)
                if (done < durations.size) assertTrue(within in 0..durations[done])
                val position = done * 1_000_000L + within
                assertTrue(position >= last, "at $time")
                last = position
            }
            assertEquals(0, timing.done(0))
            assertEquals(durations.size, timing.done(timing.length))
            assertEquals(durations.size, timing.done(timing.length + 99))
        }
    }

    @Test
    fun `a stroke at its own speed is where the finger was`() {
        val timing = ReplayTiming(listOf(2_000, 4_000))
        assertEquals(0 to 1_500, timing.done(1_500) to timing.within(1_500))
        assertEquals(1 to 500, timing.done(2_500) to timing.within(2_500))
    }
}
