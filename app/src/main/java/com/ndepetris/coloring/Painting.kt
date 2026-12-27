package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.BrushWidth
import com.ndepetris.coloring.core.Change
import com.ndepetris.coloring.core.FreeFill
import com.ndepetris.coloring.core.PaintTile
import com.ndepetris.coloring.core.Picture
import com.ndepetris.coloring.core.Placement
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.SheetKind
import com.ndepetris.coloring.core.StickerPlace
import com.ndepetris.coloring.core.StrokePath
import com.ndepetris.coloring.core.Symmetry
import com.ndepetris.coloring.core.TileCopy
import com.ndepetris.coloring.core.UndoHistory
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What a stroke is made with. */
data class Brush(val tool: Tool, val color: Int, val pattern: Pattern, val size: Int, val stayInside: Boolean)

/** All paint on one page: strokes, fills, stickers, and taking them back. Positions are in page pixels. */
class Painting(internal val sections: SectionMap, val mostUndoBytes: Long = MOST_UNDO_BYTES, internal val kind: SheetKind = SheetKind.LINES) {
    private val paint = PaintLayer(sections.width, sections.height)

    /** Stickers lie above the paint and the printed lines. Only another sticker or the eraser changes them. Stamps are paint. */
    private val stickers = PaintLayer(sections.width, sections.height)

    /** The stroke being drawn. It joins the paint when it is finished. */
    private val live = PaintLayer(sections.width, sections.height)

    /** Where the eraser went over stickers. Staying inside doesn't hold it back there, so it can differ from [live]. */
    private val wiped = PaintLayer(sections.width, sections.height)
    private var stroke: Stroke? = null

    /** The sticker under the finger. */
    private var held: Held? = null

    /** The newest sticker, which a child can still move, resize and turn. It isn't part of the picture until [settleSticker]. */
    private var loose: Held? = null
    private var isReplaying = false

    /** Children often stay in one section for a while, so the last mask is kept. */
    private var lastMask: SectionMask? = null

    private val history = UndoHistory(mostUndoBytes)

    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paper = Paint().apply { color = kind.paper }

    private val symmetry = kind.symmetry
    private val copies = symmetry.copies
    private val middleX = sections.width / 2f
    private val middleY = sections.height / 2f

    /** The parts of the page that have a copy each, reaching far beyond its edges. */
    private val wedges = symmetry.wedges.map { wedge ->
        val far = 4f * maxOf(sections.width, sections.height)
        Path().apply {
            moveTo(middleX, middleY)
            for ((x, y) in listOf(wedge.from, wedge.middle, wedge.to)) lineTo(middleX + far * x, middleY + far * y)
            close()
        }
    }

    /** What lies under the black of scratch art. */
    private val reveal = kind.reveal?.let { LinearGradient(0f, 0f, sections.width.toFloat(), sections.height.toFloat(), it.colors, null, Shader.TileMode.CLAMP) }

    val canUndo get() = history.canUndo
    val canRedo get() = history.canRedo
    val undoBytes get() = history.byteCount
    val isPackingUndo get() = history.isPacking
    val paintBytes get() = paint.byteCount + stickers.byteCount + live.byteCount + wiped.byteCount + (lastMask?.byteCount ?: 0) + sections.width * sections.height * 2

    private inner class Stroke(private val brush: Brush, private var x: Float, private var y: Float, private var time: Long) {
        /** What the stroke is made from, for saving it. */
        private val startTime = time
        private var positions = FloatArray(256)
        private var times = IntArray(128)
        private var count = 0

        private val tool = brush.tool

        /** Its own, because pictures are painted on several threads at once. */
        private val spot = RectF()

        private val step = if (tool == Tool.BRUSH && symmetry.isSparse) Symmetry.SPARSE_STEP else 1
        private val fullWidth = tool.widths[brush.size]
        private val marks = tool.paint(brush.color, brush.pattern, fullWidth).apply {
            if (tool == Tool.SCRATCH) shader = reveal
            if (step > 1) alpha = Symmetry.SPARSE_ALPHA
        }
        private val mask = if (brush.stayInside && !kind.isOpen) maskOf(sections.at(x, y)) else null
        private val brushWidth = if (tool == Tool.BRUSH) BrushWidth(fullWidth) else null

        /** What the newest marks touched. */
        private val fresh = RectF()
        private var lastX = x
        private var lastY = y
        private var points = 0

        val erases = tool == Tool.ERASER
        val joining = tool.strokePaint()

        private val path = StrokePath(tool.spacing(fullWidth) * step) { toX, toY ->
            val width = brushWidth?.next() ?: fullWidth
            // Where a mark meets its own copies, each stays in its part of the page, or they would make a dark spot.
            val meets = tool.buildsUp && symmetry.distanceToLine(toX - middleX, toY - middleY) < width / 2 + 1
            val places = if (meets) symmetry.wedgeOfCopy[symmetry.wedgeOf(toX - middleX, toY - middleY)] else null
            for ((i, copy) in copies.withIndex()) {
                val wedge = places?.let { wedges[it[i]] }
                if (i == 0) mark(lastX, lastY, toX, toY, width, wedge) else mark(copyX(copy, lastX, lastY), copyY(copy, lastX, lastY), copyX(copy, toX, toY), copyY(copy, toX, toY), width, wedge)
            }
            points++
            lastX = toX
            lastY = toY
        }

        private fun mark(fromX: Float, fromY: Float, toX: Float, toY: Float, width: Float, wedge: Path?) {
            val reach = width / 2 + 1
            val left = minOf(fromX, toX) - reach
            val top = minOf(fromY, toY) - reach
            val right = maxOf(fromX, toX) + reach
            val bottom = maxOf(fromY, toY) + reach
            live.tilesIn(left, top, right, bottom) {
                if (mask == null || mask.covers(it)) {
                    val canvas = live.canvas(it)
                    if (wedge != null) {
                        canvas.save()
                        canvas.clipPath(wedge)
                    }
                    tool.mark(canvas, fromX, fromY, toX, toY, width, marks, spot)
                    if (wedge != null) canvas.restore()
                }
                if (erases && stickers.has(it)) tool.mark(wiped.canvas(it), fromX, fromY, toX, toY, width, marks, spot)
            }
            fresh.union(left, top, right, bottom)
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
            if (points <= 2) repeat(tool.tapMarks / step - 1) { path.start(lastX, lastY) }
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

    /** Where a copy of a spot is. */
    private fun copyX(copy: Placement, x: Float, y: Float) = middleX + copy.x(x - middleX, y - middleY)
    private fun copyY(copy: Placement, x: Float, y: Float) = middleY + copy.y(x - middleX, y - middleY)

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
        val touchedStickers = wiped.used
        val isChanged = change(touched, touchedStickers) {
            live.moveTo(paint, touched, done.joining)
            wiped.moveTo(stickers, touchedStickers, done.joining)
        }
        return if (isChanged) done.toAction() else null
    }

    fun cancelStroke() {
        stroke = null
        held = null
        live.clear()
        wiped.clear()
    }

    fun isOnPage(x: Float, y: Float) = x >= 0 && y >= 0 && x < sections.width && y < sections.height

    /**
     * The color that a child sees at this spot of the page, without the printed lines. Grainy and soft paint differs
     * from pixel to pixel, so there it is the average of a small spot.
     */
    fun colorAt(x: Float, y: Float): Int {
        val middleX = x.toInt()
        val middleY = y.toInt()
        val middle = seen(middleX, middleY)
        val spot = ArrayList<Int>()
        for (spotY in middleY - PICK_REACH..middleY + PICK_REACH) {
            for (spotX in middleX - PICK_REACH..middleX + PICK_REACH) if (isOnPage(spotX.toFloat(), spotY.toFloat())) spot += seen(spotX, spotY)
        }
        if (spot.count { it == middle } * 3 > spot.size) return middle // Flat paint, maybe with an edge close by.
        return Color.rgb(spot.sumOf(Color::red) / spot.size, spot.sumOf(Color::green) / spot.size, spot.sumOf(Color::blue) / spot.size)
    }

    /** One pixel of the stickers and paint, on the paper. */
    private fun seen(x: Int, y: Int): Int {
        fun over(color: Int, below: Int): Int {
            fun part(top: Int, bottom: Int) = (top * Color.alpha(color) + bottom * (255 - Color.alpha(color))) / 255
            return Color.rgb(part(Color.red(color), Color.red(below)), part(Color.green(color), Color.green(below)), part(Color.blue(color), Color.blue(below)))
        }
        return over(stickers.pixel(x, y), over(paint.pixel(x, y), kind.paper))
    }

    /** Replaces all paint in the section at this spot. Returns what to save, or null if nothing changed. */
    fun fill(x: Float, y: Float, color: Int, pattern: Pattern): Action? {
        if (!isOnPage(x, y)) return null
        if (kind.isOpen) return fillFreely(x, y, color)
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
        val isChanged = change(touched, emptyList()) { live.replace(paint) }
        return if (isChanged) Action.Fill(Tool.LOOK, x, y, color, pattern.id) else null
    }

    /** Colors what a child has drawn around this spot, and around its copies. Only in one color, so that it can be filled again. */
    private fun fillFreely(x: Float, y: Float, color: Int): Action? {
        val sameOrder = Color.argb(255, Color.blue(color), Color.green(color), Color.red(color))
        val fill = FreeFill(sections.width, sections.height, paint::read)
        for ((i, copy) in copies.withIndex()) {
            val copyX = if (i == 0) x else copyX(copy, x, y)
            val copyY = if (i == 0) y else copyY(copy, x, y)
            if (isOnPage(copyX, copyY)) fill.add(copyX.toInt(), copyY.toInt(), sameOrder)
        }
        val bytes = ByteArray(PaintLayer.TILE * PaintLayer.TILE)
        fun inside(tile: Int): Bitmap? {
            if (fill.inside.mask(paint.left(tile), paint.top(tile), PaintLayer.TILE, bytes) == 0) return null
            return Bitmap.createBitmap(PaintLayer.TILE, PaintLayer.TILE, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(ByteBuffer.wrap(bytes)) }
        }
        val over = Paint().apply { this.color = color }
        val remove = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
        val pixels = IntArray(PaintLayer.TILE * PaintLayer.TILE)
        val isChanged = change((0 until paint.tileCount).filter { fill.touches(it) }, emptyList()) {
            for (tile in 0 until paint.tileCount) {
                val left = paint.left(tile).toFloat()
                val top = paint.top(tile).toFloat()
                if (paint.read(tile, pixels) && fill.paintEdges(tile, pixels, sameOrder)) paint.write(tile, pixels)
                inside(tile)?.let {
                    paint.canvas(tile).drawBitmap(it, left, top, remove)
                    paint.canvas(tile).drawBitmap(it, left, top, over)
                }
            }
        }
        return if (isChanged) Action.Fill(Tool.LOOK, x, y, color, Pattern.SOLID.id) else null
    }

    /** If [isPaint], it becomes a part of the paint. Otherwise it lies on top. */
    private class Held(val sticker: Sticker, val color: Int, val place: StickerPlace, val isPaint: Boolean) {
        fun at(place: StickerPlace) = Held(sticker, color, place, isPaint)

        fun draw(canvas: Canvas) = place.run {
            canvas.save()
            if (angle != 0f) canvas.rotate(angle, x, y)
            sticker.draw(canvas, RectF(x - width / 2, y - width / 2, x + width / 2, y + width / 2), color)
            canvas.restore()
        }

        fun toAction(): Action {
            if (isPaint) return Action.Stamp(Tool.LOOK, sticker.id, place, color)
            val size = if (place.angle == 0f) Tool.STICKER.widths.indexOf(place.width) else -1
            return if (size >= 0) Action.Sticker(Tool.LOOK, sticker.id, place.x, place.y, size, color) else Action.ShapedSticker(Tool.LOOK, sticker.id, place, color)
        }
    }

    /** Where the loose sticker lies, or null if there is none. */
    var loosePlace: StickerPlace?
        get() = loose?.place
        set(value) {
            loose = value?.let { loose?.at(it) }
        }

    /**
     * Holds a sticker over the page. It isn't part of the picture until [finishSticker], and [cancelStroke] takes it away.
     * Stamps are paint. In older pictures they lie on top like stickers.
     */
    fun holdSticker(sticker: Sticker, color: Int, size: Int, x: Float, y: Float, isPaint: Boolean = sticker.isStamp) {
        held = Held(sticker, color, StickerPlace(x, y, Tool.STICKER.widths[size]), isPaint)
    }

    fun moveSticker(x: Float, y: Float) {
        held = held?.run { at(place.copy(x = x, y = y)) }
    }

    /** Puts the held sticker down if its middle is on the page. Returns what to save, or null if nothing changed. */
    fun finishSticker(): Action? {
        val done = takeHeld() ?: return null
        return stick(done)
    }

    /**
     * Lets go of the held sticker, which is then the loose one if its middle is on the page. The one that was loose
     * settles. Returns what to save, or null if nothing changed.
     */
    fun dropSticker(): Action? {
        val done = takeHeld() ?: return null
        return settleSticker().also { loose = done }
    }

    /** Makes the loose sticker a part of the picture. Returns what to save, or null if nothing changed. */
    fun settleSticker(): Action? {
        val done = loose ?: return null
        loose = null
        return stick(done)
    }

    private fun takeHeld(): Held? {
        val done = held
        held = null
        return done?.takeIf { isOnPage(it.place.x, it.place.y) }
    }

    private fun stick(done: Held): Action? {
        val place = done.place
        val turn = Math.toRadians(place.angle.toDouble())
        // Turned, its corners reach farther, and its edges are smoothed over one more pixel.
        val spare = if (place.angle == 0f) 0 else 1
        for (copy in copies) {
            val across = abs(copy.xx * cos(turn) + copy.xy * sin(turn)) + abs(copy.xy * cos(turn) - copy.xx * sin(turn))
            val reach = if (spare == 0) place.width / 2 * (abs(copy.xx) + abs(copy.xy)) else place.width / 2 * across.toFloat() + spare
            val x = copyX(copy, place.x, place.y)
            val y = copyY(copy, place.x, place.y)
            stickers.tilesIn(x - reach, y - reach, x + reach, y + reach) { live.canvas(it).drawCopy(copy) { done.draw(this) } }
        }
        val touched = live.used
        val isChanged = if (done.isPaint) change(touched, emptyList()) { live.moveTo(paint, touched, plain) }
        else change(emptyList(), touched) { live.moveTo(stickers, touched, plain) }
        return if (isChanged) done.toAction() else null
    }

    /** Draws something where a copy of it belongs, turned or reflected like the copy. */
    private inline fun Canvas.drawCopy(copy: Placement, draw: Canvas.() -> Unit) {
        if (copy === copies[0]) return draw()
        save()
        translate(middleX, middleY)
        concat(Matrix().apply { setValues(floatArrayOf(copy.xx, copy.xy, 0f, copy.yx, copy.yy, 0f, 0f, 0f, 1f)) })
        translate(-middleX, -middleY)
        draw()
        restore()
    }

    /** Opens a saved picture on this blank page. Its strokes go through the same code as a child's. They can't be undone. */
    fun open(picture: Picture) {
        picture.tiles.forEach(::restore)
        picture.replay(::repeat)
    }

    /** Puts other paint on the page instead of what is there. For looking only: nothing can be undone. */
    fun show(tiles: List<PaintTile>) {
        cancelStroke()
        paint.clear()
        stickers.clear()
        tiles.forEach(::restore)
    }

    private fun restore(tile: PaintTile) = layerOf(tile.index).restore(tile.index % paint.tileCount, tile)

    /** Counted over both layers, a sticker tile's number goes on after the last one of the paint. */
    private fun layerOf(tile: Int) = if (tile < paint.tileCount) paint else stickers

    fun repeat(action: Action) {
        val step = Repeat(action)
        while (!step.finish()) Unit
    }

    /**
     * Paints a saved action again, at once or little by little. It keeps no copies for undoing. The brush always gets
     * the times that the child's finger took, however fast this goes.
     */
    inner class Repeat(private val action: Action) {
        private var next = 0

        /** Goes on to where the finger was [ms] milliseconds after it landed. A fill or sticker only comes at the end. */
        fun advanceTo(ms: Int) {
            if (action !is Action.Stroke) return
            val end = minOf(action.times.size, next + MOST_AT_ONCE)
            quietly {
                while (next < end && action.times[next] <= ms) {
                    val x = action.points[2 * next]
                    val y = action.points[2 * next + 1]
                    if (next == 0) {
                        startStroke(Brush(Tool.of(action.tool)!!, action.color, Pattern.of(action.pattern)!!, action.size, action.stayInside), x, y, action.times[0].toLong())
                    } else {
                        moveStroke(x, y, action.times[next].toLong())
                    }
                    next++
                }
            }
        }

        /** Paints the rest, or a part of it if that is a lot. True once nothing is left. */
        fun finish(): Boolean {
            when (action) {
                is Action.Stroke -> {
                    advanceTo(Int.MAX_VALUE)
                    if (next < action.times.size) return false
                    quietly { finishStroke() }
                }
                is Action.Fill -> quietly { fill(action.x, action.y, action.color, Pattern.of(action.pattern)!!) }
                is Action.Sticker -> quietly {
                    holdSticker(Sticker.of(action.sticker)!!, action.color, action.size, action.x, action.y, isPaint = false)
                    finishSticker()
                }
                is Action.ShapedSticker -> quietly { stick(Held(Sticker.of(action.sticker)!!, action.color, action.place, isPaint = false)) }
                is Action.Stamp -> quietly { stick(Held(Sticker.of(action.sticker)!!, action.color, action.place, isPaint = true)) }
                else -> Unit
            }
            return true
        }

        private fun quietly(paintIt: () -> Unit) {
            isReplaying = true
            paintIt()
            isReplaying = false
        }
    }

    /** Whether nothing finished is on the page. */
    val isBlank get() = paint.used.isEmpty() && stickers.used.isEmpty()

    /** A copy of all finished paint and stickers. */
    fun copyPaint(): List<PaintTile> = paint.copyAll(0) + stickers.copyAll(paint.tileCount)

    /**
     * Paints on some tiles of the paint and of the stickers. Only tiles that then look different can be undone, and if
     * none does, it isn't a step.
     */
    private fun change(painted: Iterable<Int>, stuck: Iterable<Int>, paintThem: () -> Unit): Boolean {
        if (isReplaying) {
            paintThem()
            return true
        }
        val before = (painted + stuck.map { it + paint.tileCount }).associateWith(::copy)
        paintThem()
        val changed = before.filter { (tile, copy) -> layerOf(tile).differs(tile % paint.tileCount, copy) }
        if (changed.isEmpty()) return false
        history.add(Change(changed.mapValues { (_, pixels) -> pixels?.let(::TileCopy) }))
        return true
    }

    /** Nothing happens in the middle of a stroke, or while a sticker is loose. */
    fun undo() = stroke == null && held == null && loose == null && history.undo(::swap)

    fun redo() = stroke == null && held == null && loose == null && history.redo(::swap)

    private fun swap(change: Change): Change {
        val replaced = copy(change.tiles.keys)
        for ((tile, copy) in change.tiles) layerOf(tile).restore(tile % paint.tileCount, copy)
        return replaced
    }

    private fun copy(tiles: Iterable<Int>) = Change(tiles.associateWith { tile -> copy(tile)?.let(::TileCopy) })
    private fun copy(tile: Int) = layerOf(tile).copy(tile % paint.tileCount)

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
        drawLoose(canvas, isPaint = true)
    }

    /** What lies above the printed lines. */
    private fun drawStickers(canvas: Canvas) {
        val current = stroke
        if (current != null && wiped.used.isNotEmpty()) { // Its own layer, so erasing can't reach the page below.
            canvas.saveLayer(0f, 0f, sections.width.toFloat(), sections.height.toFloat(), null)
            stickers.drawOn(canvas, plain)
            wiped.drawOn(canvas, current.joining)
            canvas.restore()
        } else {
            stickers.drawOn(canvas, plain)
        }
        drawLoose(canvas, isPaint = false)
    }

    /** Stickers or stamps that aren't part of the picture yet, where they will be. */
    private fun drawLoose(canvas: Canvas, isPaint: Boolean) {
        for (sticker in listOfNotNull(loose, held)) if (sticker.isPaint == isPaint) for (copy in copies) canvas.drawCopy(copy) { sticker.draw(this) }
    }

    /** The whole page: paper, paint, the printed lines above or below the paint, and stickers on top. */
    fun drawPage(canvas: Canvas, lines: Bitmap, linesOnTop: Boolean) {
        canvas.drawRect(0f, 0f, lines.width.toFloat(), lines.height.toFloat(), paper)
        if (!linesOnTop) canvas.drawBitmap(lines, 0f, 0f, INK)
        drawOn(canvas)
        if (linesOnTop) canvas.drawBitmap(lines, 0f, 0f, INK)
        drawStickers(canvas)
    }

    companion object {
        /** Points of a stroke to paint before looking whether someone wants to stop. */
        private const val MOST_AT_ONCE = 500

        /** How far around a spot to look for its color, in page pixels. */
        private const val PICK_REACH = 4
        private val INK = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.BLACK }

        private val STICKER_WIDTHS = StickerPlace.SMALLEST..StickerPlace.LARGEST

        /** Whether this version of the app can repeat a saved action. */
        fun canRepeat(action: Action) = when (action) {
            is Action.Stroke -> {
                val tool = Tool.of(action.tool)
                tool != null && tool.isBrush && action.size in tool.widths.indices && Pattern.of(action.pattern) != null && action.version == Tool.LOOK
            }
            is Action.Fill -> Pattern.of(action.pattern) != null && action.version == Tool.LOOK
            is Action.Sticker -> Sticker.of(action.sticker) != null && action.size in Tool.STICKER.widths.indices && action.version == Tool.LOOK
            is Action.ShapedSticker -> Sticker.of(action.sticker) != null && action.place.width in STICKER_WIDTHS && action.version == Tool.LOOK
            is Action.Stamp -> Sticker.of(action.sticker)?.isStamp == true && action.place.width in STICKER_WIDTHS && action.version == Tool.LOOK
            else -> true
        }

        /** Android gives each app a limited heap, which the undo copies share with everything else. */
        private val MOST_UNDO_BYTES = minOf(UndoHistory.MOST_BYTES, Runtime.getRuntime().maxMemory() / 3)
    }
}
