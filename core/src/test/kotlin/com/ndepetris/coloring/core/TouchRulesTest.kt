package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TouchRulesTest {
    private val log = mutableListOf<String>()
    private val touch = TouchRules(object : TouchRules.Actions {
        override fun startStroke(x: Float, y: Float) { log += "start $x,$y" }
        override fun moveStroke(x: Float, y: Float) { log += "move $x,$y" }
        override fun finishStroke() { log += "finish" }
        override fun cancelStroke() { log += "cancel" }
        override fun pinch(fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float) {
            log += "pinch $fromX,$fromY to $toX,$toY x$factor"
        }
    })

    private fun down(id: Int, x: Float, time: Long, palm: Boolean = false) = touch.down(id, x, 0f, time, palm)
    private fun move(id: Int, x: Float, time: Long, palm: Boolean = false) = touch.move(id, x, 0f, time, palm)
    private fun expect(vararg lines: String) = assertEquals(lines.toList(), log)

    @Test
    fun `one finger draws`() {
        down(0, 1f, 0)
        move(0, 2f, 500)
        touch.up(0)
        expect("start 1.0,0.0", "move 2.0,0.0", "finish")
    }

    @Test
    fun `a quick second finger cancels the stroke and zooms`() {
        down(0, 0f, 0)
        down(1, 100f, 150)
        move(1, 200f, 160)
        touch.up(1)
        move(0, 50f, 170) // The finger left over doesn't draw or move the page.
        touch.up(0)
        expect("start 0.0,0.0", "cancel", "pinch 50.0,0.0 to 100.0,0.0 x2.0")
    }

    @Test
    fun `a lifted finger can come back to the zoom, and drawing works again afterward`() {
        down(0, 0f, 0)
        down(1, 100f, 50)
        touch.up(1)
        down(2, 100f, 900)
        move(2, 200f, 910)
        touch.up(2)
        touch.up(0)
        down(0, 5f, 2000)
        expect("start 0.0,0.0", "cancel", "pinch 50.0,0.0 to 100.0,0.0 x2.0", "start 5.0,0.0")
    }

    @Test
    fun `a late second finger is ignored, also once the first one lifts and lands again`() {
        down(0, 0f, 0)
        down(1, 100f, 151)
        move(1, 120f, 160)
        move(0, 3f, 170)
        touch.up(0)
        down(0, 7f, 300)
        touch.up(1)
        touch.up(0)
        expect("start 0.0,0.0", "move 3.0,0.0", "finish", "start 7.0,0.0", "finish")
    }

    @Test
    fun `a palm doesn't draw or zoom, and a finger can draw beside it`() {
        down(0, 0f, 0, palm = true)
        move(0, 9f, 10, palm = true)
        down(1, 50f, 20)
        touch.up(0)
        touch.up(1)
        expect("start 50.0,0.0", "finish")
    }

    @Test
    fun `a touch that quickly spreads into a palm is taken back`() {
        down(0, 0f, 0)
        move(0, 1f, 100, palm = true)
        move(0, 2f, 200, palm = true)
        touch.up(0)
        expect("start 0.0,0.0", "cancel")
    }

    @Test
    fun `fingers that nearly touch don't make the zoom jump`() {
        down(0, 0f, 0)
        down(1, 2f, 10)
        move(1, 20f, 20)
        expect("start 0.0,0.0", "cancel", "pinch 1.0,0.0 to 10.0,0.0 x1.0")
    }
}
