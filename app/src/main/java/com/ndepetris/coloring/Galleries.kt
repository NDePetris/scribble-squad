package com.ndepetris.coloring

import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import com.ndepetris.coloring.core.PictureStore
import java.util.Calendar

/** Cards in columns. Only the cards on the screen exist, so many pictures need little memory. */
private class Cards(main: MainActivity, private val make: (position: Int) -> View) : BaseAdapter() {
    var size = 0
    val grid = GridView(main).apply {
        numColumns = GridView.AUTO_FIT
        columnWidth = dp(164)
        horizontalSpacing = dp(14)
        verticalSpacing = dp(14)
        setPadding(dp(16), dp(8), dp(16), dp(24))
        clipToPadding = false
        selector = rounded(0, 0) // The cards show touches themselves.
        adapter = this@Cards
    }

    override fun getCount() = size
    override fun getItem(position: Int) = position
    override fun getItemId(position: Int) = position.toLong()
    override fun getView(position: Int, old: View?, parent: ViewGroup) = make(position)

    fun show(count: Int) {
        size = count
        notifyDataSetChanged()
    }
}

private fun MainActivity.column(top: View, below: View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    addView(top, MATCH, WRAP)
    addView(below, LinearLayout.LayoutParams(MATCH, 0, 1f))
}

/** The sheets of a pack. A started one shows the picture colored last, and a tap goes on with it. */
class PackScreen(main: MainActivity, private val pack: Pack) : Screen(main) {
    private var pictures = emptyMap<String, List<PictureStore.Entry>>()
    private val cards = Cards(main, ::card)
    override val view = main.column(main.topBar(pack.title, main::back), cards.grid)

    override fun refresh() = main.load({ main.store.pictures() }) { found ->
        pictures = found.groupBy { it.info.sheet.id }
        cards.show(pack.pages.size)
    }

    private fun card(position: Int): View {
        val page = pack.pages[position]
        val mine = pictures[page.id].orEmpty()
        val preview = PreviewView(main)
        if (mine.isEmpty()) main.previews.show(preview, page) else main.previews.show(preview, mine.first(), page)
        val below = LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            addView(main.words(page.title, 16f).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, dp(8), 0, dp(4)) }, MATCH, WRAP)
            val buttons = main.row(
                small("Start New", SUN) { main.open(page) { startNew(it) } },
                small("See All ${mine.size}", PAPER) { main.show(PicturesScreen(main, page)) },
            )
            if (mine.isEmpty()) buttons.visibility = View.INVISIBLE // Keeps all cards the same height.
            addView(buttons, MATCH, WRAP)
        }
        return main.card(preview, page.title, below) { main.open(page) { openLatest(it) } }
    }

    private fun small(label: String, color: Int, action: () -> Unit) = main.words(label, 13f).apply {
        gravity = Gravity.CENTER
        pressable(color, 14, action)
        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
    }
}

/** Every picture, or those of one sheet, the last colored one first. */
class PicturesScreen(main: MainActivity, private val page: Page?) : Screen(main) {
    private var pictures = emptyList<PictureStore.Entry>()
    private val cards = Cards(main, ::card)
    private val empty = main.words("No pictures here yet.", 20f, heavy = false).apply { gravity = Gravity.CENTER }
    private val startNew = page?.let { page -> main.button("Start New", R.drawable.ic_plus, SUN) { main.open(page) { startNew(it) } } }
    override val view = main.column(
        main.topBar(page?.title ?: "My Pictures", main::back, *listOfNotNull(startNew).toTypedArray()),
        FrameLayout(main).apply {
            addView(empty)
            addView(cards.grid)
        },
    )

    override fun refresh() = main.load({ main.store.pictures(page?.id) }) { found -> show(found.filter { it.info.sheet.id in main.pages }) }

    private fun show(found: List<PictureStore.Entry>) {
        pictures = found
        empty.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
        cards.show(found.size)
    }

    private fun card(position: Int): View {
        val picture = pictures[position]
        val page = main.pages.getValue(picture.info.sheet.id)
        val preview = PreviewView(main).also { main.previews.show(it, picture, page) }
        val words = LinearLayout(main).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            addView(main.words(page.title, 15f).apply { maxLines = 1 })
            addView(main.words(day(picture.modified), 14f, heavy = false))
        }
        val trash = main.iconButton("Move ${page.title} to trash", R.drawable.ic_trash) {
            show(pictures - picture) // At once, so that a double tap can't ask twice.
            main.trash(picture)
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) }
        val below = main.row(words, trash).apply { setPadding(dp(4), dp(4), 0, 0) }
        return main.card(preview, "${page.title}, ${day(picture.modified)}", below) { main.open(page) { open(picture, it) } }
    }

    /** Words a child uses for a day. */
    private fun day(time: Long): String {
        val midnight = Calendar.getInstance().apply { for (part in listOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) set(part, 0) }
        fun startOf(daysAgo: Int) = (midnight.clone() as Calendar).apply { add(Calendar.DATE, -daysAgo) }.timeInMillis
        return when {
            time >= startOf(0) -> "Today"
            time >= startOf(1) -> "Yesterday"
            time >= startOf(6) -> DateUtils.formatDateTime(main, time, DateUtils.FORMAT_SHOW_WEEKDAY)
            else -> DateUtils.formatDateTime(main, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        }
    }
}
