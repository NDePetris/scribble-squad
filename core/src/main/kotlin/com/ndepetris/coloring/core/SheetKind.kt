package com.ndepetris.coloring.core

import kotlin.math.abs

/**
 * What a sheet does with the marks a child makes. `pack.json` names the kind by its [key]. Pictures don't save any of
 * this, only which sheet they are on, so nothing here may change once a sheet with that kind is released. A new idea
 * needs a new kind and a new sheet. SheetKindTest and `packtool check` compare the [contract].
 */
enum class SheetKind(val key: String?, val symmetry: Symmetry = Symmetry.NONE, val paper: Int = WHITE, val reveal: Reveal? = null) {
    /** Printed lines with sections to fill. Its pages have no "kind". */
    LINES(null),
    BLANK("blank"),
    MIRROR("mirror", Symmetry.MIRROR),
    KALEIDOSCOPE("kaleidoscope", Symmetry.SIX),
    RAINBOW_SCRATCH("scratch-rainbow", paper = SCRATCH_BLACK, reveal = Reveal(0xFFE8363C, 0xFFFF8A1F, 0xFFFFDC32, 0xFF4CC95A, 0xFF22B8E6, 0xFF4666F0, 0xFFB04AE0)),
    SUNSET_SCRATCH("scratch-sunset", paper = SCRATCH_BLACK, reveal = Reveal(0xFF6A3FD0, 0xFFC63FB8, 0xFFFF4F86, 0xFFFF7A4A, 0xFFFFB02E, 0xFFFFE45C)),
    ;

    /** Nothing is printed, so the whole page is one section, and a fill goes by what the child has drawn. */
    val isOpen get() = this != LINES

    /**
     * Everything that decides how marks look on a page of this kind and size, except for the brushes themselves:
     * - Where the copies of a mark go, and which are reflected.
     * - How far apart the dots of the soft brush are, and how strong. With six copies there are half as many as usual.
     *   Each is as strong as two ordinary ones over each other, so a stroke looks nearly the same.
     * - Marks that build up (pencil and soft brush) are cut at the lines between wedges wherever they meet their own
     *   copies. Each copy keeps its own wedge, so nothing gets darker there. Other marks are solid and aren't cut.
     * - The paper, and the colors that scratching shows. These lie evenly spaced on a straight line from the page's top left
     *   corner to its bottom right one, and stay fixed to the page.
     * - Which pixels a fill finds, and what it does to the edges around them.
     *
     * The numbers here are the ones that painting uses. SheetKindPaintTest compares the pixels they lead to.
     */
    fun contract(width: Int, height: Int): String {
        val places = symmetry.copies.joinToString(" ") { "${it.xx},${it.xy},${it.yx},${it.yy}" }
        val colors = reveal?.colors?.joinToString(" ") { "%08x".format(it) }
        val scratch = if (colors == null) "none" else "$colors evenly from 0,0 to $width,$height"
        val fill = if (reveal == null) FreeFill.look() else "none"
        val softBrush = if (symmetry.isSparse) "every ${Symmetry.SPARSE_STEP} dots at ${Symmetry.SPARSE_ALPHA}" else "as usual"
        val cuts = symmetry.wedges.joinToString(" ") { "${it.from.first},${it.from.second}" }.ifEmpty { "none" }
        return "$key $width $height, copies $places, soft brush $softBrush, building marks cut at $cuts, paper ${"%08x".format(paper)}, scratch $scratch, fill $fill"
    }

    companion object {
        fun of(key: String) = values().find { it.key == key }
    }
}

private const val WHITE = -1
private const val SCRATCH_BLACK = 0xFF17171B.toInt()

/** The colors under the black of scratch art, from the top left corner of the page to the bottom right one. */
class Reveal(vararg colors: Long) {
    val colors = IntArray(colors.size) { colors[it].toInt() }
}

/** Turns or reflects a page around its middle. */
class Placement(val xx: Float, val xy: Float, val yx: Float, val yy: Float) {
    /** How far the copy of a spot is from the middle, for a spot that is this far from it. */
    fun x(x: Float, y: Float) = xx * x + xy * y
    fun y(x: Float, y: Float) = yx * x + yy * y
}

/**
 * Where the copies of a mark go. The first is the mark itself. The page falls into as many wedges as there are copies,
 * and a mark in one wedge has exactly one copy in each other one. All positions are seen from the middle of the page.
 */
class Symmetry private constructor(val copies: List<Placement>, val wedges: List<Wedge>) {
    /** A part of the page between two lines from the middle. Each of the three is a direction, as x and y. */
    class Wedge(val from: Pair<Float, Float>, val middle: Pair<Float, Float>, val to: Pair<Float, Float>)

    /** Six soft strokes at once are a lot of work, so there the brush leaves dots out and the others are stronger. */
    val isSparse get() = copies.size > 2

    /** The wedge that a spot is in. */
    fun wedgeOf(x: Float, y: Float): Int = wedges.indices.maxByOrNull { wedges[it].middle.let { (middleX, middleY) -> x * middleX + y * middleY } } ?: 0

    /** Which wedge copy j of a mark in wedge i is in. It is also right for a mark on a line, where two copies coincide. */
    val wedgeOfCopy: List<List<Int>> = wedges.map { wedge -> copies.map { wedge.middle.let { (x, y) -> wedgeOf(it.x(x, y), it.y(x, y)) } } }

    /** How far a spot is from the closest line between two wedges. */
    fun distanceToLine(x: Float, y: Float): Float {
        var closest = Float.MAX_VALUE
        for (wedge in wedges) closest = minOf(closest, abs(x * wedge.from.second - y * wedge.from.first))
        return closest
    }

    companion object {
        /** Only one of this many dots of the soft brush is painted. */
        const val SPARSE_STEP = 2

        /** The opacity of such a dot. It covers as much as two ordinary ones, which have 60. */
        const val SPARSE_ALPHA = 106
        private const val HALF_ROOT_3 = 0.8660254f
        private val UP = 0f to -1f
        private val DOWN = 0f to 1f

        val NONE = Symmetry(listOf(Placement(1f, 0f, 0f, 1f)), emptyList())

        /** The left and right halves. */
        val MIRROR = Symmetry(
            listOf(Placement(1f, 0f, 0f, 1f), Placement(-1f, 0f, 0f, 1f)),
            listOf(Wedge(UP, 1f to 0f, DOWN), Wedge(DOWN, -1f to 0f, UP)),
        )

        /** Three turns, each also reflected. */
        val SIX = Symmetry(
            listOf(1f to 0f, -0.5f to HALF_ROOT_3, -0.5f to -HALF_ROOT_3).flatMap { (cos, sin) -> listOf(Placement(cos, -sin, sin, cos), Placement(-cos, -sin, -sin, cos)) },
            listOf(
                Wedge(UP, 0.5f to -HALF_ROOT_3, HALF_ROOT_3 to -0.5f),
                Wedge(HALF_ROOT_3 to -0.5f, 1f to 0f, HALF_ROOT_3 to 0.5f),
                Wedge(HALF_ROOT_3 to 0.5f, 0.5f to HALF_ROOT_3, DOWN),
                Wedge(DOWN, -0.5f to HALF_ROOT_3, -HALF_ROOT_3 to 0.5f),
                Wedge(-HALF_ROOT_3 to 0.5f, -1f to 0f, -HALF_ROOT_3 to -0.5f),
                Wedge(-HALF_ROOT_3 to -0.5f, -0.5f to -HALF_ROOT_3, UP),
            ),
        )
    }
}
