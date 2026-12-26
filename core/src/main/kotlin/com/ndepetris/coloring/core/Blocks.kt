package com.ndepetris.coloring.core

import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Saved files are blocks: a length, a checksum and that many bytes. */
internal fun block(bytes: ByteArray): ByteArray =
    ByteBuffer.allocate(BLOCK_START + bytes.size).putInt(bytes.size).putInt(checksum(bytes)).put(bytes).array()

internal const val BLOCK_START = 8

private fun checksum(bytes: ByteArray) = CRC32().apply { update(bytes) }.value.toInt()

/** The file ends inside a block, as after a crash in the middle of writing. */
internal class CutShortException : IOException("The file is cut short")

/** Reads no further than [limit], as if the file ended there. */
internal class BlockReader(file: File, limit: Long = Long.MAX_VALUE) : Closeable {
    private val size = minOf(file.length(), limit)
    private val input = DataInputStream(file.inputStream().buffered(64 * 1024))

    /** Where the last good block ended. */
    var at = 0L
        private set

    /** The next block, or null at the end of the file. No more than [most] bytes, which also limits the memory used. */
    fun next(most: Int): ByteArray? {
        val left = size - at
        if (left == 0L) return null
        if (left < BLOCK_START) throw CutShortException()
        val length = input.readInt()
        val expected = input.readInt()
        // After a power cut, Android may have made the file longer without filling it.
        if (length == 0 && expected == 0 && generateSequence { input.read().takeIf { it != -1 } }.all { it == 0 }) throw CutShortException()
        if (length !in 1..most) throw DamagedException("A block can't have $length bytes")
        if (length > left - BLOCK_START) throw CutShortException()
        val bytes = ByteArray(length)
        input.readFully(bytes)
        if (checksum(bytes) != expected) {
            throw if (length == (left - BLOCK_START).toInt()) CutShortException() else DamagedException("A checksum is wrong")
        }
        at += BLOCK_START + length
        return bytes
    }

    override fun close() = input.close()
}

/** Reads a block's content. Running out of bytes means it is damaged. */
internal inline fun <T> ByteArray.decode(read: ByteBuffer.() -> T): T {
    val from = ByteBuffer.wrap(this)
    val result = try {
        from.read()
    } catch (_: BufferUnderflowException) {
        throw DamagedException("A block is too short")
    }
    if (from.hasRemaining()) throw DamagedException("A block is too long")
    return result
}
