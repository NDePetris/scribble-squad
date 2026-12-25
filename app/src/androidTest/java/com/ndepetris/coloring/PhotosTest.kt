package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Environment
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

class PhotosTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Suppress("DEPRECATION")
    private val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), Photos.ALBUM)
    private val before = files()

    init {
        assumeTrue("later versions keep photos where a test can't look", Build.VERSION.SDK_INT == 28)
        Photos.PERMISSIONS.forEach { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it) }
    }

    private fun files() = album.list().orEmpty().toSet()

    @After
    fun removeNewPhotos() = (files() - before).forEach { File(album, it).delete() }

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
        val photo = BitmapFactory.decodeFile(File(album, (files() - before).single()).path)
        assertEquals(1517 to 2048, photo.width to photo.height)
        val colors = HashMap<Int, Int>()
        for (x in 0 until photo.width step 4) for (y in 0 until photo.height step 4) colors.merge(photo.getPixel(x, y), 1, Int::plus)
        assertTrue("paper, paint and lines", colors.entries.sortedByDescending { it.value }.take(3).map { it.key }.containsAll(listOf(Color.WHITE, Color.BLACK, COLORS.first().second)))
        app.finish()
    }

    @Test
    fun aFailureLeavesNothingAndNothingIsReplaced() {
        try {
            Photos.save(context, "test") { it.write(5); throw IOException("full") }
            fail()
        } catch (_: IOException) {
        }
        assertEquals(before, files())
        val dot = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        repeat(2) { Photos.save(context, "test", Photos.write(dot)) }
        assertEquals(setOf("test.png", "test (2).png"), files() - before)
    }
}
