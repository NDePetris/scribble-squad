package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import java.nio.ByteBuffer
import java.util.Random

/** Widths and spacing are in page pixels. A page's long edge is 2048. */
enum class Tool(val label: String, val widths: List<Float>, private val spacing: Float, val strokeAlpha: Int) {
    /** Many faint grainy dots, so going over a spot makes it darker. */
    PENCIL("Pencil", listOf(7f, 12f, 20f, 32f), spacing = 0.2f, strokeAlpha = 255),

    /** Solid within one stroke. The whole stroke is see-through, so paint is darker where two overlap. */
    MARKER("Marker", listOf(24f, 40f, 64f, 100f), spacing = 0.15f, strokeAlpha = 205),
    ;

    /** How far apart the points of a stroke are. */
    fun spacing(width: Float) = width * spacing

    fun paint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        if (this@Tool == PENCIL) {
            alpha = 70
            shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    /** Draws one step of a stroke, from one point to the next. */
    fun mark(canvas: Canvas, fromX: Float, fromY: Float, toX: Float, toY: Float, paint: Paint) = when (this) {
        PENCIL -> canvas.drawCircle(toX, toY, paint.strokeWidth / 2, paint)
        MARKER -> canvas.drawLine(fromX, fromY, toX, toY, paint)
    }

    private companion object {
        /** Paper texture, fixed to the page. It repeats every tile, so tiles join without a seam. */
        val grain: Bitmap by lazy {
            val size = PaintLayer.TILE
            val random = Random(1)
            val noise = IntArray(size * size) { random.nextInt(256) }
            fun at(x: Int, y: Int) = noise[y.mod(size) * size + x.mod(size)]
            val bytes = ByteArray(size * size) { i ->
                val x = i % size
                val y = i / size
                val soft = (at(x, y) + at(x + 1, y) + at(x, y + 1) + at(x + 1, y + 1)) / 4
                ((soft - 128) * 5 / 2 + 140).coerceIn(10, 255).toByte()
            }
            Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(ByteBuffer.wrap(bytes)) }
        }
    }
}
