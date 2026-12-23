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

    /** Time spent drawing, for the speed readout. */
    val strokeTime get() = finishedTime + if (stroke == null) 0 else SystemClock.uptimeMillis() - strokeStart
    private var finishedTime = 0L
    private var strokeStart = 0L
    private var strokeEnd = 0L

    /** Also true just after a stroke, because adding it to the paint counts toward the speed. */
    val isDrawing get() = stroke != null || SystemClock.uptimeMillis() - strokeEnd < 100

    fun resetStrokeTime() {
        finishedTime = 0
        strokeStart = SystemClock.uptimeMillis()
    }

    private val position = PagePosition(lines.width, lines.height)
    private val touch = TouchRules(this)
    private val palmWidth = PALM_DP * resources.displayMetrics.density

    private val paint = PaintLayer(lines.width, lines.height)
    private val live = PaintLayer(lines.width, lines.height)
    private var stroke: StrokePath? = null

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
                }
                for (p in 0 until event.pointerCount) {
                    touch.move(event.getPointerId(p), event.getX(p), event.getY(p), event.eventTime, isPalm(event, p))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> touch.up(event.getPointerId(i))
            MotionEvent.ACTION_CANCEL -> touch.cancel()
        }
        return true
    }

    private fun isPalm(event: MotionEvent, pointer: Int) = event.getTouchMajor(pointer) > palmWidth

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
                when (tool) {
                    Tool.PENCIL -> it.drawCircle(pageX, pageY, width / 2, brush)
                    Tool.MARKER -> it.drawLine(lastX, lastY, pageX, pageY, brush)
                }
            }
            lastX = pageX
            lastY = pageY
        }.apply { start(lastX, lastY) }
        invalidate()
    }

    override fun moveStroke(x: Float, y: Float) {
        stroke?.moveTo(position.pageX(x), position.pageY(y))
        invalidate()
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
        strokeEnd = SystemClock.uptimeMillis()
        finishedTime += strokeEnd - strokeStart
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
