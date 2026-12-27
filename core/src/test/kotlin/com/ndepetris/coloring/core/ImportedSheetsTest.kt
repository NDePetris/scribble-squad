package com.ndepetris.coloring.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ImportedSheetsTest {
    private val root: File = Files.createTempDirectory("sheets").toFile()
    private val folder = File(root, "my-sheets")
    private val thread = ScheduledThreadPoolExecutor(1)
    private val store = PictureStore(File(root, "pictures"), thread) { true }
    private val sheets = ImportedSheets(folder)

    @AfterTest
    fun cleanUp() {
        thread.shutdownNow()
        thread.awaitTermination(10, TimeUnit.SECONDS)
        root.deleteRecursively()
    }

    private companion object {
        val page = SheetProcessor.process(square())
        val packed = ImportedSheets.Packed(page)
    }

    /** Stops the app at one step, from which on nothing reaches storage. */
    private class DyingDisk(private val lastStep: Int) : Disk() {
        var steps = 0
        private fun step() {
            if (++steps >= lastStep) throw IOException("dead")
        }

        override fun write(file: RandomAccessFile, bytes: ByteArray) {
            if (steps + 1 == lastStep) super.write(file, bytes.copyOf(bytes.size / 2))
            step()
            super.write(file, bytes)
        }

        override fun sync(file: RandomAccessFile) = step().also { super.sync(file) }
        override fun cut(file: RandomAccessFile, length: Long) = step().also { super.cut(file, length) }
        override fun rename(from: File, to: File) = step().also { super.rename(from, to) }
        override fun delete(file: File) = step().also { super.delete(file) }
    }

    private fun color(sheet: ImportedSheets.Entry): Picture {
        val picture = store.startNew(sheetOf(sheet))
        picture.saver.painted(Action.Fill(1, 5f, 5f, 7, 0))
        return picture
    }

    private fun sheetOf(sheet: ImportedSheets.Entry) = Sheet(sheet.id, 1, sheet.width, sheet.height, sheet.readSections().checksum)
    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get(10, TimeUnit.SECONDS)
    private fun file(sheet: ImportedSheets.Entry, name: String) = File(folder, "${sheet.id.substringAfter('/')}/$name")

    @Test
    fun `a sheet comes back exactly as it was reviewed`() {
        val added = sheets.add(packed, "Grandma's \"cat\" = \u00e9\u732b\n")
        val found = ImportedSheets(folder).all().single()
        assertEquals(added.id, found.id)
        assertEquals("Grandma's \"cat\" = \u00e9\u732b\n", found.title)
        assertFalse(found.isHidden)
        assertContentEquals(page.lines, found.readLines())
        assertContentEquals(page.thumbnail().pixels, found.readThumb())
        val map = SectionMap(page.width, page.height, page.sections)
        assertEquals(map.checksum, found.readSections().checksum)
        assertTrue(sheets.bytes() < page.sections.size / 4, "sections are packed")
    }

    @Test
    fun `the same art added again is another sheet`() {
        val first = sheets.add(packed, "One")
        val second = sheets.add(packed, "Two")
        assertNotEquals(first.id, second.id)
        assertEquals(listOf("One", "Two"), sheets.all().map { it.title }.sorted())
    }

    @Test
    fun `wherever the app stops while a sheet is added, it is whole or not there`() {
        var step = 1
        while (true) {
            val disk = DyingDisk(step++)
            val isAdded = runCatching { ImportedSheets(folder, disk).add(packed, "Cat") }.isSuccess
            val again = ImportedSheets(folder)
            again.tidy()
            val left = again.all()
            assertEquals(0, again.damaged())
            assertEquals(left.size, folder.listFiles().orEmpty().size, "nothing else is left after step $step")
            if (isAdded) break
            assertTrue(left.isEmpty(), "step $step")
        }
        assertTrue(step > 20)
    }

    @Test
    fun `tidying touches nothing but unfinished sheets`() {
        val sheet = sheets.add(packed, "Cat")
        File(folder, ".new-something").mkdirs()
        File(folder, ".new-${sheet.id.substringAfter('/')}").mkdirs()
        sheets.tidy()
        assertEquals(setOf(".new-something", sheet.id.substringAfter('/')), folder.list()!!.toSet())
    }

    @Test
    fun `a name and hiding change nothing else`() {
        val sheet = sheets.add(packed, "Cat")
        val before = listOf("sheet.properties", "lines.gz", "sections.gz", "thumb.gz").associateWith { file(sheet, it).readBytes().toList() }
        assertTrue(sheets.change(sheet, title = "Dog"))
        assertTrue(sheets.change(sheets.all().single(), isHidden = true))
        val now = sheets.all().single()
        assertEquals("Dog", now.title)
        assertTrue(now.isHidden)
        assertEquals(sheet.id, now.id)
        assertEquals(before, before.mapValues { file(sheet, it.key).readBytes().toList() })
        file(sheet, "about.properties").writeText("title=\\u00")
        assertEquals("My Sheet", sheets.all().single().title, "without its name, a sheet is still there")
        assertFalse(ImportedSheets(folder, DyingDisk(1)).change(now, title = "Bird"))
    }

    @Test
    fun `a damaged sheet is refused and doesn't stop the others`() {
        val good = sheets.add(packed, "Good")
        fun damaged(change: (ImportedSheets.Entry) -> Unit) = sheets.add(packed, "Bad").also(change)
        for ((from, to) in listOf("format=1" to "format=2", "width=2048" to "width=99999", "height=2048" to "height=0", "sections=2" to "", "created=" to "created=x")) {
            val sheet = damaged { s -> file(s, "sheet.properties").run { assertTrue(from in readText()); writeText(readText().replace(from, to)) } }
            assertEquals(listOf(good.id), sheets.all().map { it.id }, from)
            assertEquals(1, sheets.damaged())
            file(sheet, "").deleteRecursively()
        }
        damaged { file(it, "thumb.gz").delete() }.let { file(it, "").deleteRecursively() }

        fun unpacked(sheet: ImportedSheets.Entry, name: String) = GZIPInputStream(file(sheet, name).inputStream()).use { it.readBytes() }
        fun pack(sheet: ImportedSheets.Entry, name: String, bytes: ByteArray) = GZIPOutputStream(file(sheet, name).outputStream()).use { it.write(bytes) }
        for (name in listOf("lines.gz", "sections.gz", "thumb.gz")) {
            val changes = listOf<(ByteArray) -> ByteArray>({ it + 1 }, { it.copyOf(it.size - 1) }, { b -> b.also { it[it.size / 2 / 2 * 2] = (it[it.size / 2 / 2 * 2] + 1).toByte() } })
            for ((i, change) in changes.withIndex()) {
                val sheet = damaged { pack(it, name, change(unpacked(it, name))) }
                assertFailsWith<IOException>("$name, change $i") { sheet.run { readLines(); readSections(); readThumb() } }
                file(sheet, "").deleteRecursively()
            }
            val cut = damaged { s -> file(s, name).run { writeBytes(readBytes().copyOf(length().toInt() / 2)) } }
            assertFailsWith<IOException>(name) { cut.run { readLines(); readSections(); readThumb() } }
            file(cut, "").deleteRecursively()
        }
        assertContentEquals(page.lines, good.readLines())
    }

    @Test
    fun `a sheet goes only when no picture needs it`() {
        val sheet = sheets.add(packed, "Cat")
        val other = sheets.add(packed, "Dog")
        val blank = onThread { store.startNew(sheetOf(sheet)) }
        assertEquals(ImportedSheets.Deleted.IN_USE, onThread { sheets.delete(sheet, store) }, "it is open")
        blank.saver.close()
        onThread {}

        val picture = onThread { color(sheet) }
        assertEquals(ImportedSheets.Deleted.IN_USE, onThread { sheets.delete(sheet, store) }, "it is being colored")
        picture.saver.close()
        onThread {}
        assertEquals(ImportedSheets.Deleted.IN_USE, onThread { sheets.delete(sheet, store) }, "it is in a gallery")
        val id = onThread { store.pictures().single().id }
        assertTrue(onThread { store.moveToTrash(id) })
        assertEquals(ImportedSheets.Deleted.IN_USE, onThread { sheets.delete(sheet, store) }, "it is in the trash")
        assertEquals(PictureStore.Use.NONE, onThread { store.useOf(other.id) })
        assertEquals(PictureStore.Deleted.YES, onThread { store.deleteForever(id) })
        assertEquals(ImportedSheets.Deleted.YES, onThread { sheets.delete(sheet, store) })
        assertEquals(listOf("Dog"), sheets.all().map { it.title })
    }

    @Test
    fun `a sheet stays while anything in storage can't be read`() {
        val sheet = sheets.add(packed, "Cat")
        val unknown = File(root, "pictures-trash/unknown").apply { mkdirs() }
        assertEquals(PictureStore.Use.NONE, onThread { store.useOf(sheet.id) }, "an empty folder is no picture")
        File(unknown, "actions-0.log.tmp").writeText("half")
        assertEquals(PictureStore.Use.NONE, onThread { store.useOf(sheet.id) }, "nor is one that was never saved")
        File(unknown, "paint-3.bin.damaged").writeText("?")
        assertEquals(ImportedSheets.Deleted.UNSURE, onThread { sheets.delete(sheet, store) })
        assertEquals(1, sheets.all().size)
    }

    @Test
    fun `a crash while deleting leaves the sheet or nothing`() {
        for (step in 1..7) {
            val sheet = sheets.add(packed, "Cat")
            val result = onThread { ImportedSheets(folder, DyingDisk(step)).delete(sheet, store) }
            assertEquals(if (step == 1) ImportedSheets.Deleted.FAILED else ImportedSheets.Deleted.YES, result)
            sheets.tidy()
            assertEquals(if (step == 1) 1 else 0, sheets.all().size, "step $step")
            sheets.all().forEach { onThread { sheets.delete(it, store) } }
            assertEquals(0, folder.list()!!.size)
        }
    }
}
