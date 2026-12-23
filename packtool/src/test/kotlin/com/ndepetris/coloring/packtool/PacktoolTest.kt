package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.Crop
import com.ndepetris.coloring.core.SheetSettings
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import java.awt.BasicStroke
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class PacktoolTest {
    private val folder = createTempDirectory("sheets").toFile()

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun `reads every format, and each PDF page is its own sheet`() {
        val square = BufferedImage(400, 500, BufferedImage.TYPE_INT_RGB)
        square.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, 400, 500)
            color = Color.BLACK
            stroke = BasicStroke(4f)
            drawRect(50, 50, 300, 400)
        }
        ImageIO.write(square, "png", File(folder, "a.png"))
        ImageIO.write(square, "jpg", File(folder, "b.JPG"))
        PDDocument().use { pdf ->
            repeat(2) {
                val page = PDPage().also(pdf::addPage)
                PDPageContentStream(pdf, page).use {
                    it.setLineWidth(3f)
                    it.addRect(100f, 100f, 300f, 500f)
                    it.stroke()
                }
            }
            pdf.save(File(folder, "c.pdf"))
        }
        File(folder, "d.webp").writeBytes(Base64.getDecoder().decode(TINY_WEBP))
        File(folder, "notes.txt").writeText("not a sheet")

        val sheets = review(folder)
        assertEquals(listOf("a.png", "b.JPG", "c.pdf-1", "c.pdf-2", "d.webp"), sheets.map { it.name })
        for (sheet in sheets) assertEquals(2, assertNotNull(sheet.page, "${sheet.name}: ${sheet.problem}").sectionCount, sheet.name)
    }

    @Test
    fun `a broken file or setting is reported and doesn't stop the rest`() {
        File(folder, "a.png").writeText("not really a picture")
        File(folder, "b.pdf").writeText("not really a PDF")
        ImageIO.write(BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB), "png", File(folder, "c.png"))
        File(folder, "c.png.properties").writeText("gapBrige=3")
        ImageIO.write(BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB), "png", File(folder, "d.png"))

        val sheets = review(folder)
        assertEquals(listOf(true, true, true, false), sheets.map { it.problem != null })
        assertContains(sheets[2].problem!!, "gapBrige")
        val html = File(folder, "out/review.html")
        writeReviewPage(html, sheets)
        assertEquals(3, "Not processed".toRegex().findAll(html.readText()).count())
    }

    @Test
    fun `settings files change only what they name`() {
        val file = File(folder, "x.properties").apply { writeText("gapBridge = 8\ncrop = 0, 0, 0, 6\n") }
        assertEquals(SheetSettings(gapBridge = 8, crop = Crop(bottom = 6)), readSettings(file))
        assertEquals(SheetSettings(), readSettings(File(folder, "missing.properties")))
        file.writeText("gapBridge=99")
        assertFailsWith<IllegalArgumentException> { readSettings(file) }
    }

    private companion object {
        /** A 200 x 200 black square outline on white. */
        const val TINY_WEBP = 
            "UklGRuwAAABXRUJQVlA4IOAAAABwEQCdASrIAMgAPxGIulSsKyYjKd9YAYAiCWlu4XaxG2tAl/I4GJZw6F9Oe85IXm8udIP7AZpeozlUuYC83l" +
                "zmY756wmnyCzhh+hPs4F9XEPv2KS0XoXyXXfpeK4o0PN64aOy+nPbtalx/4tIKMmP9eH459T5atwvPSGsgivLnSEAmmlUf47OT1oJ8OcOhfTn4" +
                "58QAAP7/axMACu3DJAsrWljje4R4yvZ46gKR57SwNz8cNgagFAYsla/jxCHKU9VBGAAAAKRX7ksWs16bqjQBa5tVCFSkF4ArIrhVqtAAAA=="
    }
}
