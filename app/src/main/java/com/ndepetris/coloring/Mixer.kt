package com.ndepetris.coloring

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import com.ndepetris.coloring.core.ColorMix

/** Two pots of paint, a slider from one to the other, and a slider from dark to light. */
class Mixer(context: Context, start: Int, private val use: (Int) -> Unit) : Dialog(context) {
    private val pots = intArrayOf(start, if (start == Color.WHITE) COLORS.first().second else Color.WHITE)

    /** The pot that the next color goes into. The first one already has the child's color. */
    private var chosen = 1

    private val potButtons = List(2) { i ->
        TrayButton(context, "", { chosen == i }) {
            chosen = i
            refresh()
        }.apply { contentDescription = if (i == 0) "First color" else "Second color" }
    }
    private val colorButtons = mutableListOf<TrayButton>()
    private val result = View(context).apply { contentDescription = "Mixed color" }
    private val blend = slider("Between the two colors")
    private val shade = slider("Dark to light")

    /** The color in the middle. */
    var mixed = start
        private set

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window!!.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setContentView(ScrollView(context).apply { addView(content()) })
        setCanceledOnTouchOutside(true)
        refresh()
    }

    private fun content() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(PAPER, dp(24))
        setPadding(dp(16), dp(16), dp(16), dp(16))
        val pot = { LinearLayout.LayoutParams(dp(68), dp(68)) }
        addView(
            context.row(
                potButtons[0].apply { layoutParams = pot() },
                result.apply { layoutParams = LinearLayout.LayoutParams(0, dp(84), 1f).apply { setMargins(dp(10), 0, dp(10), 0) } },
                potButtons[1].apply { layoutParams = pot() },
            ),
        )
        addView(blend, MATCH, dp(56))
        addView(
            context.row(
                context.words("Dark", 14f),
                shade.apply { layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f) },
                context.words("Light", 14f),
            ),
        )
        for (line in COLORS.chunked(PER_LINE)) {
            val buttons = line.map { (name, color) ->
                TrayButton(context, "", { pots[chosen] == color }, fill = { it.color = color }) {
                    pots[chosen] = color
                    refresh()
                }.apply {
                    contentDescription = name
                    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                    colorButtons += this
                }
            }
            addView(context.row(*buttons.toTypedArray()))
        }
        addView(
            context.row(
                context.smallButton("Cancel", Color.WHITE) { dismiss() }.apply { textSize = 17f; layoutParams.height = dp(56) },
                context.smallButton("Use It", SUN) {
                    dismiss()
                    use(mixed)
                }.apply { textSize = 17f; layoutParams.height = dp(56) },
            ).apply { setPadding(0, dp(12), 0, 0) },
        )
    }

    private fun slider(name: String) = SeekBar(context).apply {
        contentDescription = name
        max = STEPS
        progress = STEPS / 2
        progressDrawable = ColorDrawable(Color.TRANSPARENT) // The colors behind it say more.
        thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(dp(3), INK)
            setSize(dp(30), dp(30))
        }
        splitTrack = false
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) = refresh()
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private fun refresh() {
        fun blended(share: Float) = ColorMix.mix(pots[0], pots[1], share)
        val between = blended(blend.progress.toFloat() / STEPS)
        mixed = ColorMix.shade(between, 2f * shade.progress / STEPS - 1)
        result.background = rounded(mixed, context.dp(20)).apply { setStroke(context.dp(3), INK) }
        potButtons.forEachIndexed { i, button -> button.recolor(pots[i]) }
        blend.showColors { blended(it) }
        shade.showColors { ColorMix.shade(between, 2 * it - 1) }
        (potButtons + colorButtons).forEach { it.refresh() }
    }

    /** What each place on the slider would give. */
    private fun SeekBar.showColors(at: (Float) -> Int) {
        val track = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, IntArray(9) { at(it / 8f) })
        track.cornerRadius = dp(9).toFloat()
        track.setStroke(dp(1), INK)
        background = InsetDrawable(track, dp(12), dp(17), dp(12), dp(17))
        setPadding(dp(27), 0, dp(27), 0) // The background brings its own.
    }

    private companion object {
        const val STEPS = 40
        const val PER_LINE = 8
    }
}
