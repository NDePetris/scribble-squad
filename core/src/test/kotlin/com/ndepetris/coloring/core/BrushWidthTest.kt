package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BrushWidthTest {
    private fun widthAt(speed: Float): Float {
        val brush = BrushWidth(100f)
        var width = 0f
        repeat(50) {
            brush.moved(speed * 8, 8)
            repeat(4) { width = brush.next() }
        }
        return width
    }

    @Test
    fun `slow is wide and fast is thin`() {
        assertEquals(100f, widthAt(0f), 1f)
        assertEquals(35f, widthAt(3f), 1f)
        assertEquals(35f, widthAt(50f), 1f)
        assertTrue(widthAt(1f) > widthAt(2f))
    }

    @Test
    fun `a sudden dash thins the stroke smoothly, and samples at the same moment are fine`() {
        val brush = BrushWidth(100f)
        var width = brush.next()
        brush.moved(500f, 10)
        brush.moved(500f, 0)
        repeat(100) {
            val next = brush.next()
            assertTrue(width - next < 8, "jumped from $width to $next")
            width = next
        }
    }
}
