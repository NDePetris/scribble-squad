package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.Crop
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.SheetSettings
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.image.BufferedImage
import java.io.File
import java.util.Properties
import javax.imageio.ImageIO
import kotlin.math.max

private val imageTypes = setOf("png", "jpg", "jpeg", "webp")

/** PDF pages are drawn a little larger than a finished page, so scaling down keeps lines smooth. */
private const val PDF_LONG_EDGE = 3000f

/** One page to color. A PDF gives one sheet per page. */
class Sheet(val name: String, private val file: File, private val pdfPage: Int?) {
    /** Optional settings live next to the sheet, in a file with the sheet's name plus ".properties". */
    val settingsFile = File(file.parentFile, "${name.substringAfterLast('/')}.properties")

    fun read(): GrayImage = readImage().let {
        GrayImage.fromArgb(it.width, it.height, it.getRGB(0, 0, it.width, it.height, null, 0, it.width))
    }

    private fun readImage(): BufferedImage {
        if (pdfPage == null) return ImageIO.read(file) ?: error("this image can't be read")
        return Loader.loadPDF(file).use { pdf ->
            val size = pdf.getPage(pdfPage).cropBox
            PDFRenderer(pdf).renderImage(pdfPage, PDF_LONG_EDGE / max(size.width, size.height))
        }
    }
}

/** Every sheet under [folder], in name order. */
fun findSheets(folder: File): List<Sheet> = folder.walkTopDown()
    .filter { it.isFile && !it.name.startsWith(".") }
    .sortedBy { it.path }
    .flatMap { file ->
        val name = file.relativeTo(folder).invariantSeparatorsPath
        when (file.extension.lowercase()) {
            in imageTypes -> listOf(Sheet(name, file, null))
            "pdf" -> {
                // A broken PDF still counts as one sheet, so reading it later reports the reason.
                val pages = runCatching { Loader.loadPDF(file).use { it.numberOfPages } }.getOrDefault(1)
                List(pages) { Sheet(if (pages == 1) name else "$name-${it + 1}", file, it) }
            }
            else -> emptyList()
        }
    }
    .toList()

/** Reads settings such as `gapBridge=8` or `crop=0,0,0,6` (left, top, right, bottom, in percent). */
fun readSettings(file: File): SheetSettings {
    if (!file.exists()) return SheetSettings()
    val values = Properties().apply { file.reader().use { load(it) } }
    var settings = SheetSettings()
    for (key in values.stringPropertyNames()) {
        val value = values.getProperty(key).trim()
        fun number(text: String = value) = text.trim().toIntOrNull() ?: error("$key must be a whole number, not \"$text\"")
        settings = when (key) {
            "lineDarkness" -> settings.copy(lineDarkness = number())
            "gapBridge" -> settings.copy(gapBridge = number())
            "speckSize" -> settings.copy(speckSize = number())
            "rotate" -> settings.copy(rotate = number())
            "crop" -> {
                val sides = value.split(",").map { number(it) }
                require(sides.size == 4) { "crop needs four numbers: left, top, right, bottom" }
                settings.copy(crop = Crop(sides[0], sides[1], sides[2], sides[3]))
            }
            else -> error("unknown setting \"$key\"")
        }
    }
    return settings
}
