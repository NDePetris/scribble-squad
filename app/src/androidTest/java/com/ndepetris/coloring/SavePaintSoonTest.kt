package com.ndepetris.coloring

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class SavePaintSoonTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun find(view: View): ColoringView? = when (view) {
        is ColoringView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
        else -> null
    }

    private fun <T> onScreen(work: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(work) }
        return result!!.getOrThrow()
    }

    @Test
    fun aChildWhoNeverPausesStillGetsThePaintSaved() {
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val screen = instrumentation.startActivitySync(intent)
        try {
            var page: ColoringView? = null
            val end = SystemClock.uptimeMillis() + 60_000
            while (page == null || onScreen { page!!.width } == 0) {
                assertTrue("the picture opens", SystemClock.uptimeMillis() < end)
                Thread.sleep(50)
                page = onScreen { find(screen.window.decorView) }
            }
            onScreen {
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    page.dispatchTouchEvent(MotionEvent.obtain(now, now, action, page.width / 2f, page.height / 2f, 0))
                }
                assertTrue("the tap paints", page.canUndo)
            }
            // Less than 100 ms apart, which is how long urgent paint waits.
            var most = 0
            repeat(200) {
                onScreen { if (page.canRedo) page.redo() else page.undo() }
                most = maxOf(most, page.saver!!.actionsSincePaint)
                Thread.sleep(20)
            }
            assertTrue("$most actions went by without saving the paint", most < 100)
        } finally {
            onScreen { screen.finish() }
        }
    }
}
