package com.ndepetris.coloring.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The colors are those of the app's tray. */
class ColorMixTest {
    private val red = rgb(226, 48, 52)
    private val yellow = rgb(255, 214, 46)
    private val blue = rgb(38, 122, 222)
    private val green = rgb(58, 170, 76)
    private val white = rgb(255, 255, 255)
    private val black = rgb(30, 30, 34)

    private fun rgb(r: Int, g: Int, b: Int) = 0xFF shl 24 or (r shl 16) or (g shl 8) or b
    private fun r(color: Int) = color shr 16 and 0xFF
    private fun g(color: Int) = color shr 8 and 0xFF
    private fun b(color: Int) = color and 0xFF

    /** Red is 0, green is 120 and blue is 240. */
    private fun hue(color: Int): Float {
        val hsb = java.awt.Color.RGBtoHSB(r(color), g(color), b(color), null)
        assertTrue(hsb[1] > 0.35f, "${Integer.toHexString(color)} is dull")
        return hsb[0] * 360
    }

    private fun mix(one: Int, other: Int) = ColorMix.mix(one, other, 0.5f)

    @Test
    fun `the mixes every child knows`() {
        assertTrue(hue(mix(yellow, blue)) in 90f..150f, "yellow and blue make green, not ${Integer.toHexString(mix(yellow, blue))}")
        assertTrue(hue(mix(red, blue)) in 255f..310f, "red and blue make purple, not ${Integer.toHexString(mix(red, blue))}")
        assertTrue(hue(mix(red, yellow)) in 10f..40f, "red and yellow make orange, not ${Integer.toHexString(mix(red, yellow))}")
        assertTrue(hue(mix(red, green)) in 10f..60f && r(mix(red, green)) < 200, "red and green make brown, not ${Integer.toHexString(mix(red, green))}")
        val pink = mix(red, white)
        assertTrue(r(pink) > 220 && g(pink) in 90..190 && b(pink) in 90..190, "red and white make pink, not ${Integer.toHexString(pink)}")
        val gray = mix(black, white)
        assertTrue(r(gray) in 70..180 && abs(r(gray) - b(gray)) < 20, "black and white make gray, not ${Integer.toHexString(gray)}")
    }

    @Test
    fun `the ends are the colors themselves`() {
        for (one in listOf(red, yellow, blue, white, black)) for (other in listOf(red, green, white, black)) {
            assertEquals(one, ColorMix.mix(one, other, 0f))
            assertEquals(other, ColorMix.mix(one, other, 1f))
            for (i in 0..10) assertEquals(0xFF, ColorMix.mix(one, other, i / 10f) ushr 24)
        }
    }

    @Test
    fun `a color mixed with itself stays exactly the same`() {
        val custom = listOf(rgb(0, 0, 0), rgb(1, 0, 0), rgb(0, 0, 3), rgb(9, 9, 9), rgb(127, 128, 129), rgb(83, 7, 201), mix(yellow, blue), ColorMix.shade(red, -1f))
        for (color in listOf(red, yellow, blue, green, white, black) + custom) {
            for (i in 0..20) assertEquals(color, ColorMix.mix(color, color, i / 20f), Integer.toHexString(color))
        }
    }

    @Test
    fun `the slider moves without jumps`() {
        for ((one, other) in listOf(yellow to blue, red to blue, black to white, red to green, white to black)) {
            for (i in 0 until 100) {
                val from = ColorMix.mix(one, other, i / 100f)
                val to = ColorMix.mix(one, other, (i + 1) / 100f)
                val step = maxOf(abs(r(from) - r(to)), abs(g(from) - g(to)), abs(b(from) - b(to)))
                assertTrue(step <= 16, "a jump of $step at $i from ${Integer.toHexString(one)} to ${Integer.toHexString(other)}")
            }
        }
    }

    @Test
    fun `light and dark`() {
        assertEquals(red, ColorMix.shade(red, 0f))
        assertTrue(b(ColorMix.shade(blue, 1f)) > 240 && r(ColorMix.shade(blue, 1f)) in 200..254)
        assertTrue(g(ColorMix.shade(white, -1f)) in 1..60)
        assertTrue(g(ColorMix.shade(green, 0.5f)) > g(green) && g(ColorMix.shade(green, -0.5f)) < g(green))
    }
}
