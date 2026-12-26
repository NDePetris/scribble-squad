package com.ndepetris.coloring.core

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Mixes colors like paint. A color is 0xAARRGGBB, and always solid. */
object ColorMix {
    /**
     * [share] goes from 0, only [one], to 1, only [other]. Each paint takes away some of the light, so the parts are
     * multiplied: yellow and blue make green, where an average would be gray. Real paint also gets duller. A child
     * wants purple from red and blue, though, so the mix stays nearly as strong and light as the colors in it.
     */
    fun mix(one: Int, other: Int, share: Float): Int {
        if (share <= 0) return solid(one)
        if (share >= 1 || solid(one) == solid(other)) return solid(other)
        val from = parts(one)
        val to = parts(other)
        val mixed = FloatArray(3) { max(from[it], DARKEST).pow(1 - share) * max(to[it], DARKEST).pow(share) }
        fun between(measure: (FloatArray) -> Float) = measure(from) * (1 - share) + measure(to) * share
        val strength = max(strength(mixed), KEPT * between(::strength))
        val light = max(mixed.max(), KEPT * between { it.max() })
        // The same hue, with its strength and light set anew.
        val top = mixed.max()
        val range = top - mixed.min()
        return color(FloatArray(3) { if (range < 0.001f) light else light * (1 - strength * (top - mixed[it]) / range) })
    }

    /** [amount] goes from -1, nearly black, to 1, nearly white. 0 changes nothing. */
    fun shade(color: Int, amount: Float): Int {
        val toward = if (amount > 0) 1f else 0f
        val share = 0.85f * kotlin.math.abs(amount.coerceIn(-1f, 1f))
        val from = parts(color)
        return color(FloatArray(3) { from[it] + (toward - from[it]) * share })
    }

    /** 0 for gray, 1 for the purest color. */
    private fun strength(parts: FloatArray) = if (parts.max() == 0f) 0f else 1 - parts.min() / parts.max()

    private fun parts(color: Int) = FloatArray(3) { (color shr (16 - 8 * it) and 0xFF) / 255f }
    private fun color(parts: FloatArray) = parts.fold(0xFF) { all, part -> all shl 8 or (part * 255).roundToInt().coerceIn(0, 255) }
    private fun solid(color: Int) = color or (0xFF shl 24)

    /** Black would swallow every other color at once. */
    private const val DARKEST = 0.04f
    private const val KEPT = 0.8f
}
