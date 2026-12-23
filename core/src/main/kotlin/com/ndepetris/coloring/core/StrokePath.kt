package com.ndepetris.coloring.core

import kotlin.math.ceil
import kotlin.math.hypot

/** Receives points one at a time. Not a lambda, which would create garbage for every point while a child draws. */
fun interface PointSink {
    fun point(x: Float, y: Float)
}

/**
 * Smooths a finger's positions into a curve and hands out points along it, [spacing] apart.
 * Even spacing makes a stroke look the same however fast the finger moved or the screen reported it.
 */
class StrokePath(private val spacing: Float, private val sink: PointSink) {
    private var fingerX = 0f
    private var fingerY = 0f

    /** Where the curve has reached: halfway between the last two finger positions. */
    private var curveX = 0f
    private var curveY = 0f

    /** Distance covered since the last point handed out. */
    private var sincePoint = 0f

    fun start(x: Float, y: Float) {
        fingerX = x
        fingerY = y
        curveX = x
        curveY = y
        sincePoint = 0f
        sink.point(x, y)
    }

    fun moveTo(x: Float, y: Float) {
        if (x == fingerX && y == fingerY) return
        curveTo(fingerX, fingerY, (fingerX + x) / 2, (fingerY + y) / 2)
        fingerX = x
        fingerY = y
    }

    /** Covers the last half step, up to where the finger lifted. */
    fun finish() = lineTo(fingerX, fingerY)

    private fun curveTo(bendX: Float, bendY: Float, endX: Float, endY: Float) {
        val startX = curveX
        val startY = curveY
        val length = hypot(bendX - startX, bendY - startY) + hypot(endX - bendX, endY - bendY)
        val steps = ceil(length / spacing).toInt().coerceIn(1, 64)
        for (step in 1..steps) {
            val t = step.toFloat() / steps
            val a = (1 - t) * (1 - t)
            val b = 2 * t * (1 - t)
            lineTo(a * startX + b * bendX + t * t * endX, a * startY + b * bendY + t * t * endY)
        }
    }

    private fun lineTo(x: Float, y: Float) {
        val fromX = curveX
        val fromY = curveY
        val length = hypot(x - fromX, y - fromY)
        curveX = x
        curveY = y
        if (length == 0f) return
        var at = spacing - sincePoint
        while (at <= length) {
            sink.point(fromX + (x - fromX) * at / length, fromY + (y - fromY) * at / length)
            at += spacing
        }
        sincePoint = length - (at - spacing)
    }
}
