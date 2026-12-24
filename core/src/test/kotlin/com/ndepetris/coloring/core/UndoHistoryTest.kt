package com.ndepetris.coloring.core

import java.util.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UndoHistoryTest {
    private val size = 256 * 256 * 4

    /** A page of tiles, as the canvas would keep it. Null is an empty tile. */
    private val page = arrayOfNulls<ByteArray>(48)

    /** All histories share one packing queue. */
    @BeforeTest
    fun `wait for the last test's work`() {
        while (UndoHistory.waiting > 0) Thread.sleep(1)
    }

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

    private fun UndoHistory.settle() {
        while (isPacking) Thread.sleep(1)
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
        for (step in 1..31) {
            history.paint(page.indices, flat(step))
            history.settle() // A child's pace.
        }
        assertTrue(history.byteCount < 64 * 1024 * 1024)
        var steps = 0
        while (history.undo(::swap)) steps++
        assertEquals(31, steps)
        assertTrue(page.all { it == null })
    }

    @Test
    fun `when copies can't be packed the oldest steps go and the limit holds`() {
        val limit = 20L * size + UndoHistory.WORKSPACE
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

    @Test
    fun `fills faster than packing keep to the limit and never wait`() {
        val limit = 30L * size
        val history = UndoHistory(limit)
        val pages = List(8) { noise(it.toLong()) }
        for (step in 0 until 400) {
            history.paint(0..9, pages[step % 8])
            assertTrue(history.byteCount <= limit, "step $step holds ${history.byteCount}")
            assertTrue(UndoHistory.waiting <= 4, "step $step has ${UndoHistory.waiting} waiting") // Three fit, and one may be running.
        }
        assertTrue(history.undo(::swap))
        assertContentEquals(pages[398 % 8], page[0])
    }

    @Test
    fun `steps that are gone leave the packing queue and hold nothing`() {
        val history = UndoHistory(UndoHistory.MOST_BYTES)
        val before = mutableListOf<Change>()
        for (step in 0 until 20) {
            page.fill(noise(step.toLong()))
            before += copy(0..9)
            history.add(before.last())
        }
        while (history.undo(::swap)) Unit
        assertTrue(before.all { it.byteCount == 0 })
        history.add(Change(mapOf(0 to null))) // Drops every redo step.
        assertEquals(0, history.byteCount)
        assertTrue(UndoHistory.waiting <= 1)
    }

    @Test
    fun `mixed work at full speed stays exact while old steps go`() {
        val limit = 24L * size
        val history = UndoHistory(limit)
        val random = Random(5)
        val pages = List(20) { if (it % 2 == 0) flat(it) else noise(it.toLong()) }
        // The page number on every tile after each step, or -1 for empty.
        val past = ArrayDeque(listOf(List(48) { -1 }))
        val future = ArrayDeque<List<Int>>()
        for (step in 0 until 3000) {
            when (random.nextInt(5)) {
                0, 1 -> if (history.undo(::swap)) future += past.removeLast()
                2 -> if (history.redo(::swap)) past += future.removeLast()
                else -> {
                    val tiles = (0..random.nextInt(8)).map { random.nextInt(48) }.toSet()
                    val number = random.nextInt(20)
                    history.paint(tiles, pages[number])
                    past += past.last().mapIndexed { i, old -> if (i in tiles) number else old }
                    future.clear()
                }
            }
            assertTrue(history.byteCount <= limit)
            if (step % 10 == 0) page.indices.forEach { assertContentEquals(pages.getOrNull(past.last()[it]), page[it], "step $step tile $it") }
        }
    }

    @Test
    fun `undoing fast drops far redo steps, never undo steps`() {
        val history = UndoHistory(30L * size)
        for (step in 1..30) {
            history.paint(0..9, flat(step))
            history.settle()
        }
        for (step in 1..30) {
            assertTrue(history.undo(::swap), "undo $step")
            assertTrue(history.canRedo)
        }
        assertTrue(page.all { it == null })
        assertTrue(history.redo(::swap))
        assertContentEquals(flat(1), page[0])
    }
}
