package com.ndepetris.coloring

import android.graphics.Color
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.Picture
import com.ndepetris.coloring.core.PictureStore
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Random
import java.util.concurrent.ScheduledThreadPoolExecutor
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Saved pictures must open with exactly the same pixels, on the full-size page. */
class SavingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val arguments = InstrumentationRegistry.getArguments()
    private val sections = context.assets.open("packs/generated/under-the-sea/sections.bin").buffered().use { SectionMap.read(it, WIDTH, HEIGHT) }
    private val sheet = Sheet("test/fish", 1, WIDTH, HEIGHT, sections.checksum)
    private val folder = File(context.filesDir, "saving-test")
    private val thread = ScheduledThreadPoolExecutor(1)
    private val store = PictureStore(folder, thread, canPaint = Painting::canRepeat)

    @After
    fun cleanUp() {
        thread.shutdownNow()
        if (arguments.getString("round") == null) folder.deleteRecursively()
    }

    /** Colors like a child, always the same way for the same [seed]. */
    private inner class Child(seed: Long, val picture: Picture?) {
        private val random = Random(seed)
        val painting = Painting(sections).apply { picture?.let(::open) }

        /** Actions that changed the picture. */
        var count = 0

        fun act() {
            val color = Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
            val x = random.nextInt(WIDTH).toFloat()
            val y = random.nextInt(HEIGHT).toFloat()
            when (random.nextInt(11)) {
                0, 1 -> if (painting.undo()) done { picture?.saver?.undone() }
                2 -> if (painting.redo()) done { picture?.saver?.redone() }
                3, 4 -> painting.fill(x, y, color, Pattern.values()[random.nextInt(12)])?.let { done { picture?.saver?.painted(it) } }
                5 -> {
                    painting.holdSticker(Sticker.values()[random.nextInt(36)], color, random.nextInt(4), x, y)
                    val action = if (random.nextBoolean()) painting.finishSticker() else {
                        painting.dropSticker()
                        painting.loosePlace = painting.loosePlace?.copy(width = 100f + random.nextInt(600), angle = random.nextInt(360) - 180f)
                        painting.settleSticker()
                    }
                    action?.let { done { picture?.saver?.painted(it) } }
                }
                else -> {
                    val tool = (Tool.values().filter { it.isBrush })[random.nextInt(5)]
                    val pattern = Pattern.values()[1 + random.nextInt(11)]
                    var time = 5_000_000_000 + random.nextInt(1000)
                    painting.startStroke(Brush(tool, color, pattern, random.nextInt(4), random.nextInt(3) > 0), x, y, time)
                    repeat(1 + random.nextInt(12)) {
                        time += random.nextInt(40)
                        painting.moveStroke(x + random.nextInt(500) - 250.3f, y + random.nextInt(500) - 250.7f, time)
                    }
                    // Not every stroke is finished: a second finger or a palm takes it away.
                    if (random.nextInt(8) == 0) painting.cancelStroke() else painting.finishStroke()?.let { done { picture?.saver?.painted(it) } }
                }
            }
        }

        private fun done(save: () -> Unit) {
            count++
            save()
        }

        fun savePaint() {
            if (!picture!!.saver.isSavingPaint) picture.saver.savePaint(painting.copyPaint())
        }
    }

    private fun assertSamePaint(what: String, expected: Painting, actual: Painting) {
        val blank = ByteArray(PaintLayer.TILE_BYTES)
        val one = expected.copyPaint().associateBy { it.index }
        val other = actual.copyPaint().associateBy { it.index }
        for (tile in one.keys + other.keys) {
            // An empty tile and one with nothing on it look the same.
            val (a, b) = listOf(one, other).map { side -> side[tile]?.let { ByteArray(blank.size).also(it::read) } ?: blank }
            assertArrayEquals("$what, tile $tile", a, b)
        }
    }

    private fun <T> onThread(work: () -> T): T = thread.submit<T> { work() }.get()

    private fun reopen() = onThread { Painting(sections).apply { open(store.openLatest(sheet)) } }

    @Test
    fun everyActionRepeatsExactly() {
        val child = Child(1, onThread { store.openLatest(sheet) })
        repeat(60) { child.act() }
        val picture = onThread { store.openLatest(sheet) }
        assertTrue("only ${picture.replayCount} actions to repeat", picture.replayCount > 20)
        assertSamePaint("from the log alone", child.painting, Painting(sections).apply { open(picture) })
        child.savePaint()
        onThread { }
        assertEquals(0, onThread { store.openLatest(sheet) }.replayCount)
        assertSamePaint("from saved paint", child.painting, reopen())
        repeat(8) { child.act() }
        assertSamePaint("from saved paint and the log", child.painting, reopen())
    }

    @Test
    fun coloringGoesOnAfterOpening() {
        val first = Child(2, onThread { store.openLatest(sheet) })
        repeat(12) { first.act() }
        first.savePaint()
        repeat(5) { first.act() }
        val second = Child(3, onThread { store.openLatest(sheet) })
        assertSamePaint("opened", first.painting, second.painting)
        repeat(15) { second.act() }
        assertSamePaint("opened again", second.painting, reopen())
    }

    /** Disk goes on without this, but it should work here. */
    @Test
    fun aFolderCanBeSynced() {
        folder.mkdirs()
        FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }
    }

    /**
     * Not a check, but numbers for the log. GitHub asks for 1,000 actions, a long picture. That is slow without its processor.
     * Only the Fire tablets can say how fast they are.
     */
    @Test
    fun howLongSavingTakes() {
        val child = Child(4, onThread { store.openLatest(sheet) })
        val wanted = arguments.getString("actions")?.toInt() ?: 100
        while (child.count < wanted) child.act()
        onThread { }
        val slowestAction = child.picture!!.saver.slowestSave
        var time = System.nanoTime()
        val copy = child.painting.copyPaint()
        val copying = System.nanoTime() - time
        time = System.nanoTime()
        reopen()
        val fromLog = System.nanoTime() - time
        time = System.nanoTime()
        child.picture.saver.savePaint(copy)
        onThread { }
        val saving = System.nanoTime() - time
        time = System.nanoTime()
        reopen()
        val fromPaint = System.nanoTime() - time
        val sizes = child.picture.folder.listFiles()!!.joinToString { "${it.name} ${it.length() / 1024} KB" }
        Log.i(
            TAG,
            "${child.count} actions, ${copy.size} tiles. Slowest action to storage %d ms, paint copy %d ms, saving paint %d ms, opening from paint %d ms, from the log alone %d ms. %s"
                .format(slowestAction / MS, copying / MS, saving / MS, fromPaint / MS, fromLog / MS, sizes),
        )
    }

    /** The two halves of tools/force-stop-test.sh, which stops the app in the middle of the first. */
    @Test
    fun colorUntilStopped() {
        val round = arguments.getString("round")
        assumeTrue("Only for the script", round != null)
        folder.deleteRecursively()
        val child = Child(100 + round!!.toLong(), onThread { store.openLatest(sheet) })
        val saver = child.picture!!.saver
        Log.i(TAG, "round $round: started")
        while (true) {
            child.act()
            if (child.count % 6 == 0) child.savePaint()
            val durable = saver.durable
            Log.i(TAG, "round $round: ${saver.completed} completed, $durable durable")
        }
    }

    @Test
    fun checkAfterStop() {
        val round = arguments.getString("round")
        assumeTrue("Only for the script", round != null)
        val durable = arguments.getString("durable")!!.toInt()
        val picture = onThread { store.openLatest(sheet) }
        val found = Painting(sections).apply { open(picture) }
        val kept = picture.saver.completed
        assertTrue("$kept actions kept, but $durable were safe", kept >= durable)
        val again = Child(100 + round!!.toLong(), null)
        while (again.count < kept) again.act()
        assertSamePaint("after $kept actions", again.painting, found)
        Log.i(TAG, "round $round: kept $kept, ${picture.replayCount} repeated from the log")
    }

    private companion object {
        const val TAG = "SavingTest"
        const val WIDTH = 1517
        const val HEIGHT = 2048
        const val MS = 1_000_000L
    }
}
