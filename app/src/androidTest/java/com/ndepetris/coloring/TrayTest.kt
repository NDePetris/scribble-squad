package com.ndepetris.coloring

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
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
    fun fillSwitchesBetweenSolidAndPatternInOneTap() {
        val screen = openSheet()
        fun pattern() = app.onScreen { screen.page.fillPattern }
        fun isOn(name: String) = app.look(name).isSelected
        app.tap("Fill")
        bothWays {
            assertTrue(isOn("Solid") && !isOn("Choose a pattern"))
            app.tap("Choose a pattern")
            assertTrue("a pattern is on at once", pattern() != Pattern.SOLID && isOn("Choose a pattern") && !isOn("Solid"))
            app.tap("Hearts")
            assertFalse(isThere("Zigzag"))
            app.tap("Solid")
            assertEquals(Pattern.SOLID, pattern())
            app.tap("Choose a pattern")
            assertEquals("the last one is back", Pattern.HEARTS, pattern())
            app.tap("Solid")
            assertFalse("its grid closes", isThere("Zigzag"))
        }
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

    @Test
    fun backClosesWhatIsOpenBeforeItLeaves() {
        val screen = openSheet()
        fun back() = app.onScreen {
            @Suppress("DEPRECATION")
            app.main.onBackPressed()
        }
        for ((opener, inside) in listOf("More colors" to "Mix", "Choose a size" to "XL")) {
            app.tap(opener)
            assertTrue(isThere(inside))
            back()
            assertFalse(isThere(inside))
            assertEquals(screen, app.onScreen { app.main.screen })
        }

        app.tap("More colors")
        app.tap("Pick")
        val color = app.onScreen { screen.page.color }
        val now = SystemClock.uptimeMillis()
        fun touch(action: Int) = app.onScreen { screen.page.run { dispatchTouchEvent(MotionEvent.obtain(now, now, action, width / 2f, height / 2f, 0)) } }
        touch(MotionEvent.ACTION_DOWN)
        back()
        touch(MotionEvent.ACTION_UP)
        assertFalse(app.onScreen { screen.page.isPicking })
        assertEquals("a finger that was still down picks nothing", color, app.onScreen { screen.page.color })
        assertFalse("and doesn't paint", app.onScreen { screen.page.canUndo })
        assertEquals(screen, app.onScreen { app.main.screen })
        app.tapPage(screen.page)
        assertTrue("the next one paints again", app.onScreen { screen.page.canUndo })

        back()
        assertTrue(app.onScreen { app.main.screen } !is ColoringScreen)
    }

    /** On a tablet. Phones have less room, and scroll. GitHub also runs this test at the size of a tablet. */
    @Test
    fun buttonsAreBigEnoughAndReadable() {
        val screen = openSheet()
        if (app.main.resources.configuration.smallestScreenWidthDp < 600) return
        app.onScreen { for (i in 1..12) app.main.settings.keepMixed(Color.rgb(20 * i, 90, 60)) } // The tallest grid of colors.
        bothWays {
            fun check(name: String) = checkButtons(name, app.main.window.decorView)
            for (tool in listOf("Marker", "Fill", "Eraser")) {
                app.tap(tool)
                check(tool)
            }
            app.tap("Marker")
            for (opener in listOf("More colors", "Choose a size")) {
                app.tap(opener)
                check(opener)
            }
            app.tap("Pattern")
            check("Patterns")
            app.tap("Stickers")
            check("Stickers")
            app.tap("Stamps")
            check("Stamps")
            app.tap("Stickers") // Back to them, for the next way round.
            app.tap("Choose a sticker") // Closes the grid, which has a sticker of every tool.
            app.tap("Marker")
            app.tap("More colors")
            app.tap("Mix")
            checkButtons("Mixer", app.waitFor("the mixer") { screen.tray.mixer }.window!!.decorView)
            app.onScreen { screen.tray.closeMixer() }
            app.tap("Hide")
            check("Show tools")
            app.tap("Show tools")
        }
    }

    /** Every button is at least 48 dp, less what is lost to whole pixels. Nothing is cut off, and labels are 12 sp or more. */
    private fun checkButtons(where: String, root: View) {
        app.waitFor(where) { root.takeIf { it.width > 0 && !it.isLayoutRequested } }
        app.onScreen {
            val metrics = root.resources.displayMetrics
            for (view in app.all(root).filter { it.isShown && it.hasOnClickListeners() }) {
                val name = "$where: ${view.contentDescription ?: (view as? TextView)?.text}"
                val smallest = minOf(view.width, view.height) / metrics.density
                assertTrue("$name is $smallest dp", smallest >= 47)
                val seen = Rect()
                assertTrue("$name can't be seen", view.getGlobalVisibleRect(seen))
                assertEquals("$name is cut off", view.width to view.height, seen.width() to seen.height())
                if (view !is TextView || view.text.isEmpty()) continue
                val sp = view.textSize / metrics.scaledDensity
                assertTrue("$name has $sp sp", sp > 11.9f)
                assertEquals("$name has one line", 1, view.layout.lineCount)
                val room = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
                assertTrue("$name needs ${view.layout.getLineWidth(0)} of $room", view.layout.getLineWidth(0) <= room)
                val high = view.height - view.compoundPaddingTop - view.compoundPaddingBottom
                assertTrue("$name is ${view.layout.height} high in $high", view.layout.height <= high)
            }
        }
    }
}
