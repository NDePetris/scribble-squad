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
import android.view.FrameMetrics
import android.view.Gravity
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import com.ndepetris.coloring.core.SectionMap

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

    /** When the readout last changed. Only the measuring thread uses it. */
    private var shownAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val lines = loadLines()
        page = ColoringView(this, lines, loadSections(lines))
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
        }
        screen = LinearLayout(this).apply {
            addView(
                LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(measurements(), MATCH, dp(READOUT_DP))
                    addView(page, LinearLayout.LayoutParams(MATCH, 0, 1f))
                },
            )
            addView(tray)
        }
        arrange()
        setContentView(screen)
        resetMeasurements()
        window.addOnFrameMetricsAvailableListener(frameListener, Handler(measuring.looper))
    }

    override fun onDestroy() {
        window.removeOnFrameMetricsAvailableListener(frameListener)
        measuring.quitSafely()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        arrange()
    }

    /** Nothing is saved until step 4, so Back hides the app and keeps the drawing. */
    @Deprecated("Still the way to do this on Android 9 and 11.")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    /** One generated sheet, until packs arrive in step 6. */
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
                memory = text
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
