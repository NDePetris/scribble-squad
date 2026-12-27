package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import com.ndepetris.coloring.core.StickerPlace
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** New stamps are paint. Older pictures have stamps that lie on top, and those must look the same forever. */
class StampTest {
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "stamp-test").apply { deleteRecursively() }
    private val thread = ScheduledThreadPoolExecutor(1)
    private val store = PictureStore(folder, thread, canPaint = Painting::canRepeat)
    private val sections = SectionMap(SIZE, SIZE, ShortArray(SIZE * SIZE) { if (it % SIZE < 300) 1 else 2 })
    private val sheet = Sheet("test/stamps", 1, SIZE, SIZE, sections.checksum)
    private val lines = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8).apply { Canvas(this).drawRect(295f, 0f, 305f, SIZE.toFloat(), Paint()) }
    private val painting = Painting(sections)

    /** Upright in a tool size, resized, and turned. */
    private val places = listOf(StickerPlace(300f, 300f, 256f), StickerPlace(300f, 300f, 300f), StickerPlace(300f, 300f, 256f, 40f))

    @After
    fun clean() {
        thread.shutdownNow()
        folder.deleteRecursively()
    }

    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()

    private fun shot(from: Painting = painting) = IntArray(SIZE * SIZE).also {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        from.drawPage(Canvas(bitmap), lines, linesOnTop = true)
        bitmap.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE)
    }

    private fun IntArray.at(x: Int, y: Int) = this[y * SIZE + x]
    private fun reopened() = shot(onThread { Painting(sections).apply { open(store.openLatest(sheet)) } })

    /** The older kinds are made here as earlier builds did. */
    private fun stamp(place: StickerPlace, isPaint: Boolean): Action = painting.run {
        holdSticker(Sticker.HEART, Color.RED, 1, place.x, place.y, isPaint)
        dropSticker()
        loosePlace = place
        settleSticker()!!
    }

    @Test
    fun onlyNewStampsArePaint() {
        val old = listOf(Action.Sticker(Tool.LOOK, Sticker.HEART.id, 300f, 300f, 1, Color.RED)) +
            places.drop(1).map { Action.ShapedSticker(Tool.LOOK, Sticker.HEART.id, it, Color.RED) }
        val new = places.map { stamp(it, isPaint = true) }
        assertEquals(places, new.map { (it as Action.Stamp).place })
        for ((action, isOnTop) in old.map { it to true } + new.map { it to false }) {
            val again = Painting(sections)
            again.repeat(action)
            assertTrue("$action", again.copyPaint().all { it.index >= 9 == isOnTop })
            assertEquals("$action and the line", if (isOnTop) Color.RED else Color.BLACK, shot(again).at(300, 300))
            again.repeat(Action.Fill(Tool.LOOK, 50f, 50f, Color.GREEN, Pattern.SOLID.id))
            assertEquals("$action and a fill", if (isOnTop) Color.RED else Color.GREEN, shot(again).at(270, 300))
        }
    }

    /** From the log alone, from saved paint, from both, after damage and in a replay. */
    @Test
    fun oldAndNewStampsShareAPicture() {
        val picture = onThread { store.startNew(sheet) }
        val looks = mutableListOf(shot())
        fun save(action: Action?) {
            picture.saver.painted(action!!)
            looks += shot()
        }
        for ((i, place) in places.withIndex()) {
            save(stamp(place.copy(x = 150f, y = 130f + 170 * i), isPaint = false))
            save(stamp(place.copy(x = 260f, y = 130f + 170 * i), isPaint = true))
        }
        save(painting.fill(50f, 50f, Color.GREEN, Pattern.SOLID))
        assertEquals("an old stamp stays", Color.RED, shot().at(130, 130))
        assertEquals("a new one is filled over", Color.GREEN, shot().at(285, 130))
        save(stamp(places[2], isPaint = true))
        assertArrayEquals("from the log alone", looks.last(), reopened())

        for (i in looks.size - 2 downTo 0) {
            assertTrue(painting.undo())
            picture.saver.undone()
            assertArrayEquals("back to $i", looks[i], shot())
            if (i == 4) assertArrayEquals("opened after undoing", looks[i], reopened())
        }
        for (i in 1 until looks.size) {
            assertTrue(painting.redo())
            picture.saver.redone()
            assertArrayEquals("again $i", looks[i], shot())
        }
        assertArrayEquals("opened after redoing", looks.last(), reopened())

        picture.saver.savePaint(painting.copyPaint())
        assertEquals(0, onThread { store.openLatest(sheet) }.replayCount)
        assertArrayEquals("from saved paint", looks.last(), reopened())
        save(stamp(places[0].copy(y = 420f), isPaint = false))
        save(stamp(places[1].copy(y = 180f), isPaint = true))
        assertEquals(2, onThread { store.openLatest(sheet) }.replayCount)
        assertArrayEquals("from saved paint and the log", looks.last(), reopened())

        val shown = Painting(sections, mostUndoBytes = 0)
        onThread { store.artwork(store.pictures().single())!! }.use { artwork ->
            shown.show(artwork.start)
            for (i in 0 until artwork.steps) shown.repeat(artwork.step(i))
            assertArrayEquals("the replay", looks.last(), shot(shown))
        }

        val saved = onThread { picture.folder.listFiles()!!.filter { it.name.startsWith("paint-") } }
        assertTrue(saved.isNotEmpty())
        saved.forEach { it.writeBytes(ByteArray(9)) }
        assertArrayEquals("damaged paint is made again from the log", looks.last(), reopened())
    }

    private companion object {
        const val SIZE = 600
    }
}
