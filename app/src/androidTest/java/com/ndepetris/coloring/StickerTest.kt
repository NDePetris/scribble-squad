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

/** Stickers lie above the paint and the printed lines, and only the eraser changes them. The page has a line down the middle, at x = 300. */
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

    /** Hearts that lie on top, as they did before stamps were paint. Their one color is easy to look for. */
    private fun stick(x: Float, y: Float) {
        painting.holdSticker(page.sticker, page.color, page.size, x, y, isPaint = false)
        painting.finishSticker()?.let { page.saver?.painted(it) }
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
        page.sticker = Sticker.BALLOON
        page.startStroke(100f, 100f, 0)
        page.moveStroke(300f, 280f, 20)
        val held = shot()
        assertTrue("above the line", held.at(300, 280) !in listOf(Color.BLACK, Color.WHITE))
        assertEquals("it left the first spot", Color.WHITE, held.at(100, 100))
        assertFalse("no undo while it is held", painting.undo())
        page.cancelStroke()
        assertArrayEquals("a second finger takes it away", blank, shot())
        assertFalse(painting.canUndo)

        page.sticker = Sticker.HEART
        stick(300f, 300f)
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

    /** The sticker tiles, without the paint. */
    private fun stickerPixels() = painting.copyPaint().filter { it.index >= 9 }.associate { tile ->
        tile.index to ByteArray(PaintLayer.TILE_BYTES).also(tile::read).toList()
    }

    @Test
    fun strokesGoUnderAStickerThatIsAlreadyThere() {
        stick(300f, 300f)
        val sticker = stickerPixels()
        for (tool in Tool.values().filter { it.isBrush && it != Tool.ERASER }) {
            stroke(tool, Color.BLUE, 100f, 300f, 500f, 300f, finish = false)
            assertEquals("$tool while drawing", Color.RED, shot().at(300, 300))
            assertNotEquals("$tool beside it", Color.WHITE, shot().at(120, 300))
            painting.finishStroke()
            assertEquals(tool.label, Color.RED, shot().at(300, 300))
            assertEquals("$tool changed the sticker", sticker, stickerPixels())
            assertTrue(painting.undo())
        }
        stroke(Tool.PATTERN, Color.BLUE, 100f, 300f, 500f, 300f)
        val below = Painting(sections).apply { show(painting.copyPaint().filter { it.index < 9 }) }
        assertEquals("the paint goes on below", Color.BLUE, shot(below).at(280, 300))
    }

    @Test
    fun paintNextToAStickerStaysBelowTheLines() {
        stick(300f, 300f)
        stroke(Tool.PATTERN, Color.BLUE, 200f, 60f, 400f, 60f) // The same tiles, far from the heart.
        assertEquals(Color.BLACK, shot().at(300, 60))
        assertEquals(Color.BLUE, shot().at(250, 60))
    }

    @Test
    fun fillGoesUnderAStickerToo() {
        stick(300f, 300f)
        val sticker = stickerPixels()
        painting.fill(50f, 50f, Color.GREEN, Pattern.SOLID)
        assertEquals(sticker, stickerPixels())
        assertEquals(Color.RED, shot().at(280, 300))
        assertEquals("beside it", Color.GREEN, shot().at(100, 300))
        painting.fill(200f, 300f, Color.BLUE, Pattern.SOLID) // The tap itself is on the sticker.
        assertEquals(sticker, stickerPixels())
        assertEquals(Color.BLUE, shot().at(100, 300))
    }

    @Test
    fun aNewStickerCoversAnOlderOne() {
        stick(300f, 300f)
        page.color = Color.BLUE
        stick(340f, 300f)
        assertEquals(Color.BLUE, shot().at(340, 300))
        assertEquals("what sticks out", Color.RED, shot().at(195, 270))
        assertTrue(painting.undo())
        assertEquals(Color.RED, shot().at(340, 300))
    }

    /** The whole path takes stickers off, but only the section where it began loses paint. Both are one step. */
    @Test
    fun theEraserCutsStickersAcrossSectionsAndPaintInside() {
        painting.fill(50f, 50f, Color.GREEN, Pattern.SOLID)
        painting.fill(500f, 50f, Color.BLUE, Pattern.SOLID)
        stick(300f, 300f)
        val before = shot()
        stroke(Tool.ERASER, 0, 100f, 300f, 480f, 300f, 520f, 300f, inside = true, finish = false)
        val live = shot()
        painting.finishStroke()
        val after = shot()
        for (now in listOf(live, after)) {
            assertEquals("paint where it began", Color.WHITE, now.at(120, 300))
            assertEquals("paint and sticker where it began", Color.WHITE, now.at(270, 300))
            assertEquals("the line comes back", Color.BLACK, now.at(300, 300))
            assertEquals("the sticker goes in the other section, and its paint stays", Color.BLUE, now.at(340, 300))
            assertEquals(Color.BLUE, now.at(480, 300))
            assertEquals("the rest of the sticker stays", Color.RED, now.at(270, 350))
            assertEquals(Color.RED, now.at(340, 250))
        }
        assertTrue(painting.undo())
        assertArrayEquals("one step brings back both", before, shot())
        assertTrue(painting.redo())
        assertArrayEquals(after, shot())

        painting.undo()
        stroke(Tool.ERASER, 0, 100f, 300f, 500f, 300f)
        assertEquals("without staying inside, paint goes too", Color.WHITE, shot().at(340, 300))
        painting.undo()
        stroke(Tool.ERASER, 0, 100f, 300f, 500f, 300f, finish = false)
        painting.cancelStroke()
        assertArrayEquals("a second finger changes nothing", before, shot())
    }

    @Test
    fun erasingOnlyAStickerIsAStep() {
        stick(300f, 300f)
        val before = shot()
        stroke(Tool.ERASER, 0, 256f, 256f, 257f, 257f, inside = true) // Where four tiles meet.
        for ((x, y) in listOf(250 to 250, 260 to 250, 250 to 260, 260 to 260)) assertEquals("$x, $y", Color.WHITE, shot().at(x, y))
        assertTrue(painting.undo())
        assertArrayEquals(before, shot())
        assertTrue(painting.undo())
        assertTrue(stickerPixels().isEmpty())
        stroke(Tool.ERASER, 0, 256f, 256f, 257f, 257f)
        assertFalse("nothing left to erase", painting.canUndo)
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
            page.stayInside = true
            page.startStroke(200f, 200f, 0)
            page.moveStroke(420f, 330f, 50)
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

    /** A stamp goes under the printed lines and the stickers, and brushes, fill and eraser change it like any paint. */
    @Test
    fun stampsArePaint() {
        fun stamp(x: Float, y: Float) = painting.run { holdSticker(Sticker.HEART, Color.RED, 1, x, y); finishSticker() }
        page.sticker = Sticker.DONUT
        stick(500f, 500f)
        val sticker = stickerPixels()
        painting.fill(50f, 50f, Color.GREEN, Pattern.SOLID)
        page.sticker = Sticker.HEART
        page.startStroke(300f, 300f, 0)
        page.finishStroke()
        val loose = shot()
        page.settle()
        for (now in listOf(loose, shot())) {
            assertEquals("the line shows", Color.BLACK, now.at(300, 300))
            assertEquals("above older paint", Color.RED, now.at(250, 300))
            assertEquals("on both sides", Color.RED, now.at(340, 300))
        }
        stamp(500f, 500f)
        assertEquals("stickers stay as they are", sticker, stickerPixels())
        assertTrue(painting.undo())
        val before = shot()

        stroke(Tool.PATTERN, Color.BLUE, 200f, 300f, 280f, 300f)
        assertEquals("a brush goes over it", Color.BLUE, shot().at(250, 300))
        painting.undo()
        stroke(Tool.ERASER, 0, 200f, 300f, 400f, 300f, inside = true)
        assertEquals("the eraser takes it off", Color.WHITE, shot().at(250, 300))
        assertEquals("but not in the other section", Color.RED, shot().at(340, 300))
        painting.undo()
        painting.fill(50f, 50f, Color.YELLOW, Pattern.SOLID)
        assertEquals("a fill replaces it", Color.YELLOW, shot().at(250, 300))
        assertEquals("only in its section", Color.RED, shot().at(340, 300))
        assertTrue(painting.undo())
        assertArrayEquals(before, shot())
    }

    /** Pictures from release 1.2 have stamps that lie on top. They must look the same forever. */
    @Test
    fun oldStampsStayOnTop() {
        val old = Action.Sticker(Tool.LOOK, Sticker.HEART.id, 300f, 300f, 1, Color.RED)
        val new = painting.run { holdSticker(Sticker.HEART, Color.RED, 1, 300f, 300f); finishSticker() }
        assertTrue("$new", new is Action.ShapedSticker)
        for ((action, seen) in listOf(old to Color.RED, new!! to Color.GREEN)) {
            val again = Painting(sections)
            again.repeat(action)
            assertEquals(action == old, again.copyPaint().all { it.index >= 9 })
            again.repeat(Action.Fill(Tool.LOOK, 50f, 50f, Color.GREEN, Pattern.SOLID.id))
            assertEquals(seen, shot(again).at(270, 300))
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
