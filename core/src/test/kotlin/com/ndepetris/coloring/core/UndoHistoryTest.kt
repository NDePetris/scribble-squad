package com.ndepetris.coloring.core

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UndoHistoryTest {
    private val size = 256 * 256 * 4

    /** A page of tiles, as the canvas would keep it. Null is an empty tile. */
    private val page = arrayOfNulls<ByteArray>(48)

    private fun copy(tiles: Iterable<Int>) = Change(tiles.associateWith { i -> page[i]?.let { TileCopy(it.copyOf()) } })

    private fun swap(change: Change): Change {
        val replaced = copy(change.tiles.keys)
        for ((i, copy) in change.tiles) page[i] = copy?.let { ByteArray(size).also(it::read) }
        return replaced
    }

    private fun UndoHistory.paint(tiles: Iterable<Int>, pixels: ByteArray) {
        add(copy(tiles))
        for (i in tiles) page[i] = pixels
    }

    private fun flat(color: Int) = ByteArray(size) { color.toByte() }
    private fun noise(seed: Long) = ByteArray(size).also { Random(seed).nextBytes(it) }

    @Test
    fun `undo and redo walk back and forth through every step`() {
        val history = UndoHistory(UndoHistory.MOST_BYTES)
        val seen = mutableListOf(page.copyOf())
        val random = Random(1)
        for (step in 1..40) {
            history.paint((0..random.nextInt(4)).map { random.nextInt(48) }.toSet(), if (step % 2 == 0) flat(step) else noise(step.toLong()))
            seen += page.copyOf()
        }
        fun matches(step: Int) = page.indices.forEach { assertContentEquals(seen[step][it], page[it], "step $step tile $it") }
        for (step in 39 downTo 0) {
            assertTrue(history.undo(::swap))
            matches(step)
        }
        assertFalse(history.undo(::swap))
        for (step in 1..40) {
            assertTrue(history.redo(::swap))
            matches(step)
        }
        assertFalse(history.redo(::swap))
    }

    @Test
    fun `thirty fills of the whole page fit and can all be undone`() {
        val history = UndoHistory(UndoHistory.MOST_BYTES)
        for (step in 1..31) history.paint(page.indices, flat(step))
        assertTrue(history.byteCount < 64 * 1024 * 1024)
        var steps = 0
        while (history.undo(::swap)) steps++
        assertEquals(31, steps)
        assertTrue(page.all { it == null })
    }

    @Test
    fun `when copies can't be packed the oldest steps go and the limit holds`() {
        val limit = 20L * size
        val history = UndoHistory(limit)
        for (step in 1..50) {
            history.paint(listOf(0, 1), noise(step.toLong()))
            assertTrue(history.byteCount <= limit)
        }
        var steps = 0
        while (history.undo(::swap)) steps++
        assertEquals(10, steps)
        assertContentEquals(noise(40), page[0])
    }

    @Test
    fun `a new step drops what was undone`() {
        val history = UndoHistory(UndoHistory.MOST_BYTES)
        history.paint(listOf(0), flat(1))
        history.paint(listOf(0), flat(2))
        history.undo(::swap)
        history.paint(listOf(0), flat(3))
        assertFalse(history.canRedo)
        history.undo(::swap)
        assertEquals(1, page[0]!![0])
    }
}
