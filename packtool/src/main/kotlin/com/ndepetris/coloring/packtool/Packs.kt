package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.ColorablePage
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.SheetProcessor
import java.awt.image.BufferedImage
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO

/** What the app gets of one page. SPEC.md describes the three files. */
class FinishedPage(val width: Int, val height: Int, private val lines: ByteArray, private val sections: ByteArray, private val thumb: GrayImage) {
    val sectionCount get() = (sections.indices step 2).maxOf { (sections[it].toInt() and 255) or (sections[it + 1].toInt() and 255 shl 8) }

    /**
     * SHA-256 of everything a child will see and touch. It covers the pixels rather than the PNG files, because another
     * Java version may pack the same pixels differently.
     */
    val digest: String by lazy {
        sha256("page $width $height ${thumb.width} ${thumb.height}\n".toByteArray(), lines, sections, thumb.bytes())
    }

    fun write(folder: File) {
        folder.mkdirs()
        ImageIO.write(image(width, height, lines), "png", File(folder, LINES))
        File(folder, SECTIONS).writeBytes(sections)
        ImageIO.write(image(thumb.width, thumb.height, thumb.bytes()), "png", File(folder, THUMB))
    }

    companion object {
        const val LINES = "lines.png"
        const val SECTIONS = "sections.bin"
        const val THUMB = "thumb.png"
        val FILES = listOf(LINES, SECTIONS, THUMB)

        fun of(page: ColorablePage): FinishedPage {
            val sections = ByteArray(page.sections.size * 2)
            for ((i, section) in page.sections.withIndex()) {
                sections[2 * i] = section.toByte()
                sections[2 * i + 1] = (section.toInt() shr 8).toByte()
            }
            val paper = GrayImage(page.width, page.height, IntArray(page.lines.size) { 255 - (page.lines[it].toInt() and 255) })
            return FinishedPage(page.width, page.height, page.lines, sections, paper.scaleToLongEdge(SheetProcessor.LONG_EDGE / 4))
        }

        fun read(folder: File): FinishedPage {
            val lines = pixels(File(folder, LINES))
            return FinishedPage(lines.width, lines.height, lines.bytes(), File(folder, SECTIONS).readBytes(), pixels(File(folder, THUMB)))
        }

        private fun pixels(file: File): GrayImage {
            val image = ImageIO.read(file)
            return GrayImage(image.width, image.height, image.raster.getPixels(0, 0, image.width, image.height, null as IntArray?))
        }

        private fun GrayImage.bytes() = ByteArray(pixels.size) { pixels[it].toByte() }

        private fun image(width: Int, height: Int, gray: ByteArray) =
            BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY).apply { raster.setDataElements(0, 0, width, height, gray) }
    }
}

fun sha256(vararg parts: ByteArray): String = MessageDigest.getInstance("SHA-256").run {
    parts.forEach(::update)
    digest().joinToString("") { "%02x".format(it) }
}

/** Long enough that two sheets won't share it, and short enough to read out. */
const val CODE_LENGTH = 8

/** Writes the full digest next to each sheet that has one of these review codes. */
fun approve(folder: File, codes: List<String>) {
    codes.find { it.length < CODE_LENGTH }?.let { throw Problem("\"$it\" is too short for a review code") }
    val open = codes.toMutableSet()
    for (sheet in findSheets(folder)) {
        val digest = process(sheet).digest ?: continue
        val code = open.find(digest::startsWith) ?: continue
        val others = sheet.settingsFile.takeIf { it.exists() }?.readLines().orEmpty().filterNot { it.substringBefore('=').trim() == "approved" }
        sheet.settingsFile.writeText((others + "approved=$digest").joinToString("\n", postfix = "\n"))
        println("Approved ${sheet.name}")
        open -= code
    }
    if (open.isNotEmpty()) throw Problem("No sheet looks like $open anymore. Look at a new review page")
}

/**
 * Makes a pack of every folder that has a `pack.properties`. Only approved sheets go in. A page that is already finished
 * is never made again, because children may have colored it: it must stay exactly as it is.
 */
fun buildPacks(folder: File, output: File) {
    val packs = folder.listFiles().orEmpty().filter { File(it, "pack.properties").exists() }.sortedBy { it.name }
    if (packs.isEmpty()) throw Problem("No folder in $folder has a pack.properties")
    val ids = packs.map { readProperties(File(it, "pack.properties")).id(it.name) }
    ids.find { id -> ids.count { it == id } > 1 }?.let { throw Problem("Two packs are called $it") }
    for ((sheets, id) in packs.zip(ids)) buildPack(sheets, id, File(output, id))
    val lost = output.listFiles().orEmpty().filter { it.isDirectory && it.name !in ids }
    if (lost.isNotEmpty()) throw Problem("${lost.map { it.name }} are finished, but their sheets are gone. To take a pack away, put retired=true in its pack.properties")
}

private fun buildPack(folder: File, id: String, output: File) {
    val about = readProperties(File(folder, "pack.properties"))
    val pages = LinkedHashMap<String, String>()
    for (sheet in findSheets(folder)) {
        val approved = sheet.notes["approved"]
        if (approved == null) {
            println("Left out, not approved: ${sheet.name}")
            continue
        }
        val name = sheet.notes.id(sheet.name)
        if (name in pages) throw Problem("Two sheets of $id are called $name")
        val target = File(output, name)
        val page = if (target.exists()) {
            FinishedPage.read(target).also {
                if (it.digest != approved) throw Problem("$id/$name is already finished and looks different. Changed art needs a new id")
            }
        } else {
            val made = process(sheet)
            if (made.digest != approved) {
                println("Left out, it has changed since it was approved: ${sheet.name}")
                continue
            }
            // In one step, so that stopping halfway can't leave a page that seems finished.
            val unfinished = File(output, "$name.tmp").apply { deleteRecursively() }
            FinishedPage.of(made.page!!).also { it.write(unfinished) }
            if (!unfinished.renameTo(target)) throw Problem("Can't write $target")
            FinishedPage.read(target).also { if (it.digest != approved) throw Problem("$target wasn't written right") }
        }
        val title = sheet.notes["title"] ?: throw Problem("${sheet.name} has no title")
        val shownIn = sheet.notes["shownIn"]?.let { ", \"shownIn\": ${quote(it)}" }.orEmpty()
        pages[name] = """    { "id": "$id/$name", "title": ${quote(title)}, "width": ${page.width}, "height": ${page.height}, "sections": ${page.sectionCount}$shownIn }"""
    }
    val lost = output.listFiles().orEmpty().filter { it.isDirectory && it.name !in pages && !it.name.endsWith(".tmp") }
    if (lost.isNotEmpty()) throw Problem("${lost.map { it.name }} of $id are finished, but have no approved sheet anymore. Pictures may need them")
    if (pages.isEmpty()) return println("$id has no approved sheets yet")
    val title = about["title"] ?: throw Problem("$id has no title")
    val retired = if (about["retired"] == "true") "\n  \"retired\": true," else ""
    val text =
        "{\n  \"format\": 1,\n  \"id\": \"$id\",\n  \"title\": ${quote(title)},$retired\n  \"pages\": [\n${pages.values.joinToString(",\n")}\n  ]\n}\n"
    readPack(id, text)
    File(output, "pack.json").writeText(text)
    println("$id: ${pages.size} sheets")
}

private fun Map<String, String>.id(whose: String) =
    (this["id"] ?: throw Problem("$whose has no id")).also { if (!ID.matches(it)) throw Problem("\"$it\" can't be an id. Use small letters, digits and single dashes") }

private fun quote(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
