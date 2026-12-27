package com.ndepetris.coloring.core

import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FreeFillTest {
    /** A page with paint that a test puts there. Black unless it says otherwise. */
    private class TestPage(val width: Int, val height: Int) {
        val pixels = IntArray(width * height)

        fun paint(alpha: Int = 255, red: Int = 0, green: Int = 0, blue: Int = 0, where: (Int, Int) -> Boolean) {
            for (y in 0 until height) for (x in 0 until width) {
                if (where(x, y)) pixels[y * width + x] = alpha shl 24 or (blue * alpha / 255 shl 16) or (green * alpha / 255 shl 8) or red * alpha / 255
            }
        }

        fun fill(vararg spots: Pair<Int, Int>) = FreeFill(width, height) { tile, into ->
            val columns = (width + 255) / 256
            var isPainted = false
            for (y in 0 until 256) for (x in 0 until 256) {
                val pageX = tile % columns * 256 + x
                val pageY = tile / columns * 256 + y
                into[y * 256 + x] = if (pageX < width && pageY < height) pixels[pageY * width + pageX] else 0
                if (into[y * 256 + x] != 0) isPainted = true
            }
            isPainted
        }.apply { for ((x, y) in spots) add(x, y, 1) } // A color that no test page has.
    }

    private fun PixelSet.count(): Int {
        var count = 0
        forEach { _, _ -> count++ }
        return count
    }

    private fun ring(width: Int = 700, height: Int = 600) = TestPage(width, height).apply { paint { x, y -> hypot(x - 300.0, y - 300.0) in 150.0..165.0 } }

    @Test
    fun fillsAnEmptyPageToItsEdges() {
        for ((width, height) in listOf(700 to 600, 640 to 512, 65 to 3)) {
            val fill = TestPage(width, height).fill(width - 1 to 0)
            assertEquals(width * height, fill.inside.count())
            assertEquals(0, fill.under.count())
        }
    }

    @Test
    fun staysInsideAClosedOutline() {
        val page = ring()
        val inside = page.fill(300 to 300).inside
        val outside = page.fill(5 to 5).inside
        for (y in 0 until page.height) for (x in 0 until page.width) {
            val far = hypot(x - 300.0, y - 300.0)
            assertEquals(far < 150, inside[x, y], "$x $y")
            assertEquals(far > 165, outside[x, y], "$x $y")
        }
    }

    @Test
    fun closesSmallGapsButNotLargeOnes() {
        for ((gap, isClosed) in listOf(3 to true, 8 to true, 16 to false, 40 to false)) {
            val page = ring()
            for (y in 300 until 300 + gap) for (x in 300 until 700) page.pixels[y * page.width + x] = 0
            assertEquals(isClosed, !page.fill(300 to 300).inside[5, 5], "a gap of $gap")
            assertEquals(isClosed, !page.fill(5 to 5).inside[300, 300], "a gap of $gap")
        }
    }

    @Test
    fun aGrainyLineHolds() {
        val page = TestPage(700, 600)
        val random = Random(1)
        page.paint(alpha = 180) { x, y -> hypot(x - 300.0, y - 300.0) in 150.0..162.0 && random.nextInt(5) > 0 }
        assertFalse(page.fill(300 to 300).inside[5, 5])
    }

    @Test
    fun aNarrowPlaceFillsOnItsOwn() {
        val page = TestPage(700, 600)
        page.paint { x, y -> (y in 200..210 || y in 217..227) && x in 100..500 } // Six pixels between two lines.
        val fill = page.fill(300 to 213)
        assertTrue(fill.inside[300, 211] && fill.inside[150, 216])
        assertFalse(fill.inside[300, 100])
        assertTrue(fill.inside.count() < 3000, "${fill.inside.count()}")
    }

    @Test
    fun followsLongWindingWays() {
        val page = TestPage(1000, 1000)
        page.paint { x, y -> x % 40 < 6 && if (x / 40 % 2 == 0) y > 30 else y < 970 }
        assertTrue(page.fill(20 to 500).inside[990, 500])
    }

    @Test
    fun recolorsWhatWasFilledAndErasedPlacesOpen() {
        val page = ring()
        page.paint(red = 226, green = 48, blue = 52) { x, y -> hypot(x - 300.0, y - 300.0) < 150 }
        assertTrue(page.fill(300 to 300).inside[300, 200])
        assertFalse(page.fill(300 to 300).inside[5, 5])
        assertFalse(page.fill(5 to 5).inside[300, 300])
        page.paint(alpha = 0) { x, y -> abs(y - 300) < 30 && x > 300 }
        val fill = page.fill(5 to 5)
        assertTrue(fill.inside[400, 300], "through the erased place")
        assertFalse(fill.inside[300, 200], "but not over what is left of the red")
    }

    @Test
    fun seeThroughPaintHoldsAndSoftEdgesGetColorBelow() {
        val page = TestPage(700, 600)
        page.paint(alpha = 205, red = 255, green = 214, blue = 46) { x, _ -> x in 200..240 } // A yellow marker.
        for (y in 0 until 600) for (x in 400..460) page.pixels[y * 700 + x] = (255 - abs(x - 430) * 8).coerceAtLeast(0) shl 24
        val fill = page.fill(300 to 300)
        assertFalse(fill.inside[100, 300])
        assertFalse(fill.inside[600, 300])
        assertFalse(fill.under[215, 300], "the marker keeps its look")
        assertTrue((300..425).all { fill.inside[it, 300] || fill.under[it, 300] }, "no pale rim before the soft line")
        assertFalse(fill.under[440, 300], "and nothing on its other side")
    }

    @Test
    fun goesUnderAPencilLineButNotThroughAPencilDrawing() {
        val page = TestPage(700, 600)
        val random = Random(1)
        for (y in 0 until 600) for (x in 300 until 700) if (x < 312 || x > 400) page.pixels[y * 700 + x] = 30 + random.nextInt(150) shl 24
        val fill = page.fill(100 to 100)
        assertTrue((300 until 312).all { fill.under[it, 300] || fill.inside[it, 300] })
        assertFalse(fill.under[312, 300] || fill.inside[312, 300], "nothing on the other side")
        val other = page.fill(350 to 100)
        assertTrue(other.under[405, 300])
        assertFalse(other.under[500, 300])
    }

    @Test
    fun aSecondColorTakesThePlaceOfTheFirstInTheEdges() {
        fun page() = TestPage(256, 256).apply { // A black line whose left half gets more solid, step by step.
            for (y in 0 until 256) for (x in 100 until 140) pixels[y * width + x] = minOf(255, (x - 99) * 12) shl 24
        }
        fun TestPage.color(color: Int) = apply {
            val fill = fill(20 to 20)
            fill.paintEdges(0, pixels, color)
            fill.inside.forEach { x, y -> pixels[y * width + x] = color }
        }
        val red = 0xFF3430E2.toInt()
        val lime = 0xFF3CD6A8.toInt()
        val once = page().color(lime)
        val again = page().color(red).color(lime)
        for (x in 0 until 140) for (part in 0..24 step 8) {
            val expected = once.pixels[100 * 256 + x] ushr part and 255
            val found = again.pixels[100 * 256 + x] ushr part and 255
            assertTrue(abs(expected - found) <= 30, "$x: $found instead of $expected")
        }
        assertEquals(0, again.pixels[100 * 256 + 200], "nothing on the other side")
        // What the first color left can be exchanged again and again.
        val more = page().color(red).color(lime).color(red).color(lime)
        for (x in 0 until 140) assertTrue(abs((again.pixels[100 * 256 + x] and 255) - (more.pixels[100 * 256 + x] and 255)) <= 6)
    }

    @Test
    fun coloringAgainLeavesBlankPaperBesideItAlone() {
        val page = TestPage(256, 256).apply { paint(red = 226, green = 48, blue = 52) { x, _ -> x < 100 } } // As if the rest was erased.
        val fill = page.fill(20 to 20)
        assertEquals(100 * 256, fill.inside.count())
        assertFalse(fill.paintEdges(0, page.pixels, 0xFF3CD6A8.toInt()))
        assertTrue((0 until 256).all { y -> (100 until 256).all { x -> page.pixels[y * 256 + x] == 0 } })
    }

    @Test
    fun theSameColorAgainChangesNothing() {
        val lime = 0xFF3CD6A8.toInt()
        val fill = FreeFill(256, 256) { _, into -> into.fill(lime); true }.apply { add(20, 20, lime) }
        assertFalse(fill.touches(0))
    }

    @Test
    fun spotsSeeThePageAsItWasAndCountOnce() {
        val page = ring()
        val both = page.fill(300 to 300, 310 to 310, 5 to 5)
        assertEquals(page.fill(300 to 300).inside.count() + page.fill(5 to 5).inside.count(), both.inside.count())
    }

    @Test
    fun masksMatch() {
        val fill = ring().fill(300 to 300)
        val bytes = ByteArray(256 * 256)
        val count = fill.inside.mask(256, 256, 256, bytes)
        assertEquals(count, bytes.count { it != 0.toByte() })
        assertEquals((-1).toByte(), bytes[(300 - 256) * 256 + 300 - 256])
    }

    /** Never change this number for a released sheet: old pictures repeat their fills with it. */
    @Test
    fun keepsItsLook() = assertEquals("9a331f50", FreeFill.look())
}
