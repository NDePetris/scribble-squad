package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.SheetProcessor
import java.io.IOException

/** A letter page scanned at 600 dpi has 34 million pixels. Anything much bigger is a mistake or a poster. */
const val MOST_PIXELS = 50_000_000L

class TooLargeException(message: String) : IOException(message)

/**
 * Reads a picture that a parent wants to color, upright and with software pixels. It is made smaller while it is read,
 * so a big photo never takes its full size in memory. Its long edge keeps at least the size of a page if it can.
 */
fun readPicture(source: ImageDecoder.Source): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
    val width = info.size.width
    val height = info.size.height
    if (width.toLong() * height > MOST_PIXELS) throw TooLargeException("$width x $height is too large")
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.setTargetSampleSize((maxOf(width, height) / SheetProcessor.LONG_EDGE).coerceAtLeast(1))
}

/** One row at a time, so that the colors aren't in memory a second time. */
fun Bitmap.toGray(): GrayImage {
    val gray = ByteArray(width * height)
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        GrayImage.fromArgb(width, 1, row).pixels.copyInto(gray, y * width)
    }
    return GrayImage(width, height, gray)
}
