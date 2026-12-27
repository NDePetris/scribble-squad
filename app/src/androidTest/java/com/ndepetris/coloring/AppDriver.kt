package com.ndepetris.coloring

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue

/** Uses the real app like a child would. It starts without any pictures or added sheets, so never run it on a tablet that holds some. */
class AppDriver {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val files: File = instrumentation.targetContext.filesDir
    val main: MainActivity

    init {
        onSavingThread { listOf("pictures", "pictures-trash", "my-sheets").forEach { File(files, it).deleteRecursively() } }
        MainActivity.importThread.submit { File(instrumentation.targetContext.cacheDir, "import").deleteRecursively() }.get()
        instrumentation.targetContext.getSharedPreferences(Settings.NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        main = instrumentation.startActivitySync(intent) as MainActivity
        waitFor("Home") { find("Coloring packs") }
    }

    fun finish() = onScreen { main.finish() }

    fun <T> onSavingThread(work: () -> T): T = MainActivity.savingThread.submit<T> { work() }.get()

    fun <T> onScreen(work: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(work) }
        return result!!.getOrThrow()
    }

    fun <T> waitFor(what: String, seconds: Int = 30, look: () -> T?): T {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (true) {
            onScreen(look)?.let { return it }
            assertTrue("no $what", SystemClock.uptimeMillis() < end)
            Thread.sleep(20)
        }
    }

    /** The first thing with this text or description on the screen, or in a part of it. */
    fun find(name: String, within: View = main.window.decorView): View? = all(within).firstOrNull { view ->
        view.isShown && (view.contentDescription?.toString() == name || view.contentDescription == null && (view as? TextView)?.text?.toString() == name)
    }

    /** Looks further down the cards if it isn't on the screen, as small screens show only a few. */
    fun tap(name: String) {
        look(name)
        onScreen { checkNotNull(find(name)).performClick() }
    }

    fun look(name: String): View = waitFor(name) { find(name)?.takeIf { it.isLaidOut } ?: null.also { scroll() } }

    fun waitForColoring(): ColoringScreen = waitFor("coloring") { (main.screen as? ColoringScreen)?.takeIf { it.page.width > 0 } }

    /** A tap in the middle of the page, or at another spot from 0 to 1. */
    fun tapPage(page: ColoringView, x: Float = 0.5f, y: Float = 0.5f) = onScreen {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            page.dispatchTouchEvent(MotionEvent.obtain(now, now, action, page.width * x, page.height * y, 0))
        }
    }

    inline fun <reified T : View> all() = all(main.window.decorView).filterIsInstance<T>()

    private fun scroll() = all<GridView>().filter { it.isShown && it.count > 0 }.forEach {
        it.setSelection((it.lastVisiblePosition + 1) % it.count)
    }

    fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(all(view.getChildAt(i)))
    }
}
