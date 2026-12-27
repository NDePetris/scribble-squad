package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Outline
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ndepetris.coloring.core.PictureStore

/** The picture worked on last, then the Art Studio and the packs, then other recent pictures. */
class HomeScreen(main: MainActivity) : Screen(main) {
    private val content = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(8), dp(18), dp(24))
    }
    override val view = ScrollView(main).apply { addView(content) }
    private val header = header() // Stays, so that holding the gear works while the rest is built anew.
    private var pictures = emptyList<PictureStore.Entry>()
    private var shownPacks: List<Pack>? = null

    override fun refresh() {
        if (shownPacks != null && shownPacks != main.visiblePacks) build() // A parent just hid a pack, so it goes at once.
        main.load({ main.store.pictures() }) { found ->
            pictures = found.filter { it.info.sheet.id in main.pages }
            build()
        }
    }

    override fun turn() = build()

    private fun build() = content.run {
        if (childCount == 0) addView(header) else removeViews(1, childCount - 1)
        shownPacks = main.visiblePacks
        val latest = pictures.firstOrNull()
        if (latest == null) addView(welcome()) else addView(keepColoring(latest))
        if (latest == null || !fitsBeside) addView(newThings(screenWidthDp - 36))
        if (pictures.size > 1) {
            addTitle("Saved pictures")
            addView(shelf(pictures.drop(1).take(MOST_RECENT).map(::pictureCard)))
        }
    }

    private val isWide get() = main.isWide
    private val screenWidthDp get() = main.resources.configuration.screenWidthDp

    /** How wide the last picture is, in pixels. */
    private val latestWidth get() = content.resources.displayMetrics.run { minOf((widthPixels * 0.4).toInt(), (heightPixels * 0.44).toInt()) }

    /** What is left beside the last picture and its buttons. */
    private val besideDp get() = screenWidthDp - 36 - (latestWidth / content.resources.displayMetrics.density).toInt() - BUTTONS_DP - BESIDE_DP
    private val fitsBeside get() = isWide && Art.values().all { labelFits(it, besideDp / 2 - CARD_EDGES_DP, 16f) }

    /** Everything that a child can start. */
    private fun newThings(widthDp: Int) = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
        val (art, packs) = main.visiblePacks.partition { it.isArt }
        if (art.isNotEmpty()) addView(artStudio(art.flatMap { it.pages }, widthDp))
        if (packs.isNotEmpty()) {
            addTitle("Coloring packs")
            addView(shelf(packs.map(::packCard)))
        }
    }

    private fun header() = main.row(
        main.words("Scribble Squad", 30f).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) },
        gear(),
    )

    /** For parents. A quick tap only says how, and a child who tries still needs the PIN. */
    @SuppressLint("ClickableViewAccessibility") // A tap does what it should for everyone.
    private fun gear(): View {
        val button = main.iconButton("For parents", R.drawable.ic_gear, PAPER) { main.say("Grown-ups: hold the gear for two seconds.") }
        val enter = Runnable { main.show(PinScreen(main)) }
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> button.postDelayed(enter, HOLD_MS)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> button.removeCallbacks(enter)
            }
            false
        }
        button.layoutParams = LinearLayout.LayoutParams(main.dp(56), main.dp(56))
        return button
    }

    private fun welcome() = main.words("What do you want to make today?", 20f, heavy = false).apply { setPadding(0, content.dp(12), 0, 0) }

    /** The biggest thing on the screen, because most of the time a child wants to go on. */
    private fun keepColoring(latest: PictureStore.Entry): View {
        val page = main.pages.getValue(latest.info.sheet.id)
        val open = { main.open(page) { open(latest, it) } }
        val preview = PreviewView(main).also { main.previews.show(it, latest, page) }
        val words = LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, 0, 0)
            addView(main.words("Your last picture", 22f).apply { gravity = Gravity.CENTER })
            val wide = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) }
            addView(main.button("Keep Going", R.drawable.tool_pencil, SUN, 18f, open), wide)
            addView(main.button("My Pictures", R.drawable.ic_pictures, SEA, 18f) { main.show(PicturesScreen(main, null)) }, wide)
        }
        return main.row(
            main.card(preview, "Keep going with ${page.title}", null, open).apply { layoutParams = LinearLayout.LayoutParams(latestWidth, WRAP) },
            words.apply { layoutParams = if (fitsBeside) LinearLayout.LayoutParams(dp(BUTTONS_DP), WRAP) else LinearLayout.LayoutParams(0, WRAP, 1f) },
        ).apply {
            if (fitsBeside) addView(newThings(besideDp).apply { setPadding(dp(BESIDE_DP), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f)) // There is room beside it.
            setPadding(0, content.dp(6), 0, content.dp(6))
            clipToPadding = false
        }
    }

    /** Looks different from a pack, because here a child makes everything alone. Each button leads to a new picture. */
    private fun artStudio(pages: List<Page>, widthDp: Int) = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        background = context.getDrawable(R.drawable.art_wash)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(24).toFloat())
        }
        clipToOutline = true
        setPadding(dp(10), dp(8), dp(10), dp(10))
        val title = main.words("Art Studio", 20f).apply { setPadding(dp(8), 0, dp(6), 0) }
        val squad = listOf(R.drawable.tool_brush, R.drawable.tool_marker).map { art -> ImageView(main).apply { setImageResource(art); layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)) } }
        addView(main.row(title, *squad.toTypedArray()))
        val arts = Art.values().filter { art -> pages.any { it.kind in art.kinds } }
        val perRow = if (widthDp >= FOUR_ACROSS_DP && arts.all { labelFits(it, widthDp / 4 - CARD_EDGES_DP, 16f) }) 4 else 2
        val isLow = perRow == 2 && arts.all { labelFits(it, widthDp / 2 - CARD_EDGES_DP - LOW_PICTURE_DP, 15f) }
        for (line in arts.chunked(perRow)) addView(main.row(*line.map { artButton(it, pages, isLow) }.toTypedArray()), MATCH, WRAP)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(10), 0, 0) }
    }

    /** Also with the large letters that a tablet can be set to. */
    private fun labelFits(art: Art, widthDp: Int, sp: Float) = main.words(art.title, sp).run { paint.measureText(art.title) <= dp(widthDp) }

    /** The label is below the picture, or beside it where two are side by side. */
    private fun artButton(art: Art, pages: List<Page>, isLow: Boolean) = LinearLayout(main).apply {
        orientation = if (isLow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(6), dp(6), dp(6))
        pressable(Color.WHITE, 18) {
            val last = pictures.map { main.pages.getValue(it.info.sheet.id).kind }.find { it in art.kinds }
            art.next(pages, isWide, last)?.let(main::startNew)
        }
        contentDescription = art.title
        addView(ArtView(main, art.picture, if (isWide) 88 else 160), if (isLow) LinearLayout.LayoutParams(dp(LOW_PICTURE_DP), WRAP) else LinearLayout.LayoutParams(MATCH, WRAP))
        val label = main.words(art.title, if (isLow) 15f else 16f).apply { gravity = Gravity.CENTER; maxLines = 1 }
        addView(label, if (isLow) LinearLayout.LayoutParams(0, WRAP, 1f) else LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun pictureCard(picture: PictureStore.Entry): View {
        val page = main.pages.getValue(picture.info.sheet.id)
        val preview = PreviewView(main).also { main.previews.show(it, picture, page) }
        return main.card(preview, page.title, null) { main.open(page) { open(picture, it) } }.sized(132)
    }

    /** Three of its sheets, overlapping like loose paper. They are smaller where the names would end up below the screen. */
    private fun packCard(pack: Pack): View {
        val fan = FrameLayout(main)
        val isSmall = isWide || pictures.isNotEmpty()
        val gap = content.dp(if (isSmall) 10 else 14)
        for ((i, page) in pack.pages.take(3).withIndex().reversed()) {
            val sheet = FrameLayout(main).apply {
                background = rounded(Color.WHITE, dp(12))
                elevation = dp(4 - i).toFloat()
                setPadding(dp(4), dp(4), dp(4), dp(4))
                addView(PreviewView(main).also { main.previews.show(it, page) })
                rotation = listOf(-4f, 3f, 9f)[i]
            }
            fan.addView(sheet, FrameLayout.LayoutParams(content.dp(if (isSmall) 82 else 110), WRAP).apply { setMargins(gap + content.dp(if (isSmall) 48 else 62) * i, gap, gap, gap) })
        }
        return LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(2).toFloat()
            pressable(Color.WHITE, 20) { main.show(PackScreen(main, pack)) }
            contentDescription = pack.title
            addView(fan)
            addView(main.words(pack.title, 19f).apply { setPadding(dp(18), 0, dp(18), 0) })
            addView(main.words(if (pack.pages.size == 1) "1 sheet" else "${pack.pages.size} sheets", 15f, heavy = false).apply { setPadding(dp(18), 0, dp(18), dp(if (isSmall) 8 else 14)) })
        }.sized(WRAP)
    }

    private fun View.sized(widthDp: Int) = apply {
        layoutParams = LinearLayout.LayoutParams(if (widthDp > 0) dp(widthDp) else widthDp, WRAP).apply { setMargins(0, dp(6), dp(14), dp(10)) }
    }

    private fun shelf(cards: List<View>) = HorizontalScrollView(main).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        addView(main.row(*cards.toTypedArray()))
    }

    private fun LinearLayout.addTitle(text: String) = addView(main.words(text, 20f).apply { setPadding(0, dp(18), 0, dp(4)) })

    private companion object {
        const val MOST_RECENT = 8
        const val HOLD_MS = 2000L
        const val BUTTONS_DP = 230
        const val BESIDE_DP = 24
        const val LOW_PICTURE_DP = 60

        /** What the edges around a label take from its share of the Art Studio, with a little room to spare. */
        const val CARD_EDGES_DP = 32

        /** Narrower than this, the pictures of the Art Studio would get small and "Kaleidoscope" wouldn't fit. */
        const val FOUR_ACROSS_DP = 540
    }
}
