package com.ndepetris.coloring.core

import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Packs pixels small. Returns null if they don't get smaller. */
internal fun pack(pixels: ByteArray): ByteArray? {
    val deflater = Deflater(Deflater.BEST_SPEED)
    try {
        deflater.setInput(pixels)
        deflater.finish()
        val buffer = ByteArray(pixels.size)
        var count = 0
        while (!deflater.finished() && count < buffer.size) count += deflater.deflate(buffer, count, buffer.size - count)
        return if (deflater.finished() && count < buffer.size) buffer.copyOf(count) else null
    } finally {
        deflater.end()
    }
}

/** Fills [into] with what [pack] made smaller. Anything that doesn't fill it exactly is damaged. */
internal fun unpack(packed: ByteArray, into: ByteArray) {
    val inflater = Inflater()
    try {
        inflater.setInput(packed)
        var at = 0
        while (at < into.size) {
            val count = inflater.inflate(into, at, into.size - at)
            if (count == 0) throw DamagedException("Packed pixels end early")
            at += count
        }
    } catch (e: DataFormatException) {
        throw DamagedException("Packed pixels can't be read: ${e.message}")
    } finally {
        inflater.end()
    }
}
