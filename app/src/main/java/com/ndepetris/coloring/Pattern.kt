package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.LruCache
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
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
    HEARTS(5, "Hearts"),
    CHECKS(6, "Checks"),
    ZIGZAG(7, "Zigzag"),
    WAVES(8, "Waves"),
    FLOWERS(9, "Flowers"),
    PAWS(10, "Paw prints"),
    GLITTER(11, "Glitter"),
    ;

    /** Null for a solid color. */
    fun shader(color: Int): Shader? {
        if (this == SOLID) return null
        val key = this to if (this == RAINBOW) 0 else color
        val bitmap = cache.get(key) ?: draw(color).also { cache.put(key, it) }
        return BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun draw(color: Int): Bitmap {
        val size = when (this) {
            RAINBOW -> RAINBOW_COLORS.size * BAND
            GLITTER -> GLITTER_SIZE
            else -> SIZE
        }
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
        if (this == GLITTER) {
            drawGlitter(canvas, paint, color)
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
            HEARTS -> for ((x, y) in corners) canvas.drawPath(heart(x, y, s * 0.24f), paint)
            CHECKS -> {
                // Where two stripes cross, the color is strongest.
                paint.alpha = 128
                canvas.drawRect(0f, 0f, s / 2, s, paint)
                canvas.drawRect(0f, 0f, s, s / 2, paint)
            }
            ZIGZAG -> canvas.drawRows(paint, s, Paint.Join.MITER) { x -> abs(x % (s / 2) - s / 4) - s / 8 }
            WAVES -> canvas.drawRows(paint, s, Paint.Join.ROUND) { x -> s / 9 * sin(x / s * 2 * PI).toFloat() }
            FLOWERS -> for ((x, y) in corners) {
                for (i in 0 until 5) {
                    val angle = i * 2 * PI / 5 - PI / 2
                    canvas.drawCircle(x + s * 0.13f * cos(angle).toFloat(), y + s * 0.13f * sin(angle).toFloat(), s * 0.1f, paint)
                }
                paint.color = background(color)
                canvas.drawCircle(x, y, s * 0.075f, paint)
                paint.color = color
            }
            PAWS -> for ((x, y) in corners) {
                canvas.drawOval(x - s * 0.13f, y - s * 0.02f, x + s * 0.13f, y + s * 0.18f, paint)
                for ((toeX, toeY) in listOf(-0.165f to -0.05f, -0.06f to -0.13f, 0.06f to -0.13f, 0.165f to -0.05f)) {
                    canvas.drawOval(x + s * (toeX - 0.047f), y + s * (toeY - 0.06f), x + s * (toeX + 0.047f), y + s * (toeY + 0.06f), paint)
                }
            }
            else -> for ((x, y) in corners) canvas.drawPath(star(x, y, s * 0.27f), paint)
        }
        return bitmap
    }

    /** Two lines across a square of the page, which go on where they left off in the next one. */
    private fun Canvas.drawRows(paint: Paint, s: Float, join: Paint.Join, height: (Float) -> Float) {
        val line = Path()
        for (row in listOf(-s / 4, s / 4, s * 3 / 4, s * 5 / 4)) {
            line.moveTo(-8f, row + height(s - 8))
            for (x in 0..s.toInt() + 8 step 4) line.lineTo(x.toFloat(), row + height(x.toFloat()))
        }
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = join
        paint.strokeWidth = s * 0.15f
        drawPath(line, paint)
    }

    /** Many small flakes that catch the light differently, and a few bright sparkles. Always the same ones. */
    private fun drawGlitter(canvas: Canvas, paint: Paint, color: Int) {
        val size = GLITTER_SIZE.toFloat()
        val random = Random(11)
        val shine = if (Color.luminance(color) > 0.8f) Color.rgb(150, 156, 176) else Color.WHITE // White on white wouldn't show.
        canvas.drawColor(color)
        /** Whatever hangs over an edge comes back on the other side, so that the squares fit together. */
        fun everywhere(shape: Path) {
            for (x in listOf(-size, 0f, size)) for (y in listOf(-size, 0f, size)) {
                canvas.save()
                canvas.translate(x, y)
                canvas.drawPath(shape, paint)
                canvas.restore()
            }
        }
        // All flakes of one shade together, so that a new color is ready at once.
        for ((toward, strength) in listOf(Color.BLACK to 0.28f, shine to 0.25f, Color.BLACK to 0.14f, shine to 0.5f, shine to 0.75f)) {
            paint.color = mix(color, toward, strength)
            val flakes = Path()
            repeat(130) {
                val x = random.nextFloat() * size
                val y = random.nextFloat() * size
                val turn = random.nextFloat() * PI
                val radius = 2.5f + random.nextFloat() * 3f
                for (i in 0 until 4) {
                    val px = x + radius * cos(turn + i * PI / 2).toFloat()
                    val py = y + radius * sin(turn + i * PI / 2).toFloat()
                    if (i == 0) flakes.moveTo(px, py) else flakes.lineTo(px, py)
                }
                flakes.close()
            }
            everywhere(flakes)
        }
        paint.color = mix(color, shine, 0.95f)
        val sparkles = Path()
        // One in each part of the square, so that no spot stays dull.
        for (i in 0 until 16) {
            val x = (i % 4 + 0.15f + 0.7f * random.nextFloat()) * size / 4
            val y = (i / 4 + 0.15f + 0.7f * random.nextFloat()) * size / 4
            val radius = 7f + random.nextFloat() * 9f
            for (point in 0 until 8) {
                val r = if (point % 2 == 0) radius else radius * 0.22f
                val px = x + r * cos(point * PI / 4).toFloat()
                val py = y + r * sin(point * PI / 4).toFloat()
                if (point == 0) sparkles.moveTo(px, py) else sparkles.lineTo(px, py)
            }
            sparkles.close()
        }
        everywhere(sparkles)
    }

    private fun mix(color: Int, toward: Int, share: Float): Int {
        fun part(from: Int, to: Int) = (from + (to - from) * share).toInt()
        return Color.rgb(part(Color.red(color), Color.red(toward)), part(Color.green(color), Color.green(toward)), part(Color.blue(color), Color.blue(toward)))
    }

    /** A pale version of the color, or a darker one if the color is nearly white. */
    private fun background(color: Int): Int {
        val light = Color.luminance(color) > 0.8f
        return if (light) mix(color, Color.BLACK, 0.22f) else mix(color, Color.WHITE, 0.68f)
    }

    private fun heart(x: Float, y: Float, radius: Float) = Path().apply {
        moveTo(x, y + radius)
        cubicTo(x - radius * 1.7f, y - radius * 0.1f, x - radius * 0.8f, y - radius * 1.3f, x, y - radius * 0.4f)
        cubicTo(x + radius * 0.8f, y - radius * 1.3f, x + radius * 1.7f, y - radius * 0.1f, x, y + radius)
        close()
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
        private const val GLITTER_SIZE = 256

        private val RAINBOW_COLORS = listOf(
            Color.rgb(235, 60, 60),
            Color.rgb(250, 150, 40),
            Color.rgb(255, 220, 60),
            Color.rgb(80, 185, 90),
            Color.rgb(50, 135, 230),
            Color.rgb(145, 85, 200),
        )

        private val cache = object : LruCache<Pair<Pattern, Int>, Bitmap>(4 * 1024 * 1024) {
            override fun sizeOf(key: Pair<Pattern, Int>, value: Bitmap) = value.allocationByteCount
        }
    }
}
