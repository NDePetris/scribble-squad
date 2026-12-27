package com.ndepetris.coloring

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Debug
import android.system.Os
import android.util.Log
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.Action
import com.ndepetris.coloring.core.PaintTile
import com.ndepetris.coloring.core.PictureStore
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ReplayTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.filesDir, "replay-test")
    private val thread = ScheduledThreadPoolExecutor(1)
    private val store = PictureStore(folder, thread, canPaint = Painting::canRepeat)
    private val sea = loadPacks(context.assets).flatMap { it.pages }.single { it.id == "generated/under-the-sea" }
    private val sections = sea.loadSections()

    @After
    fun cleanUp() {
        thread.shutdownNow()
        folder.deleteRecursively()
    }

    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()

    /** Every tool, slow and fast, with something undone. */
    private fun scribble(painting: Painting, i: Int): Action? {
        if (i % 5 == 4) return painting.fill(100f + i * 97 % 1300, 100f + i * 211 % 1800, COLORS[i % COLORS.size].second, Pattern.values()[i % Pattern.values().size])
        if (i % 7 == 3) {
            painting.holdSticker(Sticker.values()[i % 36], COLORS[i % COLORS.size].second, 2 + i % 2, 300f + i * 131 % 900, 300f + i * 173 % 1400)
            return painting.finishSticker()
        }
        val tool = if (i % 6 == 5) Tool.ERASER else Tool.values().filter { it.isBrush }.let { it[i % it.size] }
        var x = 200f + i * 131 % 1100
        var y = 200f + i * 173 % 1500
        painting.startStroke(Brush(tool, COLORS[i % COLORS.size].second, Pattern.STARS, i % tool.widths.size, i % 3 == 0), x, y, 0)
        for (step in 1..20) {
            x += (step * 7 + i) % 29 - 9
            y += (step * 5 + i) % 23 - 7
            painting.moveStroke(x, y, step * (3L + i % 20))
        }
        return painting.finishStroke()
    }

    /** Colors a picture, leaves it, and returns its paint. */
    private fun color(actions: Int): List<PaintTile> {
        val picture = onThread { store.startNew(sea.sheet(sections)) }
        val painting = Painting(sections)
        for (i in 0 until actions) {
            scribble(painting, i)?.let(picture.saver::painted)
            if (i % 7 == 6 && painting.undo()) picture.saver.undone()
            if (i == actions / 2) picture.saver.savePaint(painting.copyPaint())
        }
        val paint = painting.copyPaint()
        picture.saver.close(paint)
        onThread { }
        return paint
    }

    private fun read() = ShownPicture(sea, onThread { store.artwork(store.pictures().first())!! }, Painting(sections, mostUndoBytes = 0), sea.loadLines())

    private fun List<PaintTile>.pixels() = associate { tile -> tile.index to ByteArray(PaintLayer.TILE_BYTES).also(tile::read) }.filterValues { pixels -> pixels.any { it != 0.toByte() } }

    private fun assertSame(expected: List<PaintTile>, painting: Painting) {
        val there = expected.pixels()
        val here = painting.copyPaint().pixels()
        assertEquals(there.keys, here.keys)
        for ((tile, pixels) in there) assertArrayEquals("tile $tile", pixels, here[tile])
    }

    private fun files() = folder.walk().filter { it.isFile && !it.name.startsWith("preview") }.associate { it.path to it.readBytes().toList() }

    /** Watches like the screen does. */
    private inner class Watcher(val picture: ShownPicture) {
        var frames = 0
        var last: Bitmap? = null
        var ended = CountDownLatch(1)
        val replayer: Replayer = Replayer(picture, ::show) { ended.countDown() }

        private fun show(frame: Bitmap) {
            frames++
            last?.let(replayer::giveBack)
            last = frame
        }

        fun play(): Double {
            ended = CountDownLatch(1)
            val start = System.nanoTime()
            replayer.play()
            assertTrue(ended.await(60, TimeUnit.SECONDS))
            return (System.nanoTime() - start) / 1e9
        }
    }

    /** From the first touch to the gallery, the photo and the replay: each shows what the canvas showed. */
    @Test
    fun theArtStudioLooksTheSameEverywhere() {
        for (page in loadPacks(context.assets).single { it.id == "art-studio" }.pages.filter { it.id.substringAfter('/') in listOf("kaleidoscope", "rainbow-scratch") }) {
            val blank = page.loadSections()
            val lines = page.loadLines()
            val picture = onThread { store.startNew(page.sheet(blank)) }
            val painting = Painting(blank, kind = page.kind)
            fun save(action: Action?) = picture.saver.painted(action!!)
            fun stroke(tool: Tool, vararg at: Float) {
                painting.startStroke(Brush(tool, Color.BLUE, Pattern.GLITTER, 3, true), at[0], at[1], 0)
                for (i in 2 until at.size step 2) painting.moveStroke(at[i], at[i + 1], i * 200L)
                save(painting.finishStroke())
            }
            if (page.kind.reveal == null) {
                stroke(Tool.BRUSH, 900f, 200f, 1200f, 500f)
                stroke(Tool.PATTERN, 700f, 700f, 1200f, 300f)
                save(painting.fill(30f, 30f, Color.YELLOW, Pattern.SOLID))
            } else {
                stroke(Tool.SCRATCH, 100f, 100f, 1400f, 1900f)
            }
            painting.holdSticker(Sticker.ROCKET, 0, 2, 1100f, 900f)
            save(painting.finishSticker())
            picture.saver.savePaint(painting.copyPaint())
            stroke(Tool.ERASER, 1000f, 900f, 1200f, 860f)
            val paint = painting.copyPaint()
            picture.saver.close(paint)
            onThread { }

            fun drawn(width: Int, height: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                painting.drawPage(Canvas(it).apply { scale(height.toFloat() / page.height, height.toFloat() / page.height) }, lines, true)
            }
            fun shown() = ShownPicture(page, onThread { store.artwork(store.pictures().first())!! }, Painting(blank, mostUndoBytes = 0, page.kind), lines)
            assertTrue("${page.id} photo", drawn(page.width, page.height).sameAs(shown().let { it.artwork.use { _ -> Photos.draw(it) } }))
            val preview = Previews(store, thread).make(onThread { store.pictures().first() }, page)!!
            assertEquals(page.width / 4 to page.height / 4, preview.width to preview.height)
            val small = Bitmap.createScaledBitmap(drawn(page.width, page.height), preview.width, preview.height, true)
            var different = 0
            for (y in 0 until preview.height) for (x in 0 until preview.width) {
                val a = preview.getPixel(x, y)
                val b = small.getPixel(x, y)
                if (maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b))) > 60) different++
            }
            assertTrue("$different of the preview", different < preview.width * preview.height / 100)
            val watcher = Watcher(shown())
            watcher.play()
            assertSame(paint, watcher.picture.painting)
            assertTrue("the last frame", drawn(Replayer.FRAME_HEIGHT * page.width / page.height, Replayer.FRAME_HEIGHT).sameAs(watcher.last))
            watcher.replayer.stop()
            // And from the log alone.
            assertSame(paint, Painting(blank, kind = page.kind).apply { open(onThread { store.openLatest(page.sheet(blank)) }) })
        }
    }

    @Test
    fun aReplayEndsExactlyOnThePictureAndChangesNothing() {
        val paint = color(24)
        val before = files()
        val watcher = Watcher(read())
        val expected = Bitmap.createBitmap(Replayer.FRAME_HEIGHT * sea.width / sea.height, Replayer.FRAME_HEIGHT, Bitmap.Config.ARGB_8888)
        Painting(sections).apply { show(paint) }.drawPage(Canvas(expected).apply { scale(expected.height.toFloat() / sea.height, expected.height.toFloat() / sea.height) }, sea.loadLines(), true)
        repeat(2) {
            val seconds = watcher.play()
            Log.i("ReplayTest", "24 actions played in %.1f s with ${watcher.frames} frames".format(seconds))
            Log.i("ReplayTest", "strokes until %d ms, finished picture after %d ms".format(watcher.replayer.strokesMs, watcher.replayer.totalMs))
            assertTrue("$seconds seconds", seconds > 3)
            assertSame(paint, watcher.picture.painting)
            assertTrue("the last frame is the finished picture", expected.sameAs(watcher.last))
            assertEquals("no copies for undoing", 0, watcher.picture.painting.undoBytes)
        }
        watcher.replayer.stop()
        assertEquals(before, files())
        assertClosed(watcher.picture)
    }

    @Test
    fun aPhotoShowsTheStickers() {
        val paint = color(24)
        val lines = sea.loadLines()
        fun drawn(tiles: List<PaintTile>) = Bitmap.createBitmap(sea.width, sea.height, Bitmap.Config.ARGB_8888).also { Painting(sections).apply { show(tiles) }.drawPage(Canvas(it), lines, true) }
        val photo = Photos.draw(read())
        assertTrue(photo.sameAs(drawn(paint)))
        assertFalse(photo.sameAs(drawn(paint.filter { it.index < 48 })))
    }

    /** It must end in time even if this computer can't paint it all in time. */
    @Test
    fun aLongPictureTakesThirtySeconds() {
        val paint = color(InstrumentationRegistry.getArguments().getString("actions", "100").toInt())
        val watcher = Watcher(read())
        val seconds = watcher.play()
        Log.i("ReplayTest", "strokes until %d ms, finished picture after %d ms".format(watcher.replayer.strokesMs, watcher.replayer.totalMs))
        Log.i("ReplayTest", "${watcher.picture.artwork.steps} steps played in %.1f s with ${watcher.frames} frames".format(seconds))
        assertTrue("$seconds seconds", seconds in 29.0..38.0)
        assertSame(paint, watcher.picture.painting)
        watcher.replayer.stop()
    }

    /** The screen may be busy just when the replay ends. */
    @Test
    fun theFinishedPictureArrivesEvenIfTheScreenIsSlow() {
        val paint = color(2)
        val picture = read()
        val kept = LinkedBlockingQueue<Bitmap>()
        val ended = Semaphore(0)
        val replayer = Replayer(picture, { kept += it }, ended::release)
        // The screen keeps every frame. A slow computer may need more than one replay to fill them all.
        do replayer.play() while (ended.tryAcquire(20, TimeUnit.SECONDS))
        assertEquals("it waits", Replayer.FRAMES, kept.size)
        replayer.giveBack(kept.take())
        assertTrue(ended.tryAcquire(20, TimeUnit.SECONDS))
        assertEquals(Replayer.FRAMES, kept.size)
        assertSame(paint, picture.painting)
        val last = kept.last()
        val expected = Bitmap.createBitmap(last.width, last.height, Bitmap.Config.ARGB_8888)
        Painting(sections).apply { show(paint) }.drawPage(Canvas(expected).apply { scale(expected.height.toFloat() / sea.height, expected.height.toFloat() / sea.height) }, sea.loadLines(), true)
        assertTrue(expected.sameAs(last))
        replayer.stop()
    }

    @Test
    fun playingAgainAndAgainNeedsNoMoreMemory() {
        color(6)
        val watcher = Watcher(read())
        val sizes = List(5) {
            watcher.play()
            assertEquals("the others are free again", Replayer.FRAMES - 1, watcher.replayer.freeFrames)
            Runtime.getRuntime().gc()
            Debug.getNativeHeapAllocatedSize() / 1024 / 1024
        }
        Log.i("ReplayTest", "MB of native memory after each of 5 plays: $sizes")
        assertTrue("$sizes MB", sizes.last() - sizes.first() < 8)
        watcher.replayer.stop()
    }

    /** The paintbrush gets thinner when it is fast, so it must get the child's times and not those of the replay. */
    @Test
    fun paintingLittleByLittleGivesTheSamePixels() {
        for (i in 0 until 14) {
            val action = scribble(Painting(sections), i) ?: continue
            val whole = Painting(sections, 0).apply { repeat(action) }
            val slow = Painting(sections, 0)
            val step = slow.Repeat(action)
            for (time in listOf(0, 1, 8, 9, 40, 41, 200)) step.advanceTo(time)
            while (!step.finish()) Unit
            assertSame(whole.copyPaint(), slow)
        }
    }

    @Test
    fun stoppingIsPromptAndLetsGoOfEverything() {
        color(300)
        val threads = replays().size
        for (wait in listOf(0L, 5L, 50L, 400L, 1500L)) {
            val watcher = Watcher(read())
            watcher.replayer.play()
            watcher.replayer.play() // The second tap of a double tap.
            Thread.sleep(wait)
            watcher.replayer.stop()
            val stopped = System.nanoTime()
            val end = stopped + 10_000_000_000 // It finishes the frame it is drawing, which takes seconds on an emulator without KVM. The log has the real time.
            while (replays().size > threads) {
                assertTrue("still playing after $wait ms: ${replays().values.map { it.toList() }}", System.nanoTime() < end)
                Thread.sleep(20)
            }
            Log.i("ReplayTest", "stopped after $wait ms, gone in %.0f ms".format((System.nanoTime() - stopped) / 1e6))
            assertEquals("no buttons after leaving", 1, watcher.ended.count)
            assertClosed(watcher.picture)
            watcher.replayer.play()
            assertEquals(threads, replays().size)
        }
    }

    private fun replays() = Thread.getAllStackTraces().filterKeys { it.name == "replay" }

    private fun assertClosed(picture: ShownPicture) {
        try {
            picture.artwork.step(0)
        } catch (_: IOException) {
            return
        }
        fail("the log is still open")
    }

    private fun openLogs() = File("/proc/self/fd").listFiles().orEmpty().count { runCatching { Os.readlink(it.path) }.getOrDefault("").contains("/actions-") }

    @Test
    fun leavingWhileAReplayLoadsCancelsIt() {
        val app = AppDriver()
        app.tap("First Sheets")
        app.tap("Castle Hill")
        val page = app.waitForColoring().page
        app.tap("Fill")
        app.tapPage(page)
        app.tap("Home")
        app.tap("My Pictures")
        app.look("Play Castle Hill")
        app.onSavingThread { }
        val logs = openLogs()
        // Once stopped before anything is read, and once between reading the picture and loading the sheet.
        for (busy in listOf(MainActivity.savingThread, MainActivity.lookingThread)) {
            val goOn = CountDownLatch(1)
            busy.execute { goOn.await() }
            app.tap("Play Castle Hill")
            if (busy == MainActivity.lookingThread) app.onSavingThread { assertEquals("the log is open", logs + 1, openLogs()) }
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            app.waitFor("the background") { if (app.main.window.decorView.visibility != View.VISIBLE) true else null }
            goOn.countDown()
            app.onSavingThread { }
            MainActivity.lookingThread.submit {}.get()
            app.onScreen { }
            assertTrue(app.onScreen { app.main.screen is PicturesScreen })
            assertEquals("nothing stays open", logs, openLogs())
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            app.waitFor("the app") { if (app.main.hasWindowFocus()) true else null }
        }
        app.tap("Play Castle Hill")
        app.waitFor("the replay") { app.main.screen as? ReplayScreen }
        app.finish()
    }

    @Test
    fun aChildPlaysAPictureAgainAndGoesBack() {
        val app = AppDriver()
        app.tap("First Sheets")
        app.tap("Castle Hill")
        val page = app.waitForColoring().page
        app.tap("Fill")
        app.tapPage(page)
        app.tap("Home") // At once, while the picture is still being saved.
        app.tap("My Pictures")
        app.tap("Play Castle Hill")
        repeat(2) {
            app.waitFor("the end") { app.find("Play Again") }
            assertTrue(app.onScreen { (app.main.screen as ReplayScreen).frames.shown != null })
            if (it == 0) app.tap("Play Again")
            if (it == 0) assertEquals(null, app.onScreen { app.find("Play Again") })
        }
        app.tap("Done")
        app.waitFor("the gallery") { app.main.screen as? PicturesScreen }

        app.tap("Play Castle Hill")
        app.waitFor("the replay") { app.main.screen as? ReplayScreen }
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        app.waitFor("the end of it") { app.main.screen as? PicturesScreen }
        assertFalse(app.onScreen { app.main.screen is ReplayScreen })
        app.finish()
    }
}
