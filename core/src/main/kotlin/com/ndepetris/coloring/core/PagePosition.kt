package com.ndepetris.coloring.core

import kotlin.math.min

/** Where the page sits on the screen. At 1x the whole page fits. */
class PagePosition(private val pageWidth: Int, private val pageHeight: Int) {
    /** Screen pixels per page pixel. */
    var scale = 1f
        private set
    var left = 0f
        private set
    var top = 0f
        private set
    private var viewWidth = 0
    private var viewHeight = 0

    private val fit get() = min(viewWidth.toFloat() / pageWidth, viewHeight.toFloat() / pageHeight)
    val zoom get() = scale / fit

    fun pageX(screenX: Float) = (screenX - left) / scale
    fun pageY(screenY: Float) = (screenY - top) / scale

    /** Keeps the zoom and the middle of the view when the screen turns. */
    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val first = viewWidth == 0
        val oldZoom = if (first) 1f else zoom
        val middleX = if (first) pageWidth / 2f else pageX(viewWidth / 2f)
        val middleY = if (first) pageHeight / 2f else pageY(viewHeight / 2f)
        viewWidth = width
        viewHeight = height
        scale = fit * oldZoom
        left = width / 2f - middleX * scale
        top = height / 2f - middleY * scale
        keepInView()
    }

    /** Zooms by [factor], and moves the spot of the page at the first point to the second. */
    fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) {
        val x = pageX(fromX)
        val y = pageY(fromY)
        scale = (scale * factor).coerceIn(fit, fit * MOST_ZOOM)
        left = toX - x * scale
        top = toY - y * scale
        keepInView()
    }

    private fun keepInView() {
        left = keepInView(left, pageWidth * scale, viewWidth)
        top = keepInView(top, pageHeight * scale, viewHeight)
    }

    private fun keepInView(start: Float, length: Float, view: Int): Float =
        if (length <= view) (view - length) / 2 else start.coerceIn(view - length, 0f)

    companion object {
        const val MOST_ZOOM = 6f
    }
}
