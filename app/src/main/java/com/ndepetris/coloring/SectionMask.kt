package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.ndepetris.coloring.core.SectionMap
import java.nio.ByteBuffer

/** Cuts paint to the shape of one section, tile by tile. Each tile's shape is made when it is first needed. */
internal class SectionMask(private val map: SectionMap, val section: Int, private val layer: PaintLayer) {
    private val looked = BooleanArray(layer.tileCount)
    private val covered = BooleanArray(layer.tileCount)

    /** Opaque outside the section. Null if there is nothing outside it in that tile. */
    private val outside = arrayOfNulls<Bitmap>(layer.tileCount)

    val byteCount get() = outside.count { it != null } * SIZE * SIZE

    /** Whether the section has any pixel in this tile. */
    fun covers(tile: Int): Boolean {
        look(tile)
        return covered[tile]
    }

    /** Removes everything outside the section from a tile that the section covers. */
    fun trim(canvas: Canvas, tile: Int) {
        look(tile)
        val shape = outside[tile] ?: return
        // Not DST_IN with the inside: Android draws paint through an opacity-only bitmap, and that would remove nothing.
        canvas.drawBitmap(shape, layer.left(tile).toFloat(), layer.top(tile).toFloat(), REMOVE)
    }

    private fun look(tile: Int) {
        if (looked[tile]) return
        looked[tile] = true
        val bytes = ByteArray(SIZE * SIZE)
        val count = map.mask(section, layer.left(tile), layer.top(tile), SIZE, bytes)
        covered[tile] = count > 0
        if (count == 0 || count == bytes.size) return
        for (i in bytes.indices) bytes[i] = bytes[i].toInt().inv().toByte()
        outside[tile] = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8)
            .apply { copyPixelsFromBuffer(ByteBuffer.wrap(bytes)) }
    }

    private companion object {
        const val SIZE = PaintLayer.TILE
        val REMOVE = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    }
}
