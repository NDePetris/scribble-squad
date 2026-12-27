package com.ndepetris.coloring.core

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32

/**
 * The section number of every pixel on a page, row by row. Every pixel has one, also those under the lines.
 * Numbers run from 1 to 65535. A 0 would be a pixel without a section, which means the map is damaged.
 */
class SectionMap(val width: Int, val height: Int, private val sections: ShortArray) {
    init {
        checkSize(width, height)
        require(sections.size == width * height) { "${sections.size} numbers don't fit a page of $width x $height" }
        val missing = sections.indexOf(0)
        require(missing == -1) { "Pixel ${missing % width}, ${missing / width} has no section" }
    }

    /** Changes if any pixel's section does. */
    val checksum: Int by lazy {
        val crc = CRC32()
        forEachRow { crc.update(it, 0, it.size) }
        crc.value.toInt()
    }

    /** Writes `sections.bin`. See [read]. */
    fun write(output: OutputStream) = forEachRow(output::write)

    private inline fun forEachRow(use: (ByteArray) -> Unit) {
        val row = ByteArray(width * 2)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val section = sections[y * width + x].toInt()
                row[2 * x] = section.toByte()
                row[2 * x + 1] = (section shr 8).toByte()
            }
            use(row)
        }
    }

    /** The section at a spot, or at the nearest pixel if the spot is off the page. */
    fun at(x: Float, y: Float): Int {
        val column = x.toInt().coerceIn(0, width - 1)
        val row = y.toInt().coerceIn(0, height - 1)
        return sections[row * width + column].toInt() and 0xFFFF
    }

    /**
     * Marks the pixels of [section] in a square of the page with 255 and the rest with 0.
     * Returns how many are marked. The part of a square that hangs off the page is never marked.
     */
    fun mask(section: Int, left: Int, top: Int, size: Int, mask: ByteArray): Int {
        mask.fill(0)
        val wanted = section.toShort()
        val columns = minOf(size, width - left)
        var count = 0
        for (y in 0 until minOf(size, height - top)) {
            val from = (top + y) * width + left
            for (x in 0 until columns) {
                if (sections[from + x] == wanted) {
                    mask[y * size + x] = -1
                    count++
                }
            }
        }
        return count
    }

    companion object {
        /** Also keeps width times height from overflowing. */
        private fun checkSize(width: Int, height: Int) {
            val sizes = 1..SheetProcessor.LONG_EDGE
            require(width in sizes && height in sizes) { "A page can't be $width x $height" }
        }

        /** Reads `sections.bin`: one 16-bit number per pixel, low byte first. */
        fun read(input: InputStream, width: Int, height: Int): SectionMap {
            checkSize(width, height)
            val row = ByteArray(width * 2)
            val sections = ShortArray(width * height)
            val data = DataInputStream(input)
            for (y in 0 until height) {
                try {
                    data.readFully(row)
                } catch (e: EOFException) {
                    throw IllegalArgumentException("The section file ends at row $y of $height", e)
                }
                for (x in 0 until width) {
                    sections[y * width + x] = ((row[2 * x].toInt() and 0xFF) or (row[2 * x + 1].toInt() shl 8)).toShort()
                }
            }
            require(data.read() == -1) { "The section file is too long for a page of $width x $height" }
            return SectionMap(width, height, sections)
        }
    }
}
