package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** One finger draws a line. The bitmap is square so that turning the tablet keeps the drawing. */
class DrawView(context: Context) : View(context) {
    private val size = resources.displayMetrics.run { maxOf(widthPixels, heightPixels) }
    val bitmap: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
    private val canvas = Canvas(bitmap)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(58, 46, 140)
        strokeWidth = 6 * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private var lastX = 0f
    private var lastY = 0f

    override fun onDraw(canvas: Canvas) = canvas.drawBitmap(bitmap, 0f, 0f, null)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                lineTo(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.historySize) lineTo(event.getHistoricalX(i), event.getHistoricalY(i))
                lineTo(event.x, event.y)
            }
        }
        invalidate()
        return true
    }

    private fun lineTo(x: Float, y: Float) {
        canvas.drawLine(lastX, lastY, x, y, pen)
        lastX = x
        lastY = y
    }
}
