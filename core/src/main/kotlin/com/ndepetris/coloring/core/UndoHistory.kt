package com.ndepetris.coloring.core

import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.Deflater
import java.util.zip.Inflater

/** A copy of one tile's pixels. It is made fast and then packed small on another thread. */
class TileCopy(pixels: ByteArray) {
    private val size = pixels.size
    private var raw: ByteArray? = pixels
    private var packed: ByteArray? = null

    /** Memory held. */
    @get:Synchronized
    val byteCount get() = (raw ?: packed!!).size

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
            packed = result
            raw = null
        }
    }
}

/** What some tiles held at one moment. A null copy is an empty tile. */
class Change(val tiles: Map<Int, TileCopy?>) {
    val byteCount get() = tiles.values.sumOf { it?.byteCount ?: 0 }
    internal var packing: Future<*>? = null
}

/**
 * The steps a child can take back in this session. Copies are packed so that many fit in [mostBytes].
 * If they still don't, the oldest steps go first. Use it from one thread.
 */
class UndoHistory(private val mostBytes: Long) {
    private val past = ArrayDeque<Change>()
    private val future = ArrayDeque<Change>()

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val byteCount get() = (past + future).sumOf { it.byteCount.toLong() }

    /** Call this with what the tiles held before a new step. The steps that were undone are gone from then on. */
    fun add(before: Change) {
        future.clear()
        past += before
        pack(before)
        fit()
    }

    /** [swap] puts the given tiles on the page and returns what they replaced. */
    fun undo(swap: (Change) -> Change) = step(past, future, swap)

    fun redo(swap: (Change) -> Change) = step(future, past, swap)

    private fun step(from: ArrayDeque<Change>, to: ArrayDeque<Change>, swap: (Change) -> Change): Boolean {
        val replaced = swap(from.removeLastOrNull() ?: return false)
        to += replaced
        pack(replaced)
        fit()
        return true
    }

    private fun pack(change: Change) {
        change.packing = packer.submit { change.tiles.values.forEach { it?.pack() } }
    }

    /** Waits for packing only when there is too little room without it. */
    private fun fit() {
        if (byteCount > mostBytes) (past + future).forEach { it.packing?.get() }
        while (past.size > MOST_STEPS || byteCount > mostBytes) {
            if (past.size > 1) past.removeFirst() else if (future.isNotEmpty()) future.removeFirst() else break
        }
        if (byteCount > mostBytes) past.clear() // One step alone is too big.
    }

    companion object {
        const val MOST_BYTES = 64L * 1024 * 1024
        private const val MOST_STEPS = 100
        private val packer = Executors.newSingleThreadExecutor { work -> Thread(work, "undo").apply { isDaemon = true } }
    }
}
