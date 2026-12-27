package com.ndepetris.coloring

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import com.ndepetris.coloring.core.PagePosition
import com.ndepetris.coloring.core.StickerPlace
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** What a finger on the page has hold of while the sticker tool is chosen. */
enum class Grip { NEW, STICKER, HANDLE }

/**
 * The outline of the loose sticker, and the handle beside one of its corners that resizes and turns it. Only the
 * screen ever has these. Positions are on the screen unless they say otherwise.
 */
class StickerHandle(private val density: Float) {
    /** Where the sticker was before the finger landed. */
    var before = StickerPlace(0f, 0f, StickerPlace.SMALLEST)
        private set

    /** Where and when the finger landed. */
    var x = 0f
        private set
    var y = 0f
        private set
    var time = 0L
        private set

    /** Until the finger moves. */
    var isTap = false

    private var grip = Grip.NEW

    /** From the finger to the middle of the sticker, while it moves. */
    private var offX = 0f
    private var offY = 0f

    /** Counted from the sticker's top left, to the right. Stays the same while a finger has the handle. */
    private var corner = 0

    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        strokeCap = Paint.Cap.ROUND
        color = INK
    }

    /** Decides what a finger that lands here gets. The sticker's touch area is a square at least as big as a fingertip. */
    fun grab(place: StickerPlace, x: Float, y: Float, time: Long, page: PagePosition, viewWidth: Int, viewHeight: Int): Grip {
        chooseCorner(place, page, viewWidth, viewHeight)
        before = place
        this.x = x
        this.y = y
        this.time = time
        isTap = true
        val fromX = x - middleX(place, page)
        val fromY = y - middleY(place, page)
        offX = -fromX
        offY = -fromY
        val turn = place.angle * PI.toFloat() / 180
        val half = max(place.width * page.scale / 2, TOUCH_DP * density)
        val isOn = abs(fromX * cos(turn) + fromY * sin(turn)) <= half && abs(fromY * cos(turn) - fromX * sin(turn)) <= half
        val (handleX, handleY) = spot(place, page, corner)
        val toHandle = hypot(x - handleX, y - handleY)
        grip = when {
            toHandle <= TOUCH_DP * density && (!isOn || toHandle < hypot(fromX, fromY)) -> Grip.HANDLE
            isOn -> Grip.STICKER
            else -> Grip.NEW
        }
        return grip
    }

    /** Where the sticker is once the finger that took hold of it is here. */
    fun drag(x: Float, y: Float, page: PagePosition, pageWidth: Int, pageHeight: Int): StickerPlace {
        if (grip == Grip.HANDLE) {
            return before.pulled(page.pageX(this.x), page.pageY(this.y), page.pageX(x), page.pageY(y), least = LEAST_DP * density / page.scale)
        }
        if (isTap) {
            if (hypot(x - this.x, y - this.y) < SLOP_DP * density) return before
            isTap = false
            // From here, so that nothing jumps.
            offX = middleX(before, page) - x
            offY = middleY(before, page) - y
        }
        return before.copy(
            x = page.pageX(x + offX).coerceIn(0f, pageWidth - 1f),
            y = page.pageY(y + offY).coerceIn(0f, pageHeight - 1f),
        )
    }

    fun draw(canvas: Canvas, place: StickerPlace, page: PagePosition, viewWidth: Int, viewHeight: Int, isHeld: Boolean) {
        if (!isHeld) chooseCorner(place, page, viewWidth, viewHeight)
        val half = place.width * page.scale / 2
        val x = middleX(place, page)
        val y = middleY(place, page)
        canvas.save()
        canvas.rotate(place.angle, x, y)
        for ((color, start) in listOf(Color.WHITE to 0f, INK to 6.5f * density)) { // Seen on light and dark art.
            outline.color = color
            outline.pathEffect = DashPathEffect(floatArrayOf(7 * density, 6 * density), start)
            canvas.drawRect(x - half, y - half, x + half, y + half, outline)
        }
        canvas.restore()
        val (handleX, handleY) = spot(place, page, corner)
        dot.color = INK
        canvas.drawCircle(handleX, handleY, (DOT_DP + 2) * density, dot)
        dot.color = SUN
        canvas.drawCircle(handleX, handleY, DOT_DP * density, dot)
        canvas.save()
        canvas.rotate(place.angle + 45 + 90 * corner, handleX, handleY) // Points at the middle and away from it.
        val long = 7 * density
        val tip = 3.5f * density
        canvas.drawLine(handleX - long, handleY, handleX + long, handleY, arrow)
        for (side in listOf(-1, 1)) for (end in listOf(-1, 1)) {
            canvas.drawLine(handleX + side * long, handleY, handleX + side * (long - tip), handleY + end * tip, arrow)
        }
        canvas.restore()
    }

    /** For the finger, the corner closest to the middle of what can be seen of the page is the easiest to reach. */
    private fun chooseCorner(place: StickerPlace, page: PagePosition, viewWidth: Int, viewHeight: Int) {
        corner = (0..3).minByOrNull {
            val (x, y) = spot(place, page, it)
            hypot(x - viewWidth / 2f, y - viewHeight / 2f)
        }!!
    }

    /** Outside a corner, and far enough from the middle that a small sticker can still be touched beside it. */
    private fun spot(place: StickerPlace, page: PagePosition, corner: Int): Pair<Float, Float> {
        val away = max(place.reach * page.scale + GAP_DP * density, 2 * TOUCH_DP * density)
        val direction = (place.angle + 225 + 90 * corner) * PI.toFloat() / 180
        return middleX(place, page) + away * cos(direction) to middleY(place, page) + away * sin(direction)
    }

    private fun middleX(place: StickerPlace, page: PagePosition) = page.left + place.x * page.scale
    private fun middleY(place: StickerPlace, page: PagePosition) = page.top + place.y * page.scale

    private companion object {
        /** Half of the smallest thing a child can hit easily. */
        const val TOUCH_DP = 24
        const val DOT_DP = 12
        const val GAP_DP = 14
        const val SLOP_DP = 8
        const val LEAST_DP = 10
    }
}
