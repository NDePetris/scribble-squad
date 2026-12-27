package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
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
        if (latest == null || !isWide) addView(newThings())
        if (pictures.size > 1) {
            addTitle("Saved pictures")
            addView(shelf(pictures.drop(1).take(MOST_RECENT).map(::pictureCard)))
        }
    }

    private val isWide get() = main.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** Everything that a child can start. */
    private fun newThings() = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
        val (art, packs) = main.visiblePacks.partition { it.isArt }
        if (art.isNotEmpty()) addView(artStudio(art.flatMap { it.pages }))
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
            words.apply { layoutParams = if (isWide) LinearLayout.LayoutParams(dp(230), WRAP) else LinearLayout.LayoutParams(0, WRAP, 1f) },
        ).apply {
            if (isWide) addView(newThings().apply { setPadding(dp(24), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f)) // There is room beside it.
            setPadding(0, content.dp(6), 0, content.dp(6))
            clipToPadding = false
        }
    }

    /** Looks different from a pack, because here a child makes everything alone. Each button starts a new picture. */
    private fun artStudio(pages: List<Page>) = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        elevation = dp(2).toFloat()
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(59, 42, 107), Color.rgb(122, 63, 160), Color.rgb(217, 84, 143))).apply { cornerRadius = dp(24).toFloat() }
        setPadding(dp(10), dp(12), dp(10), dp(8))
        addView(main.words("Art Studio", 20f).apply { setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, dp(6)) })
        val buttons = Art.values().mapNotNull { art -> art.coverOf(pages)?.let { artButton(art, it, pages) } }
        addView(main.row(*buttons.toTypedArray()), MATCH, WRAP)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(0, dp(10), 0, 0) }
    }

    private fun artButton(art: Art, cover: Page, pages: List<Page>) = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(5), dp(5), dp(5), dp(5))
        pressable(Color.TRANSPARENT, 20) {
            val last = pictures.map { main.pages.getValue(it.info.sheet.id).kind }.find { it in art.kinds }
            art.next(pages, isWide, last)?.let(main::startNew)
        }
        contentDescription = art.title
        addView(SquareView(main).also { main.previews.show(it, cover) }, MATCH, WRAP)
        addView(main.words(art.title, 16f).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP)
        }, MATCH, dp(28))
        layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
    }

    /** The middle of a picture, with round corners. */
    private class SquareView(main: MainActivity) : ImageView(main) {
        init {
            scaleType = ScaleType.CENTER_CROP
            background = rounded(Color.WHITE, dp(18))
            clipToOutline = true
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY))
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
    }
}
