package com.ndepetris.coloring.core

/** Runs by itself, with little memory. See [SameResultTest]. */
fun main() {
    val edge = SheetProcessor.LONG_EDGE
    // A maze with some dust, so that there are many sections and long ways between them.
    val page = GrayImage(edge, edge, ByteArray(edge * edge) {
        val x = it % edge
        val y = it / edge
        val isWall = x % 32 < 3 && y % 512 > 24 || y % 512 < 3 && x % 96 > 40 || x % 512 < 3 || y % 1024 < 3 || it % 9973 == 0
        (if (isWall) 20 else 235 - x / 64).toByte()
    })
    println(SheetProcessor.findPage(page).sectionCount)
}
