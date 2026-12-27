package com.ndepetris.coloring.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Brightness from 0 (black) to 255 (white), row by row. One byte per pixel, because a tablet has little memory. */
class GrayImage(val width: Int, val height: Int, val pixels: ByteArray) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "bad image size $width x $height" }
    }

    /** The brightness of the pixel at [i], from 0 to 255. */
    operator fun get(i: Int): Int = pixels[i].toInt() and 255
    operator fun set(i: Int, gray: Int) {
        pixels[i] = gray.toByte()
    }

    fun crop(left: Int, top: Int, newWidth: Int, newHeight: Int): GrayImage {
        if (newWidth == width && newHeight == height) return this
        val out = ByteArray(newWidth * newHeight)
        for (y in 0 until newHeight) pixels.copyInto(out, y * newWidth, (top + y) * width + left, (top + y) * width + left + newWidth)
        return GrayImage(newWidth, newHeight, out)
    }

    fun rotate(degrees: Int): GrayImage = when (degrees) {
        90 -> remap(height, width) { x, y -> pixels[(height - 1 - x) * width + y] }
        180 -> remap(width, height) { x, y -> pixels[(height - 1 - y) * width + (width - 1 - x)] }
        270 -> remap(height, width) { x, y -> pixels[x * width + (width - 1 - y)] }
        else -> this
    }

    private inline fun remap(newWidth: Int, newHeight: Int, from: (x: Int, y: Int) -> Byte): GrayImage {
        val out = ByteArray(newWidth * newHeight)
        for (y in 0 until newHeight) for (x in 0 until newWidth) out[y * newWidth + x] = from(x, y)
        return GrayImage(newWidth, newHeight, out)
    }

    /** Scales so the longer side is [longEdge]. Averages when shrinking and blends smoothly when growing. */
    fun scaleToLongEdge(longEdge: Int): GrayImage {
        val scale = longEdge.toDouble() / max(width, height)
        val newWidth = max(1, (width * scale).roundToInt())
        val newHeight = max(1, (height * scale).roundToInt())
        if (newWidth == width && newHeight == height) return this
        val columns = weights(width, newWidth)
        val rows = weights(height, newHeight)
        // Only the rows that the next new row needs are held, each already at its new width.
        val held = rows.maxOf { it.values.size }
        val narrowed = Array(held) { FloatArray(newWidth) }
        var ready = 0
        val out = ByteArray(newWidth * newHeight)
        for (y in 0 until newHeight) {
            val r = rows[y]
            ready = max(ready, r.start)
            while (ready < r.start + r.values.size) narrow(ready, columns, narrowed[ready++ % held])
            for (x in 0 until newWidth) {
                var sum = 0f
                for (i in r.values.indices) sum += narrowed[(r.start + i) % held][x] * r.values[i]
                out[y * newWidth + x] = sum.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayImage(newWidth, newHeight, out)
    }

    private fun narrow(y: Int, columns: List<Weights>, to: FloatArray) {
        for (x in to.indices) {
            val c = columns[x]
            var sum = 0f
            for (i in c.values.indices) sum += this[y * width + c.start + i] * c.values[i]
            to[x] = sum
        }
    }

    private class Weights(val start: Int, val values: FloatArray)

    /** For each new pixel, which old pixels it covers and how much each one counts. */
    private fun weights(from: Int, to: Int): List<Weights> {
        val step = from.toDouble() / to
        val reach = max(1.0, step)
        return List(to) { i ->
            val center = (i + 0.5) * step - 0.5
            val start = max(0, ceil(center - reach).toInt())
            val end = min(from - 1, floor(center + reach).toInt())
            val raw = FloatArray(end - start + 1) { (1 - kotlin.math.abs(start + it - center) / reach).toFloat() }
            val total = raw.sum()
            if (total <= 0f) Weights(center.roundToInt().coerceIn(0, from - 1), floatArrayOf(1f))
            else Weights(start, FloatArray(raw.size) { raw[it] / total })
        }
    }

    companion object {
        /** Turns ARGB colors into brightness, with transparent areas shown on white paper. */
        fun fromArgb(width: Int, height: Int, argb: IntArray) = GrayImage(
            width,
            height,
            ByteArray(argb.size) {
                val c = argb[it]
                val alpha = c ushr 24
                val gray = (299 * (c shr 16 and 255) + 587 * (c shr 8 and 255) + 114 * (c and 255) + 500) / 1000
                ((gray * alpha + 255 * (255 - alpha) + 127) / 255).toByte()
            },
        )
    }
}
