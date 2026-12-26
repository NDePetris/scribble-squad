package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.SheetProcessor
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import kotlin.math.roundToInt

private const val PLACE = "assets/packs/"

/**
 * Looks inside a finished app. Every page must be whole, every page of the [last] release must still be there without a
 * change, and every finished page in [packs] must have made it in. A manifest has the same lines as `sha256sum`.
 */
fun checkRelease(apk: File, last: File?, packs: File?, new: File?) {
    val problems = ArrayList<String>()
    val files = sortedMapOf<String, String>()
    var pageCount = 0
    ZipFile(apk).use { zip ->
        fun read(name: String) = zip.getEntry(PLACE + name)?.let { zip.getInputStream(it).use { input -> input.readBytes() } }
        val names = zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(PLACE) }.map { it.name.removePrefix(PLACE) }.toList()
        val packFiles = names.filter { it.endsWith("/pack.json") && it.count { c -> c == '/' } == 1 }
        for (pack in packFiles) {
            val pages = try {
                readPack(pack.substringBefore('/'), read(pack)!!.decodeToString(throwOnInvalidSequence = true))
            } catch (e: Problem) {
                problems += e.message!!
                continue
            } catch (_: CharacterCodingException) {
                problems += "$pack isn't UTF-8"
                continue
            }
            for (page in pages) {
                pageCount++
                for (file in FinishedPage.FILES) {
                    val name = "${page.id}/$file"
                    val bytes = read(name)
                    if (bytes == null) {
                        problems += "${page.id} has no $file"
                        continue
                    }
                    files[name] = sha256(bytes)
                    problemWith(page, file, bytes)?.let { problems += "$name doesn't fit the page: $it" }
                }
            }
        }
        names.filter { it !in packFiles && it !in files }.forEach { problems += "$it belongs to no page" }
    }
    if (pageCount == 0) problems += "The app has no pages"
    val before = last?.readLines().orEmpty().filter { it.isNotBlank() }.associate { it.substringAfter("  ") to it.substringBefore("  ") }
    if (last != null && before.isEmpty()) problems += "$last is empty"
    for ((file, digest) in before) {
        if (file !in files) problems += "$file was in the last release and is gone" else if (files[file] != digest) problems += "$file has changed since the last release"
    }
    if (packs != null) {
        val made = packs.walkTopDown().filter { it.isFile && it.name in FinishedPage.FILES }.toList()
        if (made.isEmpty()) problems += "There are no finished pages in $packs"
        for (file in made) {
            val name = file.relativeTo(packs).invariantSeparatorsPath
            if (files[name] != sha256(file.readBytes())) problems += "$name didn't make it into the app"
        }
    }
    if (problems.isNotEmpty()) throw Problem("Don't release this:\n" + problems.joinToString("\n") { "- $it" })
    new?.writeText(files.entries.joinToString("\n", postfix = "\n") { "${it.value}  ${it.key}" })
    println("$apk is complete: $pageCount pages, ${before.size / FinishedPage.FILES.size} of them from the last release and unchanged")
}

/** What is wrong with one file of a page, or null. The app would refuse the page, or color the wrong places. */
private fun problemWith(page: PackedPage, file: String, bytes: ByteArray): String? {
    if (file == FinishedPage.SECTIONS) {
        val sections = try {
            SectionMap.read(bytes.inputStream(), page.width, page.height)
        } catch (e: IllegalArgumentException) {
            return e.message
        }
        val found = BooleanArray(0x10000)
        for (y in 0 until page.height) for (x in 0 until page.width) found[sections.at(x.toFloat(), y.toFloat())] = true
        val numbers = found.indices.filter { found[it] }
        return if (numbers == (1..page.sections).toList()) null else "it should have the sections 1 to ${page.sections}, but has ${numbers.size}, up to ${numbers.last()}"
    }
    val image = try {
        ImageIO.read(ByteArrayInputStream(bytes))
    } catch (_: IOException) {
        null
    } ?: return "it isn't a whole picture"
    val scale = if (file == FinishedPage.LINES) 1.0 else SheetProcessor.LONG_EDGE / 4.0 / maxOf(page.width, page.height)
    val width = (page.width * scale).roundToInt()
    val height = (page.height * scale).roundToInt()
    return when {
        image.width != width || image.height != height -> "it is ${image.width} x ${image.height} instead of $width x $height"
        image.raster.numBands != 1 || image.colorModel.pixelSize != 8 -> "it isn't an 8-bit gray picture"
        else -> null
    }
}
