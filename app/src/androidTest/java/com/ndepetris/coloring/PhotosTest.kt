package com.ndepetris.coloring

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

class PhotosTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Suppress("DEPRECATION")
    private val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), Photos.ALBUM)

    private class Photo(val name: String, val isPending: Boolean, val read: () -> InputStream, val delete: () -> Unit) {
        override fun toString() = name + if (isPending) " (pending)" else ""
    }

    init {
        assumeTrue("Android 10 can't list unfinished photos in the same way", Build.VERSION.SDK_INT != 29)
        if (Build.VERSION.SDK_INT == 28) Photos.PERMISSIONS.forEach { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it) }
    }

    /** Also unfinished ones. */
    private fun all(): List<Photo> {
        if (Build.VERSION.SDK_INT == 28) return album.listFiles().orEmpty().map { Photo(it.name, it.name.startsWith("."), it::inputStream, it::delete) }
        val photos = context.contentResolver
        val query = Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Images.Media.RELATIVE_PATH} = ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("${Environment.DIRECTORY_PICTURES}/${Photos.ALBUM}/"))
        }
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.IS_PENDING)
        return photos.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, query, null)!!.use { rows ->
            generateSequence { rows.takeIf { it.moveToNext() } }.map {
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it.getLong(0))
                Photo(it.getString(1), it.getInt(2) == 1, { photos.openInputStream(uri)!! }, { photos.delete(uri, null, null) })
            }.toList()
        }
    }

    private val before = all().map { it.name }
    private fun new() = all().filter { it.name !in before }

    @After
    fun removeNewPhotos() = new().forEach { it.delete() }

    @Test
    fun aPhotoIsTheWholePage() {
        val app = AppDriver()
        app.tap("First Sheets")
        app.tap("Castle Hill")
        val page = app.waitForColoring().page
        app.tap("Fill")
        app.tapPage(page)
        app.tap("Home") // At once, while the picture is still being saved.
        app.tap("My Pictures")
        app.tap("Save Castle Hill to Photos")
        app.onScreen { app.find("Save Castle Hill to Photos")!!.performClick() } // A double tap makes one photo.
        app.waitFor("the message") { app.find("Saved to Photos") }
        val photo = new().single().read().use(BitmapFactory::decodeStream)
        assertEquals(1517 to 2048, photo.width to photo.height)
        val colors = HashMap<Int, Int>()
        for (x in 0 until photo.width step 4) for (y in 0 until photo.height step 4) colors.merge(photo.getPixel(x, y), 1, Int::plus)
        assertTrue("paper, paint and lines", colors.entries.sortedByDescending { it.value }.take(3).map { it.key }.containsAll(listOf(Color.WHITE, Color.BLACK, COLORS.first().second)))
        app.finish()
    }

    @Test
    fun aFailureLeavesNothingAndNothingIsReplaced() {
        val dot = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        for (failure in listOf(IOException("full"), OutOfMemoryError("test"))) {
            try {
                Photos.save(context, "test") {
                    Photos.write(dot)(it)
                    it.flush()
                    assertTrue("nobody else sees it yet: ${new()}", new().single().isPending)
                    throw failure
                }
                fail()
            } catch (e: Throwable) {
                assertSame(failure, e)
            }
            assertEquals("nothing is left", emptyList<String>(), new().map { it.toString() })
        }
        val red = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        Photos.save(context, "test", Photos.write(red))
        repeat(2) { Photos.save(context, "test", Photos.write(dot)) }
        assertEquals("${new()}", 3, new().map { it.name }.distinct().size)
        assertTrue("${new()}", new().none { it.isPending } && new().any { it.name == "test.png" })
        val first = new().single { it.name == "test.png" }.read().use(BitmapFactory::decodeStream)
        assertEquals("the first is still itself", Color.RED, first.getPixel(0, 0))
    }
}
