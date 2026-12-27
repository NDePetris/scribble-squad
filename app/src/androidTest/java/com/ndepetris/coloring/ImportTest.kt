package com.ndepetris.coloring

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.ImportedSheets
import com.ndepetris.coloring.core.SheetProcessor
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.zip.CRC32
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adds generated sheets the way a parent would. */
class ImportTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = AppDriver()
    private val files = File(context.cacheDir, "import-test").apply { deleteRecursively(); mkdirs() }

    @After
    fun finish() {
        app.finish()
        files.deleteRecursively()
    }

    /** White paper with a frame and some boxes in a column, so it has two sections more than boxes. */
    private fun draw(canvas: Canvas, boxes: Int) {
        val pen = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.BLACK }
        canvas.drawColor(Color.WHITE)
        canvas.drawRect(20f, 20f, 580f, 780f, pen)
        for (i in 0 until boxes) canvas.drawRect(100f, 60f + i * 120, 500f, 150f + i * 120, pen)
    }

    private fun image(name: String, boxes: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG) = File(files, name).also { file ->
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), boxes)
        file.outputStream().use { bitmap.compress(format, 95, it) }
    }

    private fun pdf(vararg boxes: Int) = File(files, "book.pdf").also { file ->
        val pdf = PdfDocument()
        for ((i, count) in boxes.withIndex()) {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 800, i + 1).create())
            draw(page.canvas, count)
            pdf.finishPage(page)
        }
        file.outputStream().use(pdf::writeTo)
        pdf.close()
    }

    private fun choose(file: File) = app.onScreen { app.main.show(FrameScreen(app.main, Uri.fromFile(file))) }

    private fun isOn(name: String) = app.onScreen { app.find(name)!!.isEnabled }
    private fun tapWhenOn(name: String) {
        val button = app.waitFor(name) { app.find(name)?.takeIf { it.isEnabled } }
        app.onScreen { button.performClick() }
    }

    private fun review(): ReviewScreen {
        tapWhenOn("Next")
        val screen = app.waitFor("the review") { app.main.screen as? ReviewScreen }
        app.waitFor("the parts", FINDING) { screen.found }
        return screen
    }

    private fun confirm(question: () -> AlertDialog?) = app.waitFor("the question") { question()?.takeIf { it.isShowing } }.let { app.onScreen { it.getButton(AlertDialog.BUTTON_POSITIVE).performClick() } }

    private fun add(file: File, name: String): ImportedPage {
        choose(file)
        val screen = review()
        tapWhenOn("Add")
        app.waitFor("the question about the name") { screen.question?.takeIf { it.isShowing } }
        app.onScreen { screen.nameField.setText(name) }
        confirm { screen.question }
        app.waitFor("the parent area") { app.main.screen as? ParentScreen }
        return app.main.catalog.imported.single { it.title == name }
    }

    private fun stageIsEmpty(): Boolean {
        MainActivity.importThread.submit {}.get()
        return File(context.cacheDir, "import").listFiles().orEmpty().isEmpty()
    }

    @Test
    fun aPictureBecomesASheetThatWorksLikeAnyOther() {
        val page = add(image("happy_fish-2.png", 3), "Happy Fish")
        assertTrue("the copy of the file is gone", stageIsEmpty())
        assertTrue(page.id.startsWith("my-sheets/"))
        app.onScreen { app.main.goHome() }
        val packs = app.waitFor("My Sheets") { app.find("My Sheets")?.let { app.main.visiblePacks } }
        assertEquals("before the other packs", "my-sheets", packs.first { !it.isArt }.id)

        // Color it, leave it, and open it again.
        app.tap("My Sheets")
        app.tap("Happy Fish")
        app.waitForColoring()
        app.tap("Fill")
        app.tapPage(app.waitForColoring().page, 0.5f, 0.12f)
        app.onScreen { app.main.goHome() }
        val picture = app.onSavingThread { app.main.store.pictures().single() }
        assertEquals(page.id, picture.info.sheet.id)
        app.waitFor("Keep Going") { app.find("Keep Going") }
        app.tap("Keep Going")
        assertEquals(1, app.waitForColoring().page.saver!!.completed)
        app.onScreen { app.main.goHome() }

        // Hidden, it can't be started, but its picture can still be opened, replayed and saved to photos.
        app.onScreen { app.main.show(ParentScreen(app.main)) }
        app.tap("Change My Sheets")
        app.tap("Hide")
        app.waitFor("the hidden sheet") { app.find("Hidden") }
        app.onScreen { app.main.goHome() }
        app.waitFor("Home") { app.find("Keep Going") }
        assertNull(app.onScreen { app.find("My Sheets") })
        val hidden = app.main.pages.getValue(page.id)
        assertFalse(app.onScreen { app.main.canStart(hidden) })
        val shown = app.onSavingThread { app.main.store.artwork(picture)!! }.use { artwork ->
            val sections = hidden.loadSections()
            Photos.draw(ShownPicture(hidden, artwork, Painting(sections), hidden.loadLines()))
        }
        assertEquals(hidden.width to hidden.height, shown.width to shown.height)
        assertEquals("the paint", COLORS.first().second, shown.getPixel(shown.width / 2, (shown.height * 0.12f).toInt()))
        assertEquals("the line", Color.BLACK, shown.getPixel(shown.width / 2, shown.height * 3 / 760 + 12))
        app.tap("My Pictures")
        app.tap("Play Happy Fish")
        app.waitFor("the replay") { app.main.screen as? ReplayScreen }
        app.onScreen { app.main.goHome() }
        app.waitFor("Home") { app.find("Keep Going") }
        app.tap("Keep Going")
        app.waitForColoring()
        app.onScreen { app.main.goHome() }

        // It can only be deleted once its picture is gone for good.
        fun delete() {
            app.onScreen { app.main.show(MySheetsScreen(app.main)) }
            app.tap("Delete")
            confirm { (app.main.screen as MySheetsScreen).question }
            app.onScreen { } // The dialog only passes the tap on.
            app.onSavingThread { }
            app.onScreen { }
        }
        delete()
        assertEquals("a picture needs it", 1, app.main.catalog.imported.size)
        app.onSavingThread { assertTrue(app.main.store.moveToTrash(picture.id)) }
        delete()
        assertEquals("one in the trash too", 1, app.main.catalog.imported.size)
        app.onSavingThread { app.main.store.deleteForever(picture.id) }
        delete()
        assertEquals(0, app.main.catalog.imported.size)
        assertEquals(0, app.onSavingThread { File(context.filesDir, "my-sheets").list()!!.size })
    }

    @Test
    fun onePageOfAPdfIsAdded() {
        choose(pdf(1, 4, 2))
        app.waitFor("the first page") { app.find("Page 1 of 3") }
        tapWhenOn("Next Page")
        app.waitFor("the second page") { app.find("Page 2 of 3") }
        assertEquals("4 boxes, the paper between them, and the paper outside", 6, review().found!!.page.sectionCount)
        app.onScreen { app.main.back() }
        app.waitFor("the page again") { app.find("Page 2 of 3")?.takeIf { app.find("Next")!!.isEnabled } }
    }

    @Test
    fun whatIsAddedIsAlwaysWhatWasReviewed() {
        choose(image("sheet.png", 2))
        val screen = review()
        val first = screen.found!!
        assertTrue(isOn("Add"))
        app.onScreen { repeat(2) { app.find("Close More")!!.performClick() }; assertFalse("the page doesn't fit the settings", app.find("Add")!!.isEnabled); assertNull("the old page is gone before the new one is made", screen.found) }
        app.waitFor("the new page", FINDING) { screen.found?.takeIf { it !== first } }
        assertEquals("several taps make one page", 8, screen.found!!.settings.gapBridge)
        tapWhenOn("Reset")
        assertFalse(isOn("Add"))
        app.waitFor("the page as it was", FINDING) { screen.found?.takeIf { it.settings.gapBridge == 4 } }
        assertTrue(first.page.sections.contentEquals(screen.found!!.page.sections))
        app.tap("Show Original")
        app.tap("Show Parts")
        val sheet = app.all<SheetView>().single()
        app.onScreen { repeat(2) { sheet.show(screen.found!!) } }
        // Leaving in the middle of the work drops it.
        app.onScreen { app.find("Find More")!!.performClick(); app.main.goHome() }
        MainActivity.importThread.submit {}.get()
        app.onScreen { }
        assertTrue(app.main.screen is HomeScreen)
        assertEquals(0, app.main.catalog.imported.size)
    }

    @Test
    fun badFilesAreExplained() {
        val good = image("good.png", 2).readBytes()
        val whole = image("photo.jpg", 2, Bitmap.CompressFormat.JPEG).readBytes()
        val bad = mapOf(
            "text.png" to "This is no picture".toByteArray(),
            "half.jpg" to whole.copyOf(whole.size / 2),
            "half.pdf" to pdf(1).readBytes().copyOf(200),
            "huge.png" to huge(good),
            "empty.png" to ByteArray(0),
        )
        val messages = bad.map { (name, bytes) ->
            choose(File(files, name).apply { writeBytes(bytes) })
            app.waitFor("a message about $name") { app.all<TextView>().find { it.isShown && (it.text.endsWith(".") && !it.text.startsWith("Drag")) } }
            assertFalse(name, isOn("Next"))
            app.onScreen { app.all<TextView>().first { it.isShown && it.text.endsWith(".") }.text.toString().also { app.main.goHome() } }
        }
        val damaged = "This isn't a picture or PDF that can be read, or it is damaged."
        assertEquals(listOf(damaged, damaged, "This PDF can't be read. It may be damaged.", "This picture is too large. 50 megapixels is the most.", "This file is empty."), messages)
    }

    /** Says that it is 20,000 pixels wide and high. */
    private fun huge(png: ByteArray) = png.copyOf().also { bytes ->
        for (at in listOf(16, 20)) for ((i, byte) in listOf(0, 0, 0x4E, 0x20).withIndex()) bytes[at + i] = byte.toByte()
        val crc = CRC32().apply { update(bytes, 12, 17) }.value
        for (i in 0 until 4) bytes[29 + i] = (crc shr (24 - 8 * i)).toByte()
    }

    @Test
    fun aBigPhotoIsReadUprightAndSmaller() {
        val file = File(files, "photo.jpg")
        val photo = Bitmap.createBitmap(4400, 2200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE); for (x in 0 until 1100) for (y in 0 until 550) setPixel(x, y, Color.BLACK) }
        file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        photo.recycle()
        ExifInterface(file.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}"); saveAttributes() }
        val read = readPicture(ImageDecoder.createSource(file))
        assertEquals(1100 to 2200, read.width to read.height)
        assertTrue("the dark corner has turned with it", Color.red(read.getPixel(1000, 100)) < 60 && Color.red(read.getPixel(100, 100)) > 200)
    }

    /** The picker is another app, so this answers in its place. */
    private class Picker(private val answer: Instrumentation.ActivityResult) : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent) = answer.takeIf { intent.action == Intent.ACTION_OPEN_DOCUMENT }
    }

    @Test
    fun onlyThePickerKeepsTheParentAreaOpen() {
        val file = Intent().setData(Uri.fromFile(image("cat.png", 2)))
        fun pick(result: Int, data: Intent?) {
            val picker = Picker(Instrumentation.ActivityResult(result, data))
            instrumentation.addMonitor(picker)
            app.onScreen { app.main.goHome(); app.main.show(ParentScreen(app.main)) }
            app.tap("Add a File")
            instrumentation.removeMonitor(picker)
        }
        pick(Activity.RESULT_CANCELED, null)
        app.waitFor("the message") { app.find("No file was chosen.") }
        assertTrue(app.main.screen is ParentScreen)
        assertFalse(app.main.picker.isWaiting)
        pick(Activity.RESULT_OK, file)
        app.waitFor("the page") { app.main.screen as? FrameScreen }
        tapWhenOn("Next")

        // Anything else closes it, but keeps the file for later.
        app.waitFor("the review") { app.main.screen as? ReviewScreen }
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        app.waitFor("Home in the background") { app.main.screen as? HomeScreen }
        assertTrue(app.main.stage.waiting != null)
        app.waitFor("the background") { if (app.main.window.decorView.visibility != View.VISIBLE) true else null }
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        app.waitFor("the app") { if (app.main.hasWindowFocus()) true else null }

        // An answer to a question from before Android closed the app doesn't open the parent area either.
        MainActivity.importThread.submit { app.main.stage.waiting?.let(app.main.stage::clear) }.get()
        app.onScreen { app.main.picker.answer(2, Activity.RESULT_OK, file) }
        app.waitFor("the message") { app.find("Your file is ready. Open the parent area to go on.") }
        assertTrue(app.main.screen is HomeScreen)
        app.onScreen { app.main.show(ParentScreen(app.main)) }
        app.tap("Go On Adding")
        review()
        app.onScreen { app.main.goHome(); app.main.show(ParentScreen(app.main)) }
        app.tap("Throw Away")
        app.waitFor("another try") { app.find("Add a File") }
        assertTrue(stageIsEmpty())
    }

    @Test
    fun aTurnedAndCutPageIsWhatTheParentFramed() {
        choose(image("sheet.png", 3))
        app.waitFor("the page") { app.find("Next")?.takeIf { it.isEnabled } }
        app.tap("Turn")
        app.waitFor("the turned page") { app.find("Next")?.takeIf { it.isEnabled } }
        val screen = review()
        val page = screen.found!!.page
        assertTrue("it lies on its side", page.width > page.height)
        assertEquals(5, page.sectionCount)
        app.onScreen { app.main.back() }
        app.waitFor("the page again") { app.find("Next")?.takeIf { it.isEnabled } }
        // Upright, this is the lower half. The frame cuts through no box there.
        app.onScreen { app.all<CropView>().single().area.set(0f, 0f, 0.5f, 1f) }
        val half = review().found!!.page
        assertTrue("less than all: ${half.sectionCount}", half.sectionCount < 5)
    }

    private fun isSaid(part: String) = app.all<TextView>().any { it.isShown && part in it.text }

    @Test
    fun anOlderSheetNeverTakesTheNextFileWithIt() {
        choose(image("first.png", 3))
        val screen = review()
        // Storage is busy, so the first sheet is still being saved when the parent leaves and chooses another file.
        val goOn = CountDownLatch(1)
        val isBusy = CountDownLatch(1)
        val busy = MainActivity.savingThread.submit { isBusy.countDown(); goOn.await() }
        isBusy.await()
        val waitingWork = MainActivity.savingThread.queue.size
        try {
            app.onScreen { screen.finish("First") }
            app.waitFor("the sheet in the queue") { if (MainActivity.savingThread.queue.size > waitingWork) true else null }
            app.onScreen { app.main.goHome() }
            choose(image("second.png", 2))
            app.waitFor("the second page") { app.find("Next")?.takeIf { it.isEnabled } }
        } finally {
            goOn.countDown()
        }
        busy.get()
        app.waitFor("the first sheet") { app.main.catalog.imported.singleOrNull() }
        MainActivity.importThread.submit {}.get()
        app.onScreen { }
        assertTrue("the first sheet doesn't open anything", app.main.screen is FrameScreen)
        val second = app.main.stage.waiting
        assertEquals("the second file is still there", (app.main.screen as FrameScreen).source, second)
        // Also after Android has closed the app, which only leaves the files.
        assertEquals(600, MainActivity.importThread.submit<Int> { ImportStage(File(context.cacheDir, "import")).read(second!!, 0).first.width }.get())
        review()
        tapWhenOn("Add")
        confirm { (app.main.screen as ReviewScreen).question }
        app.waitFor("both sheets") { app.main.catalog.imported.takeIf { it.size == 2 } }
        app.waitFor("the parent area") { app.main.screen as? ParentScreen }
        assertTrue("its own file goes", stageIsEmpty())
    }

    @Test
    fun theParentHearsAboutADamagedSheet() {
        val page = add(image("sheet.png", 2), "Little Cat")
        val file = File(context.filesDir, "${page.id}/sections.gz")
        val whole = file.readBytes()
        file.writeBytes(whole.copyOf().also { for (i in it.size / 2 until it.size) it[i] = 0 })
        app.onScreen { app.main.goHome(); app.main.show(ParentScreen(app.main)) }
        app.waitFor("the parent area") { app.find("Change My Sheets") }
        assertFalse("nobody has read it yet", isSaid("Little Cat"))
        app.onScreen { app.main.goHome() }
        app.tap("My Sheets")
        app.tap("Little Cat")
        app.waitFor("the message") { app.find("This picture can't be opened right now.") }
        // It lasts until the parent looks, whenever that is.
        assertEquals(setOf(page.id), Settings(context).unreadableSheets)
        app.onScreen { app.main.goHome(); app.main.show(ParentScreen(app.main)) }
        app.waitFor("the sheet's name") { if (isSaid("\"Little Cat\"")) true else null }
        MainActivity.importThread.submit {}.get()
        app.onScreen { app.main.show(MySheetsScreen(app.main)) }
        app.waitFor("the mark on its card") { app.find("Can't be read") }
        assertTrue("nothing is deleted", file.exists())

        file.writeBytes(whole)
        app.onScreen { app.main.back() }
        app.waitFor("the end of the warning") { if (app.find("Change My Sheets") != null && !isSaid("Little Cat")) true else null }
        assertEquals(emptySet<String>(), Settings(context).unreadableSheets)
    }

    @Test
    fun anOldFileIsGoneWhenTheParentComesBack() {
        choose(image("sheet.png", 2))
        app.waitFor("the page") { app.find("Next")?.takeIf { it.isEnabled } }
        app.onScreen { app.main.goHome(); app.main.show(ParentScreen(app.main)) }
        app.waitFor("the file") { app.find("Go On Adding") }
        app.onScreen { app.main.goHome() }
        // The app has been open the whole time.
        val source = File(context.cacheDir, "import/${app.main.stage.waiting}/source")
        assertTrue(source.setLastModified(System.currentTimeMillis() - 25 * 60 * 60 * 1000))
        app.onScreen { app.main.show(ParentScreen(app.main)) }
        app.waitFor("another try") { app.find("Add a File") }
        assertTrue(stageIsEmpty())
    }

    /** The same check that runs on the tablets: several of the largest imports in a row, with every change a parent can make. */
    @Test
    fun severalImportsInARowFit() {
        app.onScreen { app.main.show(ParentScreen(app.main)); ImportCheck(app.main).start() }
        app.waitFor("the end of the check", 900) { if (ImportCheck.isRunning) null else true }
        app.onSavingThread { }
        app.onScreen { }
        val result = ImportCheck.result(context)
        Log.i("ScribbleSquad", "Memory check: $result")
        assertTrue(result, result.startsWith("OK: 2 sheets added"))
        assertEquals("the test sheets are gone", 0, app.main.catalog.imported.size)
        assertTrue(stageIsEmpty())
    }

    /** The section finder must fit into what this device allows one app, without asking for more. */
    @Test
    fun theLargestPageFits() {
        val edge = SheetProcessor.LONG_EDGE
        val page = SheetProcessor.process(GrayImage(edge, edge, ByteArray(edge * edge) { (if (it % edge % 128 < 5 || it / edge % 128 < 5) 20 else 235).toByte() }))
        assertEquals(256, page.sectionCount)
        val sheet = app.onSavingThread { app.main.sheets.add(ImportedSheets.Packed(page), "Big") }
        val lines = ImportedPage(sheet).loadLines()
        assertEquals(255, Color.alpha(lines.getPixel(1, 1)))
        assertEquals(0, Color.alpha(lines.getPixel(64, 64)))
    }

    private companion object {
        /** Seconds. An emulator without help from the processor needs almost a minute. */
        const val FINDING = 120
    }
}
