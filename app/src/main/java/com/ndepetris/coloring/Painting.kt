package com.ndepetris.coloring

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.ndepetris.coloring.core.BrushWidth
import com.ndepetris.coloring.core.Change
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.StrokePath
import com.ndepetris.coloring.core.TileCopy
import com.ndepetris.coloring.core.UndoHistory
import kotlin.math.hypot

/** What a stroke is made with. */
data class Brush(val tool: Tool, val color: Int, val pattern: Pattern, val size: Int, val stayInside: Boolean)

/** All paint on one page: strokes, fills, and taking them back. Positions are in page pixels. */
class Painting(private val sections: SectionMap, val mostUndoBytes: Long = MOST_UNDO_BYTES) {
    private val paint = PaintLayer(sections.width, sections.height)

    /** The stroke being drawn. It joins the paint when it is finished. */
    private val live = PaintLayer(sections.width, sections.height)
    private var stroke: Stroke? = null

    /** Children often stay in one section for a while, so the last mask is kept. */
    private var lastMask: SectionMask? = null

    private val history = UndoHistory(mostUndoBytes)

    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)

    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo
    val undoBytes get() = history.byteCount
    val isPackingUndo get() = history.isPacking
    val paintBytes get() = paint.byteCount + live.byteCount + (lastMask?.byteCount ?: 0) + sections.width * sections.height * 2

    private inner class Stroke(brush: Brush, private var x: Float, private var y: Float, private var time: Long) {
        private val tool = brush.tool
        private val fullWidth = tool.widths[brush.size]
        private val marks = tool.paint(brush.color, brush.pattern, fullWidth)
        private val mask = if (brush.stayInside) maskOf(sections.at(x, y)) else null
        private val brushWidth = if (tool == Tool.BRUSH) BrushWidth(fullWidth) else null

        /** What the newest marks touched. */
        private val fresh = RectF()
        private var lastX = x
        private var lastY = y
        private var points = 0

        val erases = tool == Tool.ERASER
        val joining = tool.strokePaint()

        private val path = StrokePath(tool.spacing(fullWidth)) { toX, toY ->
            val width = brushWidth?.next() ?: fullWidth
            val reach = width / 2 + 1
            val left = minOf(lastX, toX) - reach
            val top = minOf(lastY, toY) - reach
            val right = maxOf(lastX, toX) + reach
            val bottom = maxOf(lastY, toY) + reach
            live.tilesIn(left, top, right, bottom) {
                if (mask == null || mask.covers(it)) tool.mark(live.canvas(it), lastX, lastY, toX, toY, width, marks)
            }
            points++
            fresh.union(left, top, right, bottom)
            lastX = toX
            lastY = toY
        }

        init {
            path.start(x, y)
            trim()
        }

        fun moveTo(toX: Float, toY: Float, at: Long) {
            brushWidth?.moved(hypot(toX - x, toY - y), at - time)
            x = toX
            y = toY
            time = at
            path.moveTo(toX, toY)
            trim()
        }

        fun finish() {
            path.finish()
            // A tap may wobble, which makes a second point.
            if (points <= 2) repeat(tool.tapMarks - 1) { path.start(lastX, lastY) }
            trim()
        }

        /** Takes away what the newest marks put outside the section, before anyone sees it. */
        private fun trim() {
            if (mask != null && !fresh.isEmpty) {
                live.tilesIn(fresh.left, fresh.top, fresh.right, fresh.bottom) {
                    if (mask.covers(it)) {
                        val canvas = live.canvas(it)
                        canvas.save()
                        canvas.clipRect(fresh)
                        mask.trim(canvas, it)
                        canvas.restore()
                    }
                }
            }
            fresh.setEmpty()
        }
    }

    fun startStroke(brush: Brush, x: Float, y: Float, time: Long) {
        stroke = Stroke(brush, x, y, time)
    }

    fun moveStroke(x: Float, y: Float, time: Long) {
        stroke?.moveTo(x, y, time)
    }

    fun finishStroke() {
        val done = stroke ?: return
        done.finish()
        stroke = null
        // There is nothing to erase from an empty tile.
        val touched = if (done.erases) live.used.intersect(paint.used.toSet()) else live.used
        change(touched) { live.moveTo(paint, touched, done.joining) }
    }

    fun cancelStroke() {
        stroke = null
        live.clear()
    }

    /** Replaces everything painted in the section at this spot. Says whether the spot is on the page. */
    fun fill(x: Float, y: Float, color: Int, pattern: Pattern): Boolean {
        if (x < 0 || y < 0 || x >= sections.width || y >= sections.height) return false
        val mask = maskOf(sections.at(x, y))
        val touched = (0 until paint.tileCount).filter(mask::covers)
        val fill = Paint().apply {
            this.color = color
            shader = pattern.shader(color)
        }
        for (tile in touched) {
            val canvas = live.canvas(tile)
            canvas.drawPaint(fill)
            mask.trim(canvas, tile)
        }
        change(touched) { live.replace(paint) }
        return true
    }

    /** Paints on some tiles. Only tiles that then look different can be undone, and if none does, it isn't a step. */
    private fun change(tiles: Iterable<Int>, paintThem: () -> Unit) {
        val before = tiles.associateWith(paint::copy)
        paintThem()
        val changed = before.filter { (tile, copy) -> paint.differs(tile, copy) }
        if (changed.isNotEmpty()) history.add(Change(changed.mapValues { (_, pixels) -> pixels?.let(::TileCopy) }))
    }

    /** Nothing happens in the middle of a stroke. */
    fun undo() = stroke == null && history.undo(::swap)

    fun redo() = stroke == null && history.redo(::swap)

    private fun swap(change: Change): Change {
        val replaced = copy(change.tiles.keys)
        for ((tile, copy) in change.tiles) paint.restore(tile, copy)
        return replaced
    }

    private fun copy(tiles: Iterable<Int>) = Change(tiles.associateWith { tile -> paint.copy(tile)?.let(::TileCopy) })

    private fun maskOf(section: Int): SectionMask =
        lastMask?.takeIf { it.section == section } ?: SectionMask(sections, section, paint).also { lastMask = it }

    fun drawOn(canvas: Canvas) {
        val current = stroke
        if (current != null && current.erases) { // Its own layer, so erasing can't reach the paper or lines below.
            canvas.saveLayer(0f, 0f, sections.width.toFloat(), sections.height.toFloat(), null)
            paint.drawOn(canvas, plain)
            live.drawOn(canvas, current.joining)
            canvas.restore()
        } else {
            paint.drawOn(canvas, plain)
            if (current != null) live.drawOn(canvas, current.joining)
        }
    }

    private companion object {
        /** Android gives each app a limited heap, which the undo copies share with everything else. */
        val MOST_UNDO_BYTES = minOf(UndoHistory.MOST_BYTES, Runtime.getRuntime().maxMemory() / 3)
    }
}
