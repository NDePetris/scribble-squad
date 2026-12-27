package com.ndepetris.coloring

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.SectionMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The eyedropper and mixed colors. */
class ColorsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val painting = Painting(SectionMap(SIZE, SIZE, ShortArray(SIZE * SIZE) { if (it % SIZE < 300) 1 else 2 }))
    private val lines = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.BLACK) }
    private val page = ColoringView(context, lines, painting).apply {
        val exactly = View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY)
        measure(exactly, exactly)
        layout(0, 0, SIZE, SIZE)
        color = Color.GREEN
    }

    @Test
    fun theEyedropperSeesThePaintAndNotTheLines() {
        assertEquals("bare paper", Color.WHITE, painting.colorAt(100f, 100f))
        painting.fill(10f, 10f, Color.BLUE, Pattern.SOLID)
        assertEquals(Color.BLUE, painting.colorAt(0f, 0f))
        assertEquals("right at an edge", Color.BLUE, painting.colorAt(299f, 256f))
        assertEquals("the other side", Color.WHITE, painting.colorAt(300f, 256f))

        painting.startStroke(Brush(Tool.MARKER, Color.RED, Pattern.SOLID, 3, false), 450f, 450f, 0)
        painting.finishStroke()
        assertTrue("see-through paint looks lighter", Color.green(painting.colorAt(450f, 450f)) in 40..60)

        painting.startStroke(Brush(Tool.PENCIL, Color.BLACK, Pattern.SOLID, 3, false), 350f, 100f, 0)
        painting.moveStroke(550f, 100f, 100)
        painting.finishStroke()
        val grays = (400..500 step 10).map { Color.red(painting.colorAt(it.toFloat(), 100f)) }
        assertTrue("$grays jumps about", grays.max() - grays.min() < 90 && grays.max() < 200)
    }

    @Test
    fun pickingChoosesAColorAndNeverPaints() {
        painting.fill(10f, 10f, Color.BLUE, Pattern.SOLID)
        var picked = 0
        page.onPicked = { picked++ }
        page.tool = Tool.MARKER
        page.isPicking = true
        page.startStroke(400f, 300f, 0)
        page.cancelStroke() // A second finger zooms.
        assertTrue(page.isPicking)
        page.startStroke(-50f, 300f, 0)
        page.finishStroke() // Beside the page.
        assertTrue(page.isPicking)
        assertEquals(Color.GREEN, page.color)

        page.startStroke(400f, 300f, 0)
        page.moveStroke(100f, 300f, 10)
        page.finishStroke()
        assertEquals(Color.BLUE, page.color)
        assertEquals(1, picked)
        assertFalse(page.isPicking)
        assertEquals("the tool stays", Tool.MARKER, page.tool)
        painting.undo()
        assertFalse("nothing was painted", painting.canUndo)

        page.isPicking = true
        page.tool = Tool.FILL
        assertFalse("another tool ends it", page.isPicking)
    }

    @Test
    fun theNewestMixedColorsAreKept() {
        val name = context.getSharedPreferences(Settings.NAME, Context.MODE_PRIVATE)
        name.edit().remove("mixedColors").commit()
        for (i in 1..14) Settings(context).keepMixed(Color.rgb(i, 0, 0))
        Settings(context).keepMixed(Color.rgb(5, 0, 0))
        assertEquals(listOf(5, 14, 13, 12, 11, 10, 9, 8, 7, 6, 4, 3), Settings(context).mixedColors.map(Color::red))
        name.edit().remove("mixedColors").commit()
    }

    @Test
    fun aMixedColorIsReadyToUse() {
        val app = AppDriver()
        try {
            app.tap("First Sheets")
            app.tap("Castle Hill")
            val screen = app.waitForColoring()
            app.tap("Yellow")
            app.tap("More colors")
            app.tap("Mix")
            val mixer = app.waitFor("the mixer") { screen.tray.mixer }
            app.onScreen { app.find("Blue", mixer.window!!.decorView)!!.performClick() }
            val green = app.onScreen { mixer.mixed }
            assertTrue(Integer.toHexString(green), Color.green(green) > Color.red(green) && Color.green(green) > Color.blue(green))
            app.onScreen { app.find("Use It", mixer.window!!.decorView)!!.performClick() }
            assertEquals(green, app.onScreen { screen.page.color })
            app.tap("More colors")
            assertTrue(app.onScreen { app.find("My color") }!!.isSelected)
            app.onScreen { app.main.back() }
            app.tap("Castle Hill")
            app.waitForColoring()
            app.tap("More colors")
            app.tap("My color")
            assertEquals(green, app.onScreen { (app.main.screen as ColoringScreen).page.color })
        } finally {
            app.finish()
        }
    }

    private companion object {
        const val SIZE = 600
    }
}
