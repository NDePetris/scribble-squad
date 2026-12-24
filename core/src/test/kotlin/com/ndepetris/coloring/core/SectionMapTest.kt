package com.ndepetris.coloring.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SectionMapTest {
    // 1 1 2
    // 1 40000 2
    private val bytes = shortArrayOf(1, 1, 2, 1, 40000.toShort(), 2)
        .flatMap { listOf(it.toByte(), (it.toInt() shr 8).toByte()) }.toByteArray()
    private val map = SectionMap.read(bytes.inputStream(), 3, 2)

    @Test
    fun `reads numbers above 32767 and stays on the page`() {
        assertEquals(1, map.at(0.9f, 0f))
        assertEquals(40000, map.at(1f, 1.5f))
        assertEquals(2, map.at(99f, 99f))
        assertEquals(1, map.at(-5f, -5f))
    }

    @Test
    fun `a file of the wrong length is refused`() {
        assertFailsWith<IllegalArgumentException> { SectionMap.read(bytes.inputStream(), 3, 3) }
        assertFailsWith<IllegalArgumentException> { SectionMap.read(bytes.inputStream(), 3, 1) }
    }

    @Test
    fun `a pixel without a section is refused`() {
        val e = assertFailsWith<IllegalArgumentException> { SectionMap(3, 2, shortArrayOf(1, 1, 2, 1, 0, 2)) }
        assertEquals("Pixel 1, 1 has no section", e.message)
        assertFailsWith<IllegalArgumentException> { SectionMap.read(ByteArray(12).inputStream(), 3, 2) }
    }

    @Test
    fun `impossible sizes are refused, also when they would overflow`() {
        for ((width, height) in listOf(0 to 0, 0 to 5, -1 to -6, 2049 to 1, 65536 to 65536)) {
            assertFailsWith<IllegalArgumentException> { SectionMap(width, height, ShortArray(0)) }
            assertFailsWith<IllegalArgumentException> { SectionMap.read(ByteArray(0).inputStream(), width, height) }
        }
    }

    @Test
    fun `a mask marks one section and nothing off the page`() {
        val mask = ByteArray(4) { 9 }
        assertEquals(3, map.mask(1, 0, 0, 2, mask))
        assertEquals(listOf<Byte>(-1, -1, -1, 0), mask.toList())
        assertEquals(1, map.mask(40000, 0, 0, 2, mask))
        assertEquals(2, map.mask(2, 2, 0, 2, mask))
        assertEquals(listOf<Byte>(-1, 0, -1, 0), mask.toList())
    }
}
