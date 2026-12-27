package com.ndepetris.coloring

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.ndepetris.coloring.core.SheetSettings
import java.io.File
import java.io.IOException
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread

/**
 * Part of the tablet test, and goes with it: adds several sheets in a row through the real screens, and watches the
 * memory of the whole app. The first and the last one start with the picture that needs the most. The photo of the
 * camera check comes between them if there is one. The sheets are deleted again.
 */
class ImportCheck(private val main: MainActivity) {
    private class Stopped(why: String) : Exception(why)

    private val results = main.getSharedPreferences(RESULTS, Context.MODE_PRIVATE)
    private val added = ArrayList<ImportedPage>()
    private val frames = ArrayList<FrameScreen>()
    private var step = ""
    private var slowestMs = 0L

    fun start() {
        if (isRunning) return
        isRunning = true
        main.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val watch = MemoryWatch(main)
        thread {
            val result = try {
                val notes = run(watch)
                "OK: ${added.size} sheets added, ${watch.report()}. Slowest page ${"%.1f".format(slowestMs / 1000.0)} s$notes"
            } catch (e: Exception) {
                Log.e("ScribbleSquad", "The memory check stopped", e)
                "FAILED while $step: ${e.message}. ${watch.report()}"
            } catch (e: OutOfMemoryError) {
                "FAILED while $step: OUT OF MEMORY. ${watch.report()}"
            } finally {
                watch.close()
            }
            record(result)
            main.runOnUiThread {
                isRunning = false
                main.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val sources = frames.mapNotNull { it.source }
                MainActivity.importThread.execute { sources.forEach(main.stage::clear) }
                if (main.screen is ImportScreen) {
                    main.goHome()
                    main.show(ParentScreen(main))
                }
                // No picture can use them yet.
                val done = added.map { it.sheet }
                main.changeSheets({ done.forEach { delete(it, main.store) } }) { main.screen.refresh() }
            }
        }
    }

    private fun run(watch: MemoryWatch): String {
        now("drawing the test picture")
        val large = File(main.cacheDir, "memory-check.png")
        val photo = File(File(main.cacheDir, "camera"), "photo.jpg").takeIf { it.length() > 0 }
        try {
            draw(large)
            watch.begin()
            val some = SheetSettings()
            add(large, watch, listOf(some.copy(lineDarkness = 35), some.copy(lineDarkness = 15), some.copy(gapBridge = 8), some.copy(gapBridge = 2, lineDarkness = 25)), isTurned = true)
            val note = if (photo == null) ". There was no camera photo" else try {
                add(photo, watch, listOf(some.copy(lineDarkness = 15), some.copy(gapBridge = 8)))
                ", also from a camera photo"
            } catch (e: ImportProblem) {
                // A photo of anything may not be fit to color. Memory is another matter.
                if ("memory" in e.message.orEmpty()) throw e
                ". The camera photo wasn't added: ${e.message}"
            }
            add(large, watch, listOf(some.copy(gapBridge = 6)))
            return note
        } finally {
            large.delete()
        }
    }

    private fun add(file: File, watch: MemoryWatch, changes: List<SheetSettings>, isTurned: Boolean = false) {
        val number = "sheet ${added.size + 1}"
        now("opening the picture for $number")
        watch.part = "framing"
        val frame = onScreen { FrameScreen(main, Uri.fromFile(file)).also(frames::add).also(main::show) }
        fun waitForFrame() = waitFor(frame, { frame.problem }) { if (frame.isReady) true else null }
        waitForFrame()
        if (isTurned) {
            onScreen { frame.turnPicture() }
            waitForFrame()
        }
        now("finding the parts of $number")
        onScreen { frame.goOn() }
        val review = waitFor(null, { frame.problem }) { main.screen as? ReviewScreen ?: if (main.screen === frame) null else throw Stopped("the screen was closed") }
        fun waitForPage(settings: SheetSettings) {
            val start = SystemClock.elapsedRealtime()
            val found = waitFor(review, { review.problem }) { review.found?.takeIf { it.settings == settings } }
            slowestMs = maxOf(slowestMs, SystemClock.elapsedRealtime() - start)
            // Look at it like a parent would.
            for (section in listOf(1, found.page.sectionCount / 2, found.page.sectionCount)) look(review) { review.sheet.touch(section) }
            look(review) { review.sheet.zoomTo(4f) }
            look(review) { review.showOriginal(true) }
            look(review) { review.showOriginal(false) }
            look(review) { review.sheet.zoomTo(1f) }
        }
        watch.part = "first parts"
        waitForPage(SheetSettings())
        watch.part = "changed parts"
        for ((i, change) in changes.withIndex()) {
            now("finding the parts of $number again, change ${i + 1}")
            if (i == 1) {
                // Changes its mind in the middle of the work.
                onScreen { review.change(SheetSettings(lineDarkness = 60)) }
                Thread.sleep(1500)
            }
            onScreen { review.change(change) }
            waitForPage(change)
        }
        now("saving $number")
        watch.part = "saving"
        val before = main.catalog.imported.map { it.id }.toSet()
        onScreen { review.finish("Memory check") }
        waitFor(null, { review.problem }) { main.screen as? ParentScreen ?: if (main.screen === review) null else throw Stopped("the screen was closed") }
        added += main.catalog.imported.filter { it.id !in before }
    }

    private fun look(screen: Screen, change: () -> Unit) {
        onScreen {
            if (main.screen !== screen) throw Stopped("the screen was closed")
            change()
        }
        Thread.sleep(250)
    }

    /** If Android closes the app, this is what stays. */
    private fun now(text: String) {
        step = text
        record("The app was closed while $text")
    }

    private fun record(text: String) = results.edit().putString(KEY, text).commit()

    private fun <T> onScreen(work: () -> T): T {
        val task = FutureTask(work)
        main.runOnUiThread(task)
        return try {
            task.get()
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }

    private fun <T : Any> waitFor(screen: Screen?, problem: () -> String?, look: () -> T?): T {
        val end = SystemClock.elapsedRealtime() + MOST_MS
        while (SystemClock.elapsedRealtime() < end) {
            onScreen {
                problem()?.let { throw ImportProblem(it) }
                if (screen != null && main.screen !== screen) throw Stopped("the screen was closed")
                look()
            }?.let { return it }
            Thread.sleep(50)
        }
        throw Stopped("it took too long")
    }

    /** As large as a picture can be before it is made smaller while it is read, with many parts. */
    private fun draw(file: File) {
        val picture = Bitmap.createBitmap(EDGE, EDGE, Bitmap.Config.RGB_565)
        val canvas = Canvas(picture)
        val pen = Paint().apply { color = Color.BLACK; strokeWidth = 10f }
        canvas.drawColor(Color.rgb(235, 235, 235))
        for (at in 0..EDGE step 250) {
            canvas.drawLine(at.toFloat(), 0f, at.toFloat(), EDGE.toFloat(), pen)
            canvas.drawLine(0f, at.toFloat(), EDGE.toFloat(), at.toFloat(), pen)
        }
        for (at in 0..2 * EDGE step 1000) canvas.drawLine(at.toFloat(), 0f, at - EDGE.toFloat(), EDGE.toFloat(), pen)
        val isWritten = file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        picture.recycle()
        if (!isWritten) throw IOException("The test picture can't be written")
    }

    companion object {
        private const val RESULTS = "results"
        private const val KEY = "Memory check"
        private const val EDGE = 4000
        private const val MOST_MS = 5 * 60 * 1000L

        @Volatile internal var isRunning = false
            private set

        fun result(context: Context): String = context.getSharedPreferences(RESULTS, Context.MODE_PRIVATE).getString(KEY, null) ?: "not checked yet"
    }
}

/** The most memory that the app used in each [part] of the work. What Java hasn't cleaned up yet counts too. */
private class MemoryWatch(context: Context) : AutoCloseable {
    @Volatile var part = ""
    @Volatile private var isOn = true
    private val java = Runtime.getRuntime()
    private val system = context.getSystemService(ActivityManager::class.java)
    private val mostJava = LinkedHashMap<String, Long>()
    private val mostInAll = LinkedHashMap<String, Long>()
    private var before = 0L
    private var leastFree = Long.MAX_VALUE
    private var wasLow = false
    private val threads = ArrayList<Thread>()

    /** Measuring the whole app is slow, so Java has a thread of its own. */
    fun begin() {
        java.gc()
        before = Debug.getPss() / 1000
        threads += thread {
            while (isOn) {
                note(mostJava, (java.totalMemory() - java.freeMemory()) / 1_000_000)
                Thread.sleep(20)
            }
        }
        threads += thread {
            while (isOn) {
                note(mostInAll, Debug.getPss() / 1000)
                val info = ActivityManager.MemoryInfo().also(system::getMemoryInfo)
                synchronized(this) {
                    leastFree = minOf(leastFree, info.availMem / 1_000_000)
                    wasLow = wasLow || info.lowMemory
                }
                Thread.sleep(100)
            }
        }
    }

    private fun note(most: MutableMap<String, Long>, now: Long) = synchronized(this) { most[part] = maxOf(most[part] ?: 0, now) }

    fun report(): String = synchronized(this) {
        val parts = mostJava.keys.filter { it.isNotEmpty() }.joinToString { "$it ${mostJava[it]} and ${mostInAll[it] ?: 0}" }
        "Java and whole app in MB: $parts. Java may use ${java.maxMemory() / 1_000_000}. The app began with $before. The tablet had at least ${if (leastFree == Long.MAX_VALUE) "?" else leastFree} free${if (wasLow) " and WAS LOW" else ""}"
    }

    override fun close() {
        isOn = false
        threads.forEach { it.join() }
    }
}
