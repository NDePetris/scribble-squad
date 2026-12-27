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

/** A letter page scanned at 600 dpi has 34 million pixels. Anything much bigger is a mistake or a poster. */
const val MOST_PIXELS = 50_000_000L

/** One page to color. A PDF gives one sheet per page. */
class Sheet(val name: String, private val file: File, private val pdfPage: Int?) {
    /** Optional settings live next to the sheet, in a file with the sheet's name plus ".properties". */
    val settingsFile = File(file.parentFile, "${name.substringAfterLast('/')}.properties")

    /** What a person has written down about the sheet. */
    val notes by lazy { readProperties(settingsFile) }

    fun read(): GrayImage {
        val image = readImage()
        // One row at a time, so a big image isn't held in memory a second time.
        val pixels = ByteArray(image.width * image.height)
        val row = IntArray(image.width)
        for (y in 0 until image.height) {
            image.getRGB(0, y, image.width, 1, row, 0, image.width)
            GrayImage.fromArgb(image.width, 1, row).pixels.copyInto(pixels, y * image.width)
        }
        return GrayImage(image.width, image.height, pixels)
    }

    private fun readImage(): BufferedImage {
        if (pdfPage == null) return readImageFile(file)
        return Loader.loadPDF(file).use { pdf ->
            val size = pdf.getPage(pdfPage).cropBox
            PDFRenderer(pdf).renderImage(pdfPage, PDF_LONG_EDGE / max(size.width, size.height))
        }
    }
}

/** Checks the size written at the start of the file before loading any pixels. */
private fun readImageFile(file: File): BufferedImage = ImageIO.createImageInputStream(file).use { input ->
    val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: error("this image can't be read")
    try {
        reader.input = input
        val width = reader.getWidth(0)
        val height = reader.getHeight(0)
        check(width.toLong() * height <= MOST_PIXELS) {
            "$width x $height is too large. Shrink it to ${MOST_PIXELS / 1_000_000} million pixels or fewer"
        }
        reader.read(0)
    } finally {
        reader.dispose()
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

/** Not settings, but notes for making packs. Where a sheet comes from and what it may be used for stays on the computer. */
private val NOTES = setOf("id", "title", "approved", "source", "rights", "shownIn")

fun readProperties(file: File): Map<String, String> {
    if (!file.exists()) return emptyMap()
    val values = Properties().apply { file.reader().use { load(it) } }
    return values.stringPropertyNames().associateWith { values.getProperty(it).trim() }
}

/** Reads settings such as `gapBridge=8` or `crop=0,0,0,6` (left, top, right, bottom, in percent). */
fun readSettings(file: File): SheetSettings {
    var settings = SheetSettings()
    for ((key, value) in readProperties(file)) {
        if (key in NOTES) continue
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
