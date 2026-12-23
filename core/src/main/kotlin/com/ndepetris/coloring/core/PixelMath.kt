package com.ndepetris.coloring.core

/** For every pixel, how far the nearest marked pixel is (squared) and which one it is. */
internal class Nearest(val squaredDistance: IntArray, val index: IntArray)

/**
 * Exact straight-line distances in two passes: down each column, then along each row, where the
 * closest column is found by keeping the lower edge of a set of parabolas.
 * If nothing is marked, every distance is [FAR] and every index is -1.
 */
internal fun nearestMarked(width: Int, height: Int, marked: (Int) -> Boolean): Nearest {
    val rowOf = IntArray(width * height) { -1 }
    for (x in 0 until width) {
        var last = -1
        for (y in 0 until height) {
            if (marked(y * width + x)) last = y
            rowOf[y * width + x] = last
        }
        last = -1
        for (y in height - 1 downTo 0) {
            if (marked(y * width + x)) last = y
            val above = rowOf[y * width + x]
            if (last >= 0 && (above < 0 || last - y < y - above)) rowOf[y * width + x] = last
        }
    }
    val distance = IntArray(width * height) { FAR }
    val index = IntArray(width * height) { -1 }
    val centers = IntArray(width)
    val starts = DoubleArray(width + 1)
    val drop = IntArray(width)
    for (y in 0 until height) {
        var count = 0
        for (x in 0 until width) {
            val row = rowOf[y * width + x]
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
        if (count == 0) continue
        var k = 0
        for (x in 0 until width) {
            while (k + 1 < count && starts[k + 1] < x) k++
            val c = centers[k]
            distance[y * width + x] = (x - c) * (x - c) + drop[c]
            index[y * width + x] = rowOf[y * width + c] * width + c
        }
    }
    return Nearest(distance, index)
}

internal const val FAR = Int.MAX_VALUE

/** Areas of touching pixels, numbered from 1. 0 means the pixel isn't part of any. */
internal class Areas(val labels: IntArray, val sizes: IntArray) {
    val count get() = sizes.size - 1
}

/** Finds the areas of [inside] pixels. Corners only count as touching if [corners] is true. */
internal fun findAreas(width: Int, height: Int, corners: Boolean, inside: (Int) -> Boolean): Areas {
    val labels = IntArray(width * height)
    val sizes = ArrayList<Int>().apply { add(0) }
    val queue = IntArray(width * height)
    for (start in labels.indices) {
        if (labels[start] != 0 || !inside(start)) continue
        val label = sizes.size
        labels[start] = label
        queue[0] = start
        var end = 1
        var next = 0
        while (next < end) {
            forEachNeighbor(queue[next++], width, height, corners) {
                if (labels[it] == 0 && inside(it)) {
                    labels[it] = label
                    queue[end++] = it
                }
            }
        }
        sizes.add(end)
    }
    return Areas(labels, sizes.toIntArray())
}

/** Spreads the numbers in [labels] outward one pixel at a time, only through [open] pixels that have none. */
internal fun spread(width: Int, height: Int, labels: IntArray, open: (Int) -> Boolean) {
    val queue = IntArray(labels.size)
    var end = 0
    for (i in labels.indices) if (labels[i] != 0) queue[end++] = i
    var next = 0
    while (next < end) {
        val from = queue[next++]
        forEachNeighbor(from, width, height, corners = false) {
            if (labels[it] == 0 && open(it)) {
                labels[it] = labels[from]
                queue[end++] = it
            }
        }
    }
}

private inline fun forEachNeighbor(i: Int, width: Int, height: Int, corners: Boolean, action: (Int) -> Unit) {
    val x = i % width
    val left = x > 0
    val right = x < width - 1
    val up = i >= width
    val down = i < width * (height - 1)
    if (left) action(i - 1)
    if (right) action(i + 1)
    if (up) action(i - width)
    if (down) action(i + width)
    if (corners) {
        if (up && left) action(i - width - 1)
        if (up && right) action(i - width + 1)
        if (down && left) action(i + width - 1)
        if (down && right) action(i + width + 1)
    }
}
