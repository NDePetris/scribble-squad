package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.hypot

/** Widths and spacing are in page pixels. A page's long edge is 2048. */
enum class Tool(
    /** Written in saved pictures, so it never changes. */
    val id: Int,
    val label: String,
    val widths: List<Float>,
    private val spacing: Float,
    val strokeAlpha: Int = 255,
) {
    /** Many faint grainy dots, so going over a spot makes it darker. */
    PENCIL(1, "Pencil", listOf(7f, 12f, 20f, 32f), spacing = 0.2f),

    /** Solid within one stroke. The whole stroke is see-through, so paint is darker where two overlap. */
    MARKER(2, "Marker", listOf(24f, 40f, 64f, 100f), spacing = 0.15f, strokeAlpha = 205),

    /** Soft dots that melt together. The width follows the finger's speed, up to these. */
    BRUSH(3, "Brush", listOf(36f, 60f, 96f, 150f), spacing = 0.08f),

    PATTERN(4, "Pattern", listOf(36f, 60f, 96f, 150f), spacing = 0.15f),

    /** Colors a whole section, so it has no widths. */
    FILL(5, "Fill", emptyList(), spacing = 0f),

    /** Its stroke is taken away from the paint. The printed lines aren't paint, so they stay. */
    ERASER(6, "Eraser", listOf(30f, 60f, 100f, 160f), spacing = 0.15f),

    /** Puts one [Sticker] down, this wide. */
    STICKER(7, "Stickers", listOf(160f, 256f, 384f, 512f), spacing = 0f),

    /** Takes the black off scratch art. What shows is painted then, in the colors that belong to that spot of the page. */
    SCRATCH(8, "Scratch", listOf(8f, 18f, 40f, 80f), spacing = 0.15f),
    ;

    /** Whether it paints wherever the finger goes. */
    val isBrush get() = this != FILL && this != STICKER

    /** Whether marks that lie on each other make a stroke darker. */
    val buildsUp get() = this == PENCIL || this == BRUSH

    /** How far apart the points of a stroke are. */
    fun spacing(width: Float) = width * spacing

    /** How many marks a tap makes. A single soft dot is too faint to see. */
    val tapMarks get() = if (this == BRUSH) 8 else 1

    /** For the marks of one stroke. */
    fun paint(color: Int, pattern: Pattern, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.color = if (this@Tool == ERASER || this@Tool == SCRATCH) Color.BLACK else color
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        when (this@Tool) {
            PENCIL -> {
                alpha = 70
                shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }
            BRUSH -> alpha = 60
            PATTERN -> shader = pattern.shader(color)
            else -> Unit
        }
    }

    /** For adding a finished stroke to the paint, and for showing it until then. */
    fun strokePaint() = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        alpha = strokeAlpha
        if (this@Tool == ERASER) xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }

    /** Draws one step of a stroke, from one point to the next. */
    fun mark(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float, width: Float, paint: Paint) = when (this) {
        PENCIL -> canvas.drawCircle(toX, toY, width / 2, paint)
        BRUSH -> {
            spot.set(toX - width / 2, toY - width / 2, toX + width / 2, toY + width / 2)
            canvas.drawBitmap(softDot, null, spot, paint)
        }
        else -> canvas.drawLine(fromX, fromY, toX, toY, paint)
    }

    companion object {
        /**
         * The look of all brushes, patterns, fills and stickers, saved with every stroke. If any of them changes, this goes up and
         * the old look stays for old strokes. BrushLookTest fails if a look changes by accident.
         */
        const val LOOK = 1

        fun of(id: Int) = values().find { it.id == id }

        /** Reused, so that drawing creates no garbage. */
        private val spot = RectF()

        /** Opaque in the middle, fading to nothing at the edge. */
        private val softDot: Bitmap by lazy {
            opacity(128) { x, y ->
                val fromMiddle = hypot(x - 63.5, y - 63.5) / 64
                val fade = ((1 - fromMiddle) / 0.55).coerceIn(0.0, 1.0)
                (255 * fade * fade * (3 - 2 * fade)).toInt()
            }
        }

        /** Paper texture, fixed to the page. */
        private val grain: Bitmap by lazy {
            val size = 256
            val random = Random(1)
            val noise = IntArray(size * size) { random.nextInt(256) }
            fun at(x: Int, y: Int) = noise[y.mod(size) * size + x.mod(size)]
            opacity(size) { x, y ->
                val soft = (at(x, y) + at(x + 1, y) + at(x, y + 1) + at(x + 1, y + 1)) / 4
                ((soft - 128) * 5 / 2 + 140).coerceIn(10, 255)
            }
        }

        private fun opacity(size: Int, at: (Int, Int) -> Int): Bitmap {
            val bytes = ByteArray(size * size) { at(it % size, it / size).toByte() }
            return Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(ByteBuffer.wrap(bytes)) }
        }
    }
}
