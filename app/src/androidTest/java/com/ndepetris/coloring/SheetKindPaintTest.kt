package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.util.Log
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.SheetKind
import java.util.Random
import java.util.concurrent.Executors
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Blank paper, mirror, kaleidoscope and scratch art. */
class SheetKindPaintTest {
    private val brushes = listOf(Tool.PENCIL, Tool.MARKER, Tool.BRUSH, Tool.PATTERN)

    private fun painting(kind: SheetKind, undoBytes: Long = 64 * MB, size: Int = SIZE) =
        Painting(SectionMap(size, size, ShortArray(size * size) { 1 }), undoBytes, kind)

    private fun Painting.draw(tool: Tool, vararg at: Pair<Float, Float>, color: Int = Color.BLUE, pattern: Pattern = Pattern.SOLID, size: Int = 2): Action? {
        startStroke(Brush(tool, color, pattern, size, false), at[0].first, at[0].second, 0)
        for (i in 1 until at.size) moveStroke(at[i].first, at[i].second, i * 60L)
        return finishStroke()
    }

    private fun Painting.ring(x: Float, y: Float, radius: Float, share: Float = 1f): Action? =
        draw(Tool.MARKER, *Array(41) { x + radius * cos(it * share * 2 * PI / 40).toFloat() to y + radius * sin(it * share * 2 * PI / 40).toFloat() }, color = Color.BLACK, size = 0)

    private fun Painting.stick(sticker: Sticker, x: Float, y: Float, size: Int = 1, isPaint: Boolean = sticker.isStamp): Action? {
        holdSticker(sticker, Color.RED, size, x, y, isPaint)
        return finishSticker()
    }

    private fun Painting.look(): Bitmap {
        val page = Bitmap.createBitmap(sections.width, sections.height, Bitmap.Config.ARGB_8888)
        drawPage(Canvas(page), Bitmap.createBitmap(sections.width, sections.height, Bitmap.Config.ALPHA_8), linesOnTop = true)
        return page
    }

    private fun Painting.pixels(): String {
        val crc = CRC32()
        val pixels = ByteArray(PaintLayer.TILE_BYTES)
        for (tile in copyPaint()) {
            tile.read(pixels)
            if (pixels.all { it == 0.toByte() }) continue
            crc.update(tile.index)
            crc.update(pixels)
        }
        return "%08x".format(crc.value)
    }

    private fun off(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
    private fun assertColor(expected: Int, found: Int, most: Int = 3) = assertTrue("%08x instead of %08x".format(found, expected), off(expected, found) <= most)

    /** The share of the page where its copy looks clearly different. */
    private fun Bitmap.uneven(copy: (Float, Float) -> Pair<Float, Float>): Float {
        var different = 0
        var count = 0
        for (y in 0 until height step 3) for (x in 0 until width step 3) {
            val (toX, toY) = copy(x + 0.5f - width / 2f, y + 0.5f - height / 2f)
            val copyX = (toX + width / 2f).toInt()
            val copyY = (toY + height / 2f).toInt()
            if (copyX !in 0 until width || copyY !in 0 until height) continue
            count++
            if (off(getPixel(x, y), getPixel(copyX, copyY)) > 60) different++
        }
        return different.toFloat() / count
    }

    @Test
    fun strokesAndStickersRepeatTurnedAndReflected() {
        for (kind in listOf(SheetKind.MIRROR, SheetKind.KALEIDOSCOPE)) {
            val painting = painting(kind)
            painting.draw(Tool.MARKER, 420f to 60f, 520f to 90f, 600f to 260f)
            painting.stick(Sticker.ROCKET, 650f, 384f, 0) // It leans and has no two equal sides.
            val page = painting.look()
            assertNotEquals(Color.WHITE, page.getPixel(520, 90))
            for (copy in kind.symmetry.copies) {
                val uneven = page.uneven { x, y -> copy.x(x, y) to copy.y(x, y) }
                assertTrue("$kind $uneven", uneven < 0.012f)
            }
            // Not only moved: the plain sticker at the place of its copy looks different.
            val other = painting(SheetKind.BLANK).apply { stick(Sticker.ROCKET, SIZE - 650f, 384f, 0) }.look()
            var different = 0
            for (y in 314..454 step 2) for (x in SIZE - 720..SIZE - 580 step 2) if (off(other.getPixel(x, y), page.getPixel(x, y)) > 60) different++
            assertTrue("$different", different > 100)
        }
    }

    /** Along a line between copies, and through the middle, where all copies meet. */
    @Test
    fun copiesOverEachOtherAreNoDarker() {
        val middle = SIZE / 2f
        for (tool in brushes) {
            val plain = painting(SheetKind.BLANK).apply { draw(tool, middle to 100f, middle to 300f) }
            for (kind in listOf(SheetKind.MIRROR, SheetKind.KALEIDOSCOPE)) {
                val painting = painting(kind).apply { draw(tool, middle to 100f, middle to 300f) }
                fun Painting.ink() = look().let { page -> (0 until 400).sumOf { 255 - Color.red(page.getPixel((middle - 20 + it % 40).toInt(), 195 + it / 40)) } / 400 }
                assertEquals("$kind $tool", plain.ink().toFloat(), painting.ink().toFloat(), 14f)
            }
            val dot = painting(SheetKind.BLANK).apply { draw(tool, middle to middle) }.look()
            val six = painting(SheetKind.KALEIDOSCOPE).apply { draw(tool, middle to middle) }.look()
            var most = 0
            for (y in -15..15) for (x in -15..15) most = maxOf(most, Color.red(dot.getPixel(SIZE / 2 + x, SIZE / 2 + y)) - Color.red(six.getPixel(SIZE / 2 + x, SIZE / 2 + y)))
            assertTrue("$tool is $most darker in the middle", most <= 30)
        }
    }

    @Test
    fun aGestureIsOneActionAndOneStepBack() {
        for (kind in listOf(SheetKind.MIRROR, SheetKind.KALEIDOSCOPE)) {
            val painting = painting(kind)
            val looks = arrayListOf(painting.pixels())
            val actions = ArrayList<Action>()
            fun step(action: Action?) {
                actions += action!!
                looks += painting.pixels()
            }
            step(painting.ring(560f, 230f, 90f))
            step(painting.fill(560f, 230f, Color.GREEN, Pattern.SOLID))
            for (tool in brushes) step(painting.draw(tool, 300f to 90f, 500f to 200f, 380f to 380f, pattern = Pattern.GLITTER))
            step(painting.stick(Sticker.CAT, 500f, 250f))
            step(painting.stick(Sticker.STAR, 540f, 300f))
            step(painting.draw(Tool.ERASER, 420f to 200f, 600f to 260f))
            for (i in looks.size - 2 downTo 0) {
                assertTrue(painting.undo())
                assertEquals("$kind back to $i", looks[i], painting.pixels())
            }
            assertFalse(painting.undo())
            for (i in 1 until looks.size) {
                assertTrue(painting.redo())
                assertEquals("$kind again $i", looks[i], painting.pixels())
            }
            // The same as a saved picture that is opened or replayed.
            val again = painting(kind, 0)
            actions.forEach(again::repeat)
            assertEquals(looks.last(), again.pixels())
        }
    }

    @Test
    fun stickersStayOnTopAndTheEraserTakesAllCopies() {
        val painting = painting(SheetKind.MIRROR)
        painting.stick(Sticker.BALLOON, 560f, 300f)
        val before = painting.look()
        painting.draw(Tool.MARKER, 480f to 300f, 640f to 300f)
        painting.fill(700f, 700f, Color.YELLOW, Pattern.SOLID)
        for (x in listOf(560, SIZE - 1 - 560)) assertColor(before.getPixel(x, 290), painting.look().getPixel(x, 290))
        assertColor(Color.YELLOW, painting.look().getPixel(60, 60))
        painting.draw(Tool.ERASER, 480f to 290f, 640f to 290f)
        for (x in listOf(560, SIZE - 1 - 560)) assertEquals(Color.WHITE, painting.look().getPixel(x, 290))
        assertNotNull(painting.draw(Tool.ERASER, 560f to 330f))
    }

    @Test
    fun fillsWhatIsDrawnUnderStickers() {
        val painting = painting(SheetKind.BLANK)
        painting.ring(300f, 300f, 150f)
        painting.stick(Sticker.DONUT, 300f, 300f)
        val action = painting.fill(200f, 300f, Color.RED, Pattern.SOLID)!!
        val page = painting.look()
        assertEquals(Color.RED, page.getPixel(300, 410))
        assertEquals(Color.WHITE, page.getPixel(600, 600))
        painting.draw(Tool.ERASER, 300f to 300f, 330f to 330f, size = 3)
        assertEquals("no hole was left below the sticker", Color.RED, painting.apply { undo() }.colorAt(300f, 410f))
        assertNull("the same again changes nothing", painting.fill(200f, 300f, Color.RED, Pattern.SOLID))
        painting.fill(200f, 300f, Color.GREEN, Pattern.SOLID)
        assertEquals(Color.GREEN, painting.look().getPixel(300, 410))
        val again = painting(SheetKind.BLANK).apply { ring(300f, 300f, 150f); stick(Sticker.DONUT, 300f, 300f); repeat(action) }
        assertEquals(page.getPixel(300, 410), again.look().getPixel(300, 410))
    }

    /** What a child really draws with, and not only clean shapes. */
    @Test
    fun outlinesOfEveryBrushHoldAFill() {
        for (tool in brushes) for (size in 0..3) for (color in listOf(Color.BLACK, COLORS[0].second, COLORS[7].second, COLORS[2].second)) {
            val painting = painting(SheetKind.BLANK)
            painting.draw(tool, *Array(41) { 380f + 220 * cos(it * PI / 20).toFloat() to 380f + 220 * sin(it * PI / 20).toFloat() }, color = color, pattern = Pattern.STRIPES, size = size)
            painting.fill(380f, 380f, Color.GREEN, Pattern.SOLID)
            val page = painting.look()
            assertEquals("$tool $size", Color.GREEN, page.getPixel(380, 380))
            assertEquals("$tool $size %08x leaks".format(color), Color.WHITE, page.getPixel(20, 20))
        }
    }

    /**
     * How many pixels of an outline look different, and how many it has. Everywhere else both pages must be the same.
     * This stays apart from the drawing: on the Android 9 emulator, positions kept during such a long loop turned into 0.
     */
    private fun compareOutlines(untouched: Bitmap, expected: Bitmap, found: Bitmap): Pair<Int, Int> {
        var edge = 0
        var different = 0
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            if (untouched.getPixel(x, y) == Color.WHITE) { // Not a part of the outline.
                assertEquals("$x $y", expected.getPixel(x, y), found.getPixel(x, y))
            } else {
                edge++
                if (off(expected.getPixel(x, y), found.getPixel(x, y)) > 64) different++
            }
        }
        return different to edge
    }

    /** The outline itself, pixel by pixel: coloring again must leave no more of the old color there than a first fill does. */
    @Test
    fun coloringAgainLeavesNoOldColorInTheOutline() {
        val center = SIZE / 2f
        fun shape(tool: Tool, color: Int, size: Int, kind: SheetKind) = painting(kind).apply {
            val x = if (kind == SheetKind.BLANK) center else 560f
            draw(tool, *Array(42) { x + 90 * cos(it * PI / 20).toFloat() to center + 90 * sin(it * PI / 20).toFloat() }, color = color, size = size)
        }
        val outlines = listOf(Tool.PENCIL, Tool.BRUSH).flatMap { tool -> listOf(Triple(tool, 0, "Black"), Triple(tool, 1, "Yellow"), Triple(tool, 2, "Blue")) }
        fun color(name: String) = COLORS.single { it.first == name }.second
        for ((tool, size, name) in outlines) for (kind in if (size == 1) listOf(SheetKind.BLANK, SheetKind.KALEIDOSCOPE) else listOf(SheetKind.BLANK)) {
            val x = if (kind == SheetKind.BLANK) center else 560f
            fun filled(vararg colors: String) = shape(tool, color(name), size, kind).apply { for (color in colors) fill(x, center, color(color), Pattern.SOLID) }.look()
            val untouched = shape(tool, color(name), size, kind).look()
            val once = filled("Lime")
            for (colors in listOf(arrayOf("Red", "Lime"), arrayOf("Navy", "Lime"), arrayOf("Red", "Navy", "Pink", "Lime"))) {
                val again = filled(*colors)
                val (different, edge) = compareOutlines(untouched, once, again)
                Log.i("KINDS", "$kind $tool $name ${colors.toList()}: $different of $edge outline pixels differ")
                assertTrue("$kind $tool $name ${colors.toList()}: $different of $edge", different <= edge / 200)
            }
        }
    }

    @Test
    fun coloringAgainLeavesTheShapeNextToItAlone() {
        val painting = painting(SheetKind.BLANK)
        painting.draw(Tool.PENCIL, 100f to 100f, 600f to 100f, 600f to 500f, 100f to 500f, 100f to 100f, color = Color.BLACK, size = 0)
        painting.draw(Tool.PENCIL, 350f to 100f, 350f to 500f, color = Color.BLACK, size = 0)
        val orange = COLORS[1].second
        painting.fill(200f, 300f, Color.RED, Pattern.SOLID)
        painting.fill(500f, 300f, orange, Pattern.SOLID)
        val before = painting.look()
        painting.fill(200f, 300f, Color.GREEN, Pattern.SOLID)
        val after = painting.look()
        for (y in 120..480) {
            assertEquals(Color.GREEN, after.getPixel(330, y))
            for (x in 362..580) assertEquals("$x $y", before.getPixel(x, y), after.getPixel(x, y))
        }
        painting.undo()
        assertTrue(before.sameAs(painting.look()))
    }

    /** A photo, a replay and the canvas can all paint at the same time. */
    @Test
    fun paintingsOnSeveralThreadsDontDisturbEachOther() {
        fun color(seed: Int): String {
            val random = Random(seed.toLong())
            val painting = painting(SheetKind.BLANK, undoBytes = 0)
            repeat(6) { i -> painting.draw(Tool.BRUSH, *Array(8) { random.nextInt(SIZE).toFloat() to random.nextInt(SIZE).toFloat() }, color = Color.RED, size = (seed + i) % 4) }
            return painting.pixels()
        }
        val alone = List(3, ::color)
        val threads = Executors.newFixedThreadPool(3)
        val together = List(3) { seed -> threads.submit<String> { color(seed) } }.map { it.get() }
        threads.shutdown()
        assertEquals(alone, together)
    }

    @Test
    fun aFillOnCopiesColorsEachShapeOnceAndSharedOnesToo() {
        val painting = painting(SheetKind.KALEIDOSCOPE)
        painting.ring(520f, 200f, 70f)
        painting.fill(520f, 200f, Color.MAGENTA, Pattern.SOLID)
        val page = painting.look()
        for (copy in SheetKind.KALEIDOSCOPE.symmetry.copies) {
            val x = copy.x(520f - SIZE / 2, 200f - SIZE / 2) + SIZE / 2
            val y = copy.y(520f - SIZE / 2, 200f - SIZE / 2) + SIZE / 2
            assertEquals(Color.MAGENTA, page.getPixel(x.toInt(), y.toInt()))
        }
        assertEquals(Color.WHITE, page.getPixel(SIZE / 2, SIZE / 2))
        painting.fill(SIZE / 2f, SIZE / 2f, Color.CYAN, Pattern.SOLID)
        assertEquals(Color.CYAN, painting.look().getPixel(5, 5))
        assertEquals(Color.MAGENTA, painting.look().getPixel(520, 200))
        painting.undo()
        assertEquals(Color.WHITE, painting.look().getPixel(5, 5))
    }

    @Test
    fun scratchingShowsTheColorOfThatSpot() {
        for (kind in listOf(SheetKind.RAINBOW_SCRATCH, SheetKind.SUNSET_SCRATCH)) {
            val painting = painting(kind)
            assertEquals(kind.paper, painting.look().getPixel(9, 9))
            assertEquals(kind.paper, painting.colorAt(9f, 9f))
            painting.draw(Tool.SCRATCH, 20f to 20f, 740f to 740f, color = Color.TRANSPARENT)
            val first = painting.look()
            val colors = kind.reveal!!.colors
            assertColor(colors.first(), first.getPixel(20, 20), 24)
            assertColor(colors.last(), first.getPixel(740, 740), 24)
            painting.draw(Tool.SCRATCH, 740f to 20f, 20f to 740f, 740f to 740f, 20f to 20f, size = 3)
            for (i in 40..700 step 60) assertColor(first.getPixel(i, i), painting.look().getPixel(i, i))
            painting.stick(Sticker.SUN, 384f, 384f)
            painting.draw(Tool.ERASER, 100f to 100f, 384f to 384f)
            assertEquals("black again", kind.paper, painting.look().getPixel(200, 200))
            assertEquals("also where a sticker was", kind.paper, painting.look().getPixel(370, 370))
        }
    }

    /** Pictures repeat their actions, so none of these may change once build 16 is out. See BrushLookTest. */
    @Test
    fun kindsLookAsBefore() {
        assumeTrue("Another Android version may round differently", Build.VERSION.SDK_INT == 28)
        val looks = StringBuilder()
        for (kind in SheetKind.values().filter { it.isOpen }) {
            val painting = painting(kind)
            for (tool in if (kind.reveal != null) listOf(Tool.SCRATCH) else brushes) {
                for (size in 0..3) painting.draw(tool, 384f to 60f + 60 * size, 460f + 60 * size to 200f, 700f to 90f * size, pattern = Pattern.PAWS, size = size)
                looks.append("$kind $tool ${painting.pixels()}\n")
            }
            painting.stick(Sticker.TURTLE, 460f, 330f)
            painting.stick(Sticker.LEAF, 390f, 200f, isPaint = false) // As in pictures from before stamps were paint.
            if (kind.reveal == null) painting.fill(600f, 640f, Color.rgb(200, 40, 90), Pattern.SOLID)
            painting.draw(Tool.ERASER, 390f to 300f, 600f to 360f)
            looks.append("$kind all ${painting.pixels()}\n")
        }
        assertEquals(EXPECTED.trimIndent(), looks.trim().toString())
    }

    /** SPEC.md asks for 30 steps in 64 MB. Six long strokes at once touch nearly the whole page each time. */
    @Test
    fun theKaleidoscopeKeepsThirtySteps() {
        val random = Random(3)
        val painting = painting(SheetKind.KALEIDOSCOPE, size = 1536)
        repeat(36) {
            var x = 300f + random.nextInt(900)
            var y = 300f + random.nextInt(900)
            val way = Array(6) {
                x = (x + random.nextInt(500) - 250).coerceIn(0f, 1535f)
                y = (y + random.nextInt(500) - 250).coerceIn(0f, 1535f)
                x to y
            }
            painting.draw(brushes[random.nextInt(4)], *way, color = Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)), pattern = Pattern.GLITTER, size = random.nextInt(3))
            while (painting.isPackingUndo) Thread.sleep(2)
        }
        val used = painting.undoBytes
        var steps = 0
        while (painting.undo()) steps++
        Log.i("KINDS", "kaleidoscope: $steps steps in ${used / MB} MB, canvas ${painting.paintBytes / MB} MB")
        assertTrue("only $steps steps", steps >= 30)
    }

    private companion object {
        const val SIZE = 768
        const val MB = 1024L * 1024
        const val EXPECTED = """
            BLANK PENCIL 84bf1360
            BLANK MARKER cd09b6a8
            BLANK BRUSH 4ed2d907
            BLANK PATTERN 6e1f19ba
            BLANK all b1ceb087
            MIRROR PENCIL 73ab66a6
            MIRROR MARKER 8c7365d1
            MIRROR BRUSH 96f28a22
            MIRROR PATTERN 0ef6afb9
            MIRROR all f6bda9ef
            KALEIDOSCOPE PENCIL 8798a62e
            KALEIDOSCOPE MARKER 145c563d
            KALEIDOSCOPE BRUSH d1ba833c
            KALEIDOSCOPE PATTERN d293df3c
            KALEIDOSCOPE all 555fca83
            RAINBOW_SCRATCH SCRATCH fa8b687c
            RAINBOW_SCRATCH all 807b392f
            SUNSET_SCRATCH SCRATCH 306a9e5e
            SUNSET_SCRATCH all 188aeb95
        """
    }
}
