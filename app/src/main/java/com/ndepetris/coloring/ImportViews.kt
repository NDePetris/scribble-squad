package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.ndepetris.coloring.core.ColorablePage
import kotlin.math.hypot

/** A picture with a frame, whose corners a parent can drag. */
class CropView(context: Context) : View(context) {
    /** The part inside the frame, from 0 to 1. */
    val area = RectF(0f, 0f, 1f, 1f)
    private var picture: Bitmap? = null
    private val place = RectF()
    private var dragged = -1
    private val shade = Paint().apply { color = INK and 0x99FFFFFF.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SEA; style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat() }
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SEA }
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        contentDescription = "The page. Drag the corners of its frame"
    }

    fun show(bitmap: Bitmap?) {
        picture = bitmap
        invalidate()
    }

    fun reset() = area.set(0f, 0f, 1f, 1f)

    /** The picture is about to be turned clockwise, and its frame with it. */
    fun turn() = area.set(1 - area.bottom, area.left, 1 - area.top, area.right)

    private fun corners() = listOf(area.left to area.top, area.right to area.top, area.right to area.bottom, area.left to area.bottom)
        .map { (x, y) -> place.left + x * place.width() to place.top + y * place.height() }

    override fun onDraw(canvas: Canvas) {
        val picture = picture ?: return
        place.set(fitted(picture.width, picture.height))
        canvas.drawBitmap(picture, null, place, smooth)
        val corners = corners()
        val (left, top) = corners[0]
        val (right, bottom) = corners[2]
        canvas.drawRect(place.left, place.top, place.right, top, shade)
        canvas.drawRect(place.left, bottom, place.right, place.bottom, shade)
        canvas.drawRect(place.left, top, left, bottom, shade)
        canvas.drawRect(right, top, place.right, bottom, shade)
        canvas.drawRect(left, top, right, bottom, edge)
        for ((x, y) in corners) canvas.drawCircle(x, y, dp(12).toFloat(), handle)
    }

    @SuppressLint("ClickableViewAccessibility") // Only for dragging. Next works without it.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (picture == null || place.isEmpty) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val distances = corners().map { (x, y) -> hypot(event.x - x, event.y - y) }
                dragged = distances.indices.minByOrNull { distances[it] }!!.takeIf { distances[it] < dp(56) } ?: -1
            }
            MotionEvent.ACTION_MOVE -> if (dragged >= 0) {
                val x = ((event.x - place.left) / place.width()).coerceIn(0f, 1f)
                val y = ((event.y - place.top) / place.height()).coerceIn(0f, 1f)
                if (dragged == 0 || dragged == 3) area.left = minOf(x, area.right - SMALLEST) else area.right = maxOf(x, area.left + SMALLEST)
                if (dragged < 2) area.top = minOf(y, area.bottom - SMALLEST) else area.bottom = maxOf(y, area.top + SMALLEST)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragged = -1
        }
        return true
    }

    private companion object {
        const val SMALLEST = 0.15f
    }
}

/** Where a page fits into a view, with room for the handles. */
private fun View.fitted(pageWidth: Int, pageHeight: Int): RectF {
    val edge = dp(16).toFloat()
    val scale = minOf((width - 2 * edge) / pageWidth, (height - 2 * edge) / pageHeight).coerceAtLeast(0f)
    val left = (width - pageWidth * scale) / 2
    val top = (height - pageHeight * scale) / 2
    return RectF(left, top, left + pageWidth * scale, top + pageHeight * scale)
}

/** Shows the sections of a page. Two fingers zoom, one moves the page, and a tap shows how far a section goes. */
class SheetView(context: Context) : View(context) {
    private var found: ReviewScreen.Found? = null
    private var touched: Bitmap? = null

    /** A small copy of the page from before, while a new one is worked out. */
    private var faded: Bitmap? = null
    private var pageWidth = 0
    private var pageHeight = 0
    internal var section = 0
        private set
    var isOriginal = false
        set(value) {
            field = value
            invalidate()
        }
    private val where = Matrix()
    private var zoom = 1f
    private var moveX = 0f
    private var moveY = 0f
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pale = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 90 }
    private val ink = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.BLACK }
    private val mark = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = SEA }
    private val paper = Paint().apply { color = Color.WHITE }

    init {
        contentDescription = "The parts of the page"
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val to = (zoom * detector.scaleFactor).coerceIn(1f, 6f)
            // The spot between the fingers stays there.
            moveX = detector.focusX - width / 2f - (detector.focusX - width / 2f - moveX) * to / zoom
            moveY = detector.focusY - height / 2f - (detector.focusY - height / 2f - moveY) * to / zoom
            zoom = to
            invalidate()
            return true
        }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent) = true.also { tap(e.x, e.y) }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            moveX -= distanceX
            moveY -= distanceY
            invalidate()
            return true
        }
    })

    /** Keeps the zoom, so that a parent sees what a changed setting did. */
    fun show(page: ReviewScreen.Found) {
        found = page
        faded = null
        pageWidth = page.page.width
        pageHeight = page.page.height
        touch(0)
    }

    /** Gives back the memory of the page at once, and keeps a small copy to look at. */
    fun fade() {
        val old = found ?: return
        val small = withMemory { Bitmap.createScaledBitmap(old.tinted, maxOf(1, pageWidth / 3), maxOf(1, pageHeight / 3), true) }
        clear()
        faded = small
    }

    fun clear() {
        touch(0)
        found?.let { listOf(it.tinted, it.original) }?.forEach(Bitmap::recycle)
        found = null
        faded = null
        invalidate()
    }

    /** Marks one section. 0 marks none. */
    internal fun touch(number: Int) {
        val page = found?.page
        touched?.recycle()
        touched = if (number == 0 || page == null) null else withMemory { alphaBitmap(ByteArray(page.sections.size) { if (page.sections[it] == number.toShort()) -1 else 0 }, page.width, page.height) }
        section = if (touched == null) 0 else number
        invalidate()
    }

    /** Both are only for looking, so without memory they are left out. */
    private fun withMemory(make: () -> Bitmap) = try {
        make()
    } catch (_: OutOfMemoryError) {
        null
    }

    internal fun zoomTo(to: Float) {
        zoom = to
        invalidate()
    }

    private fun tap(x: Float, y: Float) {
        val page = found?.page ?: return
        val back = Matrix().also(where::invert)
        val spot = floatArrayOf(x, y).also(back::mapPoints)
        val isOnPage = spot[0] >= 0 && spot[1] >= 0 && spot[0] < page.width && spot[1] < page.height
        val number = if (isOnPage) page.sectionAt(spot[0].toInt(), spot[1].toInt()) else 0
        touch(if (number == section) 0 else number)
    }

    override fun onDraw(canvas: Canvas) {
        val found = found
        if (found == null && faded == null) return
        val fit = fitted(pageWidth, pageHeight)
        val reachX = maxOf(0f, (fit.width() * zoom - width) / 2 + dp(24))
        val reachY = maxOf(0f, (fit.height() * zoom - height) / 2 + dp(24))
        moveX = if (zoom == 1f) 0f else moveX.coerceIn(-reachX, reachX)
        moveY = if (zoom == 1f) 0f else moveY.coerceIn(-reachY, reachY)
        where.setScale(fit.width() / pageWidth, fit.width() / pageWidth)
        where.postTranslate(fit.left, fit.top)
        where.postScale(zoom, zoom, width / 2f, height / 2f)
        where.postTranslate(moveX, moveY)
        canvas.concat(where)
        if (found == null) {
            faded?.let { canvas.drawBitmap(it, null, RectF(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat()), pale) }
        } else if (isOriginal) {
            canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), paper)
            canvas.drawBitmap(found.original, 0f, 0f, ink)
        } else {
            canvas.drawBitmap(found.tinted, 0f, 0f, smooth)
        }
        touched?.let { canvas.drawBitmap(it, 0f, 0f, mark) }
    }

    @SuppressLint("ClickableViewAccessibility") // Only for looking closer.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        if (!pinch.isInProgress) gestures.onTouchEvent(event)
        return true
    }
}

/** Every section in its own light color, with the lines on top. */
internal fun tinted(page: ColorablePage): Bitmap {
    // Going around the color wheel in these steps keeps neighbors apart, because their numbers are close.
    val colors = IntArray(page.sectionCount + 1) { Color.HSVToColor(floatArrayOf(it * 137.5f % 360, 0.3f + it % 3 * 0.12f, 1f)) }
    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
    val row = IntArray(page.width)
    for (y in 0 until page.height) {
        for (x in row.indices) {
            val color = colors[page.sectionAt(x, y)]
            val light = 255 - (page.lines[y * page.width + x].toInt() and 255)
            row[x] = Color.rgb(Color.red(color) * light / 255, Color.green(color) * light / 255, Color.blue(color) * light / 255)
        }
        bitmap.setPixels(row, 0, page.width, 0, y, page.width, 1)
    }
    return bitmap
}
