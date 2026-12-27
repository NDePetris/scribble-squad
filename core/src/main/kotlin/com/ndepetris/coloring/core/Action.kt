package com.ndepetris.coloring.core

import java.nio.ByteBuffer
import kotlin.math.abs

/** Something a child did to a picture. Colors, tools and patterns are numbers that the app gives a meaning. */
sealed class Action {
    /** Everything that went into a stroke, so that replaying it gives the same paint. */
    class Stroke(
        val tool: Int,
        /** Which look of the brushes it was drawn with. */
        val version: Int,
        val color: Int,
        val pattern: Int,
        val size: Int,
        val stayInside: Boolean,
        /** x and y by turns, in page pixels, exactly as the brush got them. */
        val points: FloatArray,
        /** Milliseconds since the stroke began. The paintbrush width depends on speed. */
        val times: IntArray,
    ) : Action() {
        init {
            require(times.size in 1..MOST_POINTS && points.size == times.size * 2) { "A stroke can't have ${times.size} points" }
        }
    }

    class Fill(val version: Int, val x: Float, val y: Float, val color: Int, val pattern: Int) : Action()

    /**
     * A sticker in one of the tool's sizes, upright, with its middle at a spot of the page. It lies above the paint, like
     * a [ShapedSticker]. Older pictures also have stamps like that.
     */
    class Sticker(val version: Int, val sticker: Int, val x: Float, val y: Float, val size: Int, val color: Int) : Action()

    /** One that a child has given another width or turned. */
    class ShapedSticker(val version: Int, val sticker: Int, val place: StickerPlace, val color: Int) : Action()

    /** A stamp that is a part of the paint, whatever its width and angle. */
    class Stamp(val version: Int, val sticker: Int, val place: StickerPlace, val color: Int) : Action()

    /** Takes back the stroke, fill or sticker with this number. */
    class Undo(val target: Int) : Action()

    class Redo(val target: Int) : Action()

    class LinesOnTop(val on: Boolean) : Action()

    companion object {
        /** More than seven minutes at 120 a second, without lifting the finger. */
        const val MOST_POINTS = 50_000

        /** A stroke with the most points, and room to spare. */
        internal const val MOST_BYTES = MOST_POINTS * 12 + 100

        /** Anything farther off the page can't be real, and would take forever to paint. */
        private const val FARTHEST = 100_000f

        internal fun write(number: Int, action: Action): ByteArray {
            val size = if (action is Stroke) 40 + action.times.size * 12 else 40
            val out = ByteBuffer.allocate(size).putInt(number)
            when (action) {
                is Stroke -> {
                    out.put(1).put(action.tool.toByte()).put(action.version.toByte()).putInt(action.color)
                    out.put(action.pattern.toByte()).put(action.size.toByte()).put(if (action.stayInside) 1 else 0)
                    out.putInt(action.times.size)
                    for (i in action.times.indices) {
                        out.putFloat(action.points[2 * i]).putFloat(action.points[2 * i + 1]).putInt(action.times[i])
                    }
                }
                is Fill -> out.put(2).put(action.version.toByte()).putFloat(action.x).putFloat(action.y).putInt(action.color).put(action.pattern.toByte())
                is Sticker -> {
                    out.put(6).put(action.version.toByte()).putInt(action.sticker).putFloat(action.x).putFloat(action.y)
                    out.put(action.size.toByte()).putInt(action.color)
                }
                is ShapedSticker -> out.put(7).put(action.version.toByte()).putInt(action.sticker).put(action.place).putInt(action.color)
                is Stamp -> out.put(8).put(action.version.toByte()).putInt(action.sticker).put(action.place).putInt(action.color)
                is Undo -> out.put(3).putInt(action.target)
                is Redo -> out.put(4).putInt(action.target)
                is LinesOnTop -> out.put(5).put(if (action.on) 1 else 0)
            }
            return out.array().copyOf(out.position())
        }

        /** Refuses anything [write] wouldn't have made. */
        internal fun read(bytes: ByteArray): Pair<Int, Action> = bytes.decode {
            val number = getInt()
            val action = when (val kind = get().toInt()) {
                1 -> {
                    val tool = get().toInt()
                    val version = get().toInt()
                    val color = getInt()
                    val pattern = get().toInt()
                    val size = get().toInt()
                    val inside = flag()
                    val count = getInt()
                    if (count !in 1..MOST_POINTS || count * 12 != remaining()) throw DamagedException("$count points don't fit")
                    val points = FloatArray(count * 2)
                    val times = IntArray(count)
                    for (i in 0 until count) {
                        points[2 * i] = place()
                        points[2 * i + 1] = place()
                        times[i] = getInt()
                    }
                    Stroke(tool, version, color, pattern, size, inside, points, times)
                }
                2 -> Fill(get().toInt(), place(), place(), getInt(), get().toInt())
                3 -> Undo(getInt())
                4 -> Redo(getInt())
                5 -> LinesOnTop(flag())
                6 -> Sticker(get().toInt(), getInt(), place(), place(), get().toInt(), getInt())
                7 -> ShapedSticker(get().toInt(), getInt(), stickerPlace(), getInt())
                8 -> Stamp(get().toInt(), getInt(), stickerPlace(), getInt())
                else -> throw DamagedException("Unknown action $kind")
            }
            number to action
        }

        private fun ByteBuffer.place(): Float =
            getFloat().also { if (!(abs(it) <= FARTHEST)) throw DamagedException("$it is no position") }

        private fun ByteBuffer.put(place: StickerPlace) = putFloat(place.x).putFloat(place.y).putFloat(place.width).putFloat(place.angle)
        private fun ByteBuffer.stickerPlace() = StickerPlace(place(), place(), width(), angle())

        private fun ByteBuffer.width(): Float =
            place().also { if (it <= 0) throw DamagedException("$it is no width") }

        private fun ByteBuffer.angle(): Float =
            getFloat().also { if (!(abs(it) <= 180)) throw DamagedException("$it is no angle") }

        private fun ByteBuffer.flag() = when (val value = get().toInt()) {
            0 -> false
            1 -> true
            else -> throw DamagedException("$value is neither yes nor no")
        }
    }
}

/** Which strokes, fills and stickers are on the page. Only the last one can be undone, as in the app. */
internal class Timeline(active: List<Int> = emptyList()) {
    private val active = ArrayList(active)
    private val undone = ArrayList<Int>()

    val lastActive get() = active.lastOrNull()
    val lastUndone get() = undone.lastOrNull()

    fun toList(): List<Int> = active.toList()

    /** Says whether the action is possible at this point. */
    fun add(number: Int, action: Action): Boolean {
        when (action) {
            is Action.Stroke, is Action.Fill, is Action.Sticker, is Action.ShapedSticker, is Action.Stamp -> {
                active += number
                undone.clear()
            }
            is Action.Undo -> {
                if (action.target != lastActive) return false
                undone += active.removeAt(active.size - 1)
            }
            is Action.Redo -> {
                if (action.target != lastUndone) return false
                active += undone.removeAt(undone.size - 1)
            }
            is Action.LinesOnTop -> Unit
        }
        return true
    }
}
