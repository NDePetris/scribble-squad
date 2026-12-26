package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.FrameMetrics
import android.view.Gravity
import android.view.Window
import android.widget.LinearLayout
import com.ndepetris.coloring.core.PictureSaver

/** Numbers above the page for the tablet test in docs/device-check.md. Only there in test mode. */
@SuppressLint("ViewConstructor") // Only made in code.
class TestReadout(private val activity: MainActivity, private val page: ColoringView, private val saver: PictureSaver) : LinearLayout(activity) {
    private val main = Handler(Looper.getMainLooper())

    /** Reports arrive here, because Android drops them when the thread that should take them is busy drawing. */
    private val measuring = HandlerThread("measuring").apply { start() }
    private val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ -> countFrame(metrics) }
    private var memory = ""

    /** In nanoseconds. */
    var openingTime = 0L
    private var slowestCopy = 0L

    /** When the readout last changed. Only the measuring thread uses it. */
    private var shownAt = 0L

    private val speed = activity.words("", 11f, heavy = false).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
        setTextColor(Color.DKGRAY)
    }

    init {
        isBaselineAligned = false
        addView(speed, LayoutParams(0, MATCH, 1f))
        val buttons = listOf(TrayButton(context, "Memory") { measureMemory() }, TrayButton(context, "Restart") { reset() })
        for (button in buttons) addView(button, LayoutParams(dp(56), MATCH))
        activity.window.addOnFrameMetricsAvailableListener(frameListener, Handler(measuring.looper))
        reset()
    }

    private fun reset() {
        page.resetMeasurements()
        memory = ""
        showMeasurements()
    }

    fun painted() {
        main.removeCallbacks(showWhileDrawing)
        main.removeCallbacks(settle)
        main.postDelayed(settle, SETTLE_MS)
    }

    /** How long the drawing thread was busy copying the paint. */
    fun copied(time: Long) {
        slowestCopy = maxOf(slowestCopy, time)
    }

    fun stop() {
        activity.window.removeOnFrameMetricsAvailableListener(frameListener)
        measuring.quitSafely()
        main.removeCallbacksAndMessages(null)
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
        val saving = "\nSaving: %d of %d actions safe, slowest %d ms, paint copy %d ms. Opened in %d ms.".format(
            saver.durable, saver.completed, saver.slowestSave / 1_000_000, slowestCopy / 1_000_000, openingTime / 1_000_000,
        )
        Handler(measuring.looper).post {
            val text = "\n${memory()}, page %d, undo %d of %d. Widest touch %.0f dp.".format(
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

    companion object {
        /** Fixed, so that longer text can't move the page while a child draws. */
        const val HEIGHT_DP = 72
        private const val SETTLE_MS = 1000L

        /** Slow, so not on the main thread. */
        fun memory(): String {
            val info = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
            fun size(name: String) = info.getMemoryStat("summary.$name").toInt() / 1024
            return "MB of memory: app %d, native %d, graphics %d".format(info.totalPss / 1024, size("native-heap"), size("graphics"))
        }

        /** The app's own part of a frame. These follow one another, and the canvas draws during the last. */
        private val UNTIL_DRAWN = listOf(
            FrameMetrics.UNKNOWN_DELAY_DURATION,
            FrameMetrics.INPUT_HANDLING_DURATION,
            FrameMetrics.ANIMATION_DURATION,
            FrameMetrics.LAYOUT_MEASURE_DURATION,
            FrameMetrics.DRAW_DURATION,
        )
    }
}
