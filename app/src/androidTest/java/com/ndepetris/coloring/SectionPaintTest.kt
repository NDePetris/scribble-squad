package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.SectionMap
import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 3's check: no paint crosses a section edge, for every tool. The page has 14 uneven sections. */
class SectionPaintTest {
    private val random = Random(7)
    private val sections = ShortArray(SIZE * SIZE).also { map ->
        val middles = List(14) { random.nextInt(SIZE) to random.nextInt(SIZE) }
        for (i in map.indices) {
            val x = i % SIZE
            val y = i / SIZE
            map[i] = (1 + middles.indices.minByOrNull { (middles[it].first - x) * (middles[it].first - x) + (middles[it].second - y) * (middles[it].second - y) }!!).toShort()
        }
    }
    private val painting = Painting(SectionMap(SIZE, SIZE, sections))

    private fun section(x: Int, y: Int) = sections[y * SIZE + x]

    private fun pixels(draw: (Canvas) -> Unit = painting::drawOn): IntArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return IntArray(SIZE * SIZE).also { bitmap.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
    }

    private fun brush(tool: Tool, size: Int = 3, inside: Boolean = true, pattern: Pattern = Pattern.STARS) =
        Brush(tool, Color.rgb(200, 30, 90), pattern, size, inside)

    /** A long scribble all over the page, from the given spot. */
    private fun scribble(brush: Brush, x: Int, y: Int, finish: Boolean = true) {
        painting.startStroke(brush, x.toFloat(), y.toFloat(), 0)
        for (i in 1..12) painting.moveStroke(random.nextInt(SIZE).toFloat(), random.nextInt(SIZE).toFloat(), i * 60L)
        if (finish) painting.finishStroke()
    }

    private fun assertOnlyChanged(section: Short, before: IntArray, after: IntArray, what: String) {
        var inside = 0
        for (i in before.indices) {
            if (before[i] == after[i]) continue
            if (sections[i] != section) throw AssertionError("$what: pixel ${i % SIZE},${i / SIZE} is outside the section")
            inside++
        }
        assertTrue("$what painted nothing", inside > 0)
    }

    @Test
    fun noToolCrossesASectionEdge() {
        painting.fill(0f, 0f, Color.YELLOW, Pattern.DOTS)
        for (tool in Tool.values().filter { it.isBrush }) {
            for (size in 0..3) {
                if (tool == Tool.ERASER) scribble(brush(Tool.MARKER, inside = false), 300, 300) // Something to erase.
                val x = random.nextInt(SIZE)
                val y = random.nextInt(SIZE)
                val before = pixels()
                scribble(brush(tool, size), x, y, finish = false)
                assertOnlyChanged(section(x, y), before, pixels(), "$tool $size while drawing")
                painting.finishStroke()
                assertOnlyChanged(section(x, y), before, pixels(), "$tool $size")
            }
        }
    }

    @Test
    fun aSoftBrushTapIsEasyToSeeAndStaysInside() {
        for (wobble in listOf(0f, 2f)) {
            val x = random.nextInt(SIZE)
            val y = random.nextInt(SIZE)
            val before = pixels()
            painting.startStroke(brush(Tool.BRUSH), x.toFloat(), y.toFloat(), 0)
            if (wobble > 0) painting.moveStroke(x + wobble, y.toFloat(), 40)
            painting.finishStroke()
            val after = pixels()
            assertTrue("too faint with a wobble of $wobble", Color.alpha(after[y * SIZE + x]) > 150)
            assertOnlyChanged(section(x, y), before, after, "a tap")
            painting.undo()
        }
    }

    @Test
    fun fillReplacesOneWholeSectionAndNothingElse() {
        for (pattern in Pattern.values()) {
            scribble(brush(Tool.MARKER, inside = false), 300, 300)
            scribble(brush(Tool.BRUSH, inside = false), 300, 300)
            val x = random.nextInt(SIZE)
            val y = random.nextInt(SIZE)
            val before = pixels()
            assertNotNull(painting.fill(x.toFloat(), y.toFloat(), Color.BLUE, pattern))
            val after = pixels()
            val whole = pixels { it.drawPaint(Paint().apply { color = Color.BLUE; shader = pattern.shader(Color.BLUE) }) }
            for (i in after.indices) {
                assertEquals("$pattern at ${i % SIZE},${i / SIZE}", if (sections[i] == section(x, y)) whole[i] else before[i], after[i])
            }
        }
    }

    @Test
    fun aFillOffThePageDoesNothing() {
        val before = pixels()
        for ((x, y) in listOf(-1f to 5f, 5f to -1f, SIZE.toFloat() to 5f, 5f to SIZE.toFloat())) assertNull(painting.fill(x, y, Color.BLUE, Pattern.SOLID))
        assertArrayEquals(before, pixels())
        assertFalse(painting.canUndo)
    }

    @Test
    fun patternStrokesLineUpWithEachOtherAndWithFills() {
        for (pattern in Pattern.values().toList() - Pattern.SOLID) {
            val brush = brush(Tool.PATTERN, inside = false, pattern = pattern)
            for (y in listOf(200, 260)) {
                painting.startStroke(brush, 100f, y.toFloat(), 0)
                painting.moveStroke(500f, y.toFloat(), 100)
                painting.finishStroke()
            }
            val whole = pixels { it.drawPaint(Paint().apply { shader = pattern.shader(brush.color) }) }
            val after = pixels()
            for (y in 140..320) for (x in 100..500) assertAlike("$pattern at $x,$y", whole[y * SIZE + x], after[y * SIZE + x])
        }
    }

    /** Android's rounding may be one off. */
    private fun assertAlike(where: String, a: Int, b: Int) {
        val alike = abs(Color.red(a) - Color.red(b)) <= 1 && abs(Color.green(a) - Color.green(b)) <= 1 && abs(Color.blue(a) - Color.blue(b)) <= 1
        assertTrue("$where: ${Integer.toHexString(a)} isn't ${Integer.toHexString(b)}", alike && Color.alpha(a) == Color.alpha(b))
    }

    @Test
    fun withStayInsideOffPaintCrosses() {
        scribble(brush(Tool.MARKER, inside = false), 300, 300)
        val after = pixels()
        assertTrue(after.indices.filter { after[it] != 0 }.map { sections[it] }.toSet().size > 3)
    }

    @Test
    fun theEraserRemovesPaintAndLooksTheSameOnceItLifts() {
        for (spot in listOf(100 to 100, 300 to 300, 500 to 200)) painting.fill(spot.first.toFloat(), spot.second.toFloat(), Color.BLUE, Pattern.SOLID)
        painting.startStroke(brush(Tool.ERASER, inside = false), 100f, 100f, 0)
        for ((i, x) in listOf(300, 500, 500).withIndex()) painting.moveStroke(x.toFloat(), if (i == 0) 300f else 200f, (i + 1) * 60L)
        val live = pixels()
        painting.finishStroke()
        val after = pixels()
        assertEquals(0, after[100 * SIZE + 100])
        assertEquals(0, after[290 * SIZE + 290])
        // Lifting adds the last half step, which ends at the right.
        for (y in 0 until SIZE) for (x in 0 until 300) assertEquals("at $x,$y", live[y * SIZE + x], after[y * SIZE + x])
    }

    @Test
    fun undoAndRedoBringBackEveryPixel() {
        val seen = mutableListOf(pixels())
        val tools = Tool.values()
        for (step in 0 until 30) {
            val x = random.nextInt(SIZE)
            val y = random.nextInt(SIZE)
            val tool = if (step == 0) Tool.FILL else tools[step % tools.size]
            if (tool == Tool.FILL) {
                painting.fill(x.toFloat(), y.toFloat(), Color.rgb(step * 8, 90, 200), Pattern.values()[step % Pattern.values().size])
            } else if (tool == Tool.STICKER) {
                painting.holdSticker(Sticker.values()[step], Color.RED, step % 4, x.toFloat(), y.toFloat())
                assertNotNull(painting.finishSticker())
            } else {
                scribble(brush(tool, step % 4, inside = step % 3 != 0), x, y)
            }
            val now = pixels()
            if (!now.contentEquals(seen.last())) seen += now
        }
        scribble(brush(Tool.MARKER), 50, 50, finish = false)
        assertFalse("undo in the middle of a stroke", painting.undo())
        painting.cancelStroke()

        fun walk(step: () -> Boolean, order: List<IntArray>) {
            var at = 0
            while (step()) {
                val now = pixels()
                if (now.contentEquals(order[at])) continue // A step that changed nothing, such as erasing bare paper.
                at++
                assertArrayEquals("step $at", order[at], now)
            }
            assertEquals(order.size - 1, at)
        }
        walk(painting::undo, seen.reversed())
        walk(painting::redo, seen)
    }

    /** Runs a step that shouldn't change anything, right after an undo. */
    private fun assertIsNoStep(what: String, step: () -> Unit) {
        painting.fill(10f, 10f, Color.RED, Pattern.SOLID)
        assertTrue(painting.undo())
        val before = pixels()
        val bytes = painting.undoBytes
        step()
        assertArrayEquals(what, before, pixels())
        assertTrue("$what lost the redo step", painting.canRedo)
        assertTrue("$what used memory for undo", painting.undoBytes <= bytes) // Packing may have made it less.
    }

    @Test
    fun whatChangesNothingIsNotAStep() {
        fun erase() = scribble(brush(Tool.ERASER, inside = false), 300, 300)
        assertIsNoStep("erasing an empty page", ::erase)
        assertIsNoStep("a cancelled stroke") {
            scribble(brush(Tool.MARKER), 300, 300, finish = false)
            painting.cancelStroke()
        }
        assertFalse(painting.canUndo)

        assertIsNoStep("a stroke beside the page") {
            painting.startStroke(brush(Tool.MARKER), -300f, 300f, 0)
            painting.moveStroke(-200f, 300f, 60)
            painting.finishStroke()
        }

        for (pattern in listOf(Pattern.STARS, Pattern.SOLID)) {
            painting.fill(300f, 300f, Color.BLUE, pattern)
            assertIsNoStep("the same $pattern again") { painting.fill(300f, 300f, Color.BLUE, pattern) }
        }
        assertIsNoStep("a marker over its own solid color") {
            painting.startStroke(brush(Tool.MARKER).copy(color = Color.BLUE), 300f, 300f, 0)
            painting.finishStroke()
        }
        // A tile that holds paint, but none under the eraser.
        val empty = sections.indices.first { sections[it] != section(300, 300) && it % SIZE / 256 == 1 && it / SIZE / 256 == 1 }
        assertIsNoStep("erasing beside the paint") {
            painting.startStroke(brush(Tool.ERASER), (empty % SIZE).toFloat(), (empty / SIZE).toFloat(), 0)
            painting.finishStroke()
        }
        assertTrue(painting.undo())
        assertTrue(painting.undo())
        assertFalse("there were only two steps", painting.canUndo)
        assertTrue(pixels().all { it == 0 })
    }

    @Test
    fun aStepOnTopOfUnchangedPaintUndoesOnlyItself() {
        painting.fill(300f, 300f, Color.BLUE, Pattern.SOLID)
        val before = pixels()
        painting.fill(300f, 300f, Color.BLUE, Pattern.SOLID)
        painting.fill(300f, 300f, Color.GREEN, Pattern.SOLID)
        assertTrue(painting.undo())
        assertArrayEquals(before, pixels())
    }

    @Test
    fun thePrintedLinesSurviveTheEraser() {
        val lines = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8).apply { Canvas(this).drawRect(290f, 0f, 310f, SIZE.toFloat(), Paint()) }
        val page = ColoringView(InstrumentationRegistry.getInstrumentation().targetContext, lines, Painting(SectionMap(SIZE, SIZE, sections))).apply {
            val exactly = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY)
            measure(exactly, exactly)
            layout(0, 0, SIZE, SIZE)
            stayInside = false
            size = 3
        }
        fun stroke(tool: Tool) {
            page.tool = tool
            page.startStroke(100f, 300f, 0)
            page.moveStroke(500f, 300f, 60)
        }
        for (onTop in listOf(true, false)) {
            page.linesOnTop = onTop
            stroke(Tool.PATTERN)
            page.finishStroke()
            assertEquals(onTop, pixels(page::draw)[300 * SIZE + 300] == Color.BLACK)
            stroke(Tool.ERASER)
            page.moveStroke(500f, 301f, 70)
            assertEquals("while erasing", Color.BLACK, pixels(page::draw)[300 * SIZE + 300])
            page.finishStroke()
            val after = pixels(page::draw)
            assertEquals(Color.BLACK, after[300 * SIZE + 300])
            assertEquals(Color.WHITE, after[300 * SIZE + 200])
        }
    }

    private companion object {
        const val SIZE = 600
    }
}
