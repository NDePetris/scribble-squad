package com.ndepetris.coloring.core

import java.io.Closeable
import java.io.RandomAccessFile

/**
 * A picture as it was at one moment, only for looking at. The finished picture is [tiles] and then [finish]. The way
 * there is [start] and then [steps], without anything that was undone. A damaged log may miss some of the way, and
 * then only the finished picture is right.
 */
class Artwork internal constructor(
    private val files: PictureFiles,
    val info: PictureInfo,
    val tiles: List<PaintTile>,
    private val rest: List<Int>,
    private val begin: List<PaintTile>?,
    private val scan: LogScan?,
    private val log: RandomAccessFile?,
) : Closeable {
    /** Nothing if the paint that the log goes on from is lost. */
    private val active = if (log == null || begin == null) emptyList() else scan!!.active
    val start get() = begin.orEmpty()
    val steps get() = active.size

    /** How long the child took for each step, in milliseconds. 0 for a fill or sticker. */
    val durations get() = active.map { scan!!.durations[it - scan.baseline - 1] }

    fun step(i: Int): Action = files.readAction(log!!, scan!!, active[i])

    /** Strokes and fills that the saved paint doesn't have yet. */
    fun finish(paint: (Action) -> Unit) = rest.forEach { paint(files.readAction(log!!, scan!!, it)) }

    override fun close() {
        log?.close()
    }
}
