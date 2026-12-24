package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.LruCache
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What the pattern brush and fill can paint with. Patterns repeat from the page's corner, so strokes line up. */
enum class Pattern(
    /** Written in saved pictures, so it never changes. */
    val id: Int,
    val label: String,
) {
    SOLID(0, "Solid"),
    RAINBOW(1, "Rainbow"),
    STRIPES(2, "Stripes"),
    DOTS(3, "Dots"),
    STARS(4, "Stars"),
    ;

    /** Null for a solid color. */
    fun shader(color: Int): Shader? {
        if (this == SOLID) return null
        val key = this to if (this == RAINBOW) 0 else color
        val bitmap = cache.get(key) ?: draw(color).also { cache.put(key, it) }
        return BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun draw(color: Int): Bitmap {
        val size = if (this == RAINBOW) RAINBOW_COLORS.size * BAND else SIZE
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (this == RAINBOW) {
            for ((i, band) in RAINBOW_COLORS.withIndex()) {
                paint.color = band
                canvas.drawRect(0f, i * BAND.toFloat(), size.toFloat(), (i + 1) * BAND.toFloat(), paint)
            }
            return bitmap
        }
        canvas.drawColor(background(color))
        paint.color = color
        val s = SIZE.toFloat()
        val corners = listOf(0f to 0f, s to 0f, 0f to s, s to s, s / 2 to s / 2)
        when (this) {
            STRIPES -> {
                paint.strokeWidth = s / 4
                for (x in listOf(-s, -s / 2, 0f, s / 2, s)) canvas.drawLine(x - s, 2 * s, x + 2 * s, -s, paint)
            }
            DOTS -> for ((x, y) in corners) canvas.drawCircle(x, y, s * 0.17f, paint)
            else -> for ((x, y) in corners) canvas.drawPath(star(x, y, s * 0.27f), paint)
        }
        return bitmap
    }

    /** A pale version of the color, or a darker one if the color is nearly white. */
    private fun background(color: Int): Int {
        fun mix(part: Int, toward: Int, share: Float) = (part + (toward - part) * share).toInt()
        val light = Color.luminance(color) > 0.8f
        val toward = if (light) 0 else 255
        val share = if (light) 0.22f else 0.68f
        return Color.rgb(mix(Color.red(color), toward, share), mix(Color.green(color), toward, share), mix(Color.blue(color), toward, share))
    }

    private fun star(x: Float, y: Float, radius: Float) = Path().apply {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) radius else radius * 0.45f
            val angle = i * PI / 5 - PI / 2
            val px = x + r * cos(angle).toFloat()
            val py = y + r * sin(angle).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }

    companion object {
        fun of(id: Int) = values().find { it.id == id }

        /** In page pixels. */
        private const val SIZE = 128
        private const val BAND = 32

        private val RAINBOW_COLORS = listOf(
            Color.rgb(235, 60, 60),
            Color.rgb(250, 150, 40),
            Color.rgb(255, 220, 60),
            Color.rgb(80, 185, 90),
            Color.rgb(50, 135, 230),
            Color.rgb(145, 85, 200),
        )

        private val cache = LruCache<Pair<Pattern, Int>, Bitmap>(16)
    }
}
