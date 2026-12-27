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
import com.ndepetris.coloring.core.SheetKind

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
        if (latest == null || !isWide) addView(newThings(screenWidthDp - 36, isBeside = false))
        if (pictures.size > 1) {
            addTitle("Saved pictures")
            addView(shelf(pictures.drop(1).take(MOST_RECENT).map(::pictureCard)))
        }
    }

    private val isWide get() = main.isWide
    private val screenWidthDp get() = main.resources.configuration.screenWidthDp

    /** Everything that a child can start. */
    private fun newThings(widthDp: Int, isBeside: Boolean) = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
        val (art, packs) = main.visiblePacks.partition { it.isArt }
        if (art.isNotEmpty()) addView(artStudio(art.flatMap { it.pages }, widthDp, isBeside))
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
        val width = content.resources.displayMetrics.run { minOf((widthPixels * 0.45).toInt(), (heightPixels * 0.44).toInt()) }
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
            main.card(preview, "Keep going with ${page.title}", null, open).apply { layoutParams = LinearLayout.LayoutParams(width, WRAP) },
            words.apply { layoutParams = if (isWide) LinearLayout.LayoutParams(dp(BUTTONS_DP), WRAP) else LinearLayout.LayoutParams(0, WRAP, 1f) },
        ).apply {
            if (isWide) addView(newThings(screenWidthDp - 36 - content.resources.displayMetrics.run { (width / density).toInt() } - BUTTONS_DP - BESIDE_DP, isBeside = true).apply { setPadding(dp(BESIDE_DP), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f)) // There is room beside it.
            setPadding(0, content.dp(6), 0, content.dp(6))
            clipToPadding = false
        }
    }

    /** Looks different from a pack, because here a child makes everything alone. Each button leads to a new picture. */
    private fun artStudio(pages: List<Page>, widthDp: Int, isBeside: Boolean) = LinearLayout(main).apply {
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
        for (line in arts.chunked(if (widthDp >= FOUR_ACROSS_DP) 4 else 2)) addView(main.row(*line.map { artButton(it, pages, isBeside) }.toTypedArray()), MATCH, WRAP)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(10), 0, 0) }
    }

    /** The label is below the picture, or beside it where there is little height. */
    private fun artButton(art: Art, pages: List<Page>, isLow: Boolean) = LinearLayout(main).apply {
        orientation = if (isLow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(6), dp(6), dp(6))
        pressable(Color.WHITE, 18) { if (art.kinds.size > 1) main.show(ColorsScreen(main, art, pages)) else pages.fitting(art.kinds[0], isWide)?.let(main::startNew) }
        contentDescription = art.title
        addView(ArtView(main, art.picture, if (isWide) 112 else 160), if (isLow) LinearLayout.LayoutParams(dp(72), WRAP) else LinearLayout.LayoutParams(MATCH, WRAP))
        val label = main.words(art.title, if (isLow) 15f else 16f).apply { gravity = Gravity.CENTER; maxLines = 1 }
        addView(label, if (isLow) LinearLayout.LayoutParams(0, WRAP, 1f) else LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun pictureCard(picture: PictureStore.Entry): View {
        val page = main.pages.getValue(picture.info.sheet.id)
        val preview = PreviewView(main).also { main.previews.show(it, picture, page) }
        return main.card(preview, page.title, null) { main.open(page) { open(picture, it) } }.sized(132)
    }

    /** Three of its sheets, overlapping like loose paper. */
    private fun packCard(pack: Pack): View {
        val fan = FrameLayout(main)
        for ((i, page) in pack.pages.take(3).withIndex().reversed()) {
            val sheet = FrameLayout(main).apply {
                background = rounded(Color.WHITE, dp(12))
                elevation = dp(4 - i).toFloat()
                setPadding(dp(4), dp(4), dp(4), dp(4))
                addView(PreviewView(main).also { main.previews.show(it, page) })
                rotation = listOf(-4f, 3f, 9f)[i]
            }
            fan.addView(sheet, FrameLayout.LayoutParams(content.dp(110), WRAP).apply { setMargins(content.dp(14 + 62 * i), content.dp(14), content.dp(14), content.dp(14)) })
        }
        return LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(2).toFloat()
            pressable(Color.WHITE, 20) { main.show(PackScreen(main, pack)) }
            contentDescription = pack.title
            addView(fan)
            addView(main.words(pack.title, 19f).apply { setPadding(dp(18), 0, dp(18), 0) })
            addView(main.words("${pack.pages.size} sheets", 15f, heavy = false).apply { setPadding(dp(18), 0, dp(18), dp(14)) })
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

        /** Narrower than this, the pictures of the Art Studio would get small and "Kaleidoscope" wouldn't fit. */
        const val FOUR_ACROSS_DP = 540
    }
}

/** The colors that wait under the black of scratch art. Each picture starts a new one. */
class ColorsScreen(main: MainActivity, art: Art, pages: List<Page>) : Screen(main) {
    private val cards = main.row(
        *art.kinds.mapNotNull { kind ->
            val (name, picture) = if (kind == SheetKind.SUNSET_SCRATCH) "Sunset" to R.drawable.art_scratch_sunset else "Rainbow" to R.drawable.art_scratch
            if (pages.none { it.kind == kind }) return@mapNotNull null
            LinearLayout(main).apply {
                orientation = LinearLayout.VERTICAL
                elevation = dp(2).toFloat()
                setPadding(dp(10), dp(10), dp(10), dp(10))
                pressable(Color.WHITE, 24) { pages.fitting(kind, main.isWide)?.let(main::startNew) }
                contentDescription = name
                addView(ArtView(main, picture, 320), MATCH, WRAP)
                addView(main.words(name, 22f).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }, MATCH, WRAP)
                layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(10), dp(10), dp(10), dp(10)) }
            }
        }.toTypedArray(),
    )

    override val view = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        addView(main.topBar("Pick your colors", main::back), MATCH, WRAP)
        val middle = FrameLayout(main).apply { addView(cards, FrameLayout.LayoutParams(minOf(dp(620), resources.displayMetrics.run { minOf(widthPixels, heightPixels) } - dp(24)), WRAP, Gravity.CENTER)) }
        addView(middle, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }
}
