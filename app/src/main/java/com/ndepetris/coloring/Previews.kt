package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import com.ndepetris.coloring.core.PaintTile
import com.ndepetris.coloring.core.PictureStore
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Small pictures for the galleries. A missing or outdated one is made again from the saved paint. That happens on its
 * own thread, and only the finished file goes to [savingThread], so previews never hold up a child's strokes.
 */
class Previews(private val store: PictureStore, private val savingThread: Executor) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = Executors.newSingleThreadExecutor()
    private val ready = object : LruCache<String, Bitmap>(MOST_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun show(view: ImageView, page: Page) = show(view, page.id) { page.loadCover().also { ready.put(page.id, it) } }

    fun show(view: ImageView, picture: PictureStore.Entry, page: Page) {
        val name = "${picture.id}/${picture.revision}"
        show(view, name) {
            val saved = picture.preview?.let { BitmapFactory.decodeFile(it.path) }
            if (saved != null && picture.isPreviewFresh) return@show saved.also { ready.put(name, it) }
            if (saved != null) put(view, name, saved) // The one from before, until the new one is made.
            make(picture, page)?.also { ready.put(name, it) } ?: saved ?: page.loadPreview()
        }
    }

    /** A view may show something else by the time its picture is ready, so [name] says what it waits for. */
    private fun show(view: ImageView, name: String, load: () -> Bitmap) {
        if (view.tag == name && view.drawable != null) return
        view.tag = name
        view.setImageBitmap(ready[name])
        if (view.drawable != null && ready[name] != null) return
        thread.execute {
            if (view.tag != name) return@execute
            try {
                put(view, name, load())
            } catch (_: Exception) { // An empty card still opens its picture.
            } catch (_: OutOfMemoryError) {
            }
        }
    }

    private fun put(view: ImageView, name: String, bitmap: Bitmap) = main.post { if (view.tag == name) view.setImageBitmap(bitmap) }

    /** Null if there is no saved paint. */
    internal fun make(picture: PictureStore.Entry, page: Page): Bitmap? {
        val (info, tiles) = store.readPaint(picture) ?: return null
        val preview = draw(page, tiles, info.linesOnTop)
        val bytes = ByteArrayOutputStream()
        @Suppress("DEPRECATION") // Its replacement needs Android 11.
        preview.compress(Bitmap.CompressFormat.WEBP, 85, bytes)
        savingThread.execute { store.savePreview(picture, bytes.toByteArray()) }
        return preview
    }

    /** Halves every tile twice, which stays smooth without loading the whole page at once. */
    private fun draw(page: Page, tiles: List<PaintTile>, linesOnTop: Boolean): Bitmap {
        val sheet = page.loadPreview()
        val preview = Bitmap.createBitmap(sheet.width, sheet.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(preview)
        canvas.drawColor(page.kind.paper)
        val hasLines = !page.kind.isOpen
        if (hasLines && !linesOnTop) canvas.drawBitmap(sheet, 0f, 0f, null)
        val pixels = ByteArray(PaintLayer.TILE_BYTES)
        val whole = Bitmap.createBitmap(PaintLayer.TILE, PaintLayer.TILE, Bitmap.Config.ARGB_8888)
        val half = Bitmap.createBitmap(PaintLayer.TILE / 2, PaintLayer.TILE / 2, Bitmap.Config.ARGB_8888)
        val halfCanvas = Canvas(half)
        val small = PaintLayer.TILE / 4
        val columns = (page.width + PaintLayer.TILE - 1) / PaintLayer.TILE
        val count = columns * ((page.height + PaintLayer.TILE - 1) / PaintLayer.TILE)
        fun draw(tile: PaintTile) {
            tile.read(pixels)
            whole.copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
            halfCanvas.drawBitmap(whole, null, Rect(0, 0, half.width, half.height), COPY)
            val left = tile.index % columns * small
            val top = tile.index % count / columns * small
            canvas.drawBitmap(half, null, Rect(left, top, left + small, top + small), SMOOTH)
        }
        val (paint, stickers) = tiles.partition { it.index < count }
        paint.forEach(::draw)
        if (hasLines && linesOnTop) canvas.drawBitmap(sheet, 0f, 0f, DARKEN)
        stickers.forEach(::draw)
        return preview
    }

    private companion object {
        const val MOST_BYTES = 16 * 1024 * 1024
        val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
        val COPY = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        val DARKEN = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) }
    }
}
