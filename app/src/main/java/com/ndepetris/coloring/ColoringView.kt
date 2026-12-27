package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.ndepetris.coloring.core.DrawingSpeed
import com.ndepetris.coloring.core.PagePosition
import com.ndepetris.coloring.core.PictureSaver
import com.ndepetris.coloring.core.TouchRules

/**
 * The page: paper, paint, and the printed lines above or below the paint.
 * [lines] holds only how dark each pixel is.
 */
@SuppressLint("ViewConstructor") // Only made in code.
class ColoringView(context: Context, private val lines: Bitmap, private val painting: Painting) : View(context), TouchRules.Actions {
    /** Which buttons make sense depends on this. */
    val kind get() = painting.kind
    var tool = if (painting.kind.reveal != null) Tool.SCRATCH else Tool.PENCIL
        set(value) {
            if (value != field) settle()
            field = value
            isPicking = false
        }
    var size = 1
        set(value) {
            if (value != field) settle()
            field = value
        }
    var color = Color.BLACK
        set(value) {
            if (value != field) settle()
            field = value
        }
    var fillPattern = Pattern.SOLID
    var brushPattern = Pattern.RAINBOW
    var sticker = Sticker.PENCIL
        set(value) {
            if (value != field) settle()
            field = value
        }
    var stayInside = true
    var linesOnTop = true
        set(value) {
            field = value
            saver?.setLinesOnTop(value)
            invalidate()
            onPainted()
        }

    /** The next touch takes a color from the page instead of painting. */
    var isPicking = false
        set(value) {
            if (value) settle() // So that its colors can be picked too.
            field = value
        }

    /** Runs when a touch has picked a color, which is then [color]. */
    var onPicked: () -> Unit = {}

    /** Where on the screen a finger is picking, and the color there. */
    private var picking: Triple<Float, Float, Int>? = null

    /** Knows which frames showed new paint. */
    val speed = DrawingSpeed()

    /** Keeps the picture. Without one, nothing is saved. */
    var saver: PictureSaver? = null

    /** Runs when a stroke ends, however it ends, and after a fill, a sticker, undo, redo or change of [linesOnTop]. */
    var onPainted: () -> Unit = {}

    internal val isLoose get() = painting.loosePlace != null
    val canUndo get() = isLoose || painting.canUndo

    /** Not while a sticker is loose, because it is a new step, and those end what could be redone. */
    val canRedo get() = !isLoose && painting.canRedo

    /** The widest touch so far, in dp, to compare with [PALM_DP]. Screens differ in how they report it. */
    var widestTouch = 0f
        private set

    /** Memory held by the paint, sections and printed lines, and by the undo copies. */
    val pageBytes get() = painting.paintBytes + lines.allocationByteCount
    val undoBytes get() = painting.undoBytes
    val mostUndoBytes get() = painting.mostUndoBytes

    /** Time spent drawing, for the speed readout. */
    val strokeTime get() = finishedTime + if (!isDrawing) 0 else SystemClock.uptimeMillis() - strokeStart
    private var finishedTime = 0L
    private var strokeStart = 0L
    /** Also read by the measuring thread. */
    @Volatile var isDrawing = false
        private set

    fun resetMeasurements() {
        speed.reset()
        widestTouch = 0f
        finishedTime = 0
        strokeStart = SystemClock.uptimeMillis()
    }

    private val position = PagePosition(lines.width, lines.height)
    private val touch = TouchRules(this)
    private val palmWidth = PALM_DP * resources.displayMetrics.density

    /** Where the finger landed to fill, on the page. The fill waits until it lifts, in case it is a zoom. */
    private var fillAt: Pair<Float, Float>? = null
    private var touchTime = 0L

    /** What the finger does with stickers. */
    private var grip: Grip? = null
    private val handle = StickerHandle(resources.displayMetrics.density)

    /** Until the next finger lands, touches do nothing. */
    private var isTouchOver = false
    private var quietUntil = 0L

    private val pickedPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = INK and 0x48FFFFFF
    }

    /** True when a stroke has changed since the last frame. */
    private var strokeChanged = false

    init {
        require(lines.width == painting.sections.width && lines.height == painting.sections.height) { "The lines and sections don't match" }
        lines.setHasMipMap(true) // Keeps thin lines smooth when the page is shown small.
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = position.resize(w, h)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(DESK)
        canvas.save()
        canvas.translate(position.left, position.top)
        canvas.scale(position.scale, position.scale)
        canvas.clipRect(0, 0, lines.width, lines.height)
        painting.drawPage(canvas, lines, linesOnTop)
        if (painting.isBlank) drawGuides(canvas)
        canvas.restore()
        painting.loosePlace?.let { if (grip != Grip.NEW) handle.draw(canvas, it, position, width, height, isHeld = grip != null) }
        picking?.let { (x, y, color) -> drawPicked(canvas, x, y, color) }
        speed.drew(System.nanoTime(), strokeChanged)
        strokeChanged = false
    }

    /** Shows where a mirror or kaleidoscope repeats, until something is on the page. Only the screen ever has these lines. */
    private fun drawGuides(canvas: Canvas) {
        val dp = resources.displayMetrics.density / position.scale
        guide.strokeWidth = 2 * dp
        guide.pathEffect = DashPathEffect(floatArrayOf(10 * dp, 8 * dp), 0f)
        val x = lines.width / 2f
        val y = lines.height / 2f
        val reach = lines.width + lines.height
        for (wedge in kind.symmetry.wedges) canvas.drawLine(x, y, x + wedge.from.first * reach, y + wedge.from.second * reach, guide)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = event.actionIndex
        touchTime = event.eventTime
        if (event.actionMasked == MotionEvent.ACTION_DOWN) isTouchOver = event.eventTime < quietUntil
        if (isTouchOver) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                touch.down(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime, isPalm(event, i))
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until event.historySize) {
                    for (p in 0 until event.pointerCount) {
                        val palm = event.getHistoricalTouchMajor(p, h) > palmWidth
                        touch.move(event.getPointerId(p), event.getHistoricalX(p, h), event.getHistoricalY(p, h), event.getHistoricalEventTime(h), palm)
                    }
                    touch.sampleDone()
                }
                for (p in 0 until event.pointerCount) {
                    touch.move(event.getPointerId(p), event.getX(p), event.getY(p), event.eventTime, isPalm(event, p))
                }
                touch.sampleDone()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                touch.up(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime, isPalm(event, i))
            MotionEvent.ACTION_CANCEL -> touch.cancel()
        }
        return true
    }

    /** Keeps what is being drawn, and ignores fingers that are down or land in the next [quietMs]. */
    fun endTouch(quietMs: Long) {
        handle.isTap = false
        touch.finish()
        isTouchOver = true
        quietUntil = SystemClock.uptimeMillis() + quietMs
    }

    /** A finger that is on the page picks nothing anymore, and doesn't paint either. */
    fun stopPicking() {
        picking = null
        endTouch(quietMs = 0)
        isPicking = false
        invalidate()
    }

    private fun isPalm(event: MotionEvent, pointer: Int): Boolean {
        val width = event.getTouchMajor(pointer)
        widestTouch = maxOf(widestTouch, width / resources.displayMetrics.density)
        return width > palmWidth
    }

    /** A drop of the color above the finger, or below it at the top of the screen. */
    private fun drawPicked(canvas: Canvas, x: Float, y: Float, color: Int) {
        val size = PICKED_DP * resources.displayMetrics.density
        val middle = if (y > 3 * size) y - 2 * size else y + 2 * size
        for ((radius, ring) in listOf(size to INK, size * 0.93f to Color.WHITE, size * 0.82f to color)) {
            canvas.drawCircle(x, middle, radius, pickedPaint.apply { this.color = ring })
        }
    }

    private fun pick(x: Float, y: Float) {
        val pageX = position.pageX(x)
        val pageY = position.pageY(y)
        picking = if (painting.isOnPage(pageX, pageY)) Triple(x, y, painting.colorAt(pageX, pageY)) else null
        invalidate()
    }

    override fun startStroke(x: Float, y: Float, time: Long) {
        if (isPicking) return pick(x, y)
        val pageX = position.pageX(x)
        val pageY = position.pageY(y)
        if (tool == Tool.FILL) {
            fillAt = pageX to pageY
            return
        }
        strokeStart = SystemClock.uptimeMillis()
        isDrawing = true
        if (tool == Tool.STICKER) {
            val place = painting.loosePlace
            grip = if (place == null) Grip.NEW else handle.grab(place, x, y, touchTime, position, width, height)
            if (grip == Grip.NEW) painting.holdSticker(sticker, color, size, pageX, pageY)
            return showStroke()
        }
        painting.startStroke(Brush(tool, color, brushPattern, size, stayInside), pageX, pageY, time)
        showStroke()
    }

    override fun moveStroke(x: Float, y: Float, time: Long) {
        if (isPicking) return pick(x, y)
        if (grip != null) {
            if (grip == Grip.NEW) painting.moveSticker(position.pageX(x), position.pageY(y))
            else if (isLoose) painting.loosePlace = handle.drag(x, y, position, lines.width, lines.height)
            return showStroke()
        }
        if (!isDrawing) return
        painting.moveStroke(position.pageX(x), position.pageY(y), time)
        showStroke()
    }

    override fun finishStroke() {
        if (isPicking) {
            val picked = picking ?: return // Beside the page, so the child can try again.
            picking = null
            isPicking = false
            color = picked.third
            invalidate()
            return onPicked()
        }
        if (grip != null) {
            if (grip == Grip.STICKER && isLoose && handle.isTap && touchTime - handle.time <= TAP_MS) {
                painting.holdSticker(sticker, color, size, position.pageX(handle.x), position.pageY(handle.y))
                grip = Grip.NEW
            }
            if (grip == Grip.NEW) painting.dropSticker()?.let { saver?.painted(it) }
            grip = null
            if (tool != Tool.STICKER) settle() // Another finger chose a tool meanwhile.
            return endStroke()
        }
        val spot = fillAt
        if (spot != null) {
            fillAt = null
            painting.fill(spot.first, spot.second, color, fillPattern)?.let { saver?.painted(it) }
            if (painting.isOnPage(spot.first, spot.second)) speed.filled(touchTime * 1_000_000)
            invalidate()
            onPainted()
        } else {
            painting.finishStroke()?.let { saver?.painted(it) }
            endStroke()
        }
    }

    override fun cancelStroke() {
        if (isPicking) {
            picking = null
            return invalidate()
        }
        if (fillAt != null) {
            fillAt = null
        } else if (grip != null) {
            if (grip == Grip.NEW) painting.cancelStroke() else if (isLoose) painting.loosePlace = handle.before
            grip = null
            endStroke()
        } else {
            painting.cancelStroke()
            endStroke()
        }
    }

    private fun endStroke() {
        finishedTime += SystemClock.uptimeMillis() - strokeStart
        isDrawing = false
        showStroke()
        onPainted()
    }

    private fun showStroke() {
        strokeChanged = true
        invalidate()
    }

    /**
     * Makes the loose sticker a part of the picture and saves it. Everything that ends its time comes here, and calling
     * it again does nothing. Says whether that was a step.
     */
    fun settle(): Boolean {
        if (!isLoose) return false
        val action = painting.settleSticker()
        if (action != null) saver?.painted(action)
        invalidate()
        onPainted()
        return action != null
    }

    /** A loose sticker settles first, so that Redo can bring it back. If it changed nothing, no older step goes instead. */
    fun undo() {
        if (isLoose && !settle()) return
        if (painting.undo()) {
            saver?.undone()
            invalidate()
        }
        onPainted()
    }

    fun redo() {
        if (painting.redo()) {
            saver?.redone()
            invalidate()
        }
        onPainted()
    }

    override fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) {
        position.pinch(fromX, fromY, toX, toY, factor)
        invalidate()
    }

    companion object {
        /** What the page lies on. */
        val DESK = Color.rgb(222, 224, 230)

        /** About an inch. A child's fingertip is less than half of that. */
        private const val PALM_DP = 160
        private const val PICKED_DP = 34

        /** A finger that stays longer on the loose sticker wants to move it, and doesn't put another there. */
        private const val TAP_MS = 250L
    }
}
