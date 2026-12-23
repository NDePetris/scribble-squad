package com.ndepetris.coloring

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView

/** The coloring screen. The buttons are plain stand-ins until the squad characters arrive in step 5. */
class MainActivity : Activity() {
    private lateinit var page: ColoringView
    private lateinit var screen: LinearLayout
    private lateinit var tray: LinearLayout
    private lateinit var speed: TextView
    private val trayButtons = mutableListOf<TrayButton>()

    private var frames = 0
    private var slowFrames = 0
    private var slowestFrame = 0L
    private var speedShownAt = 0L
    private val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ -> countFrame(metrics) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = ColoringView(this, loadLines())
        speed = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            minHeight = dp(BUTTON_DP)
            setTextColor(Color.DKGRAY)
            setOnClickListener { resetSpeed() }
        }
        tray = LinearLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(buttonRow(toolButtons()))
            addView(buttonRow(COLORS.map { (name, color) -> colorButton(name, color) }))
        }
        screen = LinearLayout(this).apply {
            addView(
                LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(speed, MATCH, WRAP)
                    addView(page, LinearLayout.LayoutParams(MATCH, 0, 1f))
                },
            )
            addView(tray)
        }
        page.color = COLORS.first().second
        arrange()
        setContentView(screen)
        resetSpeed()
        refresh()
        window.addOnFrameMetricsAvailableListener(frameListener, Handler(Looper.getMainLooper()))
    }

    override fun onDestroy() {
        window.removeOnFrameMetricsAvailableListener(frameListener)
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

    /** The tray sits at the side in landscape and at the bottom in portrait. */
    private fun arrange() {
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        screen.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        screen.getChildAt(0).layoutParams = LinearLayout.LayoutParams(if (wide) 0 else MATCH, if (wide) MATCH else 0, 1f)
        tray.layoutParams = LinearLayout.LayoutParams(if (wide) WRAP else MATCH, if (wide) MATCH else WRAP)
        tray.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        for (i in 0 until tray.childCount) {
            val row = tray.getChildAt(i) as LinearLayout
            row.layoutParams = LinearLayout.LayoutParams(if (wide) WRAP else MATCH, if (wide) MATCH else WRAP)
            row.orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            for (j in 0 until row.childCount) {
                val size = dp(BUTTON_DP)
                row.getChildAt(j).layoutParams =
                    if (wide) LinearLayout.LayoutParams(size, 0, 1f) else LinearLayout.LayoutParams(0, size, 1f)
            }
        }
    }

    private fun buttonRow(buttons: List<TrayButton>) = LinearLayout(this).apply {
        isBaselineAligned = false // Or a two-line label pushes its button down.
        for (button in buttons) {
            addView(button)
            trayButtons += button
        }
    }

    private fun toolButtons() =
        Tool.values().map { tool -> TrayButton(tool.label, { page.tool == tool }) { page.tool = tool } } +
            listOf("S", "M", "L", "XL").mapIndexed { size, name -> TrayButton(name, { page.size == size }) { page.size = size } } +
            TrayButton("Lines on top", { page.linesOnTop }) { page.linesOnTop = !page.linesOnTop } +
            TrayButton("Tablet check", { false }) { startActivity(Intent(this, CheckActivity::class.java)) }

    private fun colorButton(name: String, color: Int) =
        TrayButton("", { page.color == color }, color) { page.color = color }.apply { contentDescription = name }

    private fun refresh() = trayButtons.forEach { it.refresh() }

    /** A plain labeled button with a dark outline while it is chosen. */
    private inner class TrayButton(
        name: String,
        private val isChosen: () -> Boolean,
        private val fill: Int = Color.rgb(238, 238, 244),
        action: () -> Unit,
    ) : TextView(this) {
        init {
            text = name
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setOnClickListener {
                action()
                this@MainActivity.refresh()
            }
        }

        fun refresh() {
            isSelected = isChosen()
            background = InsetDrawable(
                GradientDrawable().apply {
                    setColor(fill)
                    cornerRadius = dp(10).toFloat()
                    if (isSelected) setStroke(dp(4), Color.rgb(58, 46, 140))
                },
                dp(2),
            )
        }
    }

    private fun resetSpeed() {
        frames = 0
        slowFrames = 0
        slowestFrame = 0
        page.resetStrokeTime()
        showSpeed()
    }

    /** Counts only frames made while drawing. The target in SPEC.md is 95% of them under 33 ms. */
    private fun countFrame(metrics: FrameMetrics) {
        if (!page.isDrawing || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val time = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
        frames++
        if (time >= 33) slowFrames++
        slowestFrame = maxOf(slowestFrame, time)
        val now = System.nanoTime()
        if (now - speedShownAt > 1_000_000_000) {
            speedShownAt = now
            showSpeed()
        }
    }

    private fun showSpeed() {
        val seconds = page.strokeTime / 1000
        val share = if (frames == 0) {
            "No frames yet"
        } else {
            "%.1f%% of %d frames under 33 ms, slowest %d ms".format(100.0 * (frames - slowFrames) / frames, frames, slowestFrame)
        }
        speed.text = "Drawing time %d:%02d. %s. Tap to restart".format(seconds / 60, seconds % 60, share)
    }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private companion object {
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val BUTTON_DP = 48

        val COLORS = listOf(
            "Red" to Color.rgb(226, 48, 52),
            "Orange" to Color.rgb(247, 140, 30),
            "Yellow" to Color.rgb(255, 214, 46),
            "Green" to Color.rgb(58, 170, 76),
            "Blue" to Color.rgb(38, 122, 222),
            "Purple" to Color.rgb(134, 72, 190),
            "Brown" to Color.rgb(132, 84, 48),
            "Black" to Color.rgb(30, 30, 34),
        )
    }
}
