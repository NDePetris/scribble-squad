package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.ndepetris.coloring.core.BrushWidth
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.StrokePath
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Draws on a blank page shown at exactly 1x, and checks the pixels. */
class PaintTest {
    private var page = newPage()

    private fun newPage() = ColoringView(
        InstrumentationRegistry.getInstrumentation().targetContext,
        Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8),
        Painting(SectionMap(SIZE, SIZE, ShortArray(SIZE * SIZE) { 1 })),
    ).apply {
        measure(View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY))
        layout(0, 0, SIZE, SIZE)
        color = Color.BLUE
        size = 3
    }

    private fun shot(): Bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { page.draw(Canvas(it)) }

    private fun stroke(vararg points: Pair<Int, Int>, finish: Boolean = true) {
        page.startStroke(points[0].first.toFloat(), points[0].second.toFloat(), 0)
        for ((i, point) in points.withIndex().drop(1)) page.moveStroke(point.first.toFloat(), point.second.toFloat(), i * STEP_MS)
        if (finish) page.finishStroke()
    }

    /** The biggest difference in any color of any pixel. */
    private fun difference(a: Bitmap, b: Bitmap) = differences(a, b).max()

    /** For each pixel, the biggest difference in any of its colors. */
    private fun differences(a: Bitmap, b: Bitmap): List<Int> {
        fun pixels(image: Bitmap) = IntArray(SIZE * SIZE).also { image.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        val other = pixels(b)
        return pixels(a).mapIndexed { i, p ->
            maxOf(
                abs(Color.red(p) - Color.red(other[i])),
                abs(Color.green(p) - Color.green(other[i])),
                abs(Color.blue(p) - Color.blue(other[i])),
            )
        }
    }

    private fun isBlank(image: Bitmap) = difference(image, blank) == 0
    private val blank = shot()

    @Test
    fun strokesAcrossTilesLookTheSameAsOnOneBigBitmap() {
        // Through the corner where four tiles meet, and along a tile edge.
        val route = listOf(60 to 90, 256 to 256, 450 to 430, 256 to 500, 256 to 40)
        for (tool in BRUSHES) {
            page.tool = tool
            val before = shot()
            stroke(*route.toTypedArray())

            val whole = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(whole)
            val width = tool.widths[page.size]
            val paint = tool.paint(page.color, page.brushPattern, width)
            val brush = if (tool == Tool.BRUSH) BrushWidth(width) else null
            var lastX = route[0].first.toFloat()
            var lastY = route[0].second.toFloat()
            StrokePath(tool.spacing(width)) { x, y ->
                tool.mark(canvas, lastX, lastY, x, y, brush?.next() ?: width, paint, RectF())
                lastX = x
                lastY = y
            }.apply {
                start(lastX, lastY)
                for ((from, to) in route.zipWithNext()) {
                    brush?.moved(hypot((to.first - from.first).toFloat(), (to.second - from.second).toFloat()), STEP_MS)
                    moveTo(to.first.toFloat(), to.second.toFloat())
                }
                finish()
            }
            Canvas(before).drawBitmap(whole, 0f, 0f, Paint().apply { alpha = tool.strokeAlpha })
            // Android rounds some pixels on a stroke's edge differently in a tile. A seam would differ far more.
            val clear = differences(before, shot()).filter { it > 40 }
            // Scratching is solid and made of tiny steps, so that adds up in a pixel or two. A seam is as long as the stroke is wide.
            assertTrue("$tool differs by $clear", clear.size <= if (tool == Tool.SCRATCH) 4 else 0)
        }
    }

    @Test
    fun markerIsFlatWithinAStrokeAndDarkerWhereStrokesOverlap() {
        page.tool = Tool.MARKER
        stroke(100 to 300, 500 to 300, 300 to 300, 300 to 100, 300 to 500) // Goes over itself.
        val once = shot().getPixel(300, 300)
        assertEquals(once, shot().getPixel(150, 300))
        assertEquals(once, shot().getPixel(300, 450))
        assertEquals(255 - Tool.MARKER.strokeAlpha, Color.red(once))

        stroke(100 to 300, 500 to 300)
        val twice = shot().getPixel(150, 300)
        assertEquals((255 - Tool.MARKER.strokeAlpha) * (255 - Tool.MARKER.strokeAlpha) / 255f, Color.red(twice).toFloat(), 2f)
        assertEquals(once, shot().getPixel(300, 450))
    }

    @Test
    fun pencilGetsDarkerWithinAStroke() {
        page.tool = Tool.PENCIL
        fun ink() = shot().let { image -> (200..400).sumOf { 255 - Color.red(image.getPixel(it, 300)) } }
        stroke(100 to 300, 500 to 300)
        val once = ink()
        page = newPage()
        page.tool = Tool.PENCIL
        stroke(100 to 300, 500 to 300, 100 to 300, 500 to 300)
        assertTrue("$once then ${ink()}", ink() > once * 1.2)
    }

    @Test
    fun aTapLeavesARoundDot() {
        for (tool in BRUSHES) {
            page = newPage()
            page.tool = tool
            stroke(256 to 256) // Where four tiles meet.
            val image = shot()
            val reach = (tool.widths[page.size] / 2).toInt()
            for ((x, y) in listOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1)) {
                val quarter = (0 until reach * 2 / 3).sumOf { 255 - Color.red(image.getPixel(256 + x * it, 256 + y * it)) }
                assertTrue("$tool has no paint toward $x,$y", quarter > 0)
            }
            for ((x, y) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                assertEquals("$tool reaches too far", Color.WHITE, image.getPixel(256 + x * (reach + 2), 256 + y * (reach + 2)))
            }
        }
    }

    @Test
    fun paintDoesNotChangeWhenTheFingerLifts() {
        for (tool in BRUSHES) {
            page = newPage()
            page.tool = Tool.MARKER
            stroke(100 to 100, 500 to 500) // Something underneath.
            page.tool = tool
            stroke(100 to 500, 256 to 256, 500 to 100, 100 to 100, finish = false)
            // Lifting also draws the last half step, from the middle of the last move to its end.
            val live = shot().withoutTop()
            page.finishStroke()
            val difference = difference(live, shot().withoutTop())
            assertTrue("$tool changes by $difference", difference <= 2)
        }
    }

    private fun Bitmap.withoutTop() = apply { Canvas(this).drawRect(0f, 0f, SIZE.toFloat(), 200f, Paint()) }

    @Test
    fun aCanceledStrokeLeavesNothing() {
        page.tool = Tool.MARKER
        stroke(100 to 100, 500 to 100)
        val before = shot()
        for (tool in BRUSHES) {
            page.tool = tool
            stroke(50 to 50, 550 to 550, finish = false)
            assertNotEquals(0, difference(before, shot()))
            page.cancelStroke()
            assertEquals(0, difference(before, shot()))
        }
    }

    @Test
    fun reusedTilesAreClean() {
        page.tool = Tool.MARKER
        stroke(30 to 30, 570 to 30, 570 to 570, 30 to 570, 300 to 300, finish = false) // Fills every tile.
        page.cancelStroke()
        assertTrue(isBlank(shot()))
        page.color = Color.RED
        stroke(256 to 256)
        val image = shot()
        for (y in 0 until SIZE step 3) {
            for (x in 0 until SIZE step 3) {
                val far = abs(x - 256) > 60 || abs(y - 256) > 60
                if (far) assertEquals("old paint at $x,$y", Color.WHITE, image.getPixel(x, y))
                assertEquals("old color at $x,$y", 255, Color.red(image.getPixel(x, y)))
            }
        }
    }

    @Test
    fun aQuickStrokeReachesTheSpotWhereTheFingerLifts() {
        page.tool = Tool.MARKER
        val time = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, after: Long) =
            MotionEvent.obtain(time, time + after, action, x, 300f, 0).run {
                page.onTouchEvent(this)
                recycle()
            }
        send(MotionEvent.ACTION_DOWN, 100f, 0)
        send(MotionEvent.ACTION_UP, 500f, 12)
        for (x in 100..500 step 50) assertNotEquals("no paint at $x", Color.WHITE, shot().getPixel(x, 300))
    }

    private companion object {
        const val SIZE = 600
        const val STEP_MS = 100L
        val BRUSHES = Tool.values().filter { it.isBrush } - Tool.ERASER
    }
}
