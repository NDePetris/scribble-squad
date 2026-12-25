package com.ndepetris.coloring.core

import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ScheduledExecutorService

/**
 * All pictures, one folder each. Call it on the [thread] that also writes them, so that nothing is half done.
 * The app needs a single store, because it knows which pictures are still being saved after the child has left them.
 */
class PictureStore(
    private val folder: File,
    private val thread: ScheduledExecutorService,
    private val disk: Disk = Disk(),
    /** Says if this version of the app can repeat an action. */
    private val canPaint: (Action) -> Boolean,
) {
    /** Outside [folder], so that nothing in it shows up as a picture. */
    private val trash = File("${folder.path}-trash")

    /** Pictures that are open or still being saved, by folder name. */
    private val savers = HashMap<String, PictureSaver>()

    /** A picture in a gallery. [unsaved] is its paint if storage has refused all of it so far. */
    class Entry internal constructor(
        internal val files: PictureFiles, val info: PictureInfo, internal val unsaved: SavedPaint? = null,
    ) {
        val id: String = files.folder.name

        /** Changes when the picture does. */
        val revision = if (unsaved == null) files.revision() else "unsaved-${unsaved.number}"

        /** A small picture of it, and whether it shows the latest revision. */
        val preview: File? = files.preview(revision).takeIf { it.exists() } ?: files.previews().maxByOrNull { it.lastModified() }
        val isPreviewFresh = preview == files.preview(revision)

        /**
         * When it was last colored. This comes from the files, and Android 9 counts their times in whole seconds. See
         * [pictures] for two pictures from the same second.
         */
        val modified: Long = (files.logs().map(files::log) + files.paints().map(files::paint)).maxOfOrNull { it.lastModified() } ?: info.created
    }

    /**
     * The pictures of one sheet, or all of them, the last colored one first.
     *
     * If two were colored within the same second, the one that was started later comes first. That is wrong if a child
     * goes back to the older one within that second. The order is right again after the next stroke, and nothing is
     * lost, so it isn't worth another field in the files.
     */
    fun pictures(sheetId: String? = null): List<Entry> = (saved() + neverSaved())
        .filter { sheetId == null || it.info.sheet.id == sheetId }
        .sortedWith(compareByDescending<Entry> { it.modified }.thenByDescending { it.info.created })

    private fun saved() = folder.listFiles().orEmpty()
        .mapNotNull { files -> PictureFiles(files).let { it.readInfo()?.let { info -> Entry(it, info) } } }

    /** New pictures that storage has refused so far. They are only in memory, but a child must still find them. */
    private fun neverSaved() = savers.values
        .filter { it.files.folder.parentFile == folder && it.files.readInfo() == null }
        .mapNotNull { saver -> saver.unsavedInfo()?.let { Entry(saver.files, it, saver.unsavedPaint()) } }

    /** The last colored picture of this sheet that can be opened, or a new one. */
    fun openLatest(sheet: Sheet): Picture = pictures(sheet.id).firstNotNullOfOrNull { open(it, sheet) } ?: startNew(sheet)

    /** A blank picture. It takes no storage until something is painted. */
    fun startNew(sheet: Sheet): Picture {
        val files = PictureFiles(File(folder, UUID.randomUUID().toString()))
        val info = PictureInfo(sheet, System.currentTimeMillis(), linesOnTop = true)
        return Picture(files, info, emptyList(), null, saver(files, info, PictureSaver.Start()))
    }

    private fun saver(files: PictureFiles, info: PictureInfo, start: PictureSaver.Start): PictureSaver {
        val id = files.folder.name
        return PictureSaver(files, info, start, disk, thread).also {
            savers[id] = it
            it.onClosed = { savers.remove(id, it) }
        }
    }

    /** Moves a picture to the trash, with whatever is still waiting to be saved in it. False if storage fails. */
    fun moveToTrash(id: String) = move(id, folder, trash)
    fun putBack(id: String) = move(id, trash, folder)

    private fun move(id: String, from: File, to: File) = attempt {
        if (!to.isDirectory && !to.mkdirs()) throw IOException("Can't make $to")
        disk.rename(File(from, id), File(to, id))
        savers[id]?.files?.folder = File(to, id)
        disk.syncFolder(from)
        disk.syncFolder(to)
    } != null

    /**
     * The newest saved paint, to make a preview from. It only reads, so any thread may call it. Null if there is none.
     * Strokes that only the log has are missing until the next paint is saved. Repeating them here would be too slow.
     */
    fun readPaint(entry: Entry): Pair<PictureInfo, List<PaintTile>>? =
        (entry.unsaved ?: entry.files.paints().firstNotNullOfOrNull { number -> attempt { entry.files.readPaint(number) } })
            ?.let { it.info to it.tiles }

    /** Does nothing if the picture has changed or moved since [entry] was read. */
    fun savePreview(entry: Entry, preview: ByteArray) {
        val files = entry.files
        if (!files.folder.isDirectory || files.revision() != entry.revision) return
        val old = files.previews()
        attempt {
            disk.replace(files.preview(entry.revision)) { disk.write(it, preview) }
            old.filter { it != files.preview(entry.revision) }.forEach(disk::delete)
        }
    }

    /**
     * Finds the best paint that is left. Null if there is none, or if the sheet has changed, because the paint would
     * not fit. The files then stay as they are.
     *
     * A picture never has two savers. If one still has it, that one goes on with it.
     */
    fun open(entry: Entry, sheet: Sheet): Picture? {
        if (entry.info.sheet != sheet) return null
        savers[entry.id]?.work() // Maybe storage works again. If it was only waiting for that, it lets go now.
        savers[entry.id]?.let { saver ->
            saver.unsavedPaint()?.let { paint ->
                saver.openAgain()
                return Picture(saver.files, paint.info, paint.tiles, null, saver)
            }
            if (!saver.isSafe) return null // Somebody is coloring it.
        }
        val files = entry.files
        files.folder.listFiles().orEmpty().filter { it.name.endsWith(Disk.UNFINISHED) }.forEach(disk::delete)
        val logs = files.logs()
        val paints = files.paints()
        // The log that knows the most goes first. If two know the same, the newer one does.
        val scans = logs.mapNotNull { attempt { files.scanLog(it, paints, canPaint) } }.sortedByDescending { it.last }
        for (scan in scans) {
            val baseline = scan.baseline
            for (number in paints) {
                // Paint from after the end of the log: the log is damaged or has a gap, and the paint knows more.
                val isNewer = number > scan.last
                val then = scan.activeAt[number]
                // Otherwise it fits if everything on it is still there. What was undone and redone since is painted again.
                if (!isNewer && (then == null || then != scan.active.take(then.size))) continue
                val paint = readPaint(files, number) ?: continue
                val rest = if (isNewer) emptyList() else scan.active.drop(then!!.size)
                return picture(files, scan, paint, rest, isWhole = !isNewer && baseline == logs.first())
            }
            if (baseline == 0) return picture(files, scan, null, scan.active, isWhole = logs.first() == 0)
        }
        val paint = paints.firstNotNullOfOrNull { readPaint(files, it) } ?: return null
        return picture(files, null, paint, emptyList(), isWhole = false)
    }

    /** [isWhole] says if the log can simply go on. If not, a new one starts from the paint, and the old one is kept. */
    private fun picture(files: PictureFiles, scan: LogScan?, paint: SavedPaint?, rest: List<Int>, isWhole: Boolean): Picture {
        val linesOnTop = if (scan != null && (paint == null || paint.number <= scan.last)) scan.linesOnTop else paint!!.info.linesOnTop
        val info = (scan?.info ?: paint!!.info).copy(linesOnTop = linesOnTop)
        savers[files.folder.name]?.let { saver ->
            saver.openAgain()
            return Picture(files, info, paint?.tiles.orEmpty(), scan?.let { it to rest }, saver)
        }
        val isTidy = scan != null && isWhole && when (scan.end) {
            LogScan.End.CLEAN -> true
            LogScan.End.CUT_SHORT -> attempt { keepCopy(files.log(scan.baseline)) } != null
            LogScan.End.DAMAGED -> false
        }
        val start = if (isTidy) {
            PictureSaver.Start(scan!!.last, paint?.number ?: 0, scan.baseline, scan.length, scan.active)
        } else {
            PictureSaver.Start(1 + maxOf(scan?.last ?: 0, files.paints().firstOrNull() ?: 0, files.logs().firstOrNull() ?: 0), hasGap = true)
        }
        return Picture(files, info, paint?.tiles.orEmpty(), scan?.let { it to rest }, saver(files, info, start))
    }

    /** The next write cuts off the torn end of a log. The whole file stays beside it, in case more was wrong. */
    private fun keepCopy(log: File) = disk.replace(File(log.path + ".cut")) { to ->
        log.inputStream().use { from ->
            val part = ByteArray(64 * 1024)
            while (true) {
                val count = from.read(part)
                if (count < 0) break
                disk.write(to, part.copyOf(count))
            }
        }
    }

    /** Null if it can't be read. A damaged file is set aside, so that it doesn't count as one of the newest two. */
    private fun readPaint(files: PictureFiles, number: Int): SavedPaint? = try {
        files.readPaint(number)
    } catch (_: DamagedException) {
        val file = files.paint(number)
        attempt { disk.rename(file, File(file.path + ".damaged")) }
        null
    } catch (_: IOException) {
        null
    }

    private fun <T> attempt(work: () -> T): T? = try {
        work()
    } catch (_: IOException) {
        null
    }
}

/** An opened picture: put [tiles] on the page, then repeat the actions of [replay]. From then on, [saver] keeps it safe. */
class Picture internal constructor(
    private val files: PictureFiles,
    val info: PictureInfo,
    val tiles: List<PaintTile>,
    private val rest: Pair<LogScan, List<Int>>?,
    val saver: PictureSaver,
) {
    val folder: File get() = files.folder

    /** Strokes and fills that the saved paint doesn't have yet. */
    val replayCount get() = rest?.second?.size ?: 0

    fun replay(paint: (Action) -> Unit) {
        rest?.let { (scan, numbers) -> files.readActions(scan, numbers, paint) }
    }
}
