package com.ndepetris.coloring.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The sheets that a parent has added on this tablet, one folder each. Call it on the thread that writes the pictures,
 * so that a sheet can't go while a picture of it is being saved. Reading a sheet's files is fine on any thread.
 *
 * `sheet.properties`, `lines.gz`, `sections.gz` and `thumb.gz` never change, because pictures need them exactly as they
 * are. What may change is in `about.properties`: the name, and whether children see the sheet. If that file is lost, the
 * sheet is still there.
 */
class ImportedSheets(private val folder: File, private val disk: Disk = Disk()) {
    /** A finished page, packed and ready to be written. Making it takes a while, so do it on another thread. */
    class Packed(page: ColorablePage) {
        private val thumb = page.thumbnail()
        private val map = SectionMap(page.width, page.height, page.sections)
        internal val files = mapOf(
            LINES to zipped { it.write(page.lines) },
            SECTIONS to zipped(map::write),
            THUMB to zipped { it.write(thumb.pixels) },
        )
        internal val about = mapOf(
            "format" to 1,
            "width" to page.width,
            "height" to page.height,
            "sections" to page.sectionCount,
            "sectionsChecksum" to map.checksum,
            "linesChecksum" to checksum(page.lines),
            "thumbWidth" to thumb.width,
            "thumbHeight" to thumb.height,
            "thumbChecksum" to checksum(thumb.pixels),
        )

        private fun zipped(write: (OutputStream) -> Unit) = ByteArrayOutputStream().also { GZIPOutputStream(it).buffered().use(write) }.toByteArray()
    }

    /** A sheet as it was when it was read. Its [id] stays forever, and is never used again. */
    class Entry internal constructor(private val folder: File, private val facts: Map<String, Long>, val title: String, val isHidden: Boolean) {
        val id = "$PACK/${folder.name}"
        val created = facts.getValue("created")
        val width = facts.getValue("width").toInt()
        val height = facts.getValue("height").toInt()
        val thumbWidth = facts.getValue("thumbWidth").toInt()
        val thumbHeight = facts.getValue("thumbHeight").toInt()

        /** How dark the printed line is at each pixel. */
        fun readLines() = read(LINES, width * height, "linesChecksum")

        /** The blank sheet, a quarter of its size, from black to white. */
        fun readThumb() = read(THUMB, thumbWidth * thumbHeight, "thumbChecksum")

        fun readSections(): SectionMap = open(SECTIONS) { input ->
            val map = try {
                SectionMap.read(input, width, height)
            } catch (e: IllegalArgumentException) {
                throw DamagedException("$id: ${e.message}")
            }
            map.also { check(it.checksum, "sectionsChecksum") }
        }

        /** Never unpacks more than it should be, whatever the file says. */
        private fun read(name: String, size: Int, checksum: String): ByteArray = open(name) { input ->
            val bytes = ByteArray(size)
            var count = 0
            while (count < size) {
                val more = input.read(bytes, count, size - count)
                if (more < 0) throw DamagedException("$id: $name is too short")
                count += more
            }
            if (input.read() != -1) throw DamagedException("$id: $name is too long")
            bytes.also { check(checksum(it), checksum) }
        }

        private fun check(found: Int, name: String) {
            if (found.toLong() != facts.getValue(name)) throw DamagedException("$id: $name doesn't fit")
        }

        private fun <T> open(name: String, read: (InputStream) -> T): T = File(folder, name).inputStream().use { file -> read(GZIPInputStream(file, 64 * 1024).buffered()) }
    }

    /** The oldest first, so that new ones don't move the others. Whatever can't be read is left out, but stays in storage. */
    fun all(): List<Entry> = folder.listFiles().orEmpty().filter { ID.matches(it.name) }.mapNotNull(::entry).sortedWith(compareBy({ it.created }, { it.id }))

    /** How many sheets are there but can't be read. */
    fun damaged(): Int = folder.listFiles().orEmpty().count { ID.matches(it.name) && entry(it) == null }

    private fun entry(sheet: File): Entry? {
        val facts = read(File(sheet, FACTS))?.mapValues { it.value.toLongOrNull() ?: return null } ?: return null
        val sizes = 1L..SheetProcessor.LONG_EDGE
        val isWhole = facts["format"] == 1L && NUMBERS.all { it in facts } &&
            listOf("width", "height", "thumbWidth", "thumbHeight").all { facts.getValue(it) in sizes } &&
            listOf(LINES, SECTIONS, THUMB).all { File(sheet, it).length() > 0 }
        if (!isWhole) return null
        val about = read(File(sheet, ABOUT)).orEmpty()
        return Entry(sheet, facts, about["title"].orEmpty().ifBlank { "My Sheet" }, about["hidden"] == "true")
    }

    /** Writes a new sheet, and shows it only once all of it is in storage and reads back right. Throws if storage fails. */
    fun add(sheet: Packed, title: String): Entry {
        val name = UUID.randomUUID().toString()
        val unfinished = File(folder, NEW + name)
        val facts = sheet.about + ("created" to System.currentTimeMillis())
        val files = sheet.files + mapOf(FACTS to text(facts), ABOUT to text(mapOf("title" to title, "hidden" to false)))
        try {
            for ((file, bytes) in files) disk.replace(File(unfinished, file)) { disk.write(it, bytes) }
            for ((file, bytes) in files) if (!File(unfinished, file).readBytes().contentEquals(bytes)) throw IOException("$file wasn't written right")
            val finished = File(folder, name)
            disk.rename(unfinished, finished)
            disk.syncFolder(folder)
            return entry(finished) ?: throw IOException("The new sheet can't be read")
        } catch (e: IOException) {
            clear(unfinished)
            throw e
        }
    }

    /** False if storage fails. The old name and visibility then stay. */
    fun change(sheet: Entry, title: String = sheet.title, isHidden: Boolean = sheet.isHidden): Boolean = try {
        val place = place(sheet)
        if (!place.isDirectory) throw IOException("${sheet.id} is gone")
        disk.replace(File(place, ABOUT)) { disk.write(it, text(mapOf("title" to title, "hidden" to isHidden))) }
        true
    } catch (_: IOException) {
        false
    }

    enum class Deleted { YES, IN_USE, UNSURE, FAILED }

    /**
     * Deletes a sheet for good, but only if no picture needs it. It asks [pictures] at this very moment, on the thread
     * that saves them, so nothing can change in between.
     */
    fun delete(sheet: Entry, pictures: PictureStore): Deleted {
        when (pictures.useOf(sheet.id)) {
            PictureStore.Use.SOME -> return Deleted.IN_USE
            PictureStore.Use.UNSURE -> return Deleted.UNSURE
            PictureStore.Use.NONE -> {}
        }
        val place = place(sheet)
        val doomed = File(folder, DELETING + place.name)
        try {
            disk.rename(place, doomed) // In one step, so that a crash can't leave half a sheet.
        } catch (_: IOException) {
            return Deleted.FAILED
        }
        clear(doomed)
        return Deleted.YES
    }

    /** Removes what a crash has left of sheets that were being added or deleted. Call it before anything is added. */
    fun tidy() = folder.listFiles().orEmpty().filter { file -> listOf(NEW, DELETING).any { file.name.startsWith(it) && ID.matches(file.name.removePrefix(it)) } }.forEach(::clear)

    fun bytes(): Long = folder.listFiles().orEmpty().sumOf { sheet -> sheet.listFiles().orEmpty().sumOf { it.length() } }

    private fun place(sheet: Entry) = File(folder, sheet.id.substringAfter('/'))

    /** What storage refuses to delete stays until the next [tidy]. */
    private fun clear(doomed: File) {
        for (file in doomed.listFiles().orEmpty().asList() + doomed) {
            try {
                disk.delete(file)
            } catch (_: IOException) {
            }
        }
    }

    companion object {
        /** No built-in pack may be called this. */
        const val PACK = "my-sheets"
        private const val FACTS = "sheet.properties"
        private const val ABOUT = "about.properties"
        private const val LINES = "lines.gz"
        private const val SECTIONS = "sections.gz"
        private const val THUMB = "thumb.gz"
        private const val NEW = ".new-"
        private const val DELETING = ".deleting-"
        private const val MOST_TEXT = 100_000L
        private val NUMBERS = listOf("width", "height", "sections", "sectionsChecksum", "linesChecksum", "thumbWidth", "thumbHeight", "thumbChecksum", "created")
        private val ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        private fun checksum(bytes: ByteArray) = CRC32().apply { update(bytes, 0, bytes.size) }.value.toInt()

        private fun text(values: Map<String, Any>) = StringWriter().also { writer ->
            Properties().apply { values.forEach { (name, value) -> setProperty(name, value.toString()) } }.store(writer, null)
        }.toString().toByteArray()

        private fun read(file: File): Map<String, String>? = try {
            if (file.length() > MOST_TEXT) throw IOException("$file is too long")
            val values = Properties().apply { load(StringReader(file.readText())) }
            values.stringPropertyNames().associateWith(values::getProperty)
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
