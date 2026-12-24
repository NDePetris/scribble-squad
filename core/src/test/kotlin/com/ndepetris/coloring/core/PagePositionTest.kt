package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PagePositionTest {
    private val page = PagePosition(1500, 2000).apply { resize(800, 1000) }

    @Test
    fun `starts with the whole page in the middle`() {
        assertEquals(0.5f, page.scale)
        assertEquals(25f, page.left)
        assertEquals(0f, page.top)
    }

    @Test
    fun `zooming keeps the spot under the fingers`() {
        val x = page.pageX(300f)
        val y = page.pageY(400f)
        page.pinch(300f, 400f, 320f, 430f, 3f)
        assertEquals(3f, page.zoom, 0.001f)
        assertEquals(x, page.pageX(320f), 0.01f)
        assertEquals(y, page.pageY(430f), 0.01f)
    }

    @Test
    fun `zoom stays between 1x and 6x`() {
        page.pinch(400f, 500f, 400f, 500f, 100f)
        assertEquals(6f, page.zoom, 0.001f)
        page.pinch(400f, 500f, 400f, 500f, 0.001f)
        assertEquals(1f, page.zoom, 0.001f)
        assertEquals(25f, page.left, 0.01f)
    }

    @Test
    fun `the page can't be pushed off the screen`() {
        page.pinch(400f, 500f, 400f, 500f, 4f)
        page.pinch(0f, 0f, 9000f, 9000f, 1f)
        assertEquals(0f, page.pageX(0f), 0.01f)
        assertEquals(0f, page.pageY(0f), 0.01f)
        page.pinch(0f, 0f, -9000f, -9000f, 1f)
        assertEquals(1500f, page.pageX(800f), 0.01f)
        assertEquals(2000f, page.pageY(1000f), 0.01f)
    }

    @Test
    fun `turning the screen keeps the zoom and the middle`() {
        page.pinch(400f, 500f, 400f, 500f, 4f)
        val x = page.pageX(400f)
        val y = page.pageY(500f)
        page.resize(1000, 800)
        assertEquals(4f, page.zoom, 0.001f)
        assertEquals(x, page.pageX(500f), 0.01f)
        assertEquals(y, page.pageY(400f), 0.01f)
    }
}
