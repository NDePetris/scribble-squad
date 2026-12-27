package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.PictureStore
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.zip.CRC32
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.filesDir, "gallery-test")
    private val thread = ScheduledThreadPoolExecutor(1)
    private val store = PictureStore(folder, thread, canPaint = Painting::canRepeat)
    private val previews = Previews(store, thread)
    private val pages = loadPacks(context.assets).flatMap { it.pages }
    private val sea = pages.single { it.id == "generated/under-the-sea" }

    @After
    fun cleanUp() {
        thread.shutdownNow()
        folder.deleteRecursively()
    }

    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()

    /** Recorded with build 8: every tool, saved paint, an undo and redo, and four actions after the paint. */
    @Test
    fun aPictureFromBuild8OpensExactly() = assertOpensExactly("build-8", "3a46de64-0e4d-492c-bee2-8f1060119b1f", 11, linesOnTop = false, "6878c655")

    /**
     * Recorded with build 15: patterns, stickers over each other and partly erased, inside and outside of a section,
     * some in the saved paint and some in the nine actions after it, and two undos and a redo.
     */
    @Test
    fun aPictureFromBuild15OpensExactly() = assertOpensExactly("build-15", "4c1b6727-8afb-4273-ab90-6fefd810ef9b", 16, linesOnTop = true, "2d8fc76d")

    private fun assertOpensExactly(build: String, id: String, actions: Int, linesOnTop: Boolean, look: String) {
        assertEquals(1517 to 2048, sea.width to sea.height)
        assertEquals("8ab8dde0ed944497bcf936eca1f4053e184190f6dbad9cc2931a78836bee47f7", sha256("lines.png"))
        assertEquals("b444e4345f14095f77f202691671062ed6c3f92dfb8a9f99ef2843f901adae8e", sha256("sections.bin"))
        val saved = File(folder, id).apply { mkdirs() }
        for (name in listOf("actions-0.log", "paint-7.bin")) {
            instrumentation.context.assets.open("$build/$name").use { from -> File(saved, name).outputStream().use { from.copyTo(it) } }
        }
        val sections = sea.loadSections()
        val picture = onThread { store.openLatest(sea.sheet(sections)) }
        assertEquals("not a new picture", saved, picture.folder)
        assertEquals(actions, picture.saver.completed)
        assertFalse(picture.saver.needsPaint)
        assertEquals(linesOnTop, picture.info.linesOnTop)
        val painting = Painting(sections).apply { open(picture) }
        val crc = CRC32()
        val pixels = ByteArray(PaintLayer.TILE_BYTES)
        for (tile in painting.copyPaint()) {
            tile.read(pixels)
            if (pixels.all { it == 0.toByte() }) continue
            crc.update(tile.index)
            crc.update(pixels)
        }
        // Another Android version may round the brushes differently.
        if (Build.VERSION.SDK_INT == 28) assertEquals(look, "%08x".format(crc.value))
    }

    private fun sha256(name: String): String = context.assets.open("packs/${sea.id}/$name").use { MessageDigest.getInstance("SHA-256").digest(it.readBytes()) }
        .joinToString("") { "%02x".format(it) }

    @Test
    fun previewsShowThePictureAndAreMadeAgain() {
        val sections = sea.loadSections()
        val picture = onThread { store.startNew(sea.sheet(sections)) }
        val painting = Painting(sections)
        fun fill(color: Int) {
            picture.saver.painted(painting.fill(700f, 750f, color, Pattern.SOLID)!!)
            picture.saver.savePaint(painting.copyPaint())
            onThread { }
        }
        fun entry() = onThread { store.pictures().single() }
        fun colorOf(preview: Bitmap) = preview.getPixel(700 / 4, 750 / 4)
        fun assertColor(expected: Int, preview: Bitmap) {
            val found = colorOf(preview)
            val off = listOf(Color.red(expected) - Color.red(found), Color.green(expected) - Color.green(found), Color.blue(expected) - Color.blue(found))
            assertTrue("${Integer.toHexString(found)} instead of ${Integer.toHexString(expected)}", off.all { it in -12..12 })
        }

        fill(Color.rgb(200, 40, 90))
        assertColor(Color.rgb(200, 40, 90), previews.make(entry(), sea)!!)
        onThread { }
        assertTrue(entry().isPreviewFresh)
        assertColor(Color.rgb(200, 40, 90), BitmapFactory.decodeFile(entry().preview!!.path))
        val frame = BitmapFactory.decodeFile(entry().preview!!.path).let { preview -> (0..12).minOf { Color.red(preview.getPixel(it, 256)) } }
        assertTrue("the printed line shows", frame < 100)

        fill(Color.rgb(30, 160, 60))
        assertFalse(entry().isPreviewFresh)
        assertColor(Color.rgb(30, 160, 60), previews.make(entry(), sea)!!)
        onThread { }
        assertEquals(1, picture.folder.list()!!.count { it.startsWith("preview") })

        painting.holdSticker(Sticker.HEART, Color.rgb(20, 60, 200), 1, 700f, 750f)
        picture.saver.painted(painting.finishSticker()!!)
        picture.saver.savePaint(painting.copyPaint())
        onThread { }
        assertColor(Color.rgb(20, 60, 200), previews.make(entry(), sea)!!)
        onThread { }
        assertTrue(entry().isPreviewFresh)
    }

    /** Only the Fire tablets can say how fast they are, but nothing here should grow with the size of the pictures. */
    @Test
    fun fiftyPicturesListQuickly() {
        val sections = sea.loadSections()
        val painting = Painting(sections).apply {
            fill(700f, 750f, Color.RED, Pattern.STARS)
            fill(700f, 300f, Color.BLUE, Pattern.DOTS)
        }
        val paint = painting.copyPaint()
        val fill = Painting(sections).fill(700f, 750f, Color.RED, Pattern.STARS)!!
        repeat(50) {
            val picture = onThread { store.startNew(sea.sheet(sections)) }
            repeat(20) { picture.saver.painted(fill) }
            picture.saver.close(paint)
        }
        onThread { }
        var time = System.nanoTime()
        fun lap() = ((System.nanoTime() - time) / 1_000_000).also { time = System.nanoTime() }
        val pictures = onThread { store.pictures() }
        val listing = lap()
        assertEquals(50, pictures.size)
        pictures.take(12).forEach { previews.make(it, sea) }
        val making = lap() / 12
        onThread { }
        val ready = onThread { store.pictures() }.filter { it.isPreviewFresh }
        assertEquals(12, ready.size)
        lap()
        ready.forEach { BitmapFactory.decodeFile(it.preview!!.path) }
        val loading = lap()
        val size = ready.first().preview!!.length() / 1024
        Log.i("GalleryTest", "50 pictures listed in $listing ms. Making a preview takes $making ms, and loading 12 takes $loading ms. One is $size KB.")
        assertTrue("listing took $listing ms", listing < 5000)
    }
}
