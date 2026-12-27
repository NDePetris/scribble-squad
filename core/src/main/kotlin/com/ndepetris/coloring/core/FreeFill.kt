package com.ndepetris.coloring.core

import java.util.Random
import java.util.zip.CRC32
import kotlin.math.abs

/** Pixels of a page that are on or off, 64 to a number, so that a whole page takes little time and memory. */
class PixelSet(val width: Int, val height: Int) {
    internal val perRow = (width + 63) / 64
    internal val bits = LongArray(perRow * height)

    /** The pixels of the last number in a row that are on the page. */
    internal val lastBits = if (width % 64 == 0) -1L else (1L shl width % 64) - 1

    operator fun get(x: Int, y: Int) = bits[y * perRow + (x shr 6)] ushr (x and 63) and 1L != 0L

    operator fun set(x: Int, y: Int, on: Boolean) {
        val at = y * perRow + (x shr 6)
        bits[at] = if (on) bits[at] or (1L shl (x and 63)) else bits[at] and (1L shl (x and 63)).inv()
    }

    /**
     * Puts 255 into [into] for each pixel of a square that is on, row by row, and 0 for the others. Returns how many are
     * on. The square starts at a multiple of 64.
     */
    fun mask(left: Int, top: Int, size: Int, into: ByteArray): Int {
        require(left % 64 == 0 && size % 64 == 0)
        into.fill(0)
        var count = 0
        for (y in top until minOf(top + size, height)) {
            for (i in left / 64 until minOf((left + size) / 64, perRow)) {
                val word = bits[y * perRow + i]
                val start = (y - top) * size + i * 64 - left
                if (word == -1L) into.fill(-1, start, start + 64) else if (word != 0L) for (x in 0 until 64) if (word ushr x and 1L != 0L) into[start + x] = -1
                count += java.lang.Long.bitCount(word)
            }
        }
        return count
    }

    /** Whether any pixel of such a square is on. */
    fun hasAny(left: Int, top: Int, size: Int): Boolean {
        for (y in top until minOf(top + size, height)) {
            for (i in left / 64 until minOf((left + size) / 64, perRow)) if (bits[y * perRow + i] != 0L) return true
        }
        return false
    }

    /** Every pixel that touches one of these joins them, also across a corner. */
    internal fun grow() = spread(0L) { a, b -> a or b }

    /** Every pixel that touches one that is off goes off, also across a corner. The edge of the page doesn't count. */
    internal fun shrink() = spread(-1L) { a, b -> a and b }

    private inline fun spread(beside: Long, join: (Long, Long) -> Long) {
        for (y in 0 until height) {
            var before = beside
            val start = y * perRow
            if (beside != 0L) bits[start + perRow - 1] = bits[start + perRow - 1] or lastBits.inv()
            for (i in start until start + perRow) {
                val here = bits[i]
                val after = if (i + 1 < start + perRow) bits[i + 1] else beside
                bits[i] = join(here, join(here shl 1 or (before ushr 63), here ushr 1 or (after shl 63)))
                before = here
            }
            bits[start + perRow - 1] = bits[start + perRow - 1] and lastBits
        }
        val above = LongArray(perRow)
        if (beside != 0L) above.fill(-1)
        for (y in 0 until height) {
            for (i in 0 until perRow) {
                val at = y * perRow + i
                val here = bits[at]
                val below = if (y + 1 < height) bits[at + perRow] else if (beside != 0L) -1L else 0L
                bits[at] = join(here, join(above[i], below))
                above[i] = here
            }
        }
    }

    internal fun keep(other: PixelSet) {
        for (i in bits.indices) bits[i] = bits[i] and other.bits[i]
    }

    internal fun add(other: PixelSet) {
        for (i in bits.indices) bits[i] = bits[i] or other.bits[i]
    }

    internal fun remove(other: PixelSet) {
        for (i in bits.indices) bits[i] = bits[i] and other.bits[i].inv()
    }

    internal fun copy() = PixelSet(width, height).also { bits.copyInto(it.bits) }

    internal inline fun forEach(use: (x: Int, y: Int) -> Unit) = forEach(0, 0, maxOf(perRow * 64, height), use)

    /** Only those in a square that starts at a multiple of 64. */
    internal inline fun forEach(left: Int, top: Int, size: Int, use: (x: Int, y: Int) -> Unit) {
        for (y in top until minOf(top + size, height)) for (i in left / 64 until minOf((left + size + 63) / 64, perRow)) {
            var word = bits[y * perRow + i]
            while (word != 0L) {
                use(i * 64 + java.lang.Long.numberOfTrailingZeros(word), y)
                word = word and word - 1
            }
        }
    }
}

/**
 * Finds what a fill colors on a page without printed lines: everything around the spot that has nearly the same color, up
 * to what the child has drawn. It looks at paint only, never at stickers. Small gaps in a line are closed.
 *
 * Saved pictures repeat their fills with this, so it must keep finding exactly the same pixels. [look] is checked on
 * every release.
 */
class FreeFill(private val width: Int, private val height: Int, private val paint: Paint) {
    /** The paint of a page, in squares of [TILE] pixels numbered row by row. */
    fun interface Paint {
        /** Puts a square's pixels into [into], or returns false if it is empty. They are red, green, blue and opacity from the lowest byte up, colors already multiplied by the opacity. */
        fun read(tile: Int, into: IntArray): Boolean
    }

    /** Where the new color replaces the paint. */
    val inside = PixelSet(width, height)

    /** The faint edges and grain of what is drawn around it. There the color goes under the paint, or pale spots would be left. */
    val under = PixelSet(width, height)

    /** Edges and grain that an earlier fill has already gone under, and the color it had. The new color takes its place there. */
    private class Tinted(val pixels: PixelSet, val color: Int)
    private val tinted = ArrayList<Tinted>()

    private val columns = (width + TILE - 1) / TILE
    private val tile = IntArray(TILE * TILE)

    /** How much of the color below each pixel hides. It is 0 where nothing can go under it. */
    private val solidity = ByteArray(width * height)

    private var likeColor = 0
    private var like: PixelSet? = null

    /** Those that aren't in a gap or a very narrow place. */
    private var roomy: PixelSet? = null

    /**
     * Adds what a fill at this spot colors. All spots see the page as it was before. A spot that already has exactly the
     * [newColor], in the same order as a pixel, stays as it is, so that a second tap isn't a step to undo.
     */
    fun add(x: Int, y: Int, newColor: Int) {
        if (inside[x, y]) return
        val color = colorAt(x, y)
        if (color == newColor) return
        if (like == null || likeColor != color) compare(color)
        val like = like!!
        val roomy = roomy!!
        val found = PixelSet(width, height)
        val start = nearestIn(roomy, x, y)
        if (start != null) {
            found[start.first, start.second] = true
            flood(found, roomy)
        } else {
            found[x, y] = true
            flood(found, like.copy().apply { remove(roomy.copy().regrow(like)) })
        }
        found.regrow(like)
        inside.add(found)
        if (isFilled(color)) {
            val edge = PixelSet(width, height)
            climb(found, edge, isAgain = true)
            for (other in tinted) edge.remove(other.pixels)
            tinted += Tinted(edge, color)
        } else {
            climb(found, under, isAgain = false)
        }
        under.remove(inside)
        for (other in tinted) {
            other.pixels.remove(inside)
            under.remove(other.pixels) // Each pixel changes once.
        }
    }

    /** Whether the fill changes this square of the page. */
    fun touches(tile: Int): Boolean {
        val left = tile % columns * TILE
        val top = tile / columns * TILE
        return inside.hasAny(left, top, TILE) || touchesEdges(left, top)
    }

    private fun touchesEdges(left: Int, top: Int) = under.hasAny(left, top, TILE) || tinted.any { it.pixels.hasAny(left, top, TILE) }

    /** Colors the edges in one square, whose pixels are in [pixels]. Returns false if it has none. [color] is solid, in the same order as a pixel. */
    fun paintEdges(tile: Int, pixels: IntArray, color: Int): Boolean {
        val left = tile % columns * TILE
        val top = tile / columns * TILE
        if (!touchesEdges(left, top)) return false
        fun paint(set: PixelSet, change: (Int) -> Int) = set.forEach(left, top, TILE) { x, y ->
            val at = (y - top) * TILE + x - left
            pixels[at] = change(pixels[at])
        }
        paint(under) { mix(it, 0, color, 255 - (it ushr 24)) }
        for (edge in tinted) paint(edge.pixels) { mix(it, edge.color, color, 255 - solidityOver(it, edge.color)) }
        return true
    }

    /** Puts one color in the place of another, which shows through this much. */
    private fun mix(pixel: Int, old: Int, new: Int, share: Int): Int {
        var mixed = TINTED shl 24
        for (part in 0..16 step 8) {
            val change = ((new ushr part and 255) - (old ushr part and 255)) * share
            mixed = mixed or (((pixel ushr part and 255) + (change + if (change < 0) -127 else 127) / 255).coerceIn(0, TINTED) shl part)
        }
        return mixed
    }

    /**
     * The least that must lie over [below] to make it look like this pixel, from 0 to 255. What a child drew there isn't
     * known anymore, but this is close, and taking the new color away again later gives the same.
     */
    private fun solidityOver(pixel: Int, below: Int): Int {
        var most = 0
        for (part in 0..16 step 8) {
            val here = pixel ushr part and 255
            val there = below ushr part and 255
            if (here != there) most = maxOf(most, if (here < there) (there - here) * 255 / there else (here - there) * 255 / (255 - there))
        }
        return most
    }

    private fun isFilled(color: Int) = color ushr 24 >= TINTED

    /** Takes back the room that closing the gaps took away. */
    private fun PixelSet.regrow(room: PixelSet) = apply {
        repeat(GAP) {
            grow()
            keep(room)
        }
    }

    private fun colorAt(x: Int, y: Int) = if (paint.read(y / TILE * columns + x / TILE, tile)) tile[y % TILE * TILE + x % TILE] else 0

    private fun compare(color: Int) {
        val like = PixelSet(width, height)
        val red = onPaper(color, 0)
        val green = onPaper(color, 8)
        val blue = onPaper(color, 16)
        val isFilled = isFilled(color)
        fun isLike(pixel: Int) = abs(onPaper(pixel, 0) - red) <= NEAR && abs(onPaper(pixel, 8) - green) <= NEAR && abs(onPaper(pixel, 16) - blue) <= NEAR
        val isEmptyLike = isLike(0)
        for (top in 0 until height step TILE) for (left in 0 until width step TILE) {
            val isPainted = paint.read(top / TILE * columns + left / TILE, tile)
            if (!isPainted && !isEmptyLike) continue
            val right = minOf(left + TILE, width)
            for (y in top until minOf(top + TILE, height)) {
                var last = 0 // Neighbors often have the same color.
                var isLastLike = isEmptyLike
                for (start in left until right step 64) {
                    var word = 0L
                    if (!isPainted) {
                        word = -1L
                    } else for (x in start until minOf(start + 64, right)) {
                        val pixel = tile[(y - top) * TILE + x - left]
                        if (pixel != last) {
                            last = pixel
                            isLastLike = isLike(pixel)
                        }
                        if (isLastLike) word = word or (1L shl (x and 63))
                        val alpha = pixel ushr 24
                        solidity[y * width + x] = when {
                            !isFilled -> if (alpha < TINTED) alpha else 0
                            alpha == TINTED -> solidityOver(pixel, color).coerceAtLeast(1)
                            else -> 0
                        }.toByte()
                    }
                    like.bits[y * like.perRow + (start shr 6)] = word
                }
                if (right == width) (y * like.perRow + like.perRow - 1).let { like.bits[it] = like.bits[it] and like.lastBits }
            }
        }
        likeColor = color
        this.like = like
        roomy = like.copy().apply { repeat(GAP) { shrink() } }
    }

    /** One part of a color as it looks on white paper. */
    private fun onPaper(pixel: Int, part: Int) = (pixel ushr part and 255) + 255 - (pixel ushr 24)

    /** The spot itself, or one close by if a finger landed right beside a line. */
    private fun nearestIn(set: PixelSet, x: Int, y: Int): Pair<Int, Int>? {
        for (reach in 0..GAP) {
            for (dy in -reach..reach) for (dx in -reach..reach) {
                if (maxOf(abs(dx), abs(dy)) != reach || x + dx !in 0 until width || y + dy !in 0 until height) continue
                if (set[x + dx, y + dy]) return x + dx to y + dy
            }
        }
        return null
    }

    /** Lets [found] flow through [room], up and down the page until nothing is new. */
    private fun flood(found: PixelSet, room: PixelSet) {
        val isNew = BooleanArray(height)
        val per = found.perRow
        for (y in 0 until height) if (flowAlong(found, room, y)) isNew[y] = true
        fun flowInto(y: Int, from: Int): Boolean {
            var any = false
            for (i in 0 until per) {
                val more = found.bits[from * per + i] and room.bits[y * per + i] and found.bits[y * per + i].inv()
                if (more != 0L) {
                    found.bits[y * per + i] = found.bits[y * per + i] or more
                    any = true
                }
            }
            if (any) flowAlong(found, room, y)
            return any
        }
        // A row passes on what is new in it once down and once up.
        val up = isNew.copyOf()
        val down = isNew.copyOf()
        do {
            var any = false
            for (y in 0 until height) if (down[y]) {
                down[y] = false
                if (y + 1 < height && flowInto(y + 1, y)) {
                    down[y + 1] = true
                    up[y + 1] = true
                }
            }
            for (y in height - 1 downTo 0) if (up[y]) {
                up[y] = false
                if (y > 0 && flowInto(y - 1, y)) {
                    down[y - 1] = true
                    up[y - 1] = true
                    any = true
                }
            }
        } while (any)
    }

    /** Fills each run of a row that already has a pixel. Returns whether the row has any. */
    private fun flowAlong(found: PixelSet, room: PixelSet, y: Int): Boolean {
        val start = y * found.perRow
        var any = false
        var carry = 0L
        for (i in start until start + found.perRow) {
            var on = found.bits[i] or (carry and room.bits[i])
            if (on != 0L) {
                var free = room.bits[i]
                var step = 1
                while (step < 64) {
                    on = on or (free and (on shl step))
                    free = free and (free shl step)
                    step *= 2
                }
                found.bits[i] = on
                any = true
            }
            carry = on ushr 63
        }
        if (!any) return false
        carry = 0
        for (i in start + found.perRow - 1 downTo start) {
            var on = found.bits[i] or (carry shl 63 and room.bits[i])
            if (on != 0L) {
                var free = room.bits[i]
                var step = 1
                while (step < 64) {
                    on = on or (free and (on ushr step))
                    free = free and (free ushr step)
                    step *= 2
                }
                found.bits[i] = on
            }
            carry = on and 1
        }
        return true
    }

    /**
     * From the edge of what was found into the paint around it: a short way through faint paint such as pencil grain, and
     * then on as long as the paint gets more solid. Coloring [isAgain], it also goes over even paint, because it only
     * enters edges that an earlier fill has colored.
     */
    private fun climb(found: PixelSet, into: PixelSet, isAgain: Boolean) {
        val edge = found.copy().apply {
            shrink()
            for (i in bits.indices) bits[i] = found.bits[i] and bits[i].inv()
        }
        var reached = IntArray(1024)
        var count = 0
        fun add(at: Int) {
            if (count == reached.size) reached = reached.copyOf(count * 2)
            reached[count++] = at
        }
        edge.forEach { x, y -> add(y * width + x) }
        fun spread(at: Int, canEnter: (from: Int, to: Int) -> Boolean) {
            val x = at % width
            val y = at / width
            for (side in 0 until 4) {
                val nextX = x + (if (side == 0) -1 else if (side == 1) 1 else 0)
                val nextY = y + (if (side == 2) -1 else if (side == 3) 1 else 0)
                if (nextX !in 0 until width || nextY !in 0 until height || into[nextX, nextY] || found[nextX, nextY]) continue
                val next = nextY * width + nextX
                if (!canEnter(solidity[at].toInt() and 255, solidity[next].toInt() and 255)) continue
                into[nextX, nextY] = true
                add(next)
            }
        }
        var next = 0
        repeat(GRAIN_REACH) {
            val end = count
            while (next < end) spread(reached[next++]) { _, to -> to in 1 until FAINT }
        }
        next = 0
        while (next < count) spread(reached[next++]) { from, to -> to > from || isAgain && to == from && to != 0 }
    }

    companion object {
        const val TILE = 256

        /** How far each part of a color may be from the color at the spot. */
        private const val NEAR = 24

        /** A gap up to twice this wide is closed, in pixels. */
        private const val GAP = 4

        /**
         * The opacity of edges that a color went under. Nobody can see that they aren't quite solid, but it tells the next
         * fill where they are, so that the old color doesn't stay there forever.
         */
        private const val TINTED = 254

        /** Paint below this is faint. The marker is a little more solid, and keeps its look. */
        private const val FAINT = 200

        /** How far the color goes under faint paint: across an ordinary pencil line, but not through a whole pencil drawing. */
        private const val GRAIN_REACH = 16

        /** Changes if a fill on a page with a bit of everything finds any other pixel. */
        fun look(): String {
            val size = 2 * TILE
            val page = IntArray(size * size) // Whole numbers only, so it is the same on every computer.
            val random = Random(5)
            for (y in 0 until size) for (x in 0 until size) {
                val fromMiddle = ((x - 200) * (x - 200) + (y - 200) * (y - 200)) / 200 // A ring with soft edges.
                val solid = (255 - abs(fromMiddle - 110) * 12).coerceIn(0, 255)
                val isGap = y in 196..203 && x < 200 || y in 190..210 && x > 200 && x < 330
                val grain = if (y in 420..450 || x in 420..440) random.nextInt(256) else 0
                val wash = if (x + y > 760) 205 else 0
                val alpha = maxOf(if (isGap) 0 else solid, grain, wash)
                page[y * size + x] = alpha shl 24 or (alpha * 40 / 255 shl 16) or (alpha * 90 / 255 shl 8) or alpha * 200 / 255
            }
            val crc = CRC32()
            fun add(number: Int) { for (part in 0 until 32 step 8) crc.update(number ushr part and 255) }
            // One after the other, so the later ones also color again.
            for ((spots, color) in listOf(listOf(200 to 200) to 0x3430E2, listOf(20 to 20, 490 to 20) to 0x3CD6A8, listOf(400 to 435) to 0, listOf(200 to 200) to 0xDE7A26, listOf(200 to 200) to 0xDE7A26, listOf(500 to 500, 430 to 100) to 0xC8AAFF)) {
                val solid = 255 shl 24 or color
                fun at(tile: Int, y: Int) = (tile / 2 * TILE + y) * size + tile % 2 * TILE
                fun read(tile: Int, into: IntArray) = true.also { for (y in 0 until TILE) page.copyInto(into, y * TILE, at(tile, y), at(tile, y) + TILE) }
                val fill = FreeFill(size, size, ::read).apply { spots.forEach { (x, y) -> add(x, y, solid) } }
                val pixels = IntArray(TILE * TILE)
                for (tile in 0 until 4) {
                    read(tile, pixels)
                    if (fill.paintEdges(tile, pixels, solid)) for (y in 0 until TILE) pixels.copyInto(page, at(tile, y), y * TILE, y * TILE + TILE)
                }
                fill.inside.forEach { x, y -> page[y * size + x] = solid }
                page.forEach(::add)
            }
            return "%08x".format(crc.value)
        }
    }
}
