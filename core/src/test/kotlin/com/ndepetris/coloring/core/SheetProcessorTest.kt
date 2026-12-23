package com.ndepetris.coloring.core

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SheetProcessorTest {
    /** Also saves the sheets, so `packtool review core/build/generated-sheets` can show them. */
    @Test
    fun `every generated sheet splits into exactly the expected sections`() {
        val folder = File("build/generated-sheets").apply { mkdirs() }
        val problems = testSheets().flatMap { sheet ->
            ImageIO.write(sheet.image, "png", File(folder, "${sheet.name}.png"))
            val page = SheetProcessor.process(sheet.gray(), sheet.settings)
            val hits = sheet.points.map { point -> sheet.onPage(point, page).let { (x, y) -> page.sectionAt(x, y) } }
            val shared = sheet.points.indices.groupBy { hits[it] }.values.filter { it.size > 1 }
            buildList {
                for (group in shared) add("${sheet.name}: one section covers ${group.map { sheet.points[it] }}")
                if (page.sectionCount != sheet.points.size) add("${sheet.name}: ${page.sectionCount} sections, not ${sheet.points.size}")
                if (page.warnings.size != sheet.warnings) add("${sheet.name}: warnings ${page.warnings}")
            }
        }
        assertEquals(emptyList(), problems)
    }

    @Test
    fun `every pixel belongs to a section, and section numbers have no holes`() {
        val page = SheetProcessor.process(testSheets().last().gray())
        val used = page.sections.map { it.toInt() and 0xFFFF }.toSet()
        assertEquals((1..page.sectionCount).toSet(), used)
    }

    @Test
    fun `the middle of a line is where the two sections meet`() {
        val page = SheetProcessor.process(square())
        val row = page.height / 2
        val line = (0 until page.width / 2).filter { page.lines[row * page.width + it].toInt() and 0xFF > 128 }
        val change = (1 until page.width / 2).single { page.sectionAt(it, row) != page.sectionAt(it - 1, row) }
        assertTrue(change in line.first() + 1 until line.last(), "sections change at $change, line is $line")
    }

    @Test
    fun `a wide gap leaks until gap bridging is raised`() {
        val sheet = square(gap = 4) // About 10 pixels on the finished page.
        assertEquals(1, SheetProcessor.process(sheet).sectionCount)
        assertEquals(2, SheetProcessor.process(sheet, SheetSettings(gapBridge = 12)).sectionCount)
    }

    @Test
    fun `a line that fades still closes a shape, but soft shading doesn't make a line`() {
        val sheet = square()
        fun paint(left: Int, top: Int, right: Int, bottom: Int, gray: Int) {
            for (y in top until bottom) for (x in left until right) sheet.pixels[y * sheet.width + x] = gray
        }
        paint(500, 890, 540, 910, 255)
        paint(500, 900, 540, 902, 210) // Too faint to be a line by itself.
        paint(300, 300, 600, 600, 215)
        assertEquals(2, SheetProcessor.process(sheet).sectionCount)
    }

    @Test
    fun `strong gap bridging doesn't cut a long thin shape into pieces`() {
        val sheet = square()
        // A thin sliver that narrows in the middle, drawn as two black slabs with paper between them.
        for (x in 200 until 800) {
            val half = if (x in 480 until 520) 2 else 4
            for (y in 480 until 520) if (y !in 500 - half until 500 + half) sheet.pixels[y * sheet.width + x] = 0
        }
        for (y in 480 until 520) for (x in listOf(200, 201, 202, 203, 796, 797, 798, 799)) sheet.pixels[y * sheet.width + x] = 0
        assertEquals(3, SheetProcessor.process(sheet, SheetSettings(gapBridge = 0)).sectionCount)
        assertEquals(3, SheetProcessor.process(sheet, SheetSettings(gapBridge = 12)).sectionCount)
    }

    @Test
    fun `gap bridging never changes the lines a child sees`() {
        val sheet = testSheets()[1].gray()
        assertContentEquals(
            SheetProcessor.process(sheet, SheetSettings(gapBridge = 0)).lines,
            SheetProcessor.process(sheet, SheetSettings(gapBridge = 12)).lines,
        )
    }

    @Test
    fun `dust and gray paper don't show as lines`() {
        val clean = testSheets()[0]
        for (name in listOf("03", "04", "08")) {
            val sheet = testSheets().single { it.name.startsWith(name) }
            val inked = { s: TestSheet -> SheetProcessor.process(s.gray(), s.settings).lines.count { it.toInt() != 0 } }
            assertTrue(inked(sheet) <= inked(clean) * 1.02, "$name shows more ink than the clean sheet")
        }
    }

    @Test
    fun `a blank sheet is one section and is flagged`() {
        val page = SheetProcessor.process(GrayImage(300, 400, IntArray(120_000) { 250 }))
        assertEquals(1, page.sectionCount)
        assertEquals(2, page.warnings.size)
        assertEquals(2048, page.height)
    }

    @Test
    fun `crop and rotate apply before trimming`() {
        val sheet = testSheets()[8].gray()
        val upright = SheetProcessor.process(sheet)
        val turned = SheetProcessor.process(sheet, SheetSettings(rotate = 90))
        assertEquals(upright.width to upright.height, turned.height to turned.width)
        assertEquals(upright.sectionCount, turned.sectionCount)
        val half = SheetProcessor.process(sheet, SheetSettings(crop = Crop(bottom = 50)))
        assertTrue(half.sectionCount < upright.sectionCount)
        assertTrue(half.width > half.height)
    }

    @Test
    fun `settings outside their range are refused`() {
        assertFailsWith<IllegalArgumentException> { SheetSettings(gapBridge = 13) }
        assertFailsWith<IllegalArgumentException> { SheetSettings(rotate = 45) }
        assertFailsWith<IllegalArgumentException> { Crop(left = 50, right = 50) }
    }

    @Test
    fun `nearest marked pixel matches a slow search`() {
        val random = kotlin.random.Random(3)
        val marked = BooleanArray(40 * 30) { random.nextInt(60) == 0 }
        val fast = nearestMarked(40, 30) { marked[it] }
        for (i in marked.indices) {
            val slow = marked.indices.filter { marked[it] }.minOf { (it % 40 - i % 40).let { d -> d * d } + (it / 40 - i / 40).let { d -> d * d } }
            assertEquals(slow, fast.squaredDistance[i])
        }
    }
}
