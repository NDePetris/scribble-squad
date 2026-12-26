package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.ndepetris.coloring.core.Artwork
import com.ndepetris.coloring.core.ReplayTiming
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/** A picture that was read to look at it: what to paint, and the blank page to paint it on. */
class ShownPicture(val page: Page, val artwork: Artwork, val painting: Painting, val lines: Bitmap)

/**
 * Plays one picture on its own thread, which is the only one that touches the painting. The screen only ever gets
 * finished frames, and gives each one back once a newer one is on the screen. If it is slow, frames are left out,
 * never strokes. If the painting is slow, the replay jumps to the finished picture when its time is up.
 */
class Replayer(private val picture: ShownPicture, private val show: (Bitmap) -> Unit, private val onEnd: () -> Unit) {
    private val artwork = picture.artwork
    private val painting = picture.painting
    private val free = LinkedBlockingQueue<Bitmap>()
    @Volatile private var isStopped = false

    /** For the tablet test: how long the strokes and then everything took, in milliseconds, and how many frames were made. */
    @Volatile var strokesMs = 0L
        private set
    @Volatile var totalMs = 0L
        private set
    @Volatile var made = 0
        private set
    val freeFrames get() = free.size

    /** Null when nothing is playing. */
    private var player: Thread? = null

    init {
        val scale = FRAME_HEIGHT.toFloat() / picture.page.height
        repeat(FRAMES) { free += Bitmap.createBitmap((picture.page.width * scale).toInt(), FRAME_HEIGHT, Bitmap.Config.ARGB_8888) }
    }

    /** The screen doesn't need this frame anymore. */
    fun giveBack(frame: Bitmap) {
        free += frame
    }

    /** Call it again only after [onEnd]. */
    @Synchronized
    fun play() {
        if (player != null || isStopped) return
        player = thread(name = "replay") {
            try {
                replay()
            } catch (_: InterruptedException) { // Stopped.
            } catch (e: Throwable) { // Whatever it is, the finished picture and the buttons still help.
                Log.e("ScribbleSquad", "The replay broke off", e)
            }
            synchronized(this) {
                player = null
                if (isStopped) artwork.close() else onEnd()
            }
        }
    }

    /** Leaves the picture alone at once, and lets go of everything as soon as the thread notices. */
    @Synchronized
    fun stop() {
        isStopped = true
        val running = player
        if (running == null) artwork.close() else running.interrupt()
    }

    private fun replay() {
        val start = System.nanoTime()
        fun time() = (System.nanoTime() - start) / 1_000_000
        made = 0
        val timing = ReplayTiming(artwork.durations)
        try {
            painting.show(artwork.start)
            if (artwork.steps > 0) play(timing)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) { // A damaged file, or a brush that this version can't paint.
            Log.w("ScribbleSquad", "Part of the replay is missing", e)
        }
        checkStopped()
        strokesMs = time()
        // The real picture, whatever the replay could show of it.
        painting.show(artwork.tiles)
        artwork.finish {
            val step = painting.Repeat(it)
            while (!step.finish()) checkStopped()
            checkStopped()
        }
        // However late the screen gives a frame back, the last one must not be left out. Leaving ends the wait.
        draw(free.take())
        totalMs = time()
    }

    private fun play(timing: ReplayTiming) {
        val start = System.nanoTime()
        fun time() = (System.nanoTime() - start) / 1_000_000
        var done = 0
        var current: Painting.Repeat? = null
        while (true) {
            val time = time()
            if (time >= timing.length) return
            val target = timing.done(time)
            // Shows something now and then, even if there is a lot to catch up on.
            while (done < target && time() < time + MOST_PAINTING_MS) {
                val step = current ?: painting.Repeat(artwork.step(done))
                current = step
                if (step.finish()) {
                    current = null
                    done++
                }
                checkStopped()
            }
            if (done == target && done < artwork.steps) {
                val step = current ?: painting.Repeat(artwork.step(done))
                current = step
                step.advanceTo(timing.within(time))
            }
            checkStopped()
            free.poll()?.let(::draw)
            val left = time + FRAME_MS - time()
            if (left > 0) Thread.sleep(left)
        }
    }

    private fun checkStopped() {
        if (isStopped || Thread.interrupted()) throw InterruptedException()
    }

    private fun draw(frame: Bitmap) {
        val canvas = Canvas(frame)
        val scale = frame.height.toFloat() / picture.page.height
        canvas.scale(scale, scale)
        painting.drawPage(canvas, picture.lines, artwork.info.linesOnTop)
        made++
        show(frame)
    }

    companion object {
        /** The long side of a Fire 8 screen. */
        const val FRAME_HEIGHT = 1280

        /** One on the screen, one on its way there, and one to draw on. They are used again and again. */
        const val FRAMES = 3
        const val FRAME_MS = 33L
        const val MOST_PAINTING_MS = 60L
    }
}
