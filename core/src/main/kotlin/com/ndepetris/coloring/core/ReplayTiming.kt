package com.ndepetris.coloring.core

/**
 * When each step of a replay is on the screen. Strokes keep their own rhythm, pauses are gone, and everything together
 * is as much faster or slower as it takes to last 3 to 30 seconds. [durations] has 0 for a fill or sticker.
 *
 * This is only about showing. The brushes always get the times that the child's finger took.
 */
class ReplayTiming(durations: List<Int>) {
    /** When each step is done, in the child's time. */
    private val ends = LongArray(durations.size)

    init {
        var end = 0L
        for ((i, duration) in durations.withIndex()) {
            end += duration.coerceIn(SHORTEST_STEP_MS, LONGEST_STEP_MS)
            ends[i] = end
        }
    }

    private val natural = ends.lastOrNull() ?: 0L
    private val lengths = durations

    /** How long the replay takes, in milliseconds. */
    val length: Long = natural.coerceIn(SHORTEST_MS, LONGEST_MS)

    /** How many steps are done after [time] milliseconds of replay. */
    fun done(time: Long): Int {
        val now = childTime(time)
        val i = ends.binarySearch(now)
        return if (i >= 0) i + 1 else -i - 1
    }

    /** How much of the step after those is done, in milliseconds since its stroke began. */
    fun within(time: Long): Int {
        val step = done(time)
        if (step == ends.size) return 0
        val start = if (step == 0) 0 else ends[step - 1]
        // A very long or short stroke is drawn faster or slower than the rest.
        return ((childTime(time) - start) * lengths[step] / (ends[step] - start)).toInt()
    }

    private fun childTime(time: Long) = if (time >= length) natural else time * natural / length

    companion object {
        const val SHORTEST_MS = 3_000L
        const val LONGEST_MS = 30_000L

        /** A dot or a fill must be seen too. */
        const val SHORTEST_STEP_MS = 300
        const val LONGEST_STEP_MS = 60_000
    }
}
