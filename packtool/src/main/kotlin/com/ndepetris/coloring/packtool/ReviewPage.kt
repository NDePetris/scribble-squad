package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.ColorablePage
import com.ndepetris.coloring.core.SheetSettings
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO

/** What happened to one sheet: a page, or the reason there isn't one. */
class Reviewed(val name: String, val settings: SheetSettings?, val page: ColorablePage?, val problem: String?)

/**
 * Writes one HTML file that needs nothing else, so it can be opened from disk or sent to a phone.
 * The pictures are stored inside it, because browsers don't let a page read pixels from files on disk.
 */
fun writeReviewPage(file: File, sheets: List<Reviewed>) {
    val template = Reviewed::class.java.getResource("/review.html")!!.readText()
    val (before, after) = template.split("<!-- SHEETS -->")
    file.absoluteFile.parentFile.mkdirs()
    file.bufferedWriter().use { out ->
        out.write(before)
        for (sheet in sheets) out.write(section(sheet))
        out.write(after)
    }
}

private fun section(sheet: Reviewed): String {
    val title = "<h2>${escape(sheet.name)}</h2>"
    val page = sheet.page ?: return "<section>$title<p class=\"warning\">Not processed: ${escape(sheet.problem ?: "unknown reason")}</p></section>\n"
    val warnings = page.warnings.joinToString("") { "<p class=\"warning\">${escape(it)}</p>" }
    val facts = "${page.sectionCount} sections, ${page.width} x ${page.height}. Biggest ${percent(page.largestShare)}, " +
        "solid black ${percent(page.solidBlackShare)}. ${describe(sheet.settings!!)}"
    return """
        <section>$title$warnings<p>${escape(facts)}</p>
        <canvas width="${page.width}" height="${page.height}" data-count="${page.sectionCount}"
          data-lines="${png(page) { page.lines[it].toInt() and 0xFF shl 24 }}"
          data-sections="${png(page) { 0xFF shl 24 or (page.sections[it].toInt() and 0xFFFF) }}"></canvas>
        </section>
    """.trimIndent() + "\n"
}

private fun describe(settings: SheetSettings) = settings.run {
    "Settings: lineDarkness=$lineDarkness, gapBridge=$gapBridge, speckSize=$speckSize, " +
        "crop=${crop.left},${crop.top},${crop.right},${crop.bottom}, rotate=$rotate"
}

private fun percent(share: Double) = "%.1f%%".format(java.util.Locale.ROOT, share * 100)

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun png(page: ColorablePage, argb: (Int) -> Int): String {
    val image = BufferedImage(page.width, page.height, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, page.width, page.height, IntArray(page.width * page.height, argb), 0, page.width)
    val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes)
}
