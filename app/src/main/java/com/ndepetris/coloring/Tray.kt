package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space

/**
 * Every button of the coloring screen. A quiet [bar] has Home, Undo and the like. The [tools] are the squad, and one
 * shelf with what the chosen tool needs: everyday colors, which never change their place, the size, and the chosen
 * pattern or sticker. Everything else opens as a grid over the page, in [cover], so the page never changes its size.
 */
class Tray(private val context: Context, private val page: ColoringView, private val settings: Settings, private val home: () -> Unit, private val hide: () -> Unit) {
    private enum class Grid { COLORS, CHOICES, SIZES }

    val bar = LinearLayout(context).apply { setBackgroundColor(PAPER) }
    val tools = LinearLayout(context).apply { setBackgroundColor(PAPER) }

    /** Lies over the page while a grid is open. A touch beside the grid only closes it, and never paints. */
    @SuppressLint("ClickableViewAccessibility") // The buttons that open a grid also close it.
    val cover = FrameLayout(context).apply {
        visibility = View.GONE
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
            true
        }
    }
    private val shelf = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private var colors = View(context)
    private var isWide = false
    private var open: Grid? = null

    private val fixedItems = mutableListOf<TrayItem>()
    private val shelfItems = mutableListOf<TrayItem>()
    private val gridItems = mutableListOf<TrayItem>()

    /** What was chosen among the stamps while stickers show, and the other way around. */
    private var otherSticker = Sticker.STAR

    /** The pattern that Fill goes back to after a solid color. */
    private var lastFill = Pattern.STRIPES
    private val isScratch = page.kind.reveal != null

    /** On scratch art, only the ones that show what lies under the black, and stickers. */
    private val squad = if (isScratch) listOf(Tool.SCRATCH, Tool.ERASER, Tool.STICKER) else Tool.values().toList() - Tool.SCRATCH
    internal var mixer: Mixer? = null
        private set

    private val hasSizes get() = page.tool != Tool.FILL
    private val hasColors get() = !isScratch && page.tool != Tool.ERASER && !(page.tool == Tool.STICKER && !page.sticker.isStamp)
    private val hasChoices get() = page.tool == Tool.PATTERN || page.tool == Tool.STICKER || page.tool == Tool.FILL && !page.kind.isOpen

    init {
        page.onPicked = ::refresh
    }

    private fun dp(size: Int) = context.dp(size)
    private val widthDp get() = context.resources.configuration.screenWidthDp
    private val heightDp get() = context.resources.configuration.screenHeightDp

    /** The bar is at the left and the tools at the right if the screen [isWide]. Otherwise they are above and below the page. */
    fun arrange(isWide: Boolean) {
        this.isWide = isWide
        close()
        fixedItems.clear()
        fillBar()
        colors = everydayColors()
        tools.removeAllViews()
        shelf.removeAllViews()
        shelf.orientation = if (isWide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        shelf.setPadding(dp(if (isWide) 2 else 4), dp(1), dp(if (isWide) 2 else 4), dp(1))
        shelf.addView(colors, if (isWide) LinearLayout.LayoutParams(MATCH, 0, 1f) else LinearLayout.LayoutParams(0, MATCH, 1f))
        val line = LinearLayout(context).apply {
            setBackgroundColor(SHELF)
            orientation = if (isWide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        val isShort = isScratch && (isWide || widthDp >= ONE_ROW_DP) // Three tools leave room beside them.
        for (tool in squad) {
            val long = if (isShort) dp(88) else 0
            val share = if (isShort) 0f else 1f
            line.addView(toolButton(tool), if (isWide) LinearLayout.LayoutParams(MATCH, long, share) else LinearLayout.LayoutParams(long, MATCH, share))
        }
        if (isWide) {
            tools.orientation = LinearLayout.HORIZONTAL
            tools.addView(shelf, dp(if (isScratch) 64 else 108), MATCH)
            tools.addView(line, dp(84), MATCH)
        } else if (isShort) {
            tools.orientation = LinearLayout.HORIZONTAL
            tools.addView(line, WRAP, dp(SQUAD_DP))
            tools.addView(shelf, LinearLayout.LayoutParams(0, dp(SQUAD_DP), 1f))
        } else {
            tools.orientation = LinearLayout.VERTICAL
            tools.addView(shelf, MATCH, dp(SHELF_DP))
            tools.addView(line, MATCH, dp(SQUAD_DP))
        }
        fillShelf()
    }

    fun show(on: Boolean) {
        close()
        for (view in listOf(bar, tools)) view.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** All buttons have the same size, so that each one keeps its place on every kind of page. Hide is always the last. */
    private fun fillBar() {
        bar.removeAllViews()
        bar.orientation = if (isWide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        fun add(view: View, share: Int = 1) =
            bar.addView(view, if (isWide) LinearLayout.LayoutParams(MATCH, 0, share.toFloat()) else LinearLayout.LayoutParams(0, MATCH, share.toFloat()))
        add(barButton("Home", R.drawable.ic_home, action = home))
        if (page.kind.isOpen) {
            add(Space(context), 2)
        } else { // Only a sheet with printed lines needs these.
            add(barButton("Inside", R.drawable.ic_inside, isChosen = { page.stayInside }, look = ButtonLook.SWITCH) { page.stayInside = !page.stayInside })
            add(barButton("Lines", R.drawable.ic_lines, isChosen = { page.linesOnTop }, look = ButtonLook.SWITCH) { page.linesOnTop = !page.linesOnTop })
        }
        add(barButton("Undo", R.drawable.ic_undo, isOn = { page.canUndo }) { page.undo() })
        add(barButton("Redo", R.drawable.ic_redo, isOn = { page.canRedo }) { page.redo() })
        add(barButton("Hide", R.drawable.ic_hide, action = hide))
    }

    private fun barButton(name: String, icon: Int, isChosen: () -> Boolean = { false }, isOn: () -> Boolean = { true }, look: ButtonLook = ButtonLook.QUIET, action: () -> Unit) =
        TrayButton(context, name, isChosen, isOn, context.getDrawable(icon), look, isBeside = !isWide && widthDp >= ONE_ROW_DP) {
            action()
            refresh()
        }.also { fixedItems += it }

    private fun toolButton(tool: Tool) = TrayButton(context, tool.label, { page.tool == tool }, art = context.getDrawable(art(tool)), look = ButtonLook.SQUAD) {
        val hasGrid = tool == Tool.PATTERN || tool == Tool.STICKER
        val wasOpen = open == Grid.CHOICES && page.tool == tool
        page.tool = tool
        fillShelf()
        if (hasGrid && !wasOpen) open(Grid.CHOICES) else close()
    }.also { fixedItems += it }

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

    /** Made once, so that the colors stay where they are when the tool changes. They scroll only on a small screen. */
    private fun everydayColors(): View {
        val shown = COLORS.filter { (name) -> if (isWide) name !in LESS_COMMON else name in MOST_COMMON }.map { (name, color) -> colorButton(name, color).also { fixedItems += it } }
        if (!isWide) {
            return HorizontalScrollView(context).apply {
                isFillViewport = true
                isHorizontalScrollBarEnabled = false
                addView(evenRow(shown, 8), MATCH, MATCH)
            }
        }
        return ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                for (pair in shown.chunked(2)) addView(evenRow(pair, 2), LinearLayout.LayoutParams(MATCH, 0, 1f))
            }, MATCH, MATCH)
        }
    }

    /** What the chosen tool needs, and nothing else. */
    private fun fillShelf() {
        shelf.removeViews(1, shelf.childCount - 1) // All but the colors.
        shelfItems.clear()
        colors.visibility = if (hasColors) View.VISIBLE else View.GONE
        val isOneRow = isScratch && !isWide && widthDp >= ONE_ROW_DP
        when {
            hasColors && isWide -> {
                if (hasSizes && hasChoices) {
                    shelf.addView(evenRow(listOf(colorOpener(), choiceOpener()), 2), MATCH, dp(56))
                } else {
                    shelf.addView(colorOpener(), MATCH, dp(56))
                }
                when { // This room stays, or the colors would move.
                    hasSizes -> shelf.addView(sizeOpener(), MATCH, dp(56))
                    hasChoices -> shelf.addView(evenRow(listOf(solidButton(), fillPatternButton()), 2), MATCH, dp(56))
                    else -> shelf.addView(Space(context), MATCH, dp(56))
                }
            }
            hasColors -> {
                val openers = LinearLayout(context) // Always as wide, or the colors would move.
                openers.addView(colorOpener(), dp(60), MATCH)
                if (hasSizes) openers.addView(sizeOpener(), if (hasChoices) dp(56) else MATCH, MATCH)
                if (hasSizes && hasChoices) openers.addView(choiceOpener(), MATCH, MATCH)
                if (!hasSizes && hasChoices) openers.addView(evenRow(listOf(solidButton(), fillPatternButton()), 2), MATCH, MATCH)
                shelf.addView(openers, dp(OPENERS_DP), MATCH)
            }
            isWide -> {
                if (hasChoices) shelf.addView(choiceOpener(), MATCH, dp(64))
                if (hasChoices && !isScratch) {
                    for (pair in sizeButtons().chunked(2)) shelf.addView(evenRow(pair, 2), MATCH, dp(48))
                    val rows = ((heightDp - 64 - 96 - 4) / 50).coerceIn(0, HANDY_STICKERS.size / 2)
                    for (pair in HANDY_STICKERS.take(2 * rows).chunked(2)) shelf.addView(evenRow(pair.map { stickerButton(it, shelfItems) }, 2), MATCH, dp(50))
                } else {
                    for (button in sizeButtons()) shelf.addView(button, MATCH, dp(72))
                }
                shelf.addView(Space(context), LinearLayout.LayoutParams(MATCH, 0, 1f))
            }
            else -> {
                if (hasChoices) shelf.addView(choiceOpener(), dp(72), MATCH)
                if (hasChoices && !isOneRow) {
                    val room = widthDp - 8 - 72 - 4 * 48
                    for (sticker in HANDY_STICKERS.take((room / 48).coerceIn(0, 5))) shelf.addView(stickerButton(sticker, shelfItems), LinearLayout.LayoutParams(0, MATCH, 1f))
                }
                val share = if (hasChoices && !isOneRow) 0f else 1f
                for (button in sizeButtons()) shelf.addView(button, LinearLayout.LayoutParams(if (share == 0f) dp(48) else 0, if (isOneRow) dp(68) else MATCH, share))
            }
        }
        refresh()
    }

    private fun colorOpener() = opener("Colors", "More colors", Grid.COLORS, { page.color to page.isPicking }, LiveArt(dp(64), dp(64)) { canvas, room ->
        if (page.isPicking) {
            context.getDrawable(R.drawable.ic_pick)!!.apply { bounds = room }.draw(canvas)
        } else {
            canvas.drawPaintDrop(room.exactCenterX(), room.exactCenterY(), room.width() / 2f, page.color, Paint(Paint.ANTI_ALIAS_FLAG), context.resources.displayMetrics.density)
        }
    })

    /** Shows only the chosen size. All four would look like four buttons. */
    private fun sizeOpener() = opener("Size", "Choose a size", Grid.SIZES, { page.size }, LiveArt(dp(26), dp(26)) { canvas, room ->
        canvas.drawDot(room.exactCenterX(), room.exactCenterY(), dotDp(page.size) / 52f * room.height(), INK, Paint(Paint.ANTI_ALIAS_FLAG))
    })

    /** How wide the dot of a size is. */
    private fun dotDp(size: Int) = 6 + 5 * size

    /** Shows the chosen pattern or sticker. */
    private fun choiceOpener(): TrayButton {
        val isSticker = page.tool == Tool.STICKER
        val label = if (!isSticker) "Pattern" else if (page.sticker.isStamp) "Stamps" else "Stickers"
        val shows = { listOf(page.sticker, page.fillPattern, page.brushPattern, page.color) }
        val name = if (isSticker) "Choose a sticker" else "Choose a pattern"
        return opener(label, name, Grid.CHOICES, shows, LiveArt(dp(if (isSticker) 64 else 76), dp(64)) { canvas, room ->
            if (isSticker) stickerArt(page.sticker).apply { bounds = room }.draw(canvas) else patternArt { chosenPattern }.apply { bounds = room }.draw(canvas)
        })
    }

    /** Fill has two buttons side by side, so that a child sees both ways to fill and which one is on. */
    private fun solidButton() = TrayButton(context, "Solid", { page.fillPattern == Pattern.SOLID }, art = patternArt { Pattern.SOLID }, look = ButtonLook.BOX, shows = { page.color }) {
        page.fillPattern = Pattern.SOLID
        close()
    }.also { shelfItems += it }

    /** The first tap goes back to the last pattern and shows the others. */
    private fun fillPatternButton() = TrayButton(
        context, "Pattern", { page.fillPattern != Pattern.SOLID }, art = patternArt { lastFill }, look = ButtonLook.OPENER, shows = { page.color to lastFill },
    ) {
        val wasOpen = open == Grid.CHOICES
        page.fillPattern = lastFill
        if (wasOpen) close() else open(Grid.CHOICES)
    }.also {
        it.contentDescription = "Choose a pattern"
        shelfItems += it
    }

    private val chosenPattern get() = if (page.tool == Tool.FILL) page.fillPattern else page.brushPattern

    private fun opener(label: String, name: String, grid: Grid, shows: () -> Any, art: Drawable) =
        TrayButton(context, label, { open == grid || grid == Grid.COLORS && page.isPicking }, art = art, look = ButtonLook.OPENER, shows = shows) {
            page.isPicking = false
            if (open == grid) close() else open(grid)
        }.also {
            it.contentDescription = name
            shelfItems += it
        }

    /** For the Back button. False if no grid was open and no color was being picked. */
    fun closeOpen(): Boolean {
        if (open == null && !page.isPicking) return false
        page.stopPicking()
        close()
        return true
    }

    private fun close() {
        open = null
        cover.removeAllViews()
        cover.visibility = View.GONE
        gridItems.clear()
        refresh()
    }

    private fun open(grid: Grid) {
        close()
        open = grid
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val widthDp = when (grid) {
            Grid.COLORS -> content.addColors()
            Grid.CHOICES -> if (page.tool == Tool.STICKER) content.addStickers() else content.addPatterns()
            Grid.SIZES -> 300.also { content.addView(evenRow(sizeButtons(gridItems), 4), MATCH, dp(56)) }
        }
        val panel = ScrollView(context).apply { // It scrolls only on a small screen.
            background = rounded(PAPER, dp(24)).apply { setStroke(dp(2), SHELF_EDGE) }
            elevation = dp(8).toFloat()
            isClickable = true // Touches between the buttons must not close it.
            addView(content)
        }
        val isSmall = isWide || grid == Grid.SIZES
        val edge = if (isWide && grid != Grid.SIZES) Gravity.TOP else Gravity.BOTTOM
        cover.addView(panel, FrameLayout.LayoutParams(if (isSmall) dp(widthDp) else MATCH, WRAP, edge or Gravity.END).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        cover.visibility = View.VISIBLE
        refresh()
    }

    /** All colors, the mixed ones, and two ways to get new ones. Says how wide it is in landscape, as the others do. */
    private fun LinearLayout.addColors(): Int {
        val perRow = if (isWide || widthDp < ONE_ROW_DP) 6 else 8
        fun add(colors: List<Pair<String, Int>>) = addGrid(colors.map { (name, color) -> colorButton(name, color).also { gridItems += it } }, perRow, 54)
        add(COLORS)
        val mixed = settings.mixedColors
        if (mixed.isNotEmpty()) {
            addView(context.words("My Colors", 15f).apply { setPadding(dp(8), dp(8), 0, dp(2)) })
            add(mixed.map { "My color" to it })
        }
        addView(context.row(
            context.button("Mix", R.drawable.ic_mix, action = ::openMixer),
            Space(context).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) },
            context.button("Pick", R.drawable.ic_pick) {
                page.isPicking = true
                close()
            },
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
        return 360
    }

    private fun LinearLayout.addPatterns(): Int {
        val patterns = Pattern.values().toList() - Pattern.SOLID
        addGrid(patterns.map(::patternButton), if (isWide || widthDp < ONE_ROW_DP) 4 else 6, 86)
        return 390
    }

    private fun LinearLayout.addStickers(): Int {
        val isStamp = page.sticker.isStamp
        if (!isScratch) {
            addView(context.row(kindButton("Stickers", Sticker.CAT), kindButton("Stamps", Sticker.STAR)).apply { setPadding(0, 0, 0, dp(6)) })
        }
        val perRow = when {
            isStamp -> if (isWide || widthDp < ONE_ROW_DP) 4 else 6
            isWide -> 6
            else -> if (widthDp < ONE_ROW_DP) 5 else 8
        }
        addGrid(Sticker.values().filter { it.isStamp == isStamp }.map { stickerButton(it, gridItems) }, perRow, if (isStamp) 84 else 72)
        return if (isStamp) 390 else 460
    }

    /** Shows only the stickers, or only the stamps. */
    private fun kindButton(name: String, example: Sticker) = context.button(name, R.drawable.tool_sticker, if (page.sticker.isStamp == example.isStamp) SUN else Color.WHITE) {
        if (page.sticker.isStamp != example.isStamp) {
            page.sticker = otherSticker.also { otherSticker = page.sticker }
            fillShelf()
            open(Grid.CHOICES)
        }
    }.apply {
        val art = stickerArt(example, INK).apply { setBounds(0, 0, dp(30), dp(30)) }
        setCompoundDrawablesRelative(art, null, null, null)
        isSelected = page.sticker.isStamp == example.isStamp
        layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(3), 0, dp(3), 0) }
        minHeight = 0
    }

    private fun LinearLayout.addGrid(items: List<View>, perRow: Int, heightDp: Int) {
        for (line in items.chunked(perRow)) addView(evenRow(line, perRow), MATCH, dp(heightDp))
    }

    /** Leaves room for the ones that are missing. */
    private fun evenRow(items: List<View>, count: Int) = LinearLayout(context).apply {
        isBaselineAligned = false
        for (item in items) addView(item, LinearLayout.LayoutParams(0, MATCH, 1f))
        if (items.size < count) addView(Space(context), LinearLayout.LayoutParams(0, MATCH, (count - items.size).toFloat()))
    }

    private fun openMixer() {
        page.isPicking = false
        close()
        mixer = Mixer(context, page.color) { color ->
            settings.keepMixed(color)
            page.color = color
            refresh()
        }.apply { show() }
    }

    /** The screen is going away. */
    fun closeMixer() {
        mixer?.dismiss()
    }

    private fun sizeButtons(items: MutableList<TrayItem> = shelfItems) = listOf("S", "M", "L", "XL").mapIndexed { size, name ->
        val dot = rounded(INK, dp(20)).apply { setSize(dp(dotDp(size)), dp(dotDp(size))) }
        TrayButton(context, name, { page.size == size }, art = dot, look = ButtonLook.SIZE) {
            page.size = size
            close()
        }.also { items += it }
    }

    /** Stamps show the color that they would have. */
    private fun stickerArt(sticker: Sticker, color: Int = page.color) =
        BitmapDrawable(context.resources, sticker.small).apply { if (sticker.isStamp) setTint(color) }

    private fun stickerButton(sticker: Sticker, items: MutableList<TrayItem>) = TrayButton(context, "", { page.sticker == sticker }, art = stickerArt(sticker)) {
        page.sticker = sticker
        close()
    }.also {
        it.contentDescription = sticker.label
        items += it
    }

    private fun patternArt(shown: () -> Pattern) = LiveArt(dp(76), dp(56)) { canvas, room ->
        val pattern = shown()
        // Shrunk, so that the button shows the whole pattern.
        val shrink = Matrix().apply { setScale(room.width() / 220f, room.width() / 220f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = page.color
            shader = pattern.shader(page.color)?.apply { setLocalMatrix(shrink) }
        }
        canvas.drawRoundRect(RectF(room), dp(8).toFloat(), dp(8).toFloat(), paint)
    }

    private fun patternButton(pattern: Pattern) = TrayButton(context, pattern.label, { pattern == chosenPattern }, art = patternArt { pattern }, shows = { page.color }) {
        if (page.tool == Tool.FILL) {
            page.fillPattern = pattern
            lastFill = pattern
        } else {
            page.brushPattern = pattern
        }
        close()
    }.also { gridItems += it }

    private fun colorButton(name: String, color: Int) = ColorButton(context, name, color, { page.color == color }) {
        page.color = color
        page.isPicking = false
        if (open == Grid.CHOICES) open(Grid.CHOICES) else close() // Patterns and stamps stay, in the new color.
    }

    /** Call this after painting too, as that changes what can be undone. */
    fun refresh() = (fixedItems + shelfItems + gridItems).forEach { it.refresh() }

    private companion object {
        const val SHELF_DP = 54
        const val SQUAD_DP = 84

        /** What the colors leave for the buttons that open a grid. */
        const val OPENERS_DP = 184

        /** From here on, everything fits side by side. Phones are narrower. */
        const val ONE_ROW_DP = 560
        val MOST_COMMON = setOf("Red", "Orange", "Yellow", "Green", "Blue", "Purple", "Hot pink", "Black")

        /** These are only in the grid. */
        val LESS_COMMON = setOf("Lavender", "Gray", "Skin 1", "Skin 2", "Skin 3", "Skin 4", "Skin 5", "Skin 6")
        val HANDY_STICKERS = listOf(
            Sticker.CAT, Sticker.PUPPY, Sticker.BUNNY, Sticker.BUTTERFLY, Sticker.BEE, Sticker.CUPCAKE,
            Sticker.SUN, Sticker.ROCKET, Sticker.FISH, Sticker.TURTLE, Sticker.ICE_CREAM, Sticker.RAINBOW,
        )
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
