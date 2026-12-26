package com.ndepetris.coloring.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Names a sheet, and says exactly which page its paint fits. */
data class Sheet(val id: String, val version: Int, val width: Int, val height: Int, val sectionsChecksum: Int)

/** What a picture is. Every log and paint file repeats it, so no single damaged file can lose it. */
data class PictureInfo(val sheet: Sheet, val created: Long, val linesOnTop: Boolean)

/**
 * The paint on one tile. Tiles are numbered row by row. Stickers lie above the printed lines, in tiles of their own,
 * whose numbers go on after the last one of the page. Only a picture with stickers has any of those.
 */
class PaintTile private constructor(val index: Int, private val bytes: ByteArray, private val isPacked: Boolean) {
    constructor(index: Int, pixels: ByteArray) : this(index, pixels, false)

    internal fun packed(): PaintTile = if (isPacked) this else pack(bytes)?.let { PaintTile(index, it, true) } ?: this

    /** Fills [into] with the pixels. */
    fun read(into: ByteArray) {
        if (isPacked) unpack(bytes, into) else bytes.copyInto(into)
    }

    internal fun encode(): ByteArray = ByteBuffer.allocate(5 + bytes.size).putInt(index).put(if (isPacked) 1 else 0).put(bytes).array()

    internal companion object {
        const val PIXELS = 256
        const val BYTES = PIXELS * PIXELS * 4

        fun decode(from: ByteBuffer): PaintTile {
            val index = from.getInt()
            val isPacked = from.get().toInt() == 1
            val bytes = ByteArray(from.remaining()).also(from::get)
            if (!isPacked && bytes.size != BYTES) throw DamagedException("Tile $index has the wrong size")
            return PaintTile(index, bytes, isPacked)
        }

        /** How many tiles a sheet has for its paint. It has as many again for its stickers. */
        fun countOn(sheet: Sheet) = ((sheet.width + PIXELS - 1) / PIXELS) * ((sheet.height + PIXELS - 1) / PIXELS)
    }
}

/** All paint of a picture as it was right after action [number]. */
internal class SavedPaint(val number: Int, val info: PictureInfo, val tiles: List<PaintTile>)

/** What a log says, up to the first thing that is wrong. */
internal class LogScan(val info: PictureInfo, val baseline: Int) {
    enum class End { CLEAN, CUT_SHORT, DAMAGED }

    var end = End.CLEAN

    /** The number of the last good action, and where it ends in the file. */
    var last = baseline
    var length = 0L

    /** Strokes and fills on the page at the end, in the order to paint them. */
    var active = emptyList<Int>()

    /** The same at the moment of each saved paint. */
    val activeAt = HashMap<Int, List<Int>>()
    var linesOnTop = info.linesOnTop
    val offsets = ArrayList<Long>()

    /** How long each action took a child, in milliseconds. 0 if it isn't a stroke. */
    val durations = ArrayList<Int>()
}

/**
 * The files of one picture.
 *
 * `paint-<number>.bin` is the paint right after that action. `actions-<baseline>.log` holds the actions after the paint
 * with number baseline, or after a blank page if that is 0. A second log exists only if the first was damaged or has a gap.
 */
internal class PictureFiles(folder: File) {
    /** The trash moves the whole folder, also while something is still waiting to be saved in it. */
    @Volatile var folder = folder
        internal set

    fun log(baseline: Int) = File(folder, "actions-$baseline.log")
    fun paint(number: Int) = File(folder, "paint-$number.bin")

    /** Numbers, newest first. */
    fun logs() = numbers(LOG_NAME)
    fun paints() = numbers(PAINT_NAME)

    /** Changes with every change of the picture. Tells whether a preview is still right, without reading any file. */
    fun revision(): String {
        val log = logs().firstOrNull()
        return "${paints().firstOrNull() ?: 0}-${log ?: 0}-${log?.let { log(it).length() } ?: 0}"
    }

    fun preview(revision: String) = File(folder, "preview-$revision.webp")
    fun previews() = folder.listFiles().orEmpty().filter { it.name.startsWith("preview-") && it.name.endsWith(".webp") }

    private fun numbers(name: Regex) =
        folder.list().orEmpty().mapNotNull { name.matchEntire(it)?.groupValues?.get(1)?.toInt() }.sortedDescending()

    /** A picture without stickers keeps format 1, which every version of the app can read. */
    fun writePaint(paint: SavedPaint, disk: Disk) = disk.replace(paint(paint.number)) { file ->
        val mark = if (paint.tiles.any { it.index >= PaintTile.countOn(paint.info.sheet) }) STICKER_PAINT_MARK else PAINT_MARK
        disk.write(file, startBlock(mark, paint.number, paint.info, paint.tiles.size))
        for (tile in paint.tiles) disk.write(file, block(tile.encode()))
    }

    fun readPaint(number: Int): SavedPaint = BlockReader(paint(number)).use { file ->
        try {
            val (info, count, places) = readStart(file, PAINT_MARKS, number)
            val tiles = List(count) { (file.next(PaintTile.BYTES + 100) ?: throw DamagedException("Tiles are missing")).decode(PaintTile::decode) }
            if (file.next(1) != null) throw DamagedException("The paint file is too long")
            val used = tiles.map { it.index }
            // Unpacks everything once, so that broken pixels show up while there is still other paint to choose.
            val pixels = ByteArray(PaintTile.BYTES)
            tiles.forEach { it.read(pixels) }
            if (used != used.distinct().sorted() || used.any { it !in 0 until places }) throw DamagedException("Tiles are out of place")
            SavedPaint(number, info, tiles)
        } catch (e: CutShortException) {
            throw DamagedException(e.message!!)
        }
    }

    fun logStart(baseline: Int, info: PictureInfo) = startBlock(LOG_MARK, baseline, info, 0)

    /**
     * Reads a log. [canPaint] says if this app knows an action's tool, pattern and version.
     * For each of the [paints] it also notes what was on the page at that point. It ignores what comes after [limit].
     */
    fun scanLog(baseline: Int, paints: List<Int>, limit: Long = Long.MAX_VALUE, canPaint: (Action) -> Boolean): LogScan = BlockReader(log(baseline), limit).use { file ->
        val scan = LogScan(readStart(file, LOG_MARKS, baseline).info, baseline)
        val timeline = Timeline()
        try {
            while (true) {
                if (scan.last in paints) scan.activeAt[scan.last] = timeline.toList()
                scan.length = file.at
                val (number, action) = Action.read(file.next(Action.MOST_BYTES) ?: break)
                if (number != scan.last + 1) throw DamagedException("Action $number comes after ${scan.last}")
                if (!canPaint(action)) throw DamagedException("Action $number is from another version of the app")
                if (!timeline.add(number, action)) throw DamagedException("Action $number can't be undone or redone here")
                if (action is Action.LinesOnTop) scan.linesOnTop = action.on
                scan.offsets += scan.length
                scan.durations += (action as? Action.Stroke)?.times?.last() ?: 0
                scan.last = number
            }
        } catch (_: CutShortException) {
            scan.end = LogScan.End.CUT_SHORT
        } catch (_: DamagedException) {
            scan.end = LogScan.End.DAMAGED
        }
        scan.active = timeline.toList()
        scan
    }

    /** Reads actions one by one, so that a long log needs little memory. */
    fun readActions(scan: LogScan, numbers: List<Int>, use: (Action) -> Unit) {
        if (numbers.isEmpty()) return
        RandomAccessFile(log(scan.baseline), "r").use { file -> for (number in numbers) use(readAction(file, scan, number)) }
    }

    fun readAction(file: RandomAccessFile, scan: LogScan, number: Int): Action {
        file.seek(scan.offsets[number - scan.baseline - 1])
        val bytes = ByteArray(file.readInt())
        file.readInt() // The scan has checked it.
        file.readFully(bytes)
        return Action.read(bytes).second
    }

    /** From the newest file that can still say it. Null if this isn't a picture. */
    fun readInfo(): PictureInfo? {
        val files = logs().map { Triple(log(it), LOG_MARKS, it) } + paints().map { Triple(paint(it), PAINT_MARKS, it) }
        for ((file, marks, number) in files) {
            try {
                return BlockReader(file).use { readStart(it, marks, number).info }
            } catch (_: IOException) {
            }
        }
        return null
    }

    private fun startBlock(mark: Int, number: Int, info: PictureInfo, tiles: Int): ByteArray {
        val id = info.sheet.id.toByteArray()
        return block(
            ByteBuffer.allocate(41 + id.size).putInt(mark).putInt(number).putInt(tiles)
                .putInt(info.sheet.version).putInt(info.sheet.width).putInt(info.sheet.height).putInt(info.sheet.sectionsChecksum)
                .putLong(info.created).put(if (info.linesOnTop) 1 else 0).putInt(id.size).put(id).array(),
        )
    }

    /** What the picture is, how many tiles follow, and how many places for tiles there are. */
    private data class Start(val info: PictureInfo, val tiles: Int, val places: Int)

    private fun readStart(file: BlockReader, marks: List<Int>, number: Int): Start {
        val bytes = file.next(MOST_START) ?: throw DamagedException("The file is empty")
        return bytes.decode {
            val mark = getInt()
            if (mark !in marks || getInt() != number) throw DamagedException("This is another file")
            val tiles = getInt()
            val (version, width, height) = List(3) { getInt() }
            val sections = getInt()
            val created = getLong()
            val linesOnTop = get().toInt() != 0
            val id = ByteArray(getInt().also { if (it !in 1..remaining()) throw DamagedException("The sheet's name is damaged") }).also(::get)
            val sizes = 1..SheetProcessor.LONG_EDGE
            if (width !in sizes || height !in sizes) throw DamagedException("A page can't be $width x $height")
            val sheet = Sheet(String(id), version, width, height, sections)
            val places = PaintTile.countOn(sheet) * if (mark == STICKER_PAINT_MARK) 2 else 1
            if (tiles !in 0..places) throw DamagedException("$tiles tiles don't fit")
            Start(PictureInfo(sheet, created, linesOnTop), tiles, places)
        }
    }

    private companion object {
        /** "SSA1" and "SSP1": Scribble Squad actions and paint, format 1. */
        const val LOG_MARK = 0x53534131
        const val PAINT_MARK = 0x53535031

        /** "SSP2": the same, with places for stickers after those for paint. */
        const val STICKER_PAINT_MARK = 0x53535032
        val LOG_MARKS = listOf(LOG_MARK)
        val PAINT_MARKS = listOf(PAINT_MARK, STICKER_PAINT_MARK)
        const val MOST_START = 10_000
        val LOG_NAME = Regex("actions-(\\d{1,9})\\.log")
        val PAINT_NAME = Regex("paint-(\\d{1,9})\\.bin")
    }
}
