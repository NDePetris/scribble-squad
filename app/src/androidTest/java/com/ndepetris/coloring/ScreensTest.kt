package com.ndepetris.coloring

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.SheetKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreensTest {
    private val app = AppDriver()

    @After
    fun finish() = app.finish()

    private fun pictures() = app.onSavingThread { app.main.store.pictures() }

    /** Fills the middle of the page, which makes a picture out of a blank sheet. */
    private fun colorIn(sheet: String) {
        app.tap(sheet)
        val page = app.waitForColoring().page
        app.tap("Fill")
        app.tapPage(page)
        assertTrue(app.onScreen { page.canUndo })
    }

    @Test
    fun startedSheetsGoOnAndStartNewKeepsTheOldPicture() {
        app.tap("First Sheets")
        colorIn("Castle Hill")
        app.onScreen { app.main.back() }
        val first = pictures().single()

        app.tap("Castle Hill")
        assertEquals(1, app.waitForColoring().let { app.onScreen { it.page.saver!!.completed } })
        app.onScreen { app.main.back() }

        app.tap("Start New")
        val blank = app.waitForColoring().page
        assertEquals(0, app.onScreen { blank.saver!!.completed })
        app.tapPage(blank, y = 0.3f)
        app.onScreen { app.main.back() }
        app.tap("Gallery")
        app.waitFor("both pictures") { app.find("Castle Hill, Today") }
        val both = pictures()
        assertEquals(2, both.size)
        assertNotEquals(first.id, both.first().id)
        assertEquals(first.revision, both.last().revision)

        app.onScreen { app.main.goHome() }
        app.tap("Keep Going")
        app.waitForColoring()
        app.tap("Home")
        app.waitFor("Home") { app.find("Saved pictures") }
        assertEquals("opening a picture and leaving changes nothing", both.map { it.revision }, pictures().map { it.revision })
    }

    @Test
    fun theArtStudioStartsNewArtInTheShapeOfTheTablet() {
        val isWide = app.main.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val mark = mapOf("Draw" to Tool.FILL, "Scratch" to Tool.SCRATCH)
        fun make(art: String, isMarked: Boolean = true): Page {
            app.tap(art)
            val screen = app.waitForColoring()
            assertEquals(0, app.onScreen { screen.page.saver!!.completed })
            if (isMarked) {
                app.tap(mark.getValue(art).label)
                app.tapPage(screen.page)
                assertTrue(app.onScreen { screen.page.canUndo })
            }
            app.tap("Home")
            app.waitFor("Home") { app.find("Art Studio") }
            return app.main.pages.getValue(pictures().first().info.sheet.id)
        }
        val drawing = make("Draw")
        assertEquals(SheetKind.BLANK, drawing.kind)
        assertEquals(isWide, drawing.width > drawing.height)
        make("Draw", isMarked = false)
        assertEquals("an untouched page isn't kept", 1, pictures().size)

        app.waitFor("the drawing as the last picture") { app.find("Keep going with Drawing") }
        val names = Art.values().map { it.title }
        val labels = app.onScreen { app.all<TextView>().filter { it.isShown && it.text.toString() in names }.toList() }
        assertEquals(names, labels.map { it.text.toString() })
        assertTrue("a name is cut off", app.onScreen { labels.all { it.layout.lineCount == 1 } })
        val scratches = List(3) {
            val sheet = make("Scratch")
            app.waitFor("it as the last picture") { app.find("Keep going with ${sheet.title}") }
            sheet
        }
        assertEquals(listOf(SheetKind.RAINBOW_SCRATCH, SheetKind.SUNSET_SCRATCH, SheetKind.RAINBOW_SCRATCH), scratches.map { it.kind })
        assertTrue(scratches.all { it.width > it.height == isWide })
        assertEquals(4, pictures().size)
    }

    /** They show where a page repeats until it has a mark, and only on the screen. */
    @Test
    fun guidesNeverGetIntoAPicture() {
        val folds = mapOf("Mirror" to listOf(0f to -0.3f, 0f to 0.3f), "Kaleidoscope" to listOf(0f to -0.3f, 0.26f to 0.15f, -0.26f to -0.15f))
        for ((art, spots) in folds) {
            app.tap(art)
            val view = app.waitForColoring().page
            fun marks() = app.onScreen {
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }.let { screen -> spots.map { marksNear(screen, view.width / 2 + it.first * minOf(view.width, view.height), view.height / 2 + it.second * minOf(view.width, view.height)) } }
            assertTrue("$art has guides", marks().all { it > 0 })
            app.tap("Pencil")
            app.tapPage(view, 0.6f, 0.52f)
            assertTrue(app.onScreen { view.canUndo })
            assertTrue("$art still has guides", marks().all { it == 0 })
            app.tap("Undo")
            assertTrue("$art has guides again", marks().all { it > 0 })
            app.tap("Redo")
            app.tap("Home")
            app.waitFor("Home") { app.find("Art Studio") }

            val entry = pictures().first()
            val page = app.main.pages.getValue(entry.info.sheet.id)
            val shown = app.onSavingThread { app.main.store.artwork(entry)!! }.let { ShownPicture(page, it, Painting(page.loadSections(), mostUndoBytes = 0, page.kind), page.loadLines()) }
            val preview = Previews(app.main.store, MainActivity.savingThread).make(entry, page)!!
            for (picture in listOf(shown.artwork.use { Photos.draw(shown) }, preview)) {
                val size = minOf(picture.width, picture.height)
                assertTrue("$art saves no guides", spots.all { marksNear(picture, picture.width / 2 + it.first * size, picture.height / 2 + it.second * size) == 0 })
            }
        }
    }

    /** How many pixels around this spot aren't paper. */
    private fun marksNear(picture: Bitmap, x: Float, y: Float): Int {
        val reach = 20
        val pixels = IntArray(4 * reach * reach)
        picture.getPixels(pixels, 0, 2 * reach, x.toInt() - reach, y.toInt() - reach, 2 * reach, 2 * reach)
        return pixels.count { it != Color.WHITE }
    }

    @Test
    fun undoBringsAPictureBackFromTheTrash() {
        app.tap("First Sheets")
        colorIn("Friendly Robot")
        app.tap("Home") // At once, while the picture is still being saved.
        app.tap("My Pictures")
        val before = app.waitFor("the picture") { app.find("Move Friendly Robot to trash") }.let { pictures().single().revision }
        app.tap("Move Friendly Robot to trash")
        app.waitFor("an empty gallery") { app.find("No pictures here yet.") }
        app.waitFor("the message") { app.find("Picture moved to trash") }
        assertEquals(0, pictures().size)
        app.tap("Undo")
        app.waitFor("the picture again") { app.find("Friendly Robot, Today") }
        assertEquals(before, pictures().single().revision)
        assertNull(app.onScreen { app.find("Undo") })

        app.tap("Move Friendly Robot to trash")
        val shown = app.waitFor("the message") { app.find("Undo") }.let { System.nanoTime() }
        while (app.onScreen { app.find("Undo") } != null) Thread.sleep(50)
        val seconds = (System.nanoTime() - shown) / 1e9
        assertTrue("$seconds seconds to undo", seconds in 7.0..10.0)
        assertEquals(0, pictures().size)
    }

    @Test
    fun hidingTheTrayNeverPaints() {
        app.tap("First Sheets")
        app.tap("Under the Sea")
        val screen = app.waitForColoring()
        for (button in listOf("Hide", "Show tools")) {
            app.tap(button)
            app.tapPage(screen.page, y = 0.95f) // The second tap of a double tap.
            app.tapPage(screen.page, y = 0.95f)
            assertFalse("after $button", app.onScreen { screen.page.canUndo })
            Thread.sleep(600)
        }
        app.tapPage(screen.page)
        assertTrue("then painting works again", app.onScreen { screen.page.canUndo })
    }

    @Test
    fun openingOnePictureRightAfterAnotherKeepsThemApart() {
        app.tap("First Sheets")
        colorIn("Castle Hill")
        app.onScreen { app.main.back() }
        colorIn("Rocket Trip")
        // Back before the next picture has loaded, twice.
        app.onScreen { app.main.back() }
        app.onScreen { app.main.open(app.main.pages.getValue("generated/castle")) { openLatest(it) }; app.main.back() }
        app.onScreen { app.main.open(app.main.pages.getValue("generated/robot")) { startNew(it) }; app.main.back() }
        app.tap("Castle Hill")
        val castle = app.waitForColoring()
        assertEquals(1, app.onScreen { castle.page.saver!!.completed })
        assertEquals(setOf("generated/castle", "generated/rocket-trip"), pictures().map { it.info.sheet.id }.toSet())
    }

    /** However a child leaves, the picture and its preview have the sticker once, without its outline. */
    @Test
    fun aLooseStickerSettlesWhenTheChildLeaves() {
        val ways = mapOf<String, () -> Unit>(
            "Home" to { app.tap("Home") },
            "Back" to { app.onScreen { @Suppress("DEPRECATION") app.main.onBackPressed() } },
            "another app" to {
                app.onScreen { InstrumentationRegistry.getInstrumentation().callActivityOnStop(app.main) }
                app.onScreen { app.main.goHome() }
            },
        )
        for ((name, leave) in ways) {
            app.tap("Draw")
            val screen = app.waitForColoring()
            app.tap("Stickers")
            app.onScreen { screen.closeOpen() }
            app.tapPage(screen.page, 0.5f, 0.5f)
            assertTrue(name, app.onScreen { screen.page.isLoose })
            app.tap("Hide")
            app.tap("Show tools")
            app.onScreen { app.main.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            app.waitFor("landscape") { screen.page.takeIf { app.main.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE } }
            app.onScreen { app.main.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            app.waitFor("portrait") { screen.page.takeIf { app.main.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT } }
            assertTrue("$name: still loose", app.onScreen { screen.page.isLoose })
            val saver = screen.page.saver!!
            assertEquals(0, saver.completed)
            leave()
            app.waitFor("Home") { app.find("Art Studio") }
            assertFalse(name, screen.page.isLoose)
            assertEquals(name, 1, saver.completed)
            val entry = pictures().first()
            val page = app.main.pages.getValue(entry.info.sheet.id)
            val preview = Previews(app.main.store, MainActivity.savingThread).make(entry, page)!!
            val direct = Painting(page.loadSections(), mostUndoBytes = 0, page.kind).apply { open(app.onSavingThread { app.main.store.openLatest(entry.info.sheet) }) }
            assertFalse("$name: it is on the page", direct.isBlank)
            assertTrue("$name: and in the preview", marksNear(preview, preview.width / 2f, preview.height / 2f) > 0)
        }
        assertEquals(3, pictures().size)
    }

    /** More actions must not put off paint that is urgent. */
    @Test
    fun aChildWhoNeverPausesStillGetsThePaintSaved() {
        app.tap("First Sheets")
        colorIn("Under the Sea")
        val page = app.waitForColoring().page
        // Less than 100 ms apart, which is how long urgent paint waits.
        var most = 0
        repeat(200) {
            app.onScreen { if (page.canRedo) page.redo() else page.undo() }
            most = maxOf(most, page.saver!!.actionsSincePaint)
            Thread.sleep(20)
        }
        assertTrue("$most actions went by without saving the paint", most < 100)
    }
}
