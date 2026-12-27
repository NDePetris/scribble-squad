package com.ndepetris.coloring.core

import kotlin.math.max
import kotlin.math.min

/** A finished page. Both arrays go row by row. */
class ColorablePage(
    val width: Int,
    val height: Int,
    /** How dark the printed line is at each pixel, from 0 (none) to 255 (black). */
    val lines: ByteArray,
    /** The section each pixel belongs to, from 1 to [sectionCount]. Read it as unsigned. */
    val sections: ShortArray,
    val sectionCount: Int,
    /** Share of the page taken by the biggest section, from 0 to 1. */
    val largestShare: Double,
    /** Share of the page that is solid black rather than line, from 0 to 1. */
    val solidBlackShare: Double,
) {
    fun sectionAt(x: Int, y: Int): Int = sections[y * width + x].toInt() and 0xFFFF

    /** The blank sheet, a quarter of its size, for a gallery. */
    fun thumbnail(): GrayImage = GrayImage(width, height, ByteArray(lines.size) { (255 - lines[it]).toByte() }).scaleToLongEdge(SheetProcessor.LONG_EDGE / 4)

    /** Reasons a person should look at this page before it ships. The limits come from SPEC.md. */
    val warnings: List<String>
        get() = buildList {
            if (sectionCount < 5) add("Fewer than 5 sections. Lines may be too faint or open.")
            if (sectionCount > 400) add("More than 400 sections. Many may be too small to enjoy.")
            if (largestShare > 0.70) add("One section covers ${percent(largestShare)} of the page, which often means a leak.")
            if (solidBlackShare > 0.10) add("Solid black covers ${percent(solidBlackShare)} of the page.")
        }

    private fun percent(share: Double) = "${Math.round(share * 100)}%"
}

/**
 * Turns a sheet into a colorable page, following the steps in SPEC.md. The tablet runs it too, so it holds at most about
 * 16 bytes per pixel at once. Anything that changes a result would change sheets that a person has approved.
 *
 * Whoever calls it can pass a `step`. It runs between the steps, and may throw to stop the work.
 */
object SheetProcessor {
    const val LONG_EDGE = 2048
    const val SMALLEST_SECTION = 200

    /** Paper kept around the drawing, so the background stays in one piece where art touches the edge. */
    private const val MARGIN = 0.01

    /** The paper's brightness is measured in blocks this size, so shadows can vary across the page. */
    private const val PAPER_BLOCK = 64

    /** Anything this dark is ink, even in black areas too big to have paper nearby. */
    private const val ALWAYS_INK = 64

    /** Black thicker than this many pixels is an area, not a line. */
    private const val SOLID_BLACK_WIDTH = 24

    fun process(sheet: GrayImage, settings: SheetSettings = SheetSettings(), step: () -> Unit = {}): ColorablePage =
        findPage(prepare(sheet, settings), settings, step)

    /** The first steps: crop, turn, trim and scale. The result lines up with the finished page. */
    fun prepare(sheet: GrayImage, settings: SheetSettings = SheetSettings()): GrayImage {
        val turned = cropAndTurn(sheet, settings)
        // Big scans hold far more detail than a page can show, and trimming them whole takes a lot of memory.
        val smaller = if (max(turned.width, turned.height) > 2 * LONG_EDGE) turned.scaleToLongEdge(2 * LONG_EDGE) else turned
        return trim(smaller, settings).scaleToLongEdge(LONG_EDGE)
    }

    /** The remaining steps, for a sheet that [prepare] has already cropped, trimmed and scaled. */
    fun findPage(page: GrayImage, settings: SheetSettings = SheetSettings(), step: () -> Unit = {}): ColorablePage {
        val width = page.width
        val height = page.height
        val darkness = darkness(page)
        step()
        val isLine = findLines(page, darkness, settings)
        step()
        val (sections, sizes) = findSections(width, height, isLine, settings.gapBridge, step)
        step()
        val lines = visibleLines(width, height, darkness, isLine)
        step()
        return ColorablePage(width, height, lines, sections, sizes.size - 1, sizes.max().toDouble() / sections.size, solidBlackShare(width, height, isLine))
    }

    private fun cropAndTurn(sheet: GrayImage, settings: SheetSettings): GrayImage {
        val crop = settings.crop
        val left = sheet.width * crop.left / 100
        val top = sheet.height * crop.top / 100
        val width = max(1, sheet.width - left - sheet.width * crop.right / 100)
        val height = max(1, sheet.height - top - sheet.height * crop.bottom / 100)
        return sheet.crop(left, top, width, height).rotate(settings.rotate)
    }

    private fun trim(sheet: GrayImage, settings: SheetSettings): GrayImage {
        // Speck size is for finished pages, so shrink it to match a smaller sheet.
        val scale = LONG_EDGE.toDouble() / max(sheet.width, sheet.height)
        val isLine = findLines(sheet, darkness(sheet), settings, (settings.speckSize / (scale * scale)).toInt())
        var left = sheet.width
        var top = sheet.height
        var right = -1
        var bottom = -1
        for (i in isLine.indices) {
            if (!isLine[i]) continue
            left = min(left, i % sheet.width)
            right = max(right, i % sheet.width)
            top = min(top, i / sheet.width)
            bottom = max(bottom, i / sheet.width)
        }
        if (right < 0) return sheet
        val margin = max(1, (max(right - left, bottom - top) * MARGIN).toInt())
        left = max(0, left - margin)
        top = max(0, top - margin)
        right = min(sheet.width - 1, right + margin)
        bottom = min(sheet.height - 1, bottom + margin)
        return sheet.crop(left, top, right - left + 1, bottom - top + 1)
    }

    /** How much darker each pixel is than the paper around it, from 0 to 255. */
    private fun darkness(page: GrayImage): ByteArray {
        val paper = Paper(page)
        return ByteArray(page.pixels.size) {
            val gray = page[it]
            val bright = paper.at(it % page.width, it / page.width)
            (if (gray <= ALWAYS_INK) 255 - gray else (255 * (bright - gray) / max(1f, bright)).toInt().coerceIn(0, 255)).toByte()
        }
    }

    /** How bright the paper is. It is the bright part of each block. Blocks full of ink borrow from the brightest neighbor. */
    private class Paper(page: GrayImage) {
        private val columns = (page.width + PAPER_BLOCK - 1) / PAPER_BLOCK
        private val rows = (page.height + PAPER_BLOCK - 1) / PAPER_BLOCK
        private val blocks: IntArray

        init {
            val bright = IntArray(columns * rows)
            for (row in 0 until rows) for (column in 0 until columns) {
                val histogram = IntArray(256)
                var total = 0
                for (y in row * PAPER_BLOCK until min(page.height, (row + 1) * PAPER_BLOCK)) {
                    for (x in column * PAPER_BLOCK until min(page.width, (column + 1) * PAPER_BLOCK)) {
                        histogram[page[y * page.width + x]]++
                        total++
                    }
                }
                var level = 255
                var above = histogram[255]
                while (above < total / 5) above += histogram[--level]
                bright[row * columns + column] = level
            }
            blocks = IntArray(bright.size) { i ->
                var best = 0
                for (row in max(0, i / columns - 1)..min(rows - 1, i / columns + 1)) {
                    for (column in max(0, i % columns - 1)..min(columns - 1, i % columns + 1)) best = max(best, bright[row * columns + column])
                }
                // Only borrow when this block is much darker, so a soft shadow keeps its own level.
                if (bright[i] < best * 0.6) best else bright[i]
            }
        }

        /** Blends the four blocks around a pixel. */
        fun at(column: Int, row: Int): Float {
            val x = ((column + 0.5f) / PAPER_BLOCK - 0.5f).coerceIn(0f, columns - 1f)
            val y = ((row + 0.5f) / PAPER_BLOCK - 0.5f).coerceIn(0f, rows - 1f)
            val x0 = x.toInt()
            val y0 = y.toInt()
            val x1 = min(columns - 1, x0 + 1)
            val y1 = min(rows - 1, y0 + 1)
            val upper = blocks[y0 * columns + x0] * (1 - (x - x0)) + blocks[y0 * columns + x1] * (x - x0)
            val lower = blocks[y1 * columns + x0] * (1 - (x - x0)) + blocks[y1 * columns + x1] * (x - x0)
            return upper * (1 - (y - y0)) + lower * (y - y0)
        }
    }

    private fun findLines(
        page: GrayImage,
        darkness: ByteArray,
        settings: SheetSettings,
        speckSize: Int = settings.speckSize,
    ): BooleanArray {
        val strong = 255 * settings.lineDarkness / 100
        val faint = max(1, strong * 3 / 10)
        val marks = findAreas(page.width, page.height, corners = true) {
            darkness[it].toInt() and 255 >= strong || isHairline(page.width, page.height, darkness, it, faint)
        }
        // A faint stretch only counts where it continues a proper line.
        val hasStrong = BooleanArray(marks.count + 1)
        for (i in darkness.indices) if (darkness[i].toInt() and 255 >= strong) hasStrong[marks.labels[i]] = true
        return BooleanArray(darkness.size) {
            val mark = marks.labels[it]
            mark != 0 && hasStrong[mark] && marks.sizes[mark] >= speckSize
        }
    }

    /** True if this pixel is darker than both sides of it, which soft shading and the edges of lines are not. */
    private fun isHairline(width: Int, height: Int, darkness: ByteArray, i: Int, faint: Int): Boolean {
        val here = darkness[i].toInt() and 255
        if (here < faint) return false
        val x = i % width
        val y = i / width
        if (x < 4 || y < 4 || x >= width - 4 || y >= height - 4) return false
        fun standsOut(step: Int) = here - max(darkness[i - step].toInt() and 255, darkness[i + step].toInt() and 255) >= faint
        return standsOut(4) || standsOut(4 * width) || standsOut(3 * width + 3) || standsOut(3 * width - 3)
    }

    /** The section of every pixel, and the size of each section. Nothing has the number 0. */
    private fun findSections(width: Int, height: Int, isLine: BooleanArray, gapBridge: Int, step: () -> Unit): Pair<ShortArray, IntArray> {
        val sections = separate(width, height, isLine, gapBridge, step)
        val sizes = IntArray(sections.max() + 1)
        for (s in sections) sizes[s]++
        for (i in sections.indices) if (sizes[sections[i]] < SMALLEST_SECTION) sections[i] = 0
        spread(width, height, sections) { !isLine[it] }
        step()
        fillRest(width, height, sections)
        return renumber(sections)
    }

    /** Closes the gaps and finds the areas. Pixels of lines, and of what is too small, may still have none. */
    private fun separate(width: Int, height: Int, isLine: BooleanArray, gapBridge: Int, step: () -> Unit): IntArray {
        // Thicken the lines by half the gap from both sides, so gaps up to that width close.
        val toLine = distanceToMarked(width, height) { isLine[it] }
        step()
        val sections = findAreas(width, height, corners = false) {
            !isLine[it] && 4.0 * toLine[it] > gapBridge.toDouble() * gapBridge
        }.labels
        step()
        addVanished(width, height, isLine, sections)
        step()
        // Grow back to the real lines, then drop what is too small to tap and let its neighbors fill in.
        spread(width, height, sections) { !isLine[it] }
        step()
        rejoinSlivers(width, sections, toLine, gapBridge)
        return sections
    }

    /** A small shape can vanish under thick lines. If it is closed anyway, it is still a section. */
    private fun addVanished(width: Int, height: Int, isLine: BooleanArray, sections: IntArray) {
        val enclosed = findAreas(width, height, corners = false) { !isLine[it] }
        val survives = BooleanArray(enclosed.count + 1)
        for (i in sections.indices) if (sections[i] != 0) survives[enclosed.labels[i]] = true
        val firstNew = sections.max()
        for (i in sections.indices) {
            val area = enclosed.labels[i]
            if (area != 0 && !survives[area] && enclosed.sizes[area] >= SMALLEST_SECTION) sections[i] = firstNew + area
        }
    }

    /** Gives every pixel without a section the nearest one. */
    private fun fillRest(width: Int, height: Int, sections: IntArray) {
        val nearest = nearestMarked(width, height) { sections[it] != 0 }
        // A pixel that has a section is its own nearest, so those never change on the way.
        for (i in sections.indices) sections[i] = if (nearest[i] < 0) 1 else sections[nearest[i]]
    }

    /**
     * Thick lines also cut long, thin shapes wherever they narrow. An opening is only a gap in a line
     * if the shapes on both sides are clearly wider than it. A piece that isn't goes back to the
     * neighbor it touches most. Each piece joins only one, so two wide shapes never merge through it.
     */
    private fun rejoinSlivers(width: Int, sections: IntArray, toLine: IntArray, gapBridge: Int) {
        val count = sections.max()
        val widest = IntArray(count + 1)
        for (i in sections.indices) widest[sections[i]] = max(widest[sections[i]], toLine[i])
        val contacts = HashMap<Long, Int>()
        fun touch(a: Int, b: Int) {
            if (a != 0 && b != 0 && a != b) contacts.merge(min(a, b).toLong() shl 32 or max(a, b).toLong(), 1, Int::plus)
        }
        for (i in sections.indices) {
            if (i % width < width - 1) touch(sections[i], sections[i + 1])
            if (i + width < sections.size) touch(sections[i], sections[i + width])
        }
        val neighbors = HashMap<Int, MutableList<Pair<Int, Int>>>()
        for ((pair, length) in contacts) {
            val a = (pair shr 32).toInt()
            val b = pair.toInt()
            neighbors.getOrPut(a) { mutableListOf() }.add(b to length)
            neighbors.getOrPut(b) { mutableListOf() }.add(a to length)
        }
        val joined = IntArray(count + 1) { it }
        fun find(a: Int): Int = if (joined[a] == a) a else find(joined[a]).also { joined[a] = it }
        for (piece in neighbors.keys.sortedWith(compareBy({ widest[it] }, { it }))) {
            if (widest[piece] >= gapBridge * gapBridge) break
            val best = neighbors.getValue(piece)
                .filter { find(it.first) != find(piece) }
                .maxWithOrNull(compareBy({ it.second }, { widest[it.first] }, { it.first })) ?: continue
            joined[find(piece)] = find(best.first)
        }
        for (i in sections.indices) sections[i] = find(sections[i])
    }

    /** Numbers sections from 1 in reading order, with no gaps. Also returns their sizes. */
    private fun renumber(sections: IntArray): Pair<ShortArray, IntArray> {
        val numbers = IntArray(sections.max() + 1)
        val sizes = IntArray(numbers.size + 1)
        var count = 0
        val numbered = ShortArray(sections.size) {
            val s = sections[it]
            if (numbers[s] == 0) numbers[s] = ++count
            sizes[numbers[s]]++
            numbers[s].toShort()
        }
        check(count <= 0xFFFF) { "$count sections is more than a page can hold" }
        return numbered to sizes.copyOf(count + 1)
    }

    /** The lines a child sees: soft edges stay, but paper texture and removed specks go. */
    private fun visibleLines(width: Int, height: Int, darkness: ByteArray, isLine: BooleanArray): ByteArray {
        val toLine = distanceToMarked(width, height) { isLine[it] }
        return ByteArray(darkness.size) {
            if (toLine[it] > 9) 0 else (((darkness[it].toInt() and 255) - 10) * 255 / 200).coerceIn(0, 255).toByte()
        }
    }

    private fun solidBlackShare(width: Int, height: Int, isLine: BooleanArray): Double {
        val radius = SOLID_BLACK_WIDTH / 2
        val toCore = coreOf(width, height, isLine, radius)
        return toCore.count { it <= radius * radius }.toDouble() / isLine.size
    }

    /** How far each pixel is from black that has more than [radius] of black on all sides. */
    private fun coreOf(width: Int, height: Int, isLine: BooleanArray, radius: Int): IntArray {
        val isCore = isCore(width, height, isLine, radius)
        return distanceToMarked(width, height) { isCore[it] }
    }

    private fun isCore(width: Int, height: Int, isLine: BooleanArray, radius: Int): BooleanArray {
        val toPaper = distanceToMarked(width, height) { !isLine[it] }
        return BooleanArray(toPaper.size) { toPaper[it] > radius * radius }
    }
}
