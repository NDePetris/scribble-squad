package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.ndepetris.coloring.core.DrawingSpeed
import com.ndepetris.coloring.core.PagePosition
import com.ndepetris.coloring.core.StrokePath
import com.ndepetris.coloring.core.TouchRules

/**
 * The page: paper, finished paint, the stroke being drawn, and the printed lines above or below the paint.
 * [lines] holds only how dark each pixel is.
 */
@SuppressLint("ViewConstructor") // Only made in code.
class ColoringView(context: Context, private val lines: Bitmap) : View(context), TouchRules.Actions {
    var tool = Tool.PENCIL
    var size = 1
    var color = Color.BLACK
    var linesOnTop = true
        set(value) {
            field = value
            invalidate()
        }

    /** Knows which frames showed new paint. */
    val speed = DrawingSpeed()

    /** Runs when a stroke ends, however it ends. */
    var onStrokeEnd: () -> Unit = {}

    /** The widest touch so far, in dp, to compare with [PALM_DP]. Screens differ in how they report it. */
    var widestTouch = 0f
        private set

    /** Memory held by the paint and the printed lines. */
    val bitmapBytes get() = paint.byteCount + live.byteCount + lines.allocationByteCount

    /** Time spent drawing, for the speed readout. */
    val strokeTime get() = finishedTime + if (stroke == null) 0 else SystemClock.uptimeMillis() - strokeStart
    private var finishedTime = 0L
    private var strokeStart = 0L
    val isDrawing get() = stroke != null

    fun resetMeasurements() {
        speed.reset()
        widestTouch = 0f
        finishedTime = 0
        strokeStart = SystemClock.uptimeMillis()
    }

    private val position = PagePosition(lines.width, lines.height)
    private val touch = TouchRules(this)
    private val palmWidth = PALM_DP * resources.displayMetrics.density

    private val paint = PaintLayer(lines.width, lines.height)
    private val live = PaintLayer(lines.width, lines.height)
    @Volatile private var stroke: StrokePath? = null // Also read by the measuring thread.

    /** True when a stroke has changed since the last frame. */
    private var strokeChanged = false

    private val paper = Paint().apply { color = Color.WHITE }
    private val ink = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.BLACK }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val liveOnScreen = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        lines.setHasMipMap(true) // Keeps thin lines smooth when the page is shown small.
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = position.resize(w, h)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(DESK)
        canvas.translate(position.left, position.top)
        canvas.scale(position.scale, position.scale)
        canvas.clipRect(0, 0, lines.width, lines.height)
        canvas.drawRect(0f, 0f, lines.width.toFloat(), lines.height.toFloat(), paper)
        if (!linesOnTop) canvas.drawBitmap(lines, 0f, 0f, ink)
        paint.drawOn(canvas, smooth)
        live.drawOn(canvas, liveOnScreen)
        if (linesOnTop) canvas.drawBitmap(lines, 0f, 0f, ink)
        if (strokeChanged) speed.drew(System.nanoTime())
        strokeChanged = false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = event.actionIndex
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

    private fun isPalm(event: MotionEvent, pointer: Int): Boolean {
        val width = event.getTouchMajor(pointer)
        widestTouch = maxOf(widestTouch, width / resources.displayMetrics.density)
        return width > palmWidth
    }

    override fun startStroke(x: Float, y: Float) {
        val tool = tool
        val width = tool.widths[size]
        val brush = tool.paint(color, width)
        liveOnScreen.alpha = tool.strokeAlpha
        var lastX = position.pageX(x)
        var lastY = position.pageY(y)
        val reach = width / 2 + 1
        strokeStart = SystemClock.uptimeMillis()
        stroke = StrokePath(tool.spacing(width)) { pageX, pageY ->
            live.paint(minOf(lastX, pageX) - reach, minOf(lastY, pageY) - reach, maxOf(lastX, pageX) + reach, maxOf(lastY, pageY) + reach) {
                tool.mark(it, lastX, lastY, pageX, pageY, brush)
            }
            lastX = pageX
            lastY = pageY
        }.apply { start(lastX, lastY) }
        showStroke()
    }

    override fun moveStroke(x: Float, y: Float) {
        stroke?.moveTo(position.pageX(x), position.pageY(y))
        showStroke()
    }

    override fun finishStroke() {
        stroke?.finish()
        live.moveTo(paint, liveOnScreen)
        endStroke()
    }

    override fun cancelStroke() {
        live.clear()
        endStroke()
    }

    private fun endStroke() {
        stroke = null
        finishedTime += SystemClock.uptimeMillis() - strokeStart
        showStroke()
        onStrokeEnd()
    }

    private fun showStroke() {
        strokeChanged = true
        invalidate()
    }

    override fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) {
        position.pinch(fromX, fromY, toX, toY, factor)
        invalidate()
    }

    private companion object {
        val DESK = Color.rgb(222, 224, 230)

        /** About an inch. A child's fingertip is less than half of that. */
        const val PALM_DP = 160
    }
}
