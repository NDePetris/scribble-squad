package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.view.Gravity
import android.view.View
import android.widget.TextView

/** Something in the tray that shows whether it is chosen. */
interface TrayItem {
    /** Runs after every stroke, so it only touches what changed. */
    fun refresh()
}

/** How a [TrayButton] looks. The [edge] and [face] change while it is chosen. */
class ButtonLook(val face: Int, val chosenFace: Int, val edge: Int, val chosenEdge: Int, val label: Float) {
    companion object {
        val CHOICE = ButtonLook(Color.WHITE, PALE_SUN, Color.TRANSPARENT, INK, 12f)

        /** Opens a grid, so it always has an edge, and an arrow that points to where the grid appears. */
        val OPENER = ButtonLook(Color.WHITE, PALE_SUN, SHELF_EDGE, INK, 12f)

        /** Stands beside an [OPENER], and opens nothing. */
        val BOX = ButtonLook(Color.WHITE, PALE_SUN, SHELF_EDGE, INK, 12f)

        /** Lies on the shelf without a box, so that the characters stand out. */
        val SQUAD = ButtonLook(Color.TRANSPARENT, Color.WHITE, Color.TRANSPARENT, INK, 13f)
        val SIZE = ButtonLook(Color.TRANSPARENT, PALE_SUN, Color.TRANSPARENT, INK, 12f)

        /** Quieter than the rest: Home, Undo and the like. */
        val QUIET = ButtonLook(Color.TRANSPARENT, Color.TRANSPARENT, Color.TRANSPARENT, Color.TRANSPARENT, 12f)
        val SWITCH = ButtonLook(Color.TRANSPARENT, PALE_SUN, SHELF_EDGE, SUN, 12f)
    }
}

/**
 * A button with [art] above its name, or beside it if [isBeside]. It fades while it is off. If its art changes, [shows]
 * says what it depends on.
 */
@SuppressLint("ViewConstructor") // Only made in code.
class TrayButton(
    context: Context,
    name: String,
    private val isChosen: () -> Boolean = { false },
    private val isOn: () -> Boolean = { true },
    private val art: Drawable? = null,
    private val look: ButtonLook = ButtonLook.CHOICE,
    private val isBeside: Boolean = false,
    private val shows: () -> Any? = { null },
    fill: Int = look.face,
    action: () -> Unit,
) : TextView(context), TrayItem {
    private val inset = (2 * resources.displayMetrics.density).toInt()

    /** A switch in the bar looks slim, but takes touches at its full height. */
    private val insetTall = if (isBeside) 3 * inset else inset
    private val corner = (if (isBeside) 18 else 12) * resources.displayMetrics.density
    private val face = ShapeDrawable(RoundRectShape(FloatArray(8) { corner }, null, null)).apply { paint.color = fill }
    private var shown: Any? = null

    init {
        text = name
        textSize = if (isBeside) 14f else look.label
        typeface = MEDIUM
        gravity = Gravity.CENTER
        maxLines = 1
        includeFontPadding = false
        setTextColor(INK)
        background = InsetDrawable(face, inset, insetTall, inset, insetTall)
        foreground = edge(look.edge)
        if (art != null) contentDescription = name
        setOnClickListener { action() }
        refresh()
    }

    private fun edge(color: Int) = if (color == Color.TRANSPARENT) null else {
        InsetDrawable(GradientDrawable().apply { cornerRadius = corner; setStroke(3 * inset / 2, color) }, inset, insetTall, inset, insetTall)
    }

    fun recolor(color: Int) {
        face.paint.color = color
        invalidate()
    }

    /** The label sits at the bottom, and the art takes the room above it. Beside each other, both sit in the middle. */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val art = art ?: return
        val isIcon = art.intrinsicWidth <= ICON_DP * resources.displayMetrics.density
        if (isBeside) {
            val gap = 3 * inset
            setPadding(art.intrinsicWidth + gap, 0, 0, 0)
            val left = (w - art.intrinsicWidth - gap - paint.measureText(text.toString()).toInt()) / 2
            val top = (h - art.intrinsicHeight) / 2
            art.setBounds(left, top, left + art.intrinsicWidth, top + art.intrinsicHeight)
            return
        }
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        setPadding(0, 0, 0, 5 * inset / 2)
        val arrow = if (look == ButtonLook.OPENER) dp(ARROW_DP) else 0
        val roomWide = w - 5 * inset - arrow
        val roomHigh = h - 5 * inset - if (text.isEmpty()) 0 else lineHeight
        val fit = minOf(roomWide.toFloat() / art.intrinsicWidth, roomHigh.toFloat() / art.intrinsicHeight).let { if (isIcon) minOf(it, 1f) else it }
        val wide = (art.intrinsicWidth * fit).toInt()
        val high = (art.intrinsicHeight * fit).toInt()
        val left = (w - wide - arrow) / 2
        val top = 5 * inset / 2 + (roomHigh - high) / 2
        art.setBounds(left, top, left + wide, top + high)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val art = art ?: return
        art.draw(canvas)
        if (look == ButtonLook.OPENER) canvas.drawArrow(art.bounds.right + dp(ARROW_DP) * 0.5f, art.bounds.exactCenterY())
    }

    /** Grids open above the tools in portrait, and to the left of them in landscape. */
    private fun Canvas.drawArrow(x: Float, y: Float) {
        val unit = resources.displayMetrics.density
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            style = Paint.Style.STROKE
            strokeWidth = 2 * unit
            strokeCap = Paint.Cap.ROUND
        }
        save()
        translate(x, y)
        if (context.isWide) rotate(-90f)
        drawLine(-4 * unit, 2 * unit, 0f, -2 * unit, line)
        drawLine(0f, -2 * unit, 4 * unit, 2 * unit, line)
        restore()
    }

    override fun refresh() {
        val chosen = isChosen()
        if (chosen != isSelected) {
            isSelected = chosen
            foreground = edge(if (chosen) look.chosenEdge else look.edge)
            if (look == ButtonLook.SQUAD) typeface = if (chosen) HEAVY else MEDIUM
            if (art != null) recolor(if (chosen) look.chosenFace else look.face)
        }
        val on = isOn()
        if (on != isEnabled) {
            isEnabled = on
            alpha = if (on) 1f else 0.35f
        }
        val now = shows()
        if (now != shown) {
            shown = now
            invalidate()
        }
    }

    private companion object {
        /** Smaller art, such as an icon or a dot, keeps its size. */
        const val ICON_DP = 30

        /** The room for the arrow beside the art. */
        const val ARROW_DP = 12
    }
}

/** A round drop of paint, with a ring while it is chosen. */
@SuppressLint("ViewConstructor") // Only made in code.
class ColorButton(context: Context, name: String, private val color: Int, private val isChosen: () -> Boolean, action: () -> Unit) : View(context), TrayItem {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = name
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        setOnClickListener { action() }
        refresh()
    }

    override fun onDraw(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        if (isSelected) {
            canvas.drawDot(width / 2f, height / 2f, 23 * dp, INK, paint)
            canvas.drawDot(width / 2f, height / 2f, 20 * dp, Color.WHITE, paint)
        }
        canvas.drawPaintDrop(width / 2f, height / 2f, (if (isSelected) 17.5f else 21f) * dp, color, paint, dp)
    }

    override fun refresh() {
        val chosen = isChosen()
        if (chosen == isSelected) return
        isSelected = chosen
        invalidate()
    }
}

fun Canvas.drawDot(x: Float, y: Float, radius: Float, color: Int, paint: Paint) {
    paint.style = Paint.Style.FILL
    paint.color = color
    drawCircle(x, y, radius, paint)
}

/** With a thin edge, so that white shows on paper. */
fun Canvas.drawPaintDrop(x: Float, y: Float, radius: Float, color: Int, paint: Paint, dp: Float) {
    drawDot(x, y, radius, color, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.5f * dp
    paint.color = INK and 0x40FFFFFF
    drawCircle(x, y, radius - 0.75f * dp, paint)
}

/** Art that is drawn from whatever is chosen at that moment. */
class LiveArt(private val width: Int, private val height: Int, private val paintIt: (Canvas, Rect) -> Unit) : Drawable() {
    override fun getIntrinsicWidth() = width
    override fun getIntrinsicHeight() = height
    override fun draw(canvas: Canvas) = paintIt(canvas, bounds)
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Android still asks for it.")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
