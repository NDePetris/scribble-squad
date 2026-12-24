package com.ndepetris.coloring

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.FrameMetrics
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.ndepetris.coloring.core.Picture
import com.ndepetris.coloring.core.PictureInfo
import com.ndepetris.coloring.core.PictureSaver
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor

/** The coloring screen, with numbers for the tablet test at the top. */
class MainActivity : Activity() {
    private lateinit var page: ColoringView
    private lateinit var screen: LinearLayout
    private lateinit var tray: Tray
    private lateinit var speed: TextView

    private val main = Handler(Looper.getMainLooper())

    /** Reports arrive here, because Android drops them when the thread that should take them is busy drawing. */
    private val measuring = HandlerThread("measuring").apply { start() }
    private val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ -> countFrame(metrics) }
    private var memory = ""
    private var picture: OpenPicture? = null
    private lateinit var trouble: TextView

    /** For the tablet test, in nanoseconds. */
    private var openingTime = 0L
    private var slowestCopy = 0L

    /** True while [savePaint] waits and must not be put off. */
    private var isPaintUrgent = false

    /** When the readout last changed. Only the measuring thread uses it. */
    private var shownAt = 0L

    /** Everything that takes time to load. */
    private class OpenPicture(val lines: Bitmap, val painting: Painting, val info: PictureInfo, val saver: PictureSaver)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                text = "Opening your picture\u2026"
                textSize = 20f
                gravity = Gravity.CENTER
            },
        )
        val start = System.nanoTime()
        savingThread.execute { // After whatever an earlier screen still had to save.
            val opened = openPicture()
            main.post {
                if (isDestroyed) return@post
                openingTime = System.nanoTime() - start
                show(opened)
            }
        }
    }

    /** One generated sheet, until packs arrive in step 6. Runs on the saving thread. */
    private fun openPicture(): OpenPicture {
        val lines = loadLines()
        val sections = loadSections(lines)
        val sheet = Sheet("generated/under-the-sea", 1, lines.width, lines.height, sections.checksum)
        val store = PictureStore(File(filesDir, "pictures"), savingThread, canPaint = Painting::canRepeat)
        fun load(saved: Picture) = OpenPicture(lines, Painting(sections).apply { open(saved) }, saved.info, saved.saver)
        return try {
            load(store.openLatest(sheet))
        } catch (e: Exception) { // Never leave a child stuck here. The files stay as they are.
            Log.e("ScribbleSquad", "The last picture can't be opened", e)
            load(store.startNew(sheet))
        }
    }

    private fun show(opened: OpenPicture) {
        picture = opened
        page = ColoringView(this, opened.lines, opened.painting)
        page.linesOnTop = opened.info.linesOnTop
        page.saver = opened.saver
        page.color = COLORS.first().second
        speed = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setTextColor(Color.DKGRAY)
        }
        tray = Tray(this, page) { startActivity(Intent(this, CheckActivity::class.java)) }
        page.onPainted = { usedColor ->
            tray.painted(usedColor)
            main.removeCallbacks(showWhileDrawing)
            main.removeCallbacks(settle)
            main.postDelayed(settle, SETTLE_MS)
            savePaintSoon()
        }
        trouble = TextView(this).apply {
            text = "Your picture can't be saved right now. Please show this to a grown-up."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.rgb(255, 236, 179))
            visibility = View.GONE
        }
        opened.saver.onTrouble = { isBad -> main.post { trouble.visibility = if (isBad) View.VISIBLE else View.GONE } }
        screen = LinearLayout(this).apply {
            addView(
                LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(measurements(), MATCH, dp(READOUT_DP))
                    addView(
                        FrameLayout(context).apply {
                            addView(page)
                            addView(trouble, FrameLayout.LayoutParams(MATCH, WRAP))
                        },
                        LinearLayout.LayoutParams(MATCH, 0, 1f),
                    )
                },
            )
            addView(tray)
        }
        arrange()
        setContentView(screen)
        resetMeasurements()
        window.addOnFrameMetricsAvailableListener(frameListener, Handler(measuring.looper))
        savePaintSoon()
    }

    /** The log has every action already. The paint makes the picture open faster, and is a second copy. */
    private fun savePaintSoon() {
        if (isPaintUrgent) return // More actions can't put it off.
        val saver = picture!!.saver
        isPaintUrgent = saver.needsPaint || saver.actionsSincePaint >= MOST_ACTIONS_TO_REPEAT
        main.removeCallbacks(savePaint)
        // Not at once, so that the action itself shows first.
        main.postDelayed(savePaint, if (isPaintUrgent) 100 else SAVE_PAINT_MS)
    }

    private val savePaint = Runnable { savePaint() }

    private fun savePaint() {
        val open = picture ?: return
        isPaintUrgent = false
        if (!open.saver.isPaintBehind) return
        if (open.saver.isSavingPaint) {
            isPaintUrgent = true
            main.postDelayed(savePaint, 1000)
            return
        }
        val start = System.nanoTime()
        open.saver.savePaint(open.painting.copyPaint())
        slowestCopy = maxOf(slowestCopy, System.nanoTime() - start)
    }

    override fun onStop() {
        super.onStop()
        main.removeCallbacks(savePaint)
        savePaint()
    }

    override fun onDestroy() {
        picture?.saver?.close()
        window.removeOnFrameMetricsAvailableListener(frameListener)
        measuring.quitSafely()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (picture != null) arrange()
    }

    /** Hides the app, so that undo still works after coming back. */
    @Deprecated("Still the way to do this on Android 9 and 11.")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    private fun loadLines(): Bitmap = assets.open("lines.png").use {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ALPHA_8
            inScaled = false
        }
        checkNotNull(BitmapFactory.decodeStream(it, null, options)) { "lines.png can't be read" }
    }

    private fun loadSections(lines: Bitmap) =
        assets.open("sections.bin").buffered().use { SectionMap.read(it, lines.width, lines.height) }

    /** The tray sits at the side in landscape and at the bottom in portrait. */
    private fun arrange() {
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        screen.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        screen.getChildAt(0).layoutParams = LinearLayout.LayoutParams(if (wide) 0 else MATCH, if (wide) MATCH else 0, 1f)
        tray.layoutParams = LinearLayout.LayoutParams(if (wide) WRAP else MATCH, if (wide) MATCH else WRAP)
        tray.arrange(upright = wide)
    }

    /** Numbers for the tablet test in docs/device-check.md. */
    private fun measurements() = LinearLayout(this).apply {
        isBaselineAligned = false
        addView(speed, LinearLayout.LayoutParams(0, MATCH, 1f))
        val buttons = listOf(TrayButton(context, "Memory") { measureMemory() }, TrayButton(context, "Restart") { resetMeasurements() })
        for (button in buttons) addView(button, LinearLayout.LayoutParams(dp(56), MATCH))
    }

    private fun resetMeasurements() {
        page.resetMeasurements()
        memory = ""
        showMeasurements()
    }

    /** Runs on the measuring thread. */
    private fun countFrame(metrics: FrameMetrics) {
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val start = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        val drawn = start + UNTIL_DRAWN.sumOf { metrics.getMetric(it) }
        page.speed.report(start, drawn, metrics.getMetric(FrameMetrics.TOTAL_DURATION))
        val now = System.nanoTime()
        if (page.isDrawing && now - shownAt > 1_000_000_000) {
            shownAt = now
            main.post(showWhileDrawing)
        }
    }

    private val showWhileDrawing = Runnable { showMeasurements() }

    /** Once the last reports are in, the numbers are final until the next stroke. */
    private val settle = Runnable {
        if (page.isDrawing) return@Runnable
        page.speed.settle()
        showMeasurements()
    }

    /** Only on request and off the main thread, because it is slow enough to spoil the speed numbers. */
    private fun measureMemory() {
        val canvas = page.pageBytes
        val undo = page.undoBytes
        val widest = page.widestTouch
        val saver = picture!!.saver
        val saving = "\nSaving: %d of %d actions safe, slowest %d ms, paint copy %d ms. Opened in %d ms.".format(
            saver.durable, saver.completed, saver.slowestSave / 1_000_000, slowestCopy / 1_000_000, openingTime / 1_000_000,
        )
        Handler(measuring.looper).post {
            val info = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
            val text = "\nMB of memory: app %d, native %d, graphics %d, page %d, undo %d of %d. Widest touch %.0f dp.".format(
                info.totalPss / 1024,
                info.getMemoryStat("summary.native-heap").toInt() / 1024,
                info.getMemoryStat("summary.graphics").toInt() / 1024,
                canvas / (1024 * 1024),
                undo / (1024 * 1024),
                page.mostUndoBytes / (1024 * 1024),
                widest,
            )
            main.post {
                memory = text + saving
                showMeasurements()
            }
        }
    }

    private fun showMeasurements() {
        val seconds = page.strokeTime / 1000
        val time = "Drawing %d:%02d. ".format(seconds / 60, seconds % 60)
        val speeds = page.speed
        val share = if (speeds.frames == 0) {
            "No frames yet."
        } else {
            "%.1f%% of %d frames under 33 ms, slowest %d ms, %d unreported."
                .format(speeds.percentOnTime, speeds.frames, speeds.slowest / 1_000_000, speeds.lost)
        }
        val fill = if (speeds.fills == 0) {
            ""
        } else {
            " Fills: %d made, %d measured, %d slow, %d unreported, slowest %d ms."
                .format(speeds.fills, speeds.measuredFills, speeds.slowFills, speeds.lostFills, speeds.slowestFill / 1_000_000)
        }
        speed.text = time + share + fill + memory
    }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private companion object {
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        /** Fixed, so that longer text can't move the page while a child draws. */
        const val READOUT_DP = 64
        const val SETTLE_MS = 1000L
        const val SAVE_PAINT_MS = 5000L

        /** A child who never pauses still gets the paint saved, so opening stays fast. */
        const val MOST_ACTIONS_TO_REPEAT = 30

        /** Shared by all screens of the app, so that a picture is never written and opened at the same time. */
        val savingThread = ScheduledThreadPoolExecutor(1)

        /** The app's own part of a frame. These follow one another, and the canvas draws during the last. */
        val UNTIL_DRAWN = listOf(
            FrameMetrics.UNKNOWN_DELAY_DURATION,
            FrameMetrics.INPUT_HANDLING_DURATION,
            FrameMetrics.ANIMATION_DURATION,
            FrameMetrics.LAYOUT_MEASURE_DURATION,
            FrameMetrics.DRAW_DURATION,
        )
    }
}
