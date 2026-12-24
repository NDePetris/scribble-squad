package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TouchRulesTest {
    private val log = mutableListOf<String>()
    private val touch = TouchRules(object : TouchRules.Actions {
        override fun startStroke(x: Float, y: Float, time: Long) { log += "start $x,$y" }
        override fun moveStroke(x: Float, y: Float, time: Long) { log += "move $x,$y" }
        override fun finishStroke() { log += "finish" }
        override fun cancelStroke() { log += "cancel" }
        override fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) {
            log += "pinch $fromX,$fromY to $toX,$toY x$factor"
        }
    })

    private fun down(id: Int, x: Float, time: Long, palm: Boolean = false) = touch.down(id, x, 0f, time, palm)
    private fun move(id: Int, x: Float, time: Long, palm: Boolean = false) {
        touch.move(id, x, 0f, time, palm)
        touch.sampleDone()
    }

    private fun up(id: Int, x: Float, time: Long = 1000) = touch.up(id, x, 0f, time, false)
    private fun expect(vararg lines: String) = assertEquals(lines.toList(), log)

    @Test
    fun `one finger draws`() {
        down(0, 1f, 0)
        move(0, 2f, 500)
        up(0, 2f)
        expect("start 1.0,0.0", "move 2.0,0.0", "finish")
    }

    @Test
    fun `a quick second finger cancels the stroke and zooms`() {
        down(0, 0f, 0)
        down(1, 100f, 150)
        move(1, 200f, 160)
        up(1, 200f)
        move(0, 50f, 170) // The finger left over doesn't draw or move the page.
        up(0, 50f)
        expect("start 0.0,0.0", "cancel", "pinch 50.0,0.0 to 100.0,0.0 x2.0")
    }

    @Test
    fun `a lifted finger can come back to the zoom, and drawing works again afterward`() {
        down(0, 0f, 0)
        down(1, 100f, 50)
        up(1, 100f)
        down(2, 100f, 900)
        move(2, 200f, 910)
        up(2, 200f)
        up(0, 0f)
        down(0, 5f, 2000)
        expect("start 0.0,0.0", "cancel", "pinch 50.0,0.0 to 100.0,0.0 x2.0", "start 5.0,0.0")
    }

    @Test
    fun `a late second finger is ignored, also once the first one lifts and lands again`() {
        down(0, 0f, 0)
        down(1, 100f, 151)
        move(1, 120f, 160)
        move(0, 3f, 170)
        up(0, 3f)
        down(0, 7f, 300)
        up(1, 120f)
        up(0, 7f)
        expect("start 0.0,0.0", "move 3.0,0.0", "finish", "start 7.0,0.0", "finish")
    }

    @Test
    fun `a palm doesn't draw or zoom, and a finger can draw beside it`() {
        down(0, 0f, 0, palm = true)
        move(0, 9f, 10, palm = true)
        down(1, 50f, 20)
        up(0, 9f)
        up(1, 50f)
        expect("start 50.0,0.0", "finish")
    }

    @Test
    fun `a touch that quickly spreads into a palm is taken back`() {
        down(0, 0f, 0)
        move(0, 1f, 100, palm = true)
        move(0, 2f, 200, palm = true)
        up(0, 2f)
        expect("start 0.0,0.0", "cancel")
    }

    @Test
    fun `fingers that nearly touch don't make the zoom jump`() {
        down(0, 0f, 0)
        down(1, 2f, 10)
        move(1, 20f, 20)
        expect("start 0.0,0.0", "cancel", "pinch 1.0,0.0 to 10.0,0.0 x1.0")
    }

    @Test
    fun `the spot where the finger lifts is part of the stroke`() {
        down(0, 0f, 0)
        up(0, 80f, 12) // So quick that no move was reported.
        down(0, 0f, 500)
        move(0, 10f, 510)
        up(0, 30f, 518)
        expect("start 0.0,0.0", "move 80.0,0.0", "finish", "start 0.0,0.0", "move 10.0,0.0", "move 30.0,0.0", "finish")
    }

    @Test
    fun `the spot where a zooming finger lifts counts too`() {
        down(0, 0f, 0)
        down(1, 100f, 10)
        up(1, 200f, 20)
        expect("start 0.0,0.0", "cancel", "pinch 50.0,0.0 to 100.0,0.0 x2.0")
    }

    @Test
    fun `a finger that turns into a palm later ends the stroke but keeps it`() {
        down(0, 0f, 0)
        move(0, 10f, 400)
        move(0, 20f, 410, palm = true)
        move(0, 30f, 420)
        up(0, 30f)
        down(0, 5f, 2000)
        expect("start 0.0,0.0", "move 10.0,0.0", "finish", "start 5.0,0.0")
    }

    @Test
    fun `a zooming finger that turns into a palm stops the zoom without a jump`() {
        down(0, 0f, 0)
        down(1, 100f, 10)
        move(1, 300f, 20, palm = true)
        move(1, 400f, 30)
        move(0, 50f, 40)
        down(2, 150f, 50)
        move(2, 250f, 60)
        expect("start 0.0,0.0", "cancel", "pinch 100.0,0.0 to 150.0,0.0 x2.0")
    }

    /** Moves two fingers over a real page and says where it ends up. */
    private fun page(zoom: Float, order: List<Int>, steps: List<List<Pair<Float, Float>>>): PagePosition {
        val page = PagePosition(1500, 2000).apply {
            resize(800, 1000)
            pinch(400f, 500f, 400f, 500f, zoom)
        }
        val rules = TouchRules(object : TouchRules.Actions {
            override fun startStroke(x: Float, y: Float, time: Long) = Unit
            override fun moveStroke(x: Float, y: Float, time: Long) = Unit
            override fun finishStroke() = Unit
            override fun cancelStroke() = Unit
            override fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) =
                page.pinch(fromX, fromY, toX, toY, factor)
        })
        for (id in 0..1) rules.down(id, steps[0][id].first, steps[0][id].second, 0, false)
        for (step in steps.drop(1)) {
            for (id in order) rules.move(id, step[id].first, step[id].second, 10, false)
            rules.sampleDone()
        }
        return page
    }

    @Test
    fun `two fingers that keep their distance move the page and don't zoom it`() {
        val steps = (0..10).map { listOf(300f + it * 12 to 400f + it * 9, 500f + it * 12 to 460f + it * 9) }
        for (zoom in listOf(1f, 3f, 6f)) {
            for (order in listOf(listOf(0, 1), listOf(1, 0))) {
                val before = page(zoom, order, steps.take(1))
                val after = page(zoom, order, steps)
                assertEquals(zoom, after.zoom, 0.001f)
                val moved = if (zoom == 1f) 0f else 1f // The whole page already fits at 1x, so it stays put.
                assertEquals(before.left + 120 * moved, after.left, 0.05f, "zoom $zoom")
                assertEquals(before.top + 90 * moved, after.top, 0.05f, "zoom $zoom")
            }
        }
    }

    @Test
    fun `the order the fingers are read in makes no difference`() {
        val steps = (0..20).map { listOf(300f - it * 14 to 400f + it * 11, 420f + it * 17 to 520f - it * 23) }
        for (path in listOf(steps, steps.reversed())) {
            for (zoom in listOf(1f, 3f, 6f)) {
                val a = page(zoom, listOf(0, 1), path)
                val b = page(zoom, listOf(1, 0), path)
                assertEquals(listOf(a.scale, a.left, a.top), listOf(b.scale, b.left, b.top))
            }
        }
    }
}
