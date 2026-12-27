package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.ndepetris.coloring.core.PaintTile
import com.ndepetris.coloring.core.TileCopy
import java.nio.ByteBuffer
import java.nio.IntBuffer
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Paint on the page, kept in square tiles, numbered row by row. A tile exists only once something is painted
 * on it, and a stroke changes only the tiles it touches, so Android has little to send to the screen.
 */
internal class PaintLayer(pageWidth: Int, pageHeight: Int) {
    private val columns = (pageWidth + TILE - 1) / TILE
    private val rows = (pageHeight + TILE - 1) / TILE
    private val tiles = arrayOfNulls<Tile>(columns * rows)
    private val spare = ArrayList<Tile>()

    /** One tile's pixels, reused so that comparing and undoing create little garbage. */
    private val scratch by lazy { ByteArray(TILE_BYTES) }

    /** Memory held by the tiles, including emptied ones kept for later. */
    val byteCount get() = (tiles.count { it != null } + spare.size) * TILE_BYTES

    val tileCount get() = tiles.size

    fun has(tile: Int) = tiles[tile] != null

    /** The tiles that hold something. */
    val used get() = tiles.indices.filter { tiles[it] != null }

    private class Tile {
        val bitmap: Bitmap = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
    }

    fun left(tile: Int) = tile % columns * TILE
    fun top(tile: Int) = tile / columns * TILE

    /** Calls [use] with the number of each tile that overlaps the given part of the page. */
    inline fun tilesIn(left: Float, top: Float, right: Float, bottom: Float, use: (Int) -> Unit) {
        val lastRow = min(rows - 1, floor(bottom / TILE).toInt())
        val lastColumn = min(columns - 1, floor(right / TILE).toInt())
        for (row in max(0, floor(top / TILE).toInt())..lastRow) {
            for (column in max(0, floor(left / TILE).toInt())..lastColumn) use(row * columns + column)
        }
    }

    /** For drawing on a tile, in page positions. Makes the tile if it is empty. */
    fun canvas(tile: Int): Canvas = getOrMake(tile).canvas

    /** Draws this layer onto another canvas. */
    fun drawOn(canvas: Canvas, paint: Paint) {
        for (i in tiles.indices) {
            val tile = tiles[i] ?: continue
            canvas.drawBitmap(tile.bitmap, left(i).toFloat(), top(i).toFloat(), paint)
        }
    }

    /** Adds this layer's paint to the given tiles of another one, and leaves this one empty. */
    fun moveTo(other: PaintLayer, onto: Iterable<Int>, paint: Paint) {
        drawOnto(other, onto, paint)
        clear()
    }

    private fun drawOnto(other: PaintLayer, onto: Iterable<Int>, paint: Paint) {
        for (i in onto) {
            val tile = tiles[i] ?: continue
            other.canvas(i).drawBitmap(tile.bitmap, left(i).toFloat(), top(i).toFloat(), paint)
        }
    }

    /** Like [moveTo], but wherever this layer is solid, the other one's paint goes first. */
    fun replace(other: PaintLayer) {
        drawOnto(other, used, REMOVE)
        moveTo(other, used, PLAIN)
    }

    /** Emptied tiles are kept for the next stroke, so drawing doesn't keep asking for memory. */
    fun clear() = tiles.indices.forEach(::empty)

    /** The color of one pixel on the page. It is see-through where nothing is painted. */
    fun pixel(x: Int, y: Int): Int = tiles[y / TILE * columns + x / TILE]?.bitmap?.getPixel(x % TILE, y % TILE) ?: Color.TRANSPARENT

    /** Puts the pixels of a tile into [into], or returns false if it is empty. */
    fun read(tile: Int, into: IntArray): Boolean {
        val bitmap = tiles[tile]?.bitmap ?: return false
        bitmap.copyPixelsToBuffer(IntBuffer.wrap(into))
        return true
    }

    fun write(tile: Int, pixels: IntArray) = getOrMake(tile).bitmap.copyPixelsFromBuffer(IntBuffer.wrap(pixels))

    /** The exact pixels of a tile, or null if it is empty. */
    fun copy(tile: Int): ByteArray? = tiles[tile]?.let {
        ByteArray(TILE_BYTES).also { pixels -> it.bitmap.copyPixelsToBuffer(ByteBuffer.wrap(pixels)) }
    }

    /** Whether a tile looks different from an earlier [copy] of it. */
    fun differs(tile: Int, copy: ByteArray?): Boolean {
        val bitmap = tiles[tile]?.bitmap ?: return copy != null
        bitmap.copyPixelsToBuffer(ByteBuffer.wrap(scratch))
        return if (copy == null) scratch.any { it != 0.toByte() } else !scratch.contentEquals(copy)
    }

    fun restore(tile: Int, copy: TileCopy?) {
        if (copy == null) {
            empty(tile)
        } else {
            copy.read(scratch)
            getOrMake(tile).bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(scratch))
        }
    }

    /** A copy of everything, for saving. The numbers start at [first]. */
    fun copyAll(first: Int): List<PaintTile> = used.map { PaintTile(first + it, copy(it)!!) }

    fun restore(index: Int, tile: PaintTile) {
        tile.read(scratch)
        getOrMake(index).bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(scratch))
    }

    private fun empty(i: Int) {
        val tile = tiles[i] ?: return
        tiles[i] = null
        tile.bitmap.eraseColor(Color.TRANSPARENT)
        spare += tile
    }

    private fun getOrMake(i: Int): Tile = tiles[i] ?: (spare.removeLastOrNull() ?: Tile()).also {
        it.canvas.setMatrix(null)
        it.canvas.translate(-left(i).toFloat(), -top(i).toFloat())
        tiles[i] = it
    }

    companion object {
        const val TILE = 256
        const val TILE_BYTES = TILE * TILE * 4
        private val PLAIN = Paint()
        private val REMOVE = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    }
}
