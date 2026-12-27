package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import com.ndepetris.coloring.core.SheetKind
import com.ndepetris.coloring.core.StickerPlace
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import kotlin.math.max
import kotlin.math.sqrt
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The newest sticker can be moved, resized and turned until it settles. A page pixel is a screen pixel here. */
class LooseStickerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val density = context.resources.displayMetrics.density
    private val sections = SectionMap(SIZE, SIZE, ShortArray(SIZE * SIZE) { 1 })
    private val lines = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8)
    private val painting = Painting(sections)
    private val folder = File(context.filesDir, "loose-test")
    private val thread = ScheduledThreadPoolExecutor(1)
    private val store = PictureStore(folder, thread, canPaint = Painting::canRepeat)
    private val sheet = Sheet("test/loose", 1, SIZE, SIZE, sections.checksum)
    private val picture = onThread { folder.deleteRecursively(); store.startNew(sheet) }
    private val page = ColoringView(context, lines, painting).apply {
        val exactly = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY)
        measure(exactly, exactly)
        layout(0, 0, SIZE, SIZE)
        tool = Tool.STICKER
        sticker = Sticker.CAT
        color = Color.RED
        size = 0
        saver = picture.saver
    }
    private var time = 1000L
    private var landed = 0L

    @After
    fun clean() {
        thread.shutdownNow()
        folder.deleteRecursively()
    }

    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()
    private fun saved() = picture.saver.completed
    private val place get() = painting.loosePlace

    /** Every action in the log, as a picture that opens would paint it. */
    private fun log(): List<Action> {
        val actions = ArrayList<Action>()
        onThread { store.openLatest(sheet) }.replay { actions += it }
        return actions
    }

    private fun touch(action: Int, vararg at: Pair<Float, Float>, after: Long = 20) {
        time += after
        if (action == MotionEvent.ACTION_DOWN) landed = time
        val ids = Array(at.size) { i -> PointerProperties().apply { id = i } }
        val spots = Array(at.size) { i -> PointerCoords().apply { x = at[i].first; y = at[i].second } }
        val event = MotionEvent.obtain(landed, time, action, at.size, ids, spots, 0, 0, 1f, 1f, 0, 0, 0, 0)
        page.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun tap(x: Float, y: Float) = drag(x to y)

    private fun drag(vararg path: Pair<Float, Float>, lift: Int = MotionEvent.ACTION_UP) {
        touch(MotionEvent.ACTION_DOWN, path.first())
        for (spot in path.drop(1)) touch(MotionEvent.ACTION_MOVE, spot)
        touch(lift, path.last())
        time += 500
    }

    /** Beside the sticker's bottom right corner, for one that lies upright in the top left part of the page. */
    private fun handle(place: StickerPlace = this.place!!): Pair<Float, Float> {
        val away = max(place.reach + 14 * density, 48 * density) * sqrt(0.5f)
        return place.x + away to place.y + away
    }

    private fun Pair<Float, Float>.plus(x: Float, y: Float) = first + x to second + y

    private fun shot(from: Painting = painting) = IntArray(SIZE * SIZE).also {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        from.drawPage(Canvas(bitmap), lines, page.linesOnTop)
        bitmap.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE)
    }

    private fun reopened() = shot(onThread { Painting(sections).apply { open(store.openLatest(sheet)) } })

    @Test
    fun aStickerCanBeMovedResizedAndTurnedUntilItSettles() {
        val blank = shot()
        tap(200f, 200f)
        assertEquals(StickerPlace(200f, 200f, 160f), place)
        drag(200f to 200f, 220f to 220f, 260f to 240f)
        val moved = place!!
        assertTrue("$moved", moved.x > 230 && moved.y > 215)
        assertEquals(160f, moved.width)

        drag(handle(), handle().plus(30f, 30f))
        val bigger = place!!
        assertEquals(160f + 60, bigger.width, 1f)
        assertEquals(moved, bigger.copy(width = 160f))

        val (x, y) = handle()
        drag(x to y, bigger.x to bigger.y + (x - bigger.x) * sqrt(2f)) // From the corner to straight below the middle.
        assertEquals(45f, place!!.angle, 0.5f)
        assertEquals(bigger.width, place!!.width, 1f)

        assertEquals("nothing is saved yet", 0, saved())
        assertArrayEquals("a crash loses only the loose sticker", blank, reopened())
        val last = place
        val loose = shot()
        assertTrue(page.settle())
        assertFalse(page.settle())
        assertEquals(1, saved())
        assertEquals(last, (log().single() as Action.ShapedSticker).place)
        assertArrayEquals("from the log", shot(), reopened())
        picture.saver.savePaint(painting.copyPaint())
        assertArrayEquals("from saved paint", shot(), reopened())
        val settled = shot()
        val off = loose.indices.count { colorsDiffer(loose[it], settled[it]) }
        assertEquals("it doesn't jump when it settles", 0, off)
    }

    /** Rounding can differ by a little where the smooth edges are put down on a tile first. */
    private fun colorsDiffer(a: Int, b: Int) = listOf(Color.red(a) - Color.red(b), Color.green(a) - Color.green(b), Color.blue(a) - Color.blue(b)).any { it !in -8..8 }

    @Test
    fun tapsPlaceManyStickersWithoutExtraSteps() {
        tap(100f, 100f)
        tap(450f, 100f)
        assertEquals(1, saved())
        tap(100f, 450f)
        tap(110f, 455f) // A quick tap on the loose one.
        assertEquals(3, saved())
        assertEquals(110f, place!!.x)
        touch(MotionEvent.ACTION_DOWN, 110f to 455f)
        touch(MotionEvent.ACTION_UP, 110f to 455f, after = 600)
        assertEquals("a long touch isn't a tap", 3, saved())
        page.settle()
        assertTrue("all are ordinary stickers", log().all { it is Action.Sticker })
        assertEquals(4, log().size)
    }

    @Test
    fun aStickerThatEndsAtAnOrdinarySizeIsAnOrdinaryOne() {
        for (size in 0..3) {
            page.size = size
            tap(200f, 200f)
            painting.loosePlace = place!!.copy(width = 700f, angle = 30f)
            painting.loosePlace = place!!.copy(width = Tool.STICKER.widths[size], angle = 0f)
            page.settle()
            assertEquals(size, (log().last() as Action.Sticker).size)
            assertArrayEquals(shot(Painting(sections).apply { holdSticker(Sticker.CAT, Color.RED, size, 200f, 200f); finishSticker() }), shot())
            page.undo()
        }
    }

    @Test
    fun choosingSomethingElseSettles() {
        val choices = listOf<Pair<String, () -> Unit>>(
            "size" to { page.size = 2 },
            "color" to { page.color = Color.BLUE },
            "sticker" to { page.sticker = Sticker.BEE },
            "picking" to { page.isPicking = true },
            "tool" to { page.tool = Tool.MARKER },
        )
        for ((i, choice) in choices.withIndex()) {
            tap(100f + 80 * i, 200f)
            val before = place
            choice.second()
            assertNull(choice.first, place)
            assertEquals(choice.first, i + 1, saved())
            choice.second()
            assertEquals("${choice.first} again", i + 1, saved())
            assertEquals(before!!.x, (log().last() as Action.Sticker).x)
            page.isPicking = false
            page.size = 0
        }
        page.tool = Tool.STICKER
        tap(300f, 450f)
        page.linesOnTop = false
        page.tool = Tool.STICKER
        page.size = page.size
        assertEquals("nothing else was chosen", 300f, place!!.x)
    }

    @Test
    fun aToolChosenWhileAFingerHoldsAStickerLeavesNothingLoose() {
        touch(MotionEvent.ACTION_DOWN, 200f to 200f)
        page.tool = Tool.MARKER
        touch(MotionEvent.ACTION_UP, 200f to 200f)
        assertNull(place)
        assertEquals(1, saved())
        page.tool = Tool.STICKER
        tap(200f, 450f)
        touch(MotionEvent.ACTION_DOWN, 200f to 450f)
        touch(MotionEvent.ACTION_MOVE, 300f to 450f)
        page.tool = Tool.MARKER
        touch(MotionEvent.ACTION_MOVE, 350f to 450f)
        touch(MotionEvent.ACTION_UP, 350f to 450f)
        assertNull(place)
        assertEquals(2, saved())
    }

    @Test
    fun undoAndRedoTreatItAsOneStep() {
        tap(450f, 450f)
        tap(200f, 200f)
        drag(handle(), handle().plus(40f, 10f))
        assertTrue(page.canUndo)
        assertFalse(page.canRedo)
        page.redo()
        val changed = place
        page.undo()
        assertNull(place)
        assertTrue(page.canRedo)
        assertEquals("the first sticker stays", 450f, (log().single() as Action.Sticker).x)
        page.redo()
        assertNull(place)
        assertEquals(changed, (log().last() as Action.ShapedSticker).place)
        assertArrayEquals(shot(), reopened())

        page.undo()
        assertTrue(page.canRedo)
        tap(100f, 450f)
        assertFalse("a new sticker ends what could be redone", page.canRedo)
        page.redo()
        assertEquals(100f, place!!.x)
    }

    /** A small red heart inside a big red one can't be seen, so it isn't a step. */
    @Test
    fun undoOfAStickerThatChangedNothingLeavesTheOneBefore() {
        page.sticker = Sticker.HEART
        page.size = 3
        tap(300f, 300f)
        page.size = 0
        val before = shot()
        tap(300f, 300f)
        page.undo()
        assertNull(place)
        assertArrayEquals(before, shot())
        assertEquals(1, log().size)
        assertTrue(page.canUndo)
    }

    @Test
    fun aPinchChangesNothingWhileAStickerIsLoose() {
        tap(200f, 200f)
        val before = place!!
        for (start in listOf(200f to 200f, handle(), 450f to 450f)) {
            val other = start.plus(-80f, -80f)
            touch(MotionEvent.ACTION_DOWN, start)
            touch(MotionEvent.ACTION_MOVE, start.plus(30f, 30f))
            touch(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), start.plus(30f, 30f), other)
            touch(MotionEvent.ACTION_MOVE, start.plus(30f, 30f), other.plus(-40f, -40f))
            assertEquals("$start", before, place)
            touch(MotionEvent.ACTION_MOVE, start.plus(30f, 30f), other)
            touch(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), start.plus(30f, 30f), other)
            touch(MotionEvent.ACTION_UP, start.plus(30f, 30f))
            assertEquals("$start", before, place)
            page.pinch(0f, 0f, 0f, 0f, 0.01f) // The whole page again.
        }
        assertEquals(0, saved())
    }

    @Test
    fun aCancelledTouchRestoresTheSticker() {
        drag(200f to 200f, 250f to 250f, lift = MotionEvent.ACTION_CANCEL)
        assertNull(place)
        tap(200f, 200f)
        val before = place!!
        for (start in listOf(200f to 200f, handle(), 450f to 450f)) {
            drag(start, start.plus(60f, 40f), start.plus(90f, 10f), lift = MotionEvent.ACTION_CANCEL)
            assertEquals("$start", before, place)
        }
        assertEquals(0, saved())
    }

    @Test
    fun theSmallestStickerCanStillBeMovedAndResized() {
        tap(200f, 200f)
        painting.loosePlace = place!!.copy(width = StickerPlace.SMALLEST)
        drag(200f to 200f, 230f to 200f, 260f to 200f)
        assertTrue("${place!!.x}", place!!.x >= 230)
        assertEquals(StickerPlace.SMALLEST, place!!.width)
        val x = place!!.x
        drag(handle(), handle().plus(50f, 50f))
        assertEquals(StickerPlace.SMALLEST + 100, place!!.width, 1f)
        assertEquals(x, place!!.x)
        drag(handle(), 1f + x to 201f)
        assertEquals(StickerPlace.SMALLEST, place!!.width)
        assertEquals(0, saved())
    }

    @Test
    fun itsMiddleStaysOnThePage() {
        tap(200f, 200f)
        drag(200f to 200f, 100f to 100f, -300f to -300f)
        assertEquals(0f to 0f, place!!.x to place!!.y)
        drag(10f to 10f, 300f to 300f, 599f to 599f, 2000f to 2000f)
        assertEquals(SIZE - 1f to SIZE - 1f, place!!.x to place!!.y)
        page.settle()
        assertArrayEquals(shot(), reopened())
        assertEquals(1, saved())
    }

    /** The art of a turned sticker has to reach every tile it lies on. */
    @Test
    fun turnedStickersAreNeverCutOff() {
        for (kind in listOf(SheetKind.BLANK, SheetKind.MIRROR, SheetKind.KALEIDOSCOPE)) {
            for (angle in -180 until 180 step if (kind == SheetKind.BLANK) 15 else 50) {
                val one = Painting(sections, kind = kind)
                one.holdSticker(Sticker.CAT, 0, 1, 256f, 250f)
                one.dropSticker()
                one.loosePlace = StickerPlace(256f, 250f, 233.3f, angle.toFloat())
                val loose = shot(one)
                val action = one.settleSticker()!!
                val settled = shot(one)
                // Copies that overlap on their smooth edges can differ slightly.
                val off = loose.indices.count { colorsDiffer(loose[it], settled[it]) }
                assertEquals("$kind at $angle", 0, off)
                val again = Painting(sections, kind = kind).apply { repeat(action) }
                assertArrayEquals("$kind at $angle again", settled, shot(again))
            }
        }
    }

    @Test
    fun onlyKnownStickersAndWidthsAreRepeated() {
        fun can(sticker: Int = 1, width: Float = 100f, version: Int = Tool.LOOK) = Painting.canRepeat(Action.ShapedSticker(version, sticker, StickerPlace(5f, 5f, width), 0))
        assertTrue(can())
        assertTrue(can(width = StickerPlace.SMALLEST) && can(width = StickerPlace.LARGEST))
        fun canStamp(sticker: Sticker, width: Float = 100f) = Painting.canRepeat(Action.Stamp(Tool.LOOK, sticker.id, StickerPlace(5f, 5f, width), 0))
        assertTrue(canStamp(Sticker.STAR))
        assertFalse(canStamp(Sticker.CAT) || canStamp(Sticker.STAR, 95f) || canStamp(Sticker.STAR, 769f))
        assertFalse(can(sticker = 99) || can(width = 95f) || can(width = 769f) || can(version = Tool.LOOK + 1))
    }

    private companion object {
        const val SIZE = 600
    }
}
