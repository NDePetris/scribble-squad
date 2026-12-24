package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Every button of the coloring screen: tools, then sizes and switches, then a strip of patterns and colors
 * that scrolls. The buttons are plain stand-ins until the squad characters arrive in step 5.
 */
@SuppressLint("ViewConstructor") // Only made in code.
class Tray(context: Context, private val page: ColoringView, private val openTabletCheck: () -> Unit) : LinearLayout(context) {
    private val buttons = mutableListOf<TrayButton>()
    private val recent = mutableListOf<Int>()
    private val strip = LinearLayout(context)
    private val stripButtons = mutableListOf<TrayButton>()

    /** Upright beside the page in landscape, and lying below it in portrait. */
    fun arrange(upright: Boolean) {
        removeAllViews()
        buttons.clear()
        setBackgroundColor(Color.rgb(226, 226, 232))
        orientation = if (upright) HORIZONTAL else VERTICAL
        addLine(toolLine(), upright)
        addLine(settingLine(), upright)

        (strip.parent as ViewGroup?)?.removeView(strip)
        strip.orientation = if (upright) VERTICAL else HORIZONTAL
        val scroller: FrameLayout = if (upright) ScrollView(context) else HorizontalScrollView(context)
        scroller.addView(strip)
        addView(scroller, if (upright) LayoutParams(WRAP, MATCH) else LayoutParams(MATCH, WRAP))
        fillStrip()
        refresh()
    }

    /** Call this after painting. It may have used a new color, or changed what can be undone. */
    fun painted(usedColor: Boolean) {
        if (usedColor && recent.firstOrNull() != page.color) {
            recent.remove(page.color)
            recent.add(0, page.color)
            if (recent.size > MOST_RECENT) recent.removeAt(MOST_RECENT)
            fillStrip()
        }
        refresh()
    }

    private fun toolLine() = Tool.values().map { tool ->
        button(tool.label, { page.tool == tool }) {
            page.tool = tool
            fillStrip()
            (strip.parent as FrameLayout).scrollTo(0, 0)
        }
    } + button("Undo", isOn = { page.canUndo }) { page.undo() } + button("Redo", isOn = { page.canRedo }) { page.redo() }

    private fun settingLine() = listOf("S", "M", "L", "XL").mapIndexed { size, name ->
        button(name, { page.size == size && page.tool != Tool.FILL }, { page.tool != Tool.FILL }) { page.size = size }
    } + button("Stay inside", { page.stayInside }) { page.stayInside = !page.stayInside } +
        button("Lines on top", { page.linesOnTop }) { page.linesOnTop = !page.linesOnTop } +
        button("Tablet check", action = openTabletCheck)

    private fun button(name: String, isChosen: () -> Boolean = { false }, isOn: () -> Boolean = { true }, action: () -> Unit) =
        TrayButton(context, name, isChosen, isOn) {
            action()
            refresh()
        }

    private fun addLine(line: List<TrayButton>, upright: Boolean) {
        val group = LinearLayout(context).apply {
            orientation = if (upright) VERTICAL else HORIZONTAL
            isBaselineAligned = false // Or a two-line label pushes its button down.
        }
        val thickness = dp(BUTTON_DP)
        for (button in line) {
            group.addView(button, if (upright) LayoutParams(thickness, 0, 1f) else LayoutParams(0, thickness, 1f))
        }
        addView(group, if (upright) LayoutParams(WRAP, MATCH) else LayoutParams(MATCH, WRAP))
        buttons += line
    }

    /** Patterns if the tool has them, then recent colors, then all colors. */
    private fun fillStrip() {
        strip.removeAllViews()
        stripButtons.clear()
        val patterns = when (page.tool) {
            Tool.FILL -> Pattern.values().toList()
            Tool.PATTERN -> Pattern.values().toList() - Pattern.SOLID
            else -> emptyList()
        }
        addToStrip(patterns.map(::patternButton))
        addToStrip(recent.map { color -> colorButton("Recent color", color) })
        addToStrip(COLORS.map { (name, color) -> colorButton(name, color) })
    }

    private fun addToStrip(group: List<TrayButton>) {
        val gap = dp(12)
        for ((i, button) in group.withIndex()) {
            val space = LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP))
            if (i == 0 && strip.childCount > 0) if (strip.orientation == VERTICAL) space.topMargin = gap else space.leftMargin = gap
            strip.addView(button, space)
        }
        stripButtons += group
    }

    private fun patternButton(pattern: Pattern): TrayButton {
        val filling = page.tool == Tool.FILL
        return TrayButton(
            context, "", { pattern == if (filling) page.fillPattern else page.brushPattern },
            fill = { paint ->
                // Shrunk, so that the button shows the whole pattern.
                val shrink = Matrix().apply { setScale(dp(BUTTON_DP) / 180f, dp(BUTTON_DP) / 180f) }
                paint.setUp(page.color, pattern.shader(page.color)?.apply { setLocalMatrix(shrink) })
            },
        ) {
            if (filling) page.fillPattern = pattern else page.brushPattern = pattern
            refresh()
        }.apply { contentDescription = pattern.label }
    }

    private fun colorButton(name: String, color: Int) =
        TrayButton(context, "", { page.color == color }, fill = { it.setUp(color, null) }) {
            page.color = color
            if (page.tool == Tool.FILL || page.tool == Tool.PATTERN) fillStrip() // The patterns show the color.
            refresh()
        }.apply { contentDescription = name }

    private fun Paint.setUp(color: Int, shader: Shader?) {
        this.color = color
        this.shader = shader
    }

    private fun refresh() = (buttons + stripButtons).forEach { it.refresh() }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private companion object {
        const val MATCH = LayoutParams.MATCH_PARENT
        const val WRAP = LayoutParams.WRAP_CONTENT
        const val BUTTON_DP = 48
        const val MOST_RECENT = 6
    }
}

/** A plain labeled button with a dark outline while it is chosen, and a faded label while it is off. */
@SuppressLint("ViewConstructor") // Only made in code.
class TrayButton(
    context: Context,
    name: String,
    private val isChosen: () -> Boolean = { false },
    private val isOn: () -> Boolean = { true },
    fill: (Paint) -> Unit = { it.color = Color.WHITE },
    action: () -> Unit,
) : TextView(context) {
    private val inset = (2 * resources.displayMetrics.density).toInt()
    private val corner = 10 * resources.displayMetrics.density
    private val outline = GradientDrawable().apply {
        cornerRadius = corner
        setStroke(2 * inset, Color.rgb(58, 46, 140))
    }

    init {
        text = name
        textSize = 10f
        gravity = Gravity.CENTER
        setTextColor(Color.BLACK)
        background = InsetDrawable(ShapeDrawable(RoundRectShape(FloatArray(8) { corner }, null, null)).apply { fill(paint) }, inset)
        setOnClickListener { action() }
        refresh()
    }

    /** Runs after every stroke, so it only touches what changed. */
    fun refresh() {
        val chosen = isChosen()
        if (chosen != isSelected) {
            isSelected = chosen
            foreground = if (chosen) InsetDrawable(outline, inset) else null
        }
        val on = isOn()
        if (on != isEnabled) {
            isEnabled = on
            setTextColor(if (on) Color.BLACK else Color.LTGRAY)
        }
    }
}

/** The last six are skin tones. */
val COLORS = listOf(
    "Red" to Color.rgb(226, 48, 52),
    "Orange" to Color.rgb(247, 140, 30),
    "Yellow" to Color.rgb(255, 214, 46),
    "Lime" to Color.rgb(168, 214, 60),
    "Green" to Color.rgb(58, 170, 76),
    "Dark green" to Color.rgb(24, 104, 62),
    "Teal" to Color.rgb(32, 168, 164),
    "Sky blue" to Color.rgb(120, 200, 246),
    "Blue" to Color.rgb(38, 122, 222),
    "Navy" to Color.rgb(32, 52, 120),
    "Purple" to Color.rgb(134, 72, 190),
    "Lavender" to Color.rgb(196, 170, 236),
    "Pink" to Color.rgb(255, 170, 200),
    "Hot pink" to Color.rgb(236, 64, 148),
    "Brown" to Color.rgb(132, 84, 48),
    "Gray" to Color.rgb(150, 152, 160),
    "White" to Color.WHITE,
    "Black" to Color.rgb(30, 30, 34),
    "Skin 1" to Color.rgb(255, 224, 200),
    "Skin 2" to Color.rgb(244, 198, 160),
    "Skin 3" to Color.rgb(224, 168, 122),
    "Skin 4" to Color.rgb(190, 130, 84),
    "Skin 5" to Color.rgb(142, 90, 56),
    "Skin 6" to Color.rgb(90, 56, 38),
)
