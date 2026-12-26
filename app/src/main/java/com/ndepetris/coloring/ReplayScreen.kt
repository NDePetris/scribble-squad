package com.ndepetris.coloring

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.concurrent.thread

/** Shows whole frames, and says when it is done with each. */
@SuppressLint("ViewConstructor") // Only made in code.
class FrameView(context: Context, private val giveBack: (Bitmap) -> Unit) : View(context) {
    private var frame: Bitmap? = null
    private val old = ArrayList<Bitmap>()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val place = RectF()

    /** The one on the screen, for tests. */
    internal val shown get() = frame

    /** How many have really been drawn. */
    var drawn = 0
    private var isNew = false
    private var onDrawn: (() -> Unit)? = null

    /** Calls back once the newest frame is on the screen. */
    fun whenDrawn(work: () -> Unit) {
        if (isNew) onDrawn = work else work()
    }

    fun show(next: Bitmap) {
        frame?.let(old::add)
        frame = next
        isNew = true
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val frame = frame ?: return
        val scale = minOf(width.toFloat() / frame.width, height.toFloat() / frame.height)
        val left = (width - frame.width * scale) / 2
        val top = (height - frame.height * scale) / 2
        place.set(left, top, left + frame.width * scale, top + frame.height * scale)
        canvas.drawBitmap(frame, null, place, smooth)
        if (isNew) {
            isNew = false
            drawn++
            onDrawn?.let { post(it) }
            onDrawn = null
        }
        if (old.isEmpty()) return
        // Android may still be reading the old one until this drawing has gone to the screen.
        val done = old.toList()
        old.clear()
        postOnAnimation { done.forEach(giveBack) }
    }
}

/** The picture draws itself, full screen. */
class ReplayScreen(main: MainActivity, picture: ShownPicture) : Screen(main) {
    private val handler = Handler(Looper.getMainLooper())
    private var isClosed = false
    private val replayer: Replayer = Replayer(picture, show = { frame -> onScreen { frames.show(frame) } }, onEnd = { onScreen(::ended) })
    internal val frames: FrameView = FrameView(main, replayer::giveBack)
    private val buttons: LinearLayout = main.row(
        main.button("Play Again", R.drawable.ic_play, SUN) { play() },
        main.button("Done", R.drawable.ic_check, SEA, action = main::back).apply {
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(14) }
        },
    ).apply { visibility = View.GONE }

    /** Only for the tablet test in docs/device-check.md. */
    private val numbers = if (main.settings.isTesting) main.words("", 13f, heavy = false).apply { setBackgroundColor(PAPER); setPadding(dp(8), dp(4), dp(8), dp(4)) } else null
    private var plays = 0
    private var startedAt = 0L

    override val view = FrameLayout(main).apply {
        setBackgroundColor(ColoringView.DESK)
        addView(frames)
        addView(main.iconButton("Back", R.drawable.ic_back, action = main::back), FrameLayout.LayoutParams(dp(56), dp(56)).apply { setMargins(dp(12), dp(12), 0, 0) })
        addView(buttons, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(24) })
        if (numbers != null) addView(numbers, FrameLayout.LayoutParams(MATCH, WRAP).apply { marginStart = dp(76) })
    }

    init {
        play()
    }

    private fun onScreen(work: () -> Unit) = handler.post { if (!isClosed) work() }

    private fun play() {
        buttons.visibility = View.GONE
        plays++
        frames.drawn = 0
        startedAt = System.nanoTime()
        replayer.play()
    }

    private fun ended() {
        buttons.visibility = View.VISIBLE
        if (numbers == null) return
        numbers.text = "The finished picture isn't on the screen yet."
        frames.whenDrawn {
            val total = (System.nanoTime() - startedAt) / 1e9
            val shown = "Play %d: %.1f s, and the finished picture on screen after %.1f s. %d frames made, %d shown, %.0f per second.".format(
                plays, replayer.strokesMs / 1e3, total, replayer.made, frames.drawn, frames.drawn / total,
            )
            // Reading the memory is slow. The old frame is back by then, too.
            thread(name = "memory") {
                val memory = TestReadout.memory()
                onScreen { numbers.text = "$shown Frame bitmaps: ${replayer.freeFrames} of ${Replayer.FRAMES} free.\n$memory" }
            }
        }
    }

    /** Nobody is watching. */
    override fun pause() = main.back()

    override fun close() {
        isClosed = true
        replayer.stop()
    }
}
