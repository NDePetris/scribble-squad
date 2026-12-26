package com.ndepetris.coloring

import android.graphics.Color
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.SectionMap
import java.util.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/** SPEC.md asks for at least 30 undo steps in 64 MB. This colors a real, full-size page to see if they fit. */
class UndoRoomTest {
    private val random = Random(3)
    private val sections = InstrumentationRegistry.getInstrumentation().targetContext.assets.open("packs/generated/under-the-sea/sections.bin").buffered()
        .use { SectionMap.read(it, WIDTH, HEIGHT) }

    /** A child's pace: packing is done before the next step. */
    private fun Painting.settle() {
        while (isPackingUndo) Thread.sleep(5)
    }

    private fun color() = Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
    private fun <T> any(list: List<T>) = list[random.nextInt(list.size)]

    private fun Painting.fillSomewhere() = fill(random.nextInt(WIDTH).toFloat(), random.nextInt(HEIGHT).toFloat(), color(), any(Pattern.values().toList()))

    /** Strokes with every brush and the eraser, at least [reach] / 2 long each way, inside and outside the lines. */
    private fun Painting.scribble(reach: Int, moves: Int, sizes: IntRange) {
        val brush = Brush(any(Tool.values().filter { it.isBrush }), color(), any(Pattern.values().toList() - Pattern.SOLID), any(sizes.toList()), random.nextInt(3) > 0)
        var x = random.nextInt(WIDTH)
        var y = random.nextInt(HEIGHT)
        startStroke(brush, x.toFloat(), y.toFloat(), 0)
        for (i in 1..moves) {
            x = (x + random.nextInt(2 * reach) - reach).coerceIn(0, WIDTH - 1)
            y = (y + random.nextInt(2 * reach) - reach).coerceIn(0, HEIGHT - 1)
            moveStroke(x.toFloat(), y.toFloat(), i * 80L)
        }
        finishStroke()
    }

    /** Colors for [STEPS] steps and then takes them all back. */
    private fun assertKeepsThirty(name: String, painting: Painting, step: Painting.() -> Unit) {
        repeat(STEPS) {
            painting.step()
            painting.settle()
        }
        val used = painting.undoBytes
        var steps = 0
        while (painting.undo()) steps++
        Log.i("UndoRoomTest", "$name: %d steps in %.1f MB".format(steps, used.toDouble() / MB))
        assertTrue("$name keeps only $steps steps", steps >= 30)
    }

    /** 21 MB is what an app gets on a device that allows it only 64 MB in all. The Fire tablets should allow more. */
    @Test
    fun ordinaryColoringFitsEvenWithLittleMemory() = assertKeepsThirty("ordinary coloring", Painting(sections, 21 * MB)) {
        if (random.nextInt(3) == 0) fillSomewhere() else scribble(150, 8, 0..3)
    }

    @Test
    fun wholePageScribblesFitEvenWithLittleMemory() =
        assertKeepsThirty("whole-page scribbles", Painting(sections, 21 * MB)) { scribble(900, 8, 2..3) }

    /** Pencil grain hardly packs, so this is the hardest page. */
    @Test
    fun wholePageScribblesOverAPageFullOfPencilFit() {
        val painting = Painting(sections, 64 * MB)
        for (y in 0 until HEIGHT step 64) {
            painting.startStroke(Brush(Tool.PENCIL, color(), Pattern.SOLID, 3, false), 0f, y.toFloat(), 0)
            painting.moveStroke(WIDTH.toFloat(), y.toFloat(), 500)
            painting.finishStroke()
        }
        assertKeepsThirty("whole-page scribbles over pencil", painting) { scribble(900, 8, 2..3) }
    }

    /** Every tile holds pencil and stickers, and then more stickers, long erasing and strokes come on top. */
    @Test
    fun aPageCoveredWithStickersFits() {
        val painting = Painting(sections, 64 * MB)
        fun stick(x: Int, y: Int) {
            painting.holdSticker(any(Sticker.values().toList()), color(), 3, x.toFloat(), y.toFloat())
            painting.finishSticker()
        }
        for (y in 0 until HEIGHT step 64) {
            painting.startStroke(Brush(Tool.PENCIL, color(), Pattern.SOLID, 3, false), 0f, y.toFloat(), 0)
            painting.moveStroke(WIDTH.toFloat(), y.toFloat(), 500)
            painting.finishStroke()
        }
        for (y in 200 until HEIGHT step 330) for (x in 200 until WIDTH step 330) stick(x, y)
        assertKeepsThirty("a page covered with stickers", painting) {
            if (random.nextInt(3) == 0) stick(random.nextInt(WIDTH), random.nextInt(HEIGHT)) else scribble(900, 8, 2..3)
        }
        Log.i("UndoRoomTest", "a page covered with stickers: %d MB for the canvas".format(painting.paintBytes / MB))
        assertTrue("${painting.paintBytes / MB} MB", painting.paintBytes <= 60 * MB)
    }

    private companion object {
        const val WIDTH = 1517
        const val HEIGHT = 2048
        const val MB = 1024L * 1024

        /** Some change nothing, such as erasing an empty spot, and those aren't undo steps. */
        const val STEPS = 40
    }
}
