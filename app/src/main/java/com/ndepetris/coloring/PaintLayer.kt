package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Paint on the page, kept in square tiles. A tile exists only once something is painted on it,
 * and a stroke changes only the tiles it touches, so Android has little to send to the screen.
 */
internal class PaintLayer(pageWidth: Int, pageHeight: Int) {
    private val columns = (pageWidth + TILE - 1) / TILE
    private val rows = (pageHeight + TILE - 1) / TILE
    private val tiles = arrayOfNulls<Tile>(columns * rows)
    private val spare = ArrayList<Tile>()

    /** Memory held by the tiles, including emptied ones kept for later. */
    val byteCount get() = (tiles.count { it != null } + spare.size) * TILE * TILE * 4

    private class Tile {
        val bitmap: Bitmap = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
    }

    /** Calls [draw] with each tile that overlaps the given part of the page. Draw in page positions. */
    inline fun paint(left: Float, top: Float, right: Float, bottom: Float, draw: (Canvas) -> Unit) {
        val lastRow = min(rows - 1, floor(bottom / TILE).toInt())
        val lastColumn = min(columns - 1, floor(right / TILE).toInt())
        for (row in max(0, floor(top / TILE).toInt())..lastRow) {
            for (column in max(0, floor(left / TILE).toInt())..lastColumn) draw(tileCanvas(column, row))
        }
    }

    /** Draws this layer onto another canvas. */
    fun drawOn(canvas: Canvas, paint: Paint) = forEachTile { bitmap, left, top -> canvas.drawBitmap(bitmap, left, top, paint) }

    /** Adds this layer's paint to another one, and leaves this one empty. */
    fun moveTo(other: PaintLayer, paint: Paint) {
        forEachTile { bitmap, left, top ->
            other.tileCanvas((left / TILE).toInt(), (top / TILE).toInt()).drawBitmap(bitmap, left, top, paint)
        }
        clear()
    }

    /** Emptied tiles are kept for the next stroke, so drawing doesn't keep asking for memory. */
    fun clear() {
        for (i in tiles.indices) {
            val tile = tiles[i] ?: continue
            tiles[i] = null
            tile.bitmap.eraseColor(Color.TRANSPARENT)
            spare += tile
        }
    }

    private inline fun forEachTile(use: (Bitmap, Float, Float) -> Unit) {
        for (i in tiles.indices) {
            val tile = tiles[i] ?: continue
            use(tile.bitmap, (i % columns * TILE).toFloat(), (i / columns * TILE).toFloat())
        }
    }

    private fun tileCanvas(column: Int, row: Int): Canvas {
        val i = row * columns + column
        val tile = tiles[i] ?: (spare.removeLastOrNull() ?: Tile()).also {
            it.canvas.setMatrix(null)
            it.canvas.translate(-column * TILE.toFloat(), -row * TILE.toFloat())
            tiles[i] = it
        }
        return tile.canvas
    }

    companion object {
        const val TILE = 256
    }
}
