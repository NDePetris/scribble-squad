package com.ndepetris.coloring

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.BrushWidth
import com.ndepetris.coloring.core.Change
import com.ndepetris.coloring.core.PaintTile
import com.ndepetris.coloring.core.Picture
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.StrokePath
import com.ndepetris.coloring.core.TileCopy
import com.ndepetris.coloring.core.UndoHistory
import kotlin.math.hypot

/** What a stroke is made with. */
data class Brush(val tool: Tool, val color: Int, val pattern: Pattern, val size: Int, val stayInside: Boolean)

/** All paint on one page: strokes, fills, and taking them back. Positions are in page pixels. */
class Painting(internal val sections: SectionMap, val mostUndoBytes: Long = MOST_UNDO_BYTES) {
    private val paint = PaintLayer(sections.width, sections.height)

    /** The stroke being drawn. It joins the paint when it is finished. */
    private val live = PaintLayer(sections.width, sections.height)
    private var stroke: Stroke? = null
    private var isReplaying = false

    /** Children often stay in one section for a while, so the last mask is kept. */
    private var lastMask: SectionMask? = null

    private val history = UndoHistory(mostUndoBytes)

    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)

    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo
    val undoBytes get() = history.byteCount
    val isPackingUndo get() = history.isPacking
    val paintBytes get() = paint.byteCount + live.byteCount + (lastMask?.byteCount ?: 0) + sections.width * sections.height * 2

    private inner class Stroke(private val brush: Brush, private var x: Float, private var y: Float, private var time: Long) {
        /** What the stroke is made from, for saving it. */
        private val startTime = time
        private var positions = FloatArray(256)
        private var times = IntArray(128)
        private var count = 0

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
            remember()
            path.start(x, y)
            trim()
        }

        private fun remember() {
            if (count == times.size) {
                positions = positions.copyOf(count * 4)
                times = times.copyOf(count * 2)
            }
            positions[2 * count] = x
            positions[2 * count + 1] = y
            times[count++] = (time - startTime).toInt()
        }

        fun toAction() = Action.Stroke(
            tool.id, Tool.LOOK, brush.color, brush.pattern.id, brush.size, brush.stayInside,
            positions.copyOf(count * 2), times.copyOf(count),
        )

        fun moveTo(toX: Float, toY: Float, at: Long) {
            if (count == Action.MOST_POINTS) return // Many minutes without lifting. The next stroke paints again.
            brushWidth?.moved(hypot(toX - x, toY - y), at - time)
            x = toX
            y = toY
            time = at
            remember()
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

    /** Returns what to save, or null if nothing changed. */
    fun finishStroke(): Action? {
        val done = stroke ?: return null
        done.finish()
        stroke = null
        // There is nothing to erase from an empty tile.
        val touched = if (done.erases) live.used.intersect(paint.used.toSet()) else live.used
        return if (change(touched) { live.moveTo(paint, touched, done.joining) }) done.toAction() else null
    }

    fun cancelStroke() {
        stroke = null
        live.clear()
    }

    fun isOnPage(x: Float, y: Float) = x >= 0 && y >= 0 && x < sections.width && y < sections.height

    /** Replaces everything painted in the section at this spot. Returns what to save, or null if nothing changed. */
    fun fill(x: Float, y: Float, color: Int, pattern: Pattern): Action? {
        if (!isOnPage(x, y)) return null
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
        return if (change(touched) { live.replace(paint) }) Action.Fill(Tool.LOOK, x, y, color, pattern.id) else null
    }

    /** Opens a saved picture on this blank page. Its strokes go through the same code as a child's. They can't be undone. */
    fun open(picture: Picture) {
        picture.tiles.forEach(paint::restore)
        isReplaying = true
        picture.replay(::repeat)
        isReplaying = false
    }

    private fun repeat(action: Action) {
        when (action) {
            is Action.Stroke -> {
                val brush = Brush(Tool.of(action.tool)!!, action.color, Pattern.of(action.pattern)!!, action.size, action.stayInside)
                startStroke(brush, action.points[0], action.points[1], 0)
                for (i in 1 until action.times.size) moveStroke(action.points[2 * i], action.points[2 * i + 1], action.times[i].toLong())
                finishStroke()
            }
            is Action.Fill -> fill(action.x, action.y, action.color, Pattern.of(action.pattern)!!)
            else -> Unit
        }
    }

    /** A copy of all finished paint. */
    fun copyPaint(): List<PaintTile> = paint.copyAll()

    /** Paints on some tiles. Only tiles that then look different can be undone, and if none does, it isn't a step. */
    private fun change(tiles: Iterable<Int>, paintThem: () -> Unit): Boolean {
        if (isReplaying) {
            paintThem()
            return true
        }
        val before = tiles.associateWith(paint::copy)
        paintThem()
        val changed = before.filter { (tile, copy) -> paint.differs(tile, copy) }
        if (changed.isEmpty()) return false
        history.add(Change(changed.mapValues { (_, pixels) -> pixels?.let(::TileCopy) }))
        return true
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

    companion object {
        /** Whether this version of the app can repeat a saved action. */
        fun canRepeat(action: Action) = when (action) {
            is Action.Stroke -> {
                val tool = Tool.of(action.tool)
                tool != null && action.size in tool.widths.indices && Pattern.of(action.pattern) != null && action.version == Tool.LOOK
            }
            is Action.Fill -> Pattern.of(action.pattern) != null && action.version == Tool.LOOK
            else -> true
        }

        /** Android gives each app a limited heap, which the undo copies share with everything else. */
        private val MOST_UNDO_BYTES = minOf(UndoHistory.MOST_BYTES, Runtime.getRuntime().maxMemory() / 3)
    }
}
