package com.ndepetris.coloring.core

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.Inflater

/** A copy of one tile's pixels. It is made fast and then packed small on another thread. */
class TileCopy(pixels: ByteArray) {
    private val size = pixels.size
    private var raw: ByteArray? = pixels
    private var packed: ByteArray? = null

    /** Memory held. */
    @get:Synchronized
    val byteCount get() = (raw ?: packed)?.size ?: 0

    /** Fills [into] with the pixels. */
    @Synchronized
    fun read(into: ByteArray) {
        raw?.let {
            it.copyInto(into)
            return
        }
        val inflater = Inflater()
        inflater.setInput(packed!!)
        var at = 0
        while (at < size) {
            val count = inflater.inflate(into, at, size - at)
            check(count > 0) { "The copy is damaged" }
            at += count
        }
        inflater.end()
    }

    /** Lets go of the pixels, also if packing them is still waiting. */
    @Synchronized
    internal fun drop() {
        raw = null
        packed = null
    }

    internal fun pack() {
        val pixels = synchronized(this) { raw } ?: return
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(pixels)
        deflater.finish()
        val buffer = ByteArray(size)
        var count = 0
        while (!deflater.finished() && count < size) count += deflater.deflate(buffer, count, size - count)
        val smaller = deflater.finished() && count < size
        deflater.end()
        if (!smaller) return
        val result = buffer.copyOf(count)
        synchronized(this) {
            if (raw == null) return // Dropped in the meantime.
            packed = result
            raw = null
        }
    }
}

/** What some tiles held at one moment. A null copy is an empty tile. */
class Change(val tiles: Map<Int, TileCopy?>) {
    val byteCount get() = tiles.values.sumOf { it?.byteCount ?: 0 }

    /** Waiting to be packed, or being packed. */
    @Volatile
    internal var packing: Runnable? = null
}

/**
 * The steps a child can take back in this session. Copies are packed on another thread so that many fit in
 * [mostBytes]. Drawing never waits for that. Copies that aren't packed yet count in full, and if there is too
 * little room, the farthest redo steps go first and then the oldest undo steps. Use it from one thread.
 */
class UndoHistory(mostBytes: Long) {
    /** Leaves room for the one tile being packed, which may belong to a step that is already gone. */
    private val room = mostBytes - WORKSPACE
    private val past = ArrayDeque<Change>()
    private val future = ArrayDeque<Change>()

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val byteCount get() = (past + future).sumOf { it.byteCount.toLong() }
    val isPacking get() = (past + future).any { it.packing != null }

    /** Call this with what the tiles held before a new step. The steps that were undone are gone from then on. */
    fun add(before: Change) {
        while (future.isNotEmpty()) drop(future.removeFirst())
        past += before
        pack(before)
        fit()
    }

    /** [swap] puts the given tiles on the page and returns what they replaced. */
    fun undo(swap: (Change) -> Change) = step(past, future, swap)

    fun redo(swap: (Change) -> Change) = step(future, past, swap)

    private fun step(from: ArrayDeque<Change>, to: ArrayDeque<Change>, swap: (Change) -> Change): Boolean {
        val change = from.removeLastOrNull() ?: return false
        val replaced = swap(change)
        drop(change)
        to += replaced
        pack(replaced)
        fit()
        return true
    }

    private fun pack(change: Change) {
        val work = Runnable {
            try {
                change.tiles.values.forEach { it?.pack() }
            } catch (_: OutOfMemoryError) {
                // The rest stays unpacked and counts in full, which is better than closing the app.
            }
            change.packing = null
        }
        change.packing = work
        packer.execute(work)
    }

    /** Also takes it out of the packing queue, so only steps that can still be used wait there. */
    private fun drop(change: Change) {
        change.packing?.let(packer::remove)
        change.tiles.values.forEach { it?.drop() }
    }

    private fun fit() {
        while (past.size > MOST_STEPS || byteCount > room) {
            // Undo matters more than redo, but the nearest step each way goes last.
            val far = when {
                future.size > 1 -> future
                past.size > 1 -> past
                future.isNotEmpty() -> future
                else -> past
            }
            drop(far.removeFirstOrNull() ?: return)
        }
    }

    companion object {
        const val MOST_BYTES = 64L * 1024 * 1024
        private const val MOST_STEPS = 100

        /** The pixels of a 256 x 256 tile, and as much again for the result. */
        internal const val WORKSPACE = 2L * 256 * 256 * 4

        private val packer = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
            Thread(work, "undo").apply { isDaemon = true }
        }
        internal val waiting get() = packer.queue.size
    }
}
