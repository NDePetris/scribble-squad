package com.ndepetris.coloring.core

import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Keeps one picture safe while a child colors. The drawing thread hands over finished actions, and now and then all of
 * the paint, and never waits. [thread] does the writing, and is the only one that touches the files.
 *
 * An action is [completed] once the child is done with it, and [durable] once a crash or an empty battery can't take
 * it away anymore.
 *
 * If storage fails for so long that too many actions wait, or an action can't be described in the log, the log has a
 * gap. Actions are then no longer kept one by one. Instead, the next paint that gets saved starts a new log.
 */
class PictureSaver internal constructor(
    internal val files: PictureFiles,
    private var info: PictureInfo,
    start: Start,
    private val disk: Disk,
    private val thread: ScheduledExecutorService,
) {
    internal class Start(
        val last: Int = 0,
        val paint: Int = 0,
        val baseline: Int = 0,
        /** 0 if there is no log yet. */
        val logLength: Long = 0,
        val active: List<Int> = emptyList(),
        val hasGap: Boolean = false,
    )

    private class Waiting(val number: Int, val bytes: ByteArray, val since: Long)

    internal val sheetId = info.sheet.id

    // Both threads use these, so they need the lock.
    private val waiting = ArrayDeque<Waiting>()
    private var waitingBytes = 0
    private var timeline = Timeline(start.active)
    private var hasGap = start.hasGap
    private var newPaint: SavedPaint? = null

    /** The paint when the child left, if older paint was still being saved. */
    private var lastPaint: SavedPaint? = null
    private var paintNumber = if (start.hasGap) -1 else start.paint
    private var retry = false
    private var closed = false

    /**
     * How many have this picture open. Usually one, and none once the child has left. If an opening is cancelled and
     * the picture is opened again at once, the second may come before the first has let go.
     */
    private var users = 1

    /** Nothing was done yet if this is still the last action. */
    private val opened = start.last

    /** The number of the last finished action. */
    @get:Synchronized
    var completed = start.last
        private set

    /** Everything up to this action is on the storage chip. */
    @get:Synchronized
    var durable = if (start.hasGap) 0 else start.last
        private set

    /** The longest time from finishing an action to having it on the storage chip, in nanoseconds. */
    @get:Synchronized
    var slowestSave = 0L
        private set

    // Only the writing thread uses these.
    private var baseline = start.baseline
    private var logLength = start.logLength
    private var log: RandomAccessFile? = null
    private var failures = 0
    private var failingSince = 0L

    /**
     * How much of a log never changes anymore. After a failed write, the file may be longer, but trying again cuts that
     * part off and writes it anew. Other logs aren't written to at all. Call it on the writing thread.
     */
    internal fun sureLength(log: Int) = if (log == baseline && logLength > 0) logLength else Long.MAX_VALUE

    /** Runs on the writing thread, once the child has left and everything is safe. */
    internal var onClosed: () -> Unit = {}

    /** For a test, which lets the child act right between the last write and the decision to close. */
    internal var beforeClosing: () -> Unit = {}

    /** Runs on the writing thread. True once the artwork is really at risk, and false when it is safe again. */
    @Volatile var onTrouble: (Boolean) -> Unit = {}
    internal var firstRetryMs = 1_000L
    internal var troubleAfterMs = 60_000L
    internal var mostWaitingBytes = 8 * 1024 * 1024

    /** Whether the paint has changed since it was last handed over. */
    val isPaintBehind @Synchronized get() = completed != paintNumber
    val isSavingPaint @Synchronized get() = newPaint != null || lastPaint != null

    /** Actions since the paint was last handed over. Opening the picture would have to repeat them. */
    val actionsSincePaint @Synchronized get() = completed - maxOf(paintNumber, 0)

    /** True if only saving the paint can make the last actions safe, so it shouldn't wait. */
    val needsPaint @Synchronized get() = hasGap && isPaintBehind

    /** Call this when a stroke or fill has changed the picture. */
    fun painted(action: Action) = complete { action }

    fun undone() = complete { timeline.lastActive?.let(Action::Undo) }
    fun redone() = complete { timeline.lastUndone?.let(Action::Redo) }

    @Synchronized
    fun setLinesOnTop(on: Boolean) {
        info = info.copy(linesOnTop = on)
        if (completed > 0) complete { Action.LinesOnTop(on) } // A blank picture isn't saved yet.
    }

    @Synchronized
    private fun complete(describe: () -> Action?) {
        completed++
        if (!hasGap) {
            val action = describe()
            val bytes = action?.let { block(Action.write(completed, it)) }
            if (bytes == null || waitingBytes + bytes.size > mostWaitingBytes) {
                hasGap = true
            } else {
                timeline.add(completed, action)
                waiting += Waiting(completed, bytes, System.nanoTime())
                waitingBytes += bytes.size
            }
        }
        if (!retry && !closed) thread.execute(::work)
    }

    /** Takes a copy of all paint, as it is after the last finished action. Wait with this while [isSavingPaint]. */
    @Synchronized
    fun savePaint(tiles: List<PaintTile>) {
        check(newPaint == null) { "The last paint isn't saved yet" }
        if (closed || completed == 0) return // A blank picture takes no storage.
        newPaint = SavedPaint(completed, info, tiles)
        paintNumber = completed
        if (!retry) thread.execute(::work)
    }

    /**
     * The child leaves the picture. Call it once for each time it was opened. [tiles] is a copy of all paint, needed only if [isPaintBehind]. Whatever isn't safe
     * yet is still tried until it is, and only then are the files let go.
     */
    @Synchronized
    fun close(tiles: List<PaintTile>? = null) {
        if (users == 0) return
        users--
        if (tiles != null && isPaintBehind && completed > 0) {
            val paint = SavedPaint(completed, info, tiles)
            lastPaint = if (newPaint == null) null else paint
            if (newPaint == null) newPaint = paint
            paintNumber = completed
        }
        thread.execute(::work)
    }

    /** The picture is opened again before this saver has let it go. */
    @Synchronized
    internal fun openAgain() {
        users++
    }

    /** True if the files have everything. */
    internal val isSafe @Synchronized get() = newPaint == null && lastPaint == null && (durable >= completed || completed == opened)

    /** The whole picture as it is now, if it is still waiting to be saved. */
    @Synchronized
    internal fun unsavedPaint(): SavedPaint? = (lastPaint ?: newPaint)?.takeIf { it.number == completed }?.let { SavedPaint(it.number, info, it.tiles) }

    /** What there is to say about a picture that isn't on the storage chip at all. Null if nothing was painted. */
    @Synchronized
    internal fun unsavedInfo(): PictureInfo? = info.takeIf { completed > 0 }

    /** Saves whatever is waiting. */
    internal fun work() {
        if (synchronized(this) { closed }) return
        val logged = attempt(::writeLog)
        var painted = attempt(::writePaint)
        if (painted && takeLastPaint()) painted = attempt(::writePaint)
        if (painted) beforeClosing()
        if (letGo()) {
            closeLog()
            if (failures > 0) onTrouble(false)
            onClosed()
            return
        }
        if (logged && painted) {
            if (failures > 0) onTrouble(false)
            failures = 0
            return
        }
        val now = System.nanoTime()
        if (failures++ == 0) failingSince = now
        if (now - failingSince >= troubleAfterMs * 1_000_000) onTrouble(true)
        synchronized(this) {
            if (retry) return
            retry = true
        }
        thread.schedule({
            synchronized(this) { retry = false }
            work()
        }, minOf(firstRetryMs shl minOf(failures - 1, 5), 30_000L), TimeUnit.MILLISECONDS)
    }

    @Synchronized
    private fun takeLastPaint(): Boolean {
        if (newPaint != null || lastPaint == null) return false
        newPaint = lastPaint
        lastPaint = null
        return true
    }

    /**
     * Looks at what is safe at this very moment, because the child may have gone on since the last write. If the saved
     * paint has every action, a log that can't be written doesn't matter anymore.
     */
    @Synchronized
    private fun letGo(): Boolean {
        if (users == 0 && isSafe) closed = true
        return closed
    }

    private fun attempt(write: () -> Unit): Boolean = try {
        write()
        true
    } catch (_: Exception) { // Usually an IOException. Whatever it is, coloring goes on and this is tried again.
        false
    } catch (_: OutOfMemoryError) {
        false
    }

    /** Adds all waiting actions to the log at once. */
    private fun writeLog() {
        val batch = synchronized(this) { waiting.toList() }
        if (batch.isEmpty()) return
        val bytes = ByteArray(batch.sumOf { it.bytes.size })
        var at = 0
        for (action in batch) {
            action.bytes.copyInto(bytes, at)
            at += action.bytes.size
        }
        if (logLength == 0L) {
            val start = files.logStart(baseline, synchronized(this) { info })
            disk.replace(files.log(baseline)) { file ->
                disk.write(file, start)
                disk.write(file, bytes)
            }
            logLength = start.size.toLong() + bytes.size
        } else {
            try {
                val file = log ?: RandomAccessFile(files.log(baseline), "rw").also { log = it }
                if (file.length() < logLength) throw IOException("The log lost its end")
                // A try that failed may have written some or all of this already.
                if (file.length() > logLength) disk.cut(file, logLength)
                file.seek(logLength)
                disk.write(file, bytes)
                disk.sync(file)
            } catch (e: IOException) {
                closeLog()
                throw e
            }
            logLength += bytes.size
        }
        val now = System.nanoTime()
        synchronized(this) {
            // Starting a new log may have emptied the queue, but only this thread does that.
            repeat(batch.size) { waitingBytes -= waiting.removeFirst().bytes.size }
            durable = maxOf(durable, batch.last().number)
            slowestSave = maxOf(slowestSave, now - batch.first().since)
        }
    }

    private fun writePaint() {
        val given = synchronized(this) { newPaint } ?: return
        // Packing takes the longest. New actions go first.
        val paint = SavedPaint(given.number, given.info, given.tiles.map { tile -> tile.packed().also { attempt(::writeLog) } })
        synchronized(this) { newPaint = paint } // The packed copy is much smaller, if this has to be tried again.
        files.writePaint(paint, disk)
        val startsLog = synchronized(this) {
            durable = maxOf(durable, paint.number)
            hasGap
        }
        if (startsLog) startLog(paint)
        for (number in files.paints().drop(2)) if (number != baseline) disk.delete(files.paint(number))
        synchronized(this) { newPaint = null }
    }

    /** After a gap. Only paint with every finished action may start a new log, because the old log can hold newer ones. */
    private fun startLog(paint: SavedPaint) {
        if (synchronized(this) { completed } != paint.number) return
        val start = files.logStart(paint.number, paint.info)
        disk.replace(files.log(paint.number)) { disk.write(it, start) }
        synchronized(this) {
            if (completed != paint.number) return // The child went on, so the gap goes on until the next paint.
            hasGap = false
            waiting.clear()
            waitingBytes = 0
            timeline = Timeline()
            baseline = paint.number
            logLength = start.size.toLong()
        }
        closeLog()
    }

    private fun closeLog() {
        try {
            log?.close()
        } catch (_: IOException) {
        }
        log = null
    }
}
