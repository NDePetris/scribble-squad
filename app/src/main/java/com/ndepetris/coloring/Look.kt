package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** The look that all screens share. */
val PAPER = Color.rgb(255, 246, 229)
val INK = Color.rgb(63, 50, 71)
val SUN = Color.rgb(245, 200, 98)
val PALE_SUN = Color.rgb(252, 226, 160)

/** What the squad stands on, and the edge of quiet buttons and grids. */
val SHELF = Color.rgb(251, 232, 196)
val SHELF_EDGE = Color.rgb(235, 211, 163)
val SEA = Color.rgb(66, 111, 155)

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(size: Int) = (size * resources.displayMetrics.density).toInt()
val Context.isWide get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
fun View.dp(size: Int) = context.dp(size)

fun rounded(color: Int, corner: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = corner.toFloat()
}

/** Shows a touch, so that a child sees which button it was. */
fun View.pressable(color: Int, cornerDp: Int, action: () -> Unit) {
    background = RippleDrawable(ColorStateList.valueOf(INK and 0x32FFFFFF), rounded(color, dp(cornerDp)), null)
    setOnClickListener { action() }
}

fun Context.words(text: String, size: Float, heavy: Boolean = true) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(INK)
    typeface = if (heavy) HEAVY else MEDIUM
}

val HEAVY = Typeface.create("sans-serif-black", Typeface.NORMAL)
val MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL)

/** A big friendly button with an icon beside its label. */
fun Context.button(label: String, icon: Int, color: Int = Color.WHITE, textSize: Float = 17f, action: () -> Unit) = words(label, textSize).apply {
    gravity = Gravity.CENTER
    minHeight = dp(56)
    setPadding(dp(16), dp(6), dp(18), dp(6))
    val image = context.getDrawable(icon)!!.mutate()
    if (color == SEA) {
        setTextColor(Color.WHITE)
        image.setTint(Color.WHITE)
    }
    setCompoundDrawablesRelativeWithIntrinsicBounds(image, null, null, null)
    compoundDrawablePadding = dp(8)
    pressable(color, 18, action)
}

/** A square button with only an icon. [label] is for screen readers. */
fun Context.iconButton(label: String, icon: Int, color: Int = Color.WHITE, action: () -> Unit) = ImageView(this).apply {
    setImageResource(icon)
    scaleType = ImageView.ScaleType.CENTER
    contentDescription = label
    pressable(color, 16, action)
}

/** One of several that share the width of a card. */
fun Context.smallButton(label: String, color: Int, action: () -> Unit) = words(label, 13f).apply {
    gravity = Gravity.CENTER
    pressable(color, 14, action)
    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }
}

/** The same with an icon. [name] is for screen readers. */
fun Context.toolButton(label: String, name: String, icon: Int, color: Int, action: () -> Unit) = smallButton(label, color, action).apply {
    textSize = 11f
    contentDescription = name
    setCompoundDrawablesWithIntrinsicBounds(null, context.getDrawable(icon), null, null)
    setPadding(0, dp(5), 0, dp(3))
    layoutParams.height = dp(52)
}

fun Context.row(vararg views: View) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    isBaselineAligned = false
    views.forEach(::addView)
}

/** Back, a title, and whatever goes at the end. */
fun Context.topBar(title: String, back: () -> Unit, vararg end: View) = row(
    iconButton("Back", R.drawable.ic_back, action = back).apply { layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)) },
    words(title, 24f).apply {
        setPadding(dp(14), 0, dp(8), 0)
        maxLines = 1
        layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
    },
    *end,
).apply { setPadding(dp(14), dp(10), dp(14), dp(6)) }

/** A picture as wide as its card, with the shape of a page. */
@SuppressLint("ViewConstructor") // Only made in code.
class PreviewView(context: Context) : ImageView(context) {
    init {
        scaleType = ScaleType.FIT_CENTER
        background = rounded(Color.WHITE, dp(12))
        clipToOutline = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width * 27 / 20)
    }
}

/** A square picture, as wide as there is room, but no more than [mostDp]. Its file has round corners already. */
@SuppressLint("ViewConstructor") // Only made in code.
class ArtView(context: Context, art: Int, private val mostDp: Int) : ImageView(context) {
    init {
        setImageResource(art)
        scaleType = ScaleType.FIT_CENTER
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, minOf(width, dp(mostDp)))
    }
}

/** A white card with a picture on top. The whole card is one button, except for [below]. */
fun Context.card(preview: PreviewView, label: String, below: View?, open: () -> Unit) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    elevation = dp(2).toFloat()
    setPadding(dp(8), dp(8), dp(8), dp(8))
    pressable(Color.WHITE, 20, open)
    contentDescription = label
    addView(preview, MATCH, WRAP)
    if (below != null) addView(below, MATCH, WRAP)
}
