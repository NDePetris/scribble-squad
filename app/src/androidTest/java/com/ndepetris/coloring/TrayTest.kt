package com.ndepetris.coloring

import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which controls show, and that they stay where they are. */
class TrayTest {
    private val app = AppDriver()

    @After
    fun finish() = app.finish()

    private fun openSheet(): ColoringScreen {
        app.tap("First Sheets")
        app.tap("Under the Sea")
        return app.waitForColoring()
    }

    /** Where it is on the screen, once everything has its place. */
    private fun placeOf(name: String): Rect {
        app.look(name)
        return app.onScreen { boundsOf(app.find(name)!!) }
    }

    private fun boundsOf(view: View) = IntArray(2).let { spot ->
        view.getLocationInWindow(spot)
        Rect(spot[0], spot[1], spot[0] + view.width, spot[1] + view.height)
    }

    private fun isThere(name: String) = app.onScreen { app.find(name) } != null

    /** Runs [check] in portrait and in landscape. */
    private fun bothWays(check: () -> Unit) {
        for ((isWide, way) in listOf(false to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, true to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)) {
            app.onScreen { app.main.requestedOrientation = way }
            app.waitFor("the screen to turn") { app.main.window.decorView.takeIf { it.isLaidOut && !it.isLayoutRequested && it.width > it.height == isWide } }
            check()
        }
    }

    @Test
    fun onlyWhatTheToolNeedsShows() {
        openSheet()
        bothWays {
            app.tap("Marker")
            assertTrue(isThere("Red") && isThere("More colors") && isThere("Choose a size"))
            assertFalse(isThere("Choose a pattern"))
            app.tap("Fill")
            assertTrue(isThere("Red") && isThere("Choose a pattern"))
            assertFalse(isThere("Choose a size"))
            app.tap("Eraser")
            assertTrue(isThere("S") && isThere("XL"))
            assertFalse(isThere("Red") || isThere("More colors"))
        }
        app.tap("Home")
        app.tap("Draw")
        app.waitForColoring()
        app.tap("Fill")
        assertFalse("a blank page takes solid colors only", isThere("Choose a pattern"))
        assertFalse("nothing is printed on it", isThere("Inside") || isThere("Lines"))
    }

    @Test
    fun colorsAndThePageStayWhereTheyAre() {
        val screen = openSheet()
        bothWays {
            app.tap("Pencil")
            fun places() = listOf("Red", "Black", "More colors", "Undo", "Hide").map { name -> name to placeOf(name).let { it.left to it.top } } to app.onScreen { boundsOf(screen.page) }
            val before = places()
            for (tool in listOf("Marker", "Brush", "Pattern", "Fill")) {
                app.tap(tool)
                assertEquals(tool, before, places())
            }
            app.tap("Pattern")
            assertTrue("its grid is open", isThere("Zigzag"))
            app.tap("Eraser")
            assertFalse("another tool closes it", isThere("Zigzag"))
            assertEquals(before.second, app.onScreen { boundsOf(screen.page) })
        }
    }

    @Test
    fun aGridClosesAfterAChoiceOrATouchThatNeverPaints() {
        val screen = openSheet()
        app.tap("Pattern")
        app.tap("Zigzag")
        assertEquals(Pattern.ZIGZAG, app.onScreen { screen.page.brushPattern })
        assertFalse(isThere("Zigzag"))

        app.tap("Choose a pattern")
        app.tap("Green")
        assertTrue("it stays, to show the color", isThere("Zigzag"))
        val now = SystemClock.uptimeMillis()
        app.onScreen {
            val cover = screen.tray.cover
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                cover.dispatchTouchEvent(MotionEvent.obtain(now, now, action, 2f, 2f, 0))
            }
        }
        assertFalse(isThere("Zigzag"))
        assertFalse("nothing was painted", app.onScreen { screen.page.canUndo })
        app.tapPage(screen.page)
        assertTrue(app.onScreen { screen.page.canUndo })
    }

    @Test
    fun stampsTakeAColorAndStickersDoNot() {
        val screen = openSheet()
        app.onScreen { screen.page.sticker = Sticker.CAT }
        app.tap("Stickers")
        app.tap("Rocket")
        assertEquals(Sticker.ROCKET, app.onScreen { screen.page.sticker })
        assertFalse(isThere("Red"))
        app.tap("Choose a sticker")
        app.tap("Stamps")
        app.tap("Moon")
        assertEquals(Sticker.MOON, app.onScreen { screen.page.sticker })
        app.tap("Blue")
        assertEquals(COLORS.first { it.first == "Blue" }.second, app.onScreen { screen.page.color })
    }

    @Test
    fun showIsWhereHideWas() {
        openSheet()
        bothWays {
            val hide = placeOf("Hide")
            app.tap("Hide")
            val show = placeOf("Show tools")
            assertTrue("$show has the middle of $hide", show.contains(hide.centerX(), hide.centerY()))
            assertNull(app.onScreen { app.find("Marker") })
            app.tap("Show tools")
            assertNotNull(app.onScreen { app.find("Marker") })
        }
    }

    /** 48 dp on a tablet, less what is lost to whole pixels. Phones have less room. */
    @Test
    fun buttonsAreBigEnoughForAFinger() {
        openSheet()
        if (app.main.resources.configuration.smallestScreenWidthDp < 600) return
        bothWays {
            for (tool in listOf("Marker", "Pattern", "Fill", "Eraser", "Stickers")) {
                app.look(tool)
                app.onScreen { app.all(app.main.window.decorView).filterIsInstance<TrayButton>().first { it.contentDescription == tool }.performClick() }
                app.waitFor("the buttons") { app.main.window.decorView.takeIf { !it.isLayoutRequested } }
                app.onScreen {
                    for (view in app.all(app.main.window.decorView).filter { it is TrayItem && it.isShown }) {
                        val smallest = minOf(view.width, view.height) / view.resources.displayMetrics.density
                        assertTrue("$tool: ${view.contentDescription} is $smallest dp", smallest >= 47)
                    }
                }
            }
        }
    }
}
