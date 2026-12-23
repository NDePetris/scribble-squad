package com.ndepetris.coloring.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Checks which section every pixel lands in, not just how many sections there are.
 *
 * Each drawing is made twice: whole, and with small gaps cut in its lines. A plain flood fill of the
 * whole drawing says where the areas really are. The finished page of either one must agree with it.
 */
class RegionMembershipTest {
    private val bridges = listOf(4, 8, 12)

    @Test
    fun `unframed drawing keeps its background in one piece`() = check(bridges, gap = 3.0) {
        oval(700.0, 500.0, 300.0, 220.0) // body
        oval(1080.0, 330.0, 130.0, 130.0) // head
        oval(1110.0, 300.0, 24.0, 24.0) // eye
        for (x in listOf(520.0, 700.0, 860.0)) shape(x - 40, 690.0, x + 40, 690.0, x + 30, 900.0, x - 30, 900.0) // legs
        shape(400.0, 420.0, 200.0, 250.0, 260.0, 520.0) // tail
    }

    @Test
    fun `art that runs off every edge of the image`() = check(bridges, gap = 3.0) {
        line(-20.0, 700.0, 500.0, 560.0) // hills from edge to edge
        line(500.0, 560.0, 1420.0, 760.0)
        oval(0.0, 0.0, 260.0, 260.0) // sun cut off by the corner
        oval(1400.0, 300.0, 180.0, 240.0) // cut off by the right side
        shape(600.0, 1100.0, 640.0, 800.0, 760.0, 800.0, 800.0, 1100.0) // cut off by the bottom
        line(900.0, -20.0, 960.0, 640.0) // splits the sky
    }

    @Test
    fun `art that touches the edge of the drawing only at single points`() = check(bridges) {
        oval(700.0, 500.0, 600.0, 400.0)
        shape(700.0, 100.0, 1300.0, 500.0, 700.0, 900.0, 100.0, 500.0)
    }

    @Test
    fun `narrow wedges and slivers stay whole at every bridge setting`() = check(listOf(0) + bridges) {
        for (i in 0 until 6) shape(150.0, 120.0 + i * 130, 1250.0, 105.0 + i * 130, 1250.0, 150.0 + i * 130) // wedges that end in a point
        for (i in 0 until 4) shape(200.0 + i * 260, 940.0, 380.0 + i * 260, 936.0, 400.0 + i * 260, 962.0, 200.0 + i * 260, 962.0)
    }

    @Test
    fun `long narrow strips stay whole where the pinch is wider than the bridge`() = check(listOf(0, 4, 8)) { // It pinches to about 12.
        for (i in 0 until 4) {
            val y = 200.0 + i * 180
            shape(150.0, y, 650.0, y + 9, 1250.0, y, 1250.0, y + 30, 650.0, y + 21, 150.0, y + 30)
        }
    }

    @Test
    fun `many lines crossing at one point`() = check(listOf(0) + bridges) {
        oval(700.0, 500.0, 420.0, 420.0)
        for (i in 0 until 8) {
            val angle = i * PI / 8 + 0.1
            line(700 - 420 * cos(angle), 500 - 420 * sin(angle), 700 + 420 * cos(angle), 500 + 420 * sin(angle))
        }
    }

    @Test
    fun `overlapping circles and a slanted grid`() = check(bridges, gap = 3.0) {
        oval(400.0, 380.0, 230.0, 230.0)
        oval(620.0, 380.0, 230.0, 230.0)
        oval(510.0, 570.0, 230.0, 230.0)
        for (i in 0 until 5) {
            line(850.0 + i * 100, 150.0, 750.0 + i * 100, 900.0)
            line(760.0, 200.0 + i * 150, 1300.0, 250.0 + i * 150)
        }
    }

    @Test
    fun `two rooms never merge through a thin space between them`() {
        // Each wall of the thin space has a gap, so a careless join could go room to space to room.
        val drawing = draw {
            line(100.0, 100.0, 1300.0, 100.0)
            line(1300.0, 100.0, 1300.0, 900.0)
            line(1300.0, 900.0, 100.0, 900.0)
            line(100.0, 900.0, 100.0, 100.0)
            line(694.0, 100.0, 694.0, 900.0)
            line(712.0, 100.0, 712.0, 900.0)
            erase(694.0, 300.0, 4.0)
            erase(712.0, 304.0, 4.0)
        }
        for (bridge in listOf(8, 12)) {
            val page = SheetProcessor.process(drawing.toGray(), SheetSettings(gapBridge = bridge))
            val left = page.sectionAt(page.width / 4, page.height / 2)
            val right = page.sectionAt(page.width * 3 / 4, page.height / 2)
            assertNotEquals(left, right, "gapBridge=$bridge")
            assertNotEquals(page.sectionAt(4, 4), left, "gapBridge=$bridge")
        }
    }

    @Test
    fun `two wide rooms joined by a narrow hall split once the bridge is wider than the hall`() {
        // A hall and a gap look the same, so this is what raising gapBridge costs. The hall is about 10 wide.
        val drawing = draw {
            shape(
                200.0, 200.0, 600.0, 200.0, 600.0, 495.0, 800.0, 495.0, 800.0, 200.0, 1200.0, 200.0,
                1200.0, 800.0, 800.0, 800.0, 800.0, 505.0, 600.0, 505.0, 600.0, 800.0, 200.0, 800.0,
            )
        }
        for ((bridge, joined) in listOf(4 to true, 8 to true, 12 to false)) {
            val page = SheetProcessor.process(drawing.toGray(), SheetSettings(gapBridge = bridge))
            val same = page.sectionAt(page.width / 5, page.height / 2) == page.sectionAt(page.width * 4 / 5, page.height / 2)
            assertEquals(joined, same, "gapBridge=$bridge")
        }
    }

    /** Compares the whole drawing, and the one with gaps, against a flood fill of the whole drawing. */
    private fun check(gapBridges: List<Int>, gap: Double = 0.0, drawing: Artist.() -> Unit) {
        val whole = draw(drawing = drawing).toGray()
        val truth = SheetProcessor.prepare(whole)
        val areas = floodFill(truth)
        for (gapBridge in gapBridges) {
            val settings = SheetSettings(gapBridge = gapBridge)
            compare(areas, truth, SheetProcessor.process(whole, settings), "whole, gapBridge=$gapBridge")
            if (gap > 0) {
                val cut = draw(gap, drawing).toGray()
                compare(areas, truth, SheetProcessor.process(cut, settings), "gaps, gapBridge=$gapBridge")
            }
        }
    }

    private fun compare(areas: IntArray, truth: GrayImage, page: ColorablePage, name: String) {
        assertEquals(truth.width to truth.height, page.width to page.height, name)
        val problems = mutableSetOf<String>()
        val sectionOf = HashMap<Int, Int>()
        val areaOf = HashMap<Int, Int>()
        for (i in areas.indices) {
            val area = areas[i]
            if (area == 0) continue
            val section = page.sectionAt(i % page.width, i / page.width)
            val first = sectionOf.getOrPut(area) { section }
            if (first != section) problems += "area $area is split between sections $first and $section"
            val other = areaOf.getOrPut(section) { area }
            if (other != area) problems += "section $section covers areas $other and $area"
        }
        assertEquals(emptySet(), problems, name)
        assertEquals(sectionOf.size, page.sectionCount, "$name: extra sections")
    }

    /**
     * Numbers the areas a person would see, by simple flood fill. Pixels near a line stay 0, because
     * either side is right there, and so do areas too small to be sections.
     */
    private fun floodFill(image: GrayImage): IntArray {
        val width = image.width
        val open = BooleanArray(image.pixels.size) { image.pixels[it] > 200 }
        val areas = IntArray(open.size)
        val members = IntArray(open.size)
        var next = 0
        for (start in open.indices) {
            if (!open[start] || areas[start] != 0) continue
            next++
            areas[start] = next
            members[0] = start
            var count = 1
            var done = 0
            fun visit(i: Int) {
                if (open[i] && areas[i] == 0) {
                    areas[i] = next
                    members[count++] = i
                }
            }
            while (done < count) {
                val i = members[done++]
                if (i % width > 0) visit(i - 1)
                if (i % width < width - 1) visit(i + 1)
                if (i >= width) visit(i - width)
                if (i + width < open.size) visit(i + width)
            }
            if (count < SheetProcessor.SMALLEST_SECTION) for (m in 0 until count) areas[members[m]] = -1
        }
        // Blank out everything near a line, first along rows and then along columns.
        val rowClear = BooleanArray(open.size) { i ->
            (-NEAR..NEAR).all { i % width + it !in 0 until width || open[i + it] }
        }
        return IntArray(open.size) { i ->
            val clear = (-NEAR..NEAR).all { i + it * width !in open.indices || rowClear[i + it * width] }
            if (clear && areas[i] > 0) areas[i] else 0
        }
    }

    private class Artist(val g: Graphics2D, val gap: Double) {
        private val cuts = mutableListOf<Rectangle2D>()

        fun line(x1: Double, y1: Double, x2: Double, y2: Double) = stroke(Path2D.Double(Line2D.Double(x1, y1, x2, y2))) {
            cut(x1 + (x2 - x1) * 0.53, y1 + (y2 - y1) * 0.53)
        }

        fun oval(x: Double, y: Double, rx: Double, ry: Double) =
            stroke(Path2D.Double(Ellipse2D.Double(x - rx, y - ry, 2 * rx, 2 * ry))) { cut(x + rx * cos(2.0), y + ry * sin(2.0)) }

        fun shape(vararg p: Double) = stroke(
            Path2D.Double().apply {
                moveTo(p[0], p[1])
                for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
                closePath()
            },
        ) { cut((p[0] + p[2]) / 2, (p[1] + p[3]) / 2) }

        fun erase(x: Double, y: Double, size: Double) {
            cuts += Rectangle2D.Double(x - 8, y - size / 2, 16.0, size)
        }

        fun finish() {
            g.color = Color.WHITE
            cuts.forEach(g::fill)
        }

        private fun stroke(path: Path2D, addGap: () -> Unit) {
            g.draw(path)
            if (gap > 0) addGap()
        }

        /** Cuts a slit across a line, whichever way the line runs. */
        private fun cut(x: Double, y: Double) {
            cuts += Rectangle2D.Double(x - gap / 2, y - gap / 2 - 6, gap, 12 + gap)
        }
    }

    private fun draw(gap: Double = 0.0, drawing: Artist.() -> Unit): BufferedImage {
        val image = BufferedImage(1400, 1000, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color.WHITE
        g.fillRect(0, 0, image.width, image.height)
        g.color = Color.BLACK
        g.stroke = BasicStroke(5f)
        Artist(g, gap).apply(drawing).finish()
        g.dispose()
        return image
    }

    private companion object {
        /** Pixels this close to a line may belong to either side of it. */
        const val NEAR = 5
    }
}
