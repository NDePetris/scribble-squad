package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RoundRectShape
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Every button of the coloring screen: a strip of patterns, stickers or stamps if the tool has them, a strip of colors,
 * which both scroll, then sizes and switches, and the squad at the edge of the screen, between the ways home and to hide
 * it all.
 */
@SuppressLint("ViewConstructor") // Only made in code.
class Tray(context: Context, private val page: ColoringView, private val settings: Settings, private val home: () -> Unit, private val hide: () -> Unit) : LinearLayout(context) {
    private val buttons = mutableListOf<TrayButton>()
    private val recent = mutableListOf<Int>()
    private val choices = Strip()
    private val colors = Strip()

    /** What was chosen among the stamps while stickers show, and the other way around. */
    private var otherSticker = Sticker.STAR
    /** On scratch art, only the ones that show what lies under the black, and stickers. */
    private val tools = if (page.kind.reveal != null) listOf(Tool.SCRATCH, Tool.ERASER, Tool.STICKER) else Tool.values().toList() - Tool.SCRATCH
    internal var mixer: Mixer? = null
        private set

    init {
        page.onPicked = { useNew(page.color) }
    }

    /** Upright beside the page in landscape, and lying below it in portrait. */
    fun arrange(upright: Boolean) {
        removeAllViews()
        buttons.clear()
        setBackgroundColor(PAPER)
        orientation = if (upright) HORIZONTAL else VERTICAL
        for (strip in listOf(choices, colors)) addView(strip.arrange(upright), if (upright) LayoutParams(WRAP, MATCH) else LayoutParams(MATCH, WRAP))
        addLine(settingLine(), upright, BUTTON_DP)
        addLine(toolLine(), upright, TOOL_DP)
        fillStrips()
        refresh()
    }

    /** A line of buttons that scrolls. It isn't there while it is empty. */
    private inner class Strip {
        private val line = LinearLayout(context)
        private var scroller: FrameLayout? = null
        val buttons = mutableListOf<TrayButton>()

        fun arrange(upright: Boolean): View {
            scroller?.removeView(line)
            line.orientation = if (upright) VERTICAL else HORIZONTAL
            return (if (upright) ScrollView(context) else HorizontalScrollView(context)).also {
                it.addView(line)
                scroller = it
            }
        }

        fun toStart() = scroller?.scrollTo(0, 0)

        fun fill(vararg groups: List<TrayButton>) {
            line.removeAllViews()
            buttons.clear()
            for (group in groups) {
                for ((i, button) in group.withIndex()) {
                    val space = LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP))
                    if (i == 0 && line.childCount > 0) if (line.orientation == VERTICAL) space.topMargin = dp(12) else space.leftMargin = dp(12)
                    line.addView(button, space)
                }
                buttons += group
            }
            scroller?.visibility = if (buttons.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** Call this after painting. It may have used a new color, or changed what can be undone. */
    fun painted(usedColor: Boolean) {
        if (usedColor && recent.firstOrNull() != page.color) useNew(page.color) else refresh()
    }

    /** Chooses a color and puts it first among the recent ones. */
    private fun useNew(color: Int) {
        page.color = color
        recent.remove(color)
        recent.add(0, color)
        if (recent.size > MOST_RECENT) recent.removeAt(MOST_RECENT)
        fillStrips()
        refresh()
    }

    private fun openMixer() {
        page.isPicking = false
        mixer = Mixer(context, page.color) { color ->
            settings.keepMixed(color)
            page.color = color
            fillStrips()
            refresh()
        }.apply { show() }
    }

    /** The screen is going away. */
    fun closeMixer() {
        mixer?.dismiss()
    }

    private fun toolLine() = listOf(button("Home", R.drawable.ic_home, action = home)) + tools.map { tool ->
        button(tool.label, art(tool), { page.tool == tool }) {
            page.tool = tool
            fillStrips()
            choices.toStart()
            colors.toStart()
        }
    } + button("Hide", R.drawable.ic_hide, action = hide)

    private fun art(tool: Tool) = when (tool) {
        Tool.PENCIL -> R.drawable.tool_pencil
        Tool.MARKER -> R.drawable.tool_marker
        Tool.BRUSH -> R.drawable.tool_brush
        Tool.PATTERN -> R.drawable.tool_pattern
        Tool.FILL -> R.drawable.tool_fill
        Tool.ERASER -> R.drawable.tool_eraser
        Tool.STICKER -> R.drawable.tool_sticker
        Tool.SCRATCH -> R.drawable.tool_pencil
    }

    private fun settingLine() = listOf("S", "M", "L", "XL").mapIndexed { size, name ->
        val dot = rounded(INK, dp(20)).apply { setSize(dp(6 + 5 * size), dp(6 + 5 * size)) }
        TrayButton(context, name, { page.size == size && page.tool != Tool.FILL }, { page.tool != Tool.FILL }, dot) {
            page.size = size
            refresh()
        }
    } + (if (page.kind.isOpen) emptyList() else lineSwitches()) +
        button("Undo", R.drawable.ic_undo, isOn = { page.canUndo }) { page.undo() } +
        button("Redo", R.drawable.ic_redo, isOn = { page.canRedo }) { page.redo() }

    /** Only for a sheet that has printed lines. */
    private fun lineSwitches() = listOf(
        button("Inside", R.drawable.ic_inside, { page.stayInside }) { page.stayInside = !page.stayInside },
        button("Lines", R.drawable.ic_lines, { page.linesOnTop }) { page.linesOnTop = !page.linesOnTop },
    )

    private fun button(name: String, art: Int, isChosen: () -> Boolean = { false }, isOn: () -> Boolean = { true }, action: () -> Unit) =
        TrayButton(context, name, isChosen, isOn, context.getDrawable(art)) {
            action()
            refresh()
        }

    private fun addLine(line: List<TrayButton>, upright: Boolean, thicknessDp: Int) {
        val group = LinearLayout(context).apply {
            orientation = if (upright) VERTICAL else HORIZONTAL
            isBaselineAligned = false // Or a two-line label pushes its button down.
        }
        val thickness = dp(thicknessDp)
        for (button in line) {
            group.addView(button, if (upright) LayoutParams(thickness, 0, 1f) else LayoutParams(0, thickness, 1f))
        }
        addView(group, if (upright) LayoutParams(WRAP, MATCH) else LayoutParams(MATCH, WRAP))
        buttons += line
    }

    /** Patterns or stickers, and then the mixer, the eyedropper, and mixed, recent and all colors. */
    private fun fillStrips() {
        if (page.kind.reveal != null) { // Its colors are already there, so stickers are the only choice.
            if (page.tool == Tool.STICKER) choices.fill(Sticker.values().filter { !it.isStamp }.map(::stickerButton)) else choices.fill()
            return colors.fill()
        }
        when (page.tool) {
            Tool.FILL -> if (page.kind.isOpen) choices.fill() else choices.fill(Pattern.values().map(::patternButton))
            Tool.PATTERN -> choices.fill((Pattern.values().toList() - Pattern.SOLID).map(::patternButton))
            Tool.STICKER -> choices.fill(
                listOf(kindButton("Stickers", Sticker.CAT), kindButton("Stamps", Sticker.STAR)),
                Sticker.values().filter { it.isStamp == page.sticker.isStamp }.map(::stickerButton),
            )
            else -> choices.fill()
        }
        colors.fill(
            listOf(button("Mix", R.drawable.ic_mix, action = ::openMixer), button("Pick", R.drawable.ic_pick, { page.isPicking }) { page.isPicking = !page.isPicking }),
            settings.mixedColors.map { color -> colorButton("My color", color) },
            recent.map { color -> colorButton("Recent color", color) },
            COLORS.map { (name, color) -> colorButton(name, color) },
        )
    }

    /** Shows only the stickers, or only the stamps. */
    private fun kindButton(name: String, example: Sticker): TrayButton {
        val art = BitmapDrawable(resources, example.small)
        if (example.isStamp) art.setTint(INK)
        return TrayButton(context, name, { page.sticker.isStamp == example.isStamp }, art = art) {
            if (page.sticker.isStamp != example.isStamp) {
                page.sticker = otherSticker.also { otherSticker = page.sticker }
                fillStrips()
                choices.toStart()
            }
        }
    }

    /** Stamps show the color that they would have. */
    private fun stickerButton(sticker: Sticker): TrayButton {
        val art = BitmapDrawable(resources, sticker.small)
        if (sticker.isStamp) art.setTint(page.color)
        return TrayButton(context, "", { page.sticker == sticker }, art = art) {
            page.sticker = sticker
            refresh()
        }.apply { contentDescription = sticker.label }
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
            if (choices.buttons.isNotEmpty()) fillStrips() // They show the color.
            refresh()
        }.apply { contentDescription = name }

    private fun Paint.setUp(color: Int, shader: Shader?) {
        this.color = color
        this.shader = shader
    }

    private fun refresh() = (buttons + choices.buttons + colors.buttons).forEach { it.refresh() }

    companion object {
        const val TOOL_DP = 72
        private const val BUTTON_DP = 52
        private const val MOST_RECENT = 6
    }
}

/** A button with a dark outline while it is chosen, also on yellow if it has [art]. It fades while it is off. */
@SuppressLint("ViewConstructor") // Only made in code.
class TrayButton(
    context: Context,
    name: String,
    private val isChosen: () -> Boolean = { false },
    private val isOn: () -> Boolean = { true },
    private val art: Drawable? = null,
    fill: (Paint) -> Unit = { it.color = Color.WHITE },
    action: () -> Unit,
) : TextView(context) {
    private val inset = (2 * resources.displayMetrics.density).toInt()
    private val corner = 10 * resources.displayMetrics.density
    private val outline = GradientDrawable().apply {
        cornerRadius = corner
        setStroke(3 * inset / 2, INK)
    }
    private val face = ShapeDrawable(RoundRectShape(FloatArray(8) { corner }, null, null)).apply { fill(paint) }

    init {
        text = name
        textSize = 10f
        gravity = Gravity.CENTER
        setTextColor(INK)
        background = InsetDrawable(face, inset)
        if (art != null) {
            contentDescription = name
            text = name
            setPadding(0, 2 * inset, 0, 2 * inset)
        }
        setOnClickListener { action() }
        refresh()
    }

    fun recolor(color: Int) {
        face.paint.color = color
        invalidate()
    }

    /** The label sits at the bottom, and the art takes the room above it. */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val art = art ?: return
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        val room = minOf(w - 4 * inset, h - 4 * inset - if (text.isEmpty()) 0 else lineHeight)
        val side = minOf(room, if (art.intrinsicWidth > ART_DP * resources.displayMetrics.density) room else art.intrinsicWidth)
        val left = (w - side) / 2
        val top = 2 * inset + (room - side) / 2
        art.setBounds(left, top, left + side, top + side)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        art?.draw(canvas)
    }

    /** Runs after every stroke, so it only touches what changed. */
    fun refresh() {
        val chosen = isChosen()
        if (chosen != isSelected) {
            isSelected = chosen
            foreground = if (chosen) InsetDrawable(outline, inset) else null
            if (art != null) {
                face.paint.color = if (chosen) PALE_SUN else Color.WHITE
                invalidate()
            }
        }
        val on = isOn()
        if (on != isEnabled) {
            isEnabled = on
            alpha = if (on) 1f else 0.35f
        }
    }

    private companion object {
        /** Smaller art, such as an icon or a dot, keeps its size. */
        const val ART_DP = 30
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
