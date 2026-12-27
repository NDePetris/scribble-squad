package com.ndepetris.coloring.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NearestMarkedTest {
    @Test
    fun `nothing marked`() {
        assertTrue(distanceToMarked(5, 4) { false }.all { it == FAR })
        assertTrue(nearestMarked(5, 4) { false }.all { it == -1 })
    }

    @Test
    fun `everything marked`() {
        assertContentEquals(IntArray(20), distanceToMarked(5, 4) { true })
        assertContentEquals(IntArray(20) { it }, nearestMarked(5, 4) { true })
    }

    @Test
    fun `one marked pixel, in every position`() {
        for (only in 0 until 7 * 5) {
            assertTrue(nearestMarked(7, 5) { it == only }.all { it == only }, "marked $only")
            compareWithSlowSearch(7, 5) { it == only }
        }
    }

    @Test
    fun `ties give one of the closest pixels, and the same one every time`() {
        // The middle is equally far from all four corners, and the center lines from two each.
        val corners = setOf(0, 8, 72, 80)
        compareWithSlowSearch(9, 9) { it in corners }
        compareWithSlowSearch(9, 9) { (it % 9 + it / 9) % 4 == 0 }
        val first = nearestMarked(9, 9) { it in corners }
        assertContentEquals(first, nearestMarked(9, 9) { it in corners })
    }

    @Test
    fun `random pictures of many shapes and densities`() {
        val random = Random(11)
        repeat(200) {
            val width = 1 + random.nextInt(40)
            val height = 1 + random.nextInt(40)
            val oneIn = listOf(2, 10, 60, 400)[it % 4]
            val marked = BooleanArray(width * height) { random.nextInt(oneIn) == 0 }
            compareWithSlowSearch(width, height) { marked[it] }
        }
    }

    /** The distance must be the smallest there is, and the index must be a marked pixel at that distance. */
    private fun compareWithSlowSearch(width: Int, height: Int, marked: (Int) -> Boolean) {
        val distances = distanceToMarked(width, height, marked)
        val nearest = nearestMarked(width, height, marked)
        val all = (0 until width * height).filter(marked)
        for (i in 0 until width * height) {
            fun distanceTo(other: Int): Int {
                val dx = i % width - other % width
                val dy = i / width - other / width
                return dx * dx + dy * dy
            }
            val name = "pixel $i of $width x $height"
            assertEquals(all.minOfOrNull(::distanceTo) ?: FAR, distances[i], name)
            val index = nearest[i]
            if (all.isEmpty()) {
                assertEquals(-1, index, name)
            } else {
                assertTrue(marked(index), "$name points at $index, which isn't marked")
                assertEquals(distances[i], distanceTo(index), name)
            }
        }
    }
}
