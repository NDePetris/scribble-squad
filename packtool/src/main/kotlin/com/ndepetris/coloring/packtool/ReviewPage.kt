package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.ColorablePage
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.SheetSettings
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO

/** What happened to one sheet: a page, or the reason there isn't one. */
class Reviewed(
    val name: String,
    val settings: SheetSettings? = null,
    /** The sheet as it arrived, made small. */
    val wholeSheet: GrayImage? = null,
    /** The sheet after cropping and scaling, so it lines up with [page]. */
    val original: GrayImage? = null,
    val page: ColorablePage? = null,
    val problem: String? = null,
    val digest: String? = null,
    /** A person has approved exactly this result. */
    val isApproved: Boolean = false,
) {
    val status get() = "Review code ${digest?.take(CODE_LENGTH)}, " + if (isApproved) "approved" else "not approved"
}

/** Long edge of the small picture that shows what trimming cut off. */
const val WHOLE_SHEET_SIZE = 700

/**
 * Writes one HTML file that needs nothing else, so it can be opened from disk or sent to a phone.
 * The pictures are stored inside it, because browsers don't let a page read pixels from files on disk.
 */
fun writeReviewPage(file: File, sheets: Sequence<Reviewed>) {
    val template = Reviewed::class.java.getResource("/review.html")!!.readText()
    val (before, after) = template.split("<!-- SHEETS -->")
    file.absoluteFile.parentFile.mkdirs()
    file.bufferedWriter().use { out ->
        out.write(before)
        for (sheet in sheets) {
            out.write(section(sheet))
            out.flush()
        }
        out.write(after)
    }
}

private fun section(sheet: Reviewed): String {
    val title = "<h2>${escape(sheet.name)}</h2>"
    val page = sheet.page ?: return "<section>$title<p class=\"warning\">Not processed: ${escape(sheet.problem ?: "unknown reason")}</p></section>\n"
    val warnings = page.warnings.joinToString("") { "<p class=\"warning\">${escape(it)}</p>" }
    val facts = "${page.sectionCount} sections, ${page.width} x ${page.height}. Biggest ${percent(page.largestShare)}, " +
        "solid black ${percent(page.solidBlackShare)}. ${sheet.status}. ${describe(sheet.settings!!)}"
    return """
        <section>$title$warnings<p>${escape(facts)}</p>
        <canvas data-width="${page.width}" data-height="${page.height}" data-count="${page.sectionCount}"
          style="aspect-ratio: ${page.width} / ${page.height}"
          data-original="${jpg(sheet.original!!)}"
          data-lines="${png(page) { page.lines[it].toInt() and 0xFF shl 24 }}"
          data-sections="${png(page) { 0xFF shl 24 or (page.sections[it].toInt() and 0xFFFF) }}"></canvas>
        <details><summary>Whole sheet, before trimming</summary><img alt="" src="${jpg(sheet.wholeSheet!!)}"></details>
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
    return dataUrl(image, "png")
}

private fun jpg(gray: GrayImage): String {
    val image = BufferedImage(gray.width, gray.height, BufferedImage.TYPE_BYTE_GRAY)
    image.raster.setDataElements(0, 0, gray.width, gray.height, gray.pixels)
    return dataUrl(image, "jpeg")
}

private fun dataUrl(image: BufferedImage, format: String): String {
    val bytes = ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    return "data:image/$format;base64," + Base64.getEncoder().encodeToString(bytes)
}
