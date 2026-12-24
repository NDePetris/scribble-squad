package com.ndepetris.coloring.core

/**
 * Measures the frames that put new paint on the screen, for the target in SPEC.md: 95% in under 33 ms.
 *
 * The canvas says when it drew a change to a stroke, and Android later reports how long each frame took.
 * The two are matched by time, so frames made for anything else don't count. Android can lose reports when
 * it is busy, which is when frames are slow, so a drawn frame that never gets a report counts as slow.
 *
 * All times are in nanoseconds on the clock of System.nanoTime. Drawing and reports use different threads.
 */
class DrawingSpeed {
    /** A frame waiting for its report. [filledAt] is when a child lifted the finger to fill, or 0 for a stroke. */
    private class Drawn(val time: Long, val filledAt: Long)

    private val unreported = ArrayDeque<Drawn>()

    private var onTime = 0

    /** Every frame that showed new paint, with or without a report. */
    @get:Synchronized
    var frames = 0
        private set

    /** Frames that Android never reported on. They count as slow. */
    @get:Synchronized
    var lost = 0
        private set

    @get:Synchronized
    var slowest = 0L
        private set

    /** The longest wait from lifting the finger to seeing the fill. The target is under 200 ms. */
    @get:Synchronized
    var slowestFill = 0L
        private set

    /** Rounded down to a tenth, so that 94.99 can't pass for 95. */
    @get:Synchronized
    val percentOnTime: Double
        get() = if (frames == 0) 0.0 else (onTime * 1000L / frames) / 10.0

    /** The canvas drew a change to a stroke, or a fill that a child asked for at [filledAt]. */
    @Synchronized
    fun drew(time: Long, filledAt: Long = 0) {
        unreported += Drawn(time, filledAt)
    }

    /** Android's report. The app did its part of the frame between [start] and [drawn], and it took [total] to show. */
    @Synchronized
    fun report(start: Long, drawn: Long, total: Long) {
        while (unreported.isNotEmpty() && unreported.first().time < start) lose()
        if (unreported.isEmpty() || unreported.first().time > drawn) return // Not a drawing frame.
        val filledAt = unreported.removeFirst().filledAt
        if (filledAt != 0L) { // Fills have their own target.
            slowestFill = maxOf(slowestFill, start + total - filledAt)
            return
        }
        frames++
        if (total < SLOW) onTime++
        slowest = maxOf(slowest, total)
    }

    /** Call this once reports have had time to arrive after drawing stops. The numbers then stay put. */
    @Synchronized
    fun settle() {
        while (unreported.isNotEmpty()) lose()
    }

    @Synchronized
    fun reset() {
        unreported.clear()
        onTime = 0
        frames = 0
        lost = 0
        slowest = 0
        slowestFill = 0
    }

    private fun lose() {
        if (unreported.removeFirst().filledAt != 0L) return
        frames++
        lost++
    }

    private companion object {
        const val SLOW = 33_000_000L
    }
}
