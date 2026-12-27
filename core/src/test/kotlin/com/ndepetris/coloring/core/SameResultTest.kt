package com.ndepetris.coloring.core

import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * People have approved sheets as the section finder made them, so it must go on making exactly the same ones. These
 * digests come from before it was changed to use less memory. Never update them to make a test pass.
 */
class SameResultTest {
    @Test
    fun `a page comes out exactly as it always has`() {
        val expected = """
            1593 x 2048, 72 sections, 92154, 45528, 192fcc5136856eb3
            1593 x 2048, 68 sections, 92739, 45528, d9ff490292cd0776
            1593 x 2048, 79 sections, 83439, 45528, 9f3357f42f842195
            1593 x 2048, 73 sections, 92269, 55921, d715bc073f8974bb
            2048 x 1396, 68 sections, 76295, 56317, 4e9081e97fffceb9
            2048 x 1497, 125 sections, 62917, 0, 4bb71a4048a911bd
            2048 x 2048, 121 sections, 139237, 4281, 2b06abd26768baf0
        """.trimIndent().lines()
        assertEquals(expected, digests())
    }

    /** The app has to find sections on a tablet, where one app may use little memory. */
    @Test
    fun `the largest page there is needs less than 80 MB`() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val program = ProcessBuilder(java, "-Xmx80m", "-XX:+UseSerialGC", "-cp", System.getProperty("java.class.path"), "com.ndepetris.coloring.core.LargestPageKt")
        val process = program.redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), output)
    }
}

fun digests() = buildList {
    for (settings in listOf(SheetSettings(), SheetSettings(gapBridge = 0), SheetSettings(gapBridge = 12), SheetSettings(lineDarkness = 10, speckSize = 0), SheetSettings(crop = Crop(5, 0, 10, 3), rotate = 90))) {
        add(digest(SheetProcessor.process(scribbles(700, 900, 1), settings)))
    }
    add(digest(SheetProcessor.process(scribbles(2600, 1900, 2))))
    add(digest(SheetProcessor.process(scribbles(1300, 1300, 3), SheetSettings(gapBridge = 7))))
}

private fun digest(page: ColorablePage): String {
    val hash = MessageDigest.getInstance("SHA-256")
    hash.update(page.lines)
    for (section in page.sections) {
        hash.update(section.toByte())
        hash.update((section.toInt() shr 8).toByte())
    }
    val start = hash.digest().take(8).joinToString("") { "%02x".format(it) }
    return "${page.width} x ${page.height}, ${page.sectionCount} sections, ${Math.round(page.largestShare * 1e6)}, ${Math.round(page.solidBlackShare * 1e6)}, $start"
}

/**
 * Circles, some with gaps or filled, on shaded paper with grain and dust. It uses nothing but arithmetic, because
 * another Java version may draw a shape a little differently.
 */
fun scribbles(width: Int, height: Int, seed: Int): GrayImage {
    val random = Random(seed)
    class Circle(val x: Int, val y: Int, val radius: Int, val thickness: Int, val gap: Int, val isSolid: Boolean)
    val circles = List(28) {
        Circle(random.nextInt(width), random.nextInt(height), 20 + random.nextInt(width / 4), 2 + random.nextInt(8), random.nextInt(9), random.nextInt(8) == 0)
    }
    val gray = IntArray(width * height) {
        val x = it % width
        val y = it / width
        val paper = 250 - 90 * x / width - 40 * y / height
        var ink = 0.0
        for (c in circles) {
            val dx = x - c.x
            val dy = y - c.y
            if (abs(dx) > c.radius + 9 || abs(dy) > c.radius + 9 || dy > 0 && abs(dx) < c.gap) continue
            val distance = sqrt((dx * dx + dy * dy).toDouble())
            val edge = if (c.isSolid && c.radius < 90) distance - c.radius else abs(distance - c.radius) - c.thickness / 2.0
            ink = maxOf(ink, (0.5 - edge).coerceIn(0.0, 1.0))
        }
        val dust = if (random.nextInt(4000) == 0) 120 else 0
        (paper * (1 - 0.85 * ink) + random.nextInt(9) - 4 - dust).toInt().coerceIn(0, 255)
    }
    return GrayImage.fromArgb(width, height, IntArray(gray.size) { 0xFF shl 24 or (gray[it] * 0x010101) })
}
