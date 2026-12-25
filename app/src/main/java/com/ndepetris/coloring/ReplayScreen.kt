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

/** Shows whole frames, and says when it is done with each. */
@SuppressLint("ViewConstructor") // Only made in code.
class FrameView(context: Context, private val giveBack: (Bitmap) -> Unit) : View(context) {
    private var frame: Bitmap? = null
    private val old = ArrayList<Bitmap>()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val place = RectF()

    /** The one on the screen, for tests. */
    internal val shown get() = frame

    fun show(next: Bitmap) {
        frame?.let(old::add)
        frame = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val frame = frame ?: return
        val scale = minOf(width.toFloat() / frame.width, height.toFloat() / frame.height)
        val left = (width - frame.width * scale) / 2
        val top = (height - frame.height * scale) / 2
        place.set(left, top, left + frame.width * scale, top + frame.height * scale)
        canvas.drawBitmap(frame, null, place, smooth)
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
    private val replayer: Replayer = Replayer(picture, show = { frame -> onScreen { frames.show(frame) } }, onEnd = { onScreen { buttons.visibility = View.VISIBLE } })
    internal val frames: FrameView = FrameView(main, replayer::giveBack)
    private val buttons: LinearLayout = main.row(
        main.button("Play Again", R.drawable.ic_play, SUN) { play() },
        main.button("Done", R.drawable.ic_check, SEA, action = main::back).apply {
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(14) }
        },
    ).apply { visibility = View.GONE }

    override val view = FrameLayout(main).apply {
        setBackgroundColor(ColoringView.DESK)
        addView(frames)
        addView(main.iconButton("Back", R.drawable.ic_back, action = main::back), FrameLayout.LayoutParams(dp(56), dp(56)).apply { setMargins(dp(12), dp(12), 0, 0) })
        addView(buttons, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(24) })
    }

    init {
        play()
    }

    private fun onScreen(work: () -> Unit) = handler.post { if (!isClosed) work() }

    private fun play() {
        buttons.visibility = View.GONE
        replayer.play()
    }

    /** Nobody is watching. */
    override fun pause() = main.back()

    override fun close() {
        isClosed = true
        replayer.stop()
    }
}
