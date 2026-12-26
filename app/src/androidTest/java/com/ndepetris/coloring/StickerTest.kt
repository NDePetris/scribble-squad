package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stickers lie above the printed lines, and then act like paint. The page has a line down the middle, at x = 300. */
class StickerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sections = SectionMap(SIZE, SIZE, ShortArray(SIZE * SIZE) { if (it % SIZE < 300) 1 else 2 })
    private val lines = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8).apply { Canvas(this).drawRect(295f, 0f, 305f, SIZE.toFloat(), android.graphics.Paint()) }
    private val painting = Painting(sections)
    private val page = ColoringView(context, lines, painting).apply {
        val exactly = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY)
        measure(exactly, exactly)
        layout(0, 0, SIZE, SIZE)
        tool = Tool.STICKER
        sticker = Sticker.HEART
        color = Color.RED
        size = 1
    }

    private fun shot(from: Painting = painting) = IntArray(SIZE * SIZE).also {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        from.drawPage(Canvas(bitmap), lines, page.linesOnTop)
        bitmap.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE)
    }

    private fun IntArray.at(x: Int, y: Int) = this[y * SIZE + x]

    private fun stick(x: Float, y: Float) {
        page.startStroke(x, y, 0)
        page.finishStroke()
    }

    private fun stroke(tool: Tool, color: Int, vararg points: Float, inside: Boolean = false, finish: Boolean = true) {
        painting.startStroke(Brush(tool, color, Pattern.SOLID, 1, inside), points[0], points[1], 0)
        for (i in 2 until points.size step 2) painting.moveStroke(points[i], points[i + 1], i * 30L)
        if (finish) painting.finishStroke()
    }

    @Test
    fun everyStickerHasArt() {
        assertEquals(36, Sticker.values().map { it.id }.toSet().size)
        for (sticker in Sticker.values()) {
            assertEquals(128, sticker.small.width)
            assertNotNull(painting.apply { holdSticker(sticker, Color.BLUE, 0, 300f, 300f) }.finishSticker())
        }
    }

    @Test
    fun aStickerFollowsTheFingerAndCoversTheLines() {
        val blank = shot()
        page.startStroke(100f, 100f, 0)
        page.moveStroke(300f, 300f, 20)
        val held = shot()
        assertEquals("above the line", Color.RED, held.at(300, 300))
        assertEquals("it left the first spot", Color.WHITE, held.at(100, 100))
        assertFalse("no undo while it is held", painting.undo())
        page.cancelStroke()
        assertArrayEquals("a second finger takes it away", blank, shot())
        assertFalse(painting.canUndo)

        page.startStroke(300f, 300f, 0)
        page.finishStroke()
        val stuck = shot()
        assertEquals(Color.RED, stuck.at(300, 300))
        assertEquals("stay inside doesn't cut it", Color.RED, stuck.at(340, 290))
        assertEquals("the line goes on beside it", Color.BLACK, stuck.at(300, 100))
        page.linesOnTop = false
        assertEquals(Color.RED, shot().at(300, 300))
        assertEquals("the eyedropper sees it", Color.RED, painting.colorAt(300f, 300f))
        page.linesOnTop = true

        assertTrue(painting.undo())
        assertArrayEquals(blank, shot())
        assertTrue(painting.redo())
        assertArrayEquals(stuck, shot())
    }

    @Test
    fun aStickerBesideThePageIsNoStep() {
        stick(-20f, 300f)
        assertFalse(painting.canUndo)
        stick(2f, 300f) // Half of it is on the page.
        assertTrue(painting.canUndo)
    }

    @Test
    fun paintOnAStickerShowsAndUndoes() {
        stick(300f, 300f)
        val before = shot()
        stroke(Tool.PATTERN, Color.BLUE, 200f, 300f, 400f, 300f, finish = false)
        val live = shot()
        assertEquals("while drawing", Color.BLUE, live.at(300, 300))
        assertEquals("the line beside the sticker still covers paint", Color.BLUE, live.at(210, 300))
        painting.finishStroke()
        val after = shot()
        assertEquals(Color.BLUE, after.at(300, 300))
        assertEquals("only the paint below the line", Color.RED, after.at(300, 260))
        assertTrue(painting.undo())
        assertArrayEquals(before, shot())
    }

    @Test
    fun paintNextToAStickerStaysBelowTheLines() {
        stick(300f, 300f)
        stroke(Tool.PATTERN, Color.BLUE, 200f, 60f, 400f, 60f) // The same tiles, far from the heart.
        assertEquals(Color.BLACK, shot().at(300, 60))
        assertEquals(Color.BLUE, shot().at(250, 60))
    }

    @Test
    fun theEraserTakesStickersOffAndTheLinesComeBack() {
        stick(300f, 300f)
        stroke(Tool.ERASER, 0, 200f, 300f, 400f, 300f, finish = false)
        assertEquals("while erasing", Color.BLACK, shot().at(300, 300))
        painting.finishStroke()
        assertEquals(Color.BLACK, shot().at(300, 300))
        assertEquals(Color.WHITE, shot().at(270, 300))
        assertTrue(painting.undo())
        assertEquals(Color.RED, shot().at(300, 300))
    }

    @Test
    fun fillClearsTheStickerInsideItsSection() {
        stick(300f, 300f)
        painting.fill(50f, 50f, Color.GREEN, Pattern.SOLID)
        val after = shot()
        assertEquals("the filled side", Color.GREEN, after.at(280, 300))
        assertEquals("the other side", Color.RED, after.at(320, 300))
        assertTrue(painting.undo())
        assertEquals(Color.RED, shot().at(280, 300))
    }

    /** All the way through storage, a preview's tiles and a replay. */
    @Test
    fun stickersAreSavedAndRepeatedExactly() {
        val folder = File(context.filesDir, "sticker-test")
        val thread = ScheduledThreadPoolExecutor(1)
        fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()
        try {
            val store = PictureStore(folder, thread, canPaint = Painting::canRepeat)
            val sheet = Sheet("test/stickers", 1, SIZE, SIZE, sections.checksum)
            val picture = onThread { store.startNew(sheet) }
            page.saver = picture.saver
            stroke(Tool.MARKER, Color.BLUE, 100f, 100f, 500f, 500f) // Not saved, so it must not be in the log's way.
            painting.undo()
            page.sticker = Sticker.CAT
            page.size = 3
            stick(256f, 256f) // Where four tiles meet.
            page.sticker = Sticker.STAR
            stick(500f, 100f)
            page.undo()
            page.redo()
            page.tool = Tool.MARKER
            page.stayInside = false
            page.startStroke(100f, 250f, 0)
            page.moveStroke(500f, 250f, 50)
            page.finishStroke()
            page.tool = Tool.ERASER
            page.startStroke(200f, 200f, 0)
            page.moveStroke(220f, 330f, 50)
            page.finishStroke()
            val expected = shot()
            fun reopened() = onThread { Painting(sections).apply { open(store.openLatest(sheet)) } }
            assertArrayEquals("from the log", expected, shot(reopened()))

            picture.saver.savePaint(painting.copyPaint())
            assertEquals(0, onThread { store.openLatest(sheet) }.replayCount)
            assertArrayEquals("from saved paint", expected, shot(reopened()))

            val shown = Painting(sections, mostUndoBytes = 0)
            onThread { store.artwork(store.pictures().single())!! }.use { artwork ->
                assertEquals(4, artwork.steps)
                shown.show(artwork.start)
                for (i in 0 until artwork.steps) shown.repeat(artwork.step(i))
                assertArrayEquals("the replay", expected, shot(shown))
                shown.show(artwork.tiles)
                artwork.finish(shown::repeat)
                assertArrayEquals("the replay's end", expected, shot(shown))
            }
        } finally {
            thread.shutdownNow()
            folder.deleteRecursively()
        }
    }

    @Test
    fun unknownStickersAreRefused() {
        fun action(sticker: Int = 1, size: Int = 0, version: Int = Tool.LOOK) = Action.Sticker(version, sticker, 5f, 5f, size, Color.RED)
        assertTrue(Painting.canRepeat(action()))
        for (wrong in listOf(action(sticker = 99), action(size = 4), action(size = -1), action(version = Tool.LOOK + 1))) assertFalse(Painting.canRepeat(wrong))
        // A stroke can't be made with a tool that has no brush.
        assertFalse(Painting.canRepeat(Action.Stroke(Tool.STICKER.id, Tool.LOOK, Color.RED, 0, 1, false, FloatArray(2), IntArray(1))))
    }

    @Test
    fun aPictureWithoutStickersHasNoStickerTiles() {
        stroke(Tool.MARKER, Color.BLUE, 100f, 100f, 500f, 500f)
        painting.fill(400f, 50f, Color.GREEN, Pattern.GLITTER)
        assertTrue(painting.copyPaint().all { it.index < 9 })
        stick(300f, 300f)
        assertTrue(painting.copyPaint().any { it.index >= 9 })
        assertNotEquals(0, painting.undoBytes)
        assertNull(painting.finishSticker())
    }

    private companion object {
        const val SIZE = 600
    }
}
