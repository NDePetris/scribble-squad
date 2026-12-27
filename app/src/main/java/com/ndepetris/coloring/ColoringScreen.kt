package com.ndepetris.coloring

import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import com.ndepetris.coloring.core.PictureInfo
import com.ndepetris.coloring.core.PictureSaver

/** Everything that takes time to load. [askedAt] is when the child asked for it. */
class OpenPicture(
    val page: Page, val lines: Bitmap, val painting: Painting, val info: PictureInfo, val saver: PictureSaver, val askedAt: Long,
)

/** The coloring screen: the page, and controls around it that can hide. */
class ColoringScreen(main: MainActivity, private val open: OpenPicture) : Screen(main) {
    private val saver = open.saver
    val page = ColoringView(main, open.lines, open.painting)
    internal val tray = Tray(main, page, main.settings, home = main::goHome, hide = { showTray(false) })
    private val readout = if (main.settings.isTesting) TestReadout(main, page, saver) else null

    /** Sits exactly where the hide button was, so a second tap brings the tray back and can't paint. */
    private val showButton = main.iconButton("Show tools", R.drawable.ic_show, PALE_SUN) { showTray(true) }.apply { visibility = View.GONE }
    private val showLine = LinearLayout(main).apply {
        addView(Space(main))
        addView(showButton)
    }

    private val split = LinearLayout(main).apply {
        addView(tray.bar)
        addView(
            LinearLayout(main).apply {
                orientation = LinearLayout.VERTICAL
                if (readout != null) addView(readout, MATCH, dp(TestReadout.HEIGHT_DP))
                val area = FrameLayout(main)
                area.addView(page)
                area.addView(tray.cover)
                addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))
            },
        )
        addView(tray.tools)
    }

    override val view = FrameLayout(main).apply {
        addView(split)
        addView(showLine)
    }

    /** True while [savePaint] waits and must not be put off. */
    private var isPaintUrgent = false

    init {
        page.linesOnTop = open.info.linesOnTop
        page.saver = saver
        page.color = COLORS.first().second
        page.onPainted = {
            tray.refresh()
            readout?.painted()
            savePaintSoon()
        }
        saver.onTrouble = { main.report(saver, it) }
        turn()
        savePaintSoon()
        readout?.openingTime = System.nanoTime() - open.askedAt
    }

    /** In landscape the controls are at both sides, where a page leaves room. In portrait they are above and below it. */
    override fun turn() {
        val wide = main.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        split.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        fun place(view: View, thickness: Int) {
            view.layoutParams = LinearLayout.LayoutParams(if (wide) thickness else MATCH, if (wide) MATCH else thickness)
        }
        place(tray.bar, main.dp(if (wide) BAR_WIDE_DP else BAR_DP))
        place(tray.tools, WRAP)
        split.getChildAt(1).layoutParams = LinearLayout.LayoutParams(if (wide) 0 else MATCH, if (wide) MATCH else 0, 1f)
        showLine.orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        showLine.layoutParams = FrameLayout.LayoutParams(if (wide) main.dp(BAR_WIDE_DP) else MATCH, if (wide) MATCH else main.dp(BAR_DP))
        for ((i, share) in listOf(5f, 1f).withIndex()) { // The bar has room for six buttons, and Hide is the last.
            showLine.getChildAt(i).layoutParams = LinearLayout.LayoutParams(if (wide) MATCH else 0, if (wide) 0 else MATCH, share)
        }
        tray.arrange(isWide = wide)
    }

    override fun closeOpen() = tray.closeOpen()

    private fun showTray(on: Boolean) {
        page.endTouch(quietMs = 500)
        tray.show(on)
        showButton.visibility = if (on) View.GONE else View.VISIBLE
    }

    /** The log has every action already. The paint makes the picture open faster, and is a second copy. */
    private fun savePaintSoon() {
        if (isPaintUrgent) return // More actions can't put it off.
        isPaintUrgent = saver.needsPaint || saver.actionsSincePaint >= MOST_ACTIONS_TO_REPEAT
        page.removeCallbacks(savePaint)
        // Not at once, so that the action itself shows first.
        page.postDelayed(savePaint, if (isPaintUrgent) 100 else SAVE_PAINT_MS)
    }

    private val savePaint: Runnable = Runnable { savePaint() }

    private fun savePaint() {
        isPaintUrgent = false
        if (!saver.isPaintBehind) return
        if (saver.isSavingPaint) {
            isPaintUrgent = true
            page.postDelayed(savePaint, 1000)
            return
        }
        val start = System.nanoTime()
        saver.savePaint(open.painting.copyPaint())
        readout?.copied(System.nanoTime() - start)
    }

    override fun pause() {
        page.settle()
        page.removeCallbacks(savePaint)
        savePaint()
    }

    /** From here on the saver finishes by itself, whatever the child does next. */
    override fun close() {
        page.endTouch(quietMs = 0)
        page.settle()
        page.removeCallbacks(savePaint)
        page.saver = null
        page.onPainted = {}
        tray.closeMixer()
        saver.close(if (saver.isPaintBehind) open.painting.copyPaint() else null)
        readout?.stop()
    }

    private companion object {
        const val BAR_DP = 48
        const val BAR_WIDE_DP = 60
        const val SAVE_PAINT_MS = 5000L

        /** A child who never pauses still gets the paint saved, so opening stays fast. */
        const val MOST_ACTIONS_TO_REPEAT = 30
    }
}
