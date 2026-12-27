package com.ndepetris.coloring.core

/** For every pixel, how far the nearest marked pixel is, squared. If nothing is marked, every distance is [FAR]. */
internal inline fun distanceToMarked(width: Int, height: Int, marked: (Int) -> Boolean): IntArray =
    markedInColumn(width, height, marked).also { alongRows(width, height, it, isDistance = true) }

/** For every pixel, which marked pixel is nearest. If nothing is marked, every index is -1. */
internal inline fun nearestMarked(width: Int, height: Int, marked: (Int) -> Boolean): IntArray =
    markedInColumn(width, height, marked).also { alongRows(width, height, it, isDistance = false) }

/** The row of the nearest marked pixel in the same column, or -1. */
internal inline fun markedInColumn(width: Int, height: Int, marked: (Int) -> Boolean): IntArray {
    val rowOf = IntArray(width * height) { if (marked(it)) it / width else -1 }
    for (x in 0 until width) {
        var last = -1
        for (y in 0 until height) {
            if (rowOf[y * width + x] == y) last = y
            rowOf[y * width + x] = last
        }
        last = -1
        for (y in height - 1 downTo 0) {
            val above = rowOf[y * width + x]
            if (above == y) last = y
            if (last >= 0 && (above < 0 || last - y < y - above)) rowOf[y * width + x] = last
        }
    }
    return rowOf
}

/**
 * Exact straight-line distances take two passes: down each column, which [markedInColumn] has done, then along each
 * row. The closest column is found by keeping the lower edge of a set of parabolas. The result takes the place of
 * [rowOf], because a page has room for few numbers per pixel on a tablet.
 */
internal fun alongRows(width: Int, height: Int, rowOf: IntArray, isDistance: Boolean) {
    val rows = IntArray(width)
    val centers = IntArray(width)
    val starts = DoubleArray(width + 1)
    val drop = IntArray(width)
    for (y in 0 until height) {
        rowOf.copyInto(rows, 0, y * width, (y + 1) * width)
        var count = 0
        for (x in 0 until width) {
            val row = rows[x]
            if (row < 0) continue
            drop[x] = (row - y) * (row - y)
            var from = Double.NEGATIVE_INFINITY
            while (count > 0) {
                val c = centers[count - 1]
                from = (drop[x] + x.toDouble() * x - drop[c] - c.toDouble() * c) / (2.0 * (x - c))
                if (from > starts[count - 1]) break
                count--
                from = Double.NEGATIVE_INFINITY
            }
            centers[count] = x
            starts[count] = from
            count++
        }
        if (count == 0) {
            rowOf.fill(if (isDistance) FAR else -1, y * width, (y + 1) * width)
            continue
        }
        var k = 0
        for (x in 0 until width) {
            while (k + 1 < count && starts[k + 1] < x) k++
            val c = centers[k]
            rowOf[y * width + x] = if (isDistance) (x - c) * (x - c) + drop[c] else rows[c] * width + c
        }
    }
}

internal const val FAR = Int.MAX_VALUE

/** Areas of touching pixels, numbered from 1 in the order of their first pixels. 0 means the pixel isn't part of any. */
internal class Areas(val labels: IntArray, val sizes: IntArray) {
    val count get() = sizes.size - 1
}

/** Finds the areas of [inside] pixels. Corners only count as touching if [corners] is true. */
internal inline fun findAreas(width: Int, height: Int, corners: Boolean, inside: (Int) -> Boolean): Areas {
    // First, every pixel points to an earlier one of its area, or to itself. The first pixel of an area is its root.
    val labels = IntArray(width * height)
    for (i in labels.indices) {
        if (!inside(i)) {
            labels[i] = -1
            continue
        }
        labels[i] = i
        val x = i % width
        if (x > 0) join(labels, i, i - 1)
        if (i >= width) {
            join(labels, i, i - width)
            if (corners && x > 0) join(labels, i, i - width - 1)
            if (corners && x < width - 1) join(labels, i, i - width + 1)
        }
    }
    return number(labels)
}

internal fun join(labels: IntArray, i: Int, neighbor: Int) {
    if (labels[neighbor] < 0) return
    val a = root(labels, i)
    val b = root(labels, neighbor)
    if (a < b) labels[b] = a else labels[a] = b
}

private fun root(labels: IntArray, start: Int): Int {
    var i = start
    while (labels[i] != i) {
        labels[i] = labels[labels[i]] // Shortens the way for the next time.
        i = labels[i]
    }
    return i
}

/** Replaces the pointers by numbers. A pixel points to an earlier one, which already has its number. */
internal fun number(labels: IntArray): Areas {
    var sizes = IntArray(1024)
    var count = 0
    for (i in labels.indices) {
        val to = labels[i]
        val label = when (to) {
            -1 -> 0
            i -> ++count
            else -> labels[to]
        }
        labels[i] = label
        if (label == 0) continue
        if (label == sizes.size) sizes = sizes.copyOf(2 * label)
        sizes[label]++
    }
    return Areas(labels, sizes.copyOf(count + 1))
}

/** Spreads the numbers in [labels] outward one pixel at a time, only through [open] pixels that have none. */
internal inline fun spread(width: Int, height: Int, labels: IntArray, open: (Int) -> Boolean) {
    // Pixels that get a number are marked with a minus until the end. So the first round can tell which had one before,
    // and only the edge of what spreads has to wait in line.
    val line = Line()
    var start = 0
    while (true) {
        while (start < labels.size && labels[start] <= 0) start++
        val from = if (start < labels.size) start++ else line.next()
        if (from < 0) break
        val number = if (labels[from] > 0) -labels[from] else labels[from]
        val x = from % width
        for (side in 0 until 4) {
            val to = when (side) {
                0 -> if (x > 0) from - 1 else -1
                1 -> if (x < width - 1) from + 1 else -1
                2 -> from - width
                else -> if (from < width * (height - 1)) from + width else -1
            }
            if (to >= 0 && labels[to] == 0 && open(to)) {
                labels[to] = number
                line.add(to)
            }
        }
    }
    for (i in labels.indices) if (labels[i] < 0) labels[i] = -labels[i]
}

/** Pixels that wait for their turn. It grows only as far as the most that wait at once. */
internal class Line {
    private var waiting = IntArray(4096)
    private var first = 0
    private var count = 0

    fun add(pixel: Int) {
        if (count == waiting.size) {
            val longer = IntArray(2 * count)
            for (i in 0 until count) longer[i] = waiting[(first + i) % count]
            waiting = longer
            first = 0
        }
        waiting[(first + count++) % waiting.size] = pixel
    }

    /** The one that has waited longest, or -1. */
    fun next(): Int {
        if (count == 0) return -1
        val pixel = waiting[first]
        first = (first + 1) % waiting.size
        count--
        return pixel
    }
}
