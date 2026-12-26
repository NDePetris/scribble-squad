package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ndepetris.coloring.core.PictureStore

/** The picture colored last, then the packs, then other recent pictures. */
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
        if (latest == null || !isWide) addView(packs())
        if (pictures.size > 1) {
            addTitle("Saved pictures")
            addView(shelf(pictures.drop(1).take(MOST_RECENT).map(::pictureCard)))
        }
    }

    private val isWide get() = main.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun packs() = LinearLayout(main).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
        val packs = main.visiblePacks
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

    private fun welcome() = main.words("Pick a sheet and start coloring!", 20f, heavy = false).apply { setPadding(0, content.dp(12), 0, 0) }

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
            addView(main.words(page.title, 22f).apply { gravity = Gravity.CENTER })
            val wide = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(16) }
            addView(main.button("Keep Coloring", R.drawable.tool_pencil, SUN, 18f, open), wide)
            addView(main.button("My Pictures", R.drawable.ic_pictures, SEA, 18f) { main.show(PicturesScreen(main, null)) }, wide)
        }
        return main.row(
            main.card(preview, "Keep coloring ${page.title}", null, open).apply { layoutParams = LinearLayout.LayoutParams(width, WRAP) },
            words.apply { layoutParams = if (isWide) LinearLayout.LayoutParams(dp(290), WRAP) else LinearLayout.LayoutParams(0, WRAP, 1f) },
        ).apply {
            if (isWide) addView(packs().apply { setPadding(dp(28), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f)) // There is room beside it.
            setPadding(0, content.dp(6), 0, content.dp(6))
            clipToPadding = false
        }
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
