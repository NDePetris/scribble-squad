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
    /** A frame waiting for its report, with when a child lifted the finger for each fill it shows for the first time. */
    private class Drawn(val time: Long, val stroke: Boolean, val fills: List<Long>)

    /** Fills that no frame has shown yet. */
    private val undrawnFills = ArrayList<Long>()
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

    /** Every fill a child made. Each ends up measured or lost, and until then it is waiting. */
    @get:Synchronized
    var fills = 0
        private set

    @get:Synchronized
    var measuredFills = 0
        private set

    /** Measured fills that took 200 ms or longer. */
    @get:Synchronized
    var slowFills = 0
        private set

    /** Fills that Android never reported on. Nobody knows how long they took, so they can't pass. */
    @get:Synchronized
    var lostFills = 0
        private set

    /** The longest wait from lifting the finger to seeing the fill, among the measured ones. */
    @get:Synchronized
    var slowestFill = 0L
        private set

    /** Rounded down to a tenth, so that 94.99 can't pass for 95. */
    @get:Synchronized
    val percentOnTime: Double
        get() = if (frames == 0) 0.0 else (onTime * 1000L / frames) / 10.0

    /** A child lifted the finger at [time] to fill. The next frame shows it. */
    @Synchronized
    fun filled(time: Long) {
        fills++
        undrawnFills += time
    }

    /** The canvas drew. [stroke] says if a stroke had changed. Frames with nothing new don't count. */
    @Synchronized
    fun drew(time: Long, stroke: Boolean = true) {
        if (!stroke && undrawnFills.isEmpty()) return
        unreported += Drawn(time, stroke, undrawnFills.toList())
        undrawnFills.clear()
    }

    /** Android's report. The app did its part of the frame between [start] and [drawn], and it took [total] to show. */
    @Synchronized
    fun report(start: Long, drawn: Long, total: Long) {
        while (unreported.isNotEmpty() && unreported.first().time < start) lose()
        if (unreported.isEmpty() || unreported.first().time > drawn) return // Not a drawing frame.
        val frame = unreported.removeFirst()
        for (filledAt in frame.fills) {
            val wait = start + total - filledAt
            measuredFills++
            if (wait >= SLOW_FILL) slowFills++
            slowestFill = maxOf(slowestFill, wait)
        }
        if (!frame.stroke) return // Fills have their own target.
        frames++
        if (total < SLOW) onTime++
        slowest = maxOf(slowest, total)
    }

    /** Call this once reports have had time to arrive after drawing stops. The numbers then stay put. */
    @Synchronized
    fun settle() {
        while (unreported.isNotEmpty()) lose()
        lostFills += undrawnFills.size
        undrawnFills.clear()
    }

    @Synchronized
    fun reset() {
        unreported.clear()
        undrawnFills.clear()
        fills = 0
        measuredFills = 0
        slowFills = 0
        lostFills = 0
        onTime = 0
        frames = 0
        lost = 0
        slowest = 0
        slowestFill = 0
    }

    private fun lose() {
        val frame = unreported.removeFirst()
        lostFills += frame.fills.size
        if (!frame.stroke) return
        frames++
        lost++
    }

    private companion object {
        const val SLOW = 33_000_000L
        const val SLOW_FILL = 200_000_000L
    }
}
