package com.ndepetris.coloring

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Puts finished pictures into the tablet's own photos. Either the whole photo gets there, or nothing. */
object Photos {
    const val ALBUM = "Scribble Squad"
    /** One question. Without the right to read, Android 9 doesn't let the app write either. */
    val PERMISSIONS = arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE)

    /** Only Android 9 asks. Later versions let every app add photos of its own. */
    fun needsPermission(context: Context) = Build.VERSION.SDK_INT <= 28 && PERMISSIONS.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** The whole page at its full size, as the coloring screen shows it. */
    fun draw(picture: ShownPicture): Bitmap {
        picture.painting.show(picture.artwork.tiles)
        picture.artwork.finish(picture.painting::repeat)
        val photo = Bitmap.createBitmap(picture.page.width, picture.page.height, Bitmap.Config.ARGB_8888)
        picture.painting.drawPage(Canvas(photo), picture.lines, picture.artwork.info.linesOnTop)
        return photo
    }

    /** Throws if it doesn't work. [name] has no ending. */
    fun save(context: Context, name: String, write: (OutputStream) -> Unit) = if (Build.VERSION.SDK_INT <= 28) saveFile(context, name, write) else insert(context, name, write)

    fun write(photo: Bitmap): (OutputStream) -> Unit = { if (!photo.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("The photo can't be written") }

    @Suppress("DEPRECATION") // The only way on Android 9.
    private fun saveFile(context: Context, name: String, write: (OutputStream) -> Unit) {
        val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
        if (!album.isDirectory && !album.mkdirs()) throw IOException("Can't make $album")
        val photo = generateSequence(1) { it + 1 }.map { File(album, if (it == 1) "$name.png" else "$name ($it).png") }.first { !it.exists() }
        val unfinished = File(album, ".${photo.name}.tmp") // Photo apps skip names with a dot.
        try {
            unfinished.outputStream().use(write)
            if (!unfinished.renameTo(photo)) throw IOException("Can't make $photo")
        } finally {
            unfinished.delete()
        }
        MediaScannerConnection.scanFile(context, arrayOf(photo.path), arrayOf("image/png"), null)
    }

    private fun insert(context: Context, name: String, write: (OutputStream) -> Unit) {
        val photos = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1) // Nobody sees it before it is whole.
        }
        val photo = photos.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Photos took no new picture")
        try {
            (photos.openOutputStream(photo) ?: throw IOException("Photos can't be written")).use(write)
            if (photos.update(photo, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) != 1) throw IOException("Photos lost the picture")
        } catch (e: Throwable) {
            runCatching { photos.delete(photo, null, null) }.onFailure(e::addSuppressed) // The first failure is the one that matters.
            throw e
        }
    }
}
