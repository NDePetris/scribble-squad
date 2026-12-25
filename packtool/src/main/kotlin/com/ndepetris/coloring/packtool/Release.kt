package com.ndepetris.coloring.packtool

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO

private const val PLACE = "assets/packs/"

/** One page as `pack.json` has it, also in the packs that were made before this tool. */
private val PAGE = Regex("""\{\s*"id": "([^"]+)",\s*"title": "((?:[^"\\]|\\.)*)",\s*"width": (\d+),\s*"height": (\d+)""")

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
        val ids = HashSet<String>()
        for (pack in names.filter { it.endsWith("/pack.json") }) {
            for (page in PAGE.findAll(read(pack)!!.decodeToString())) {
                val (id, _, width, height) = page.destructured
                pageCount++
                if (!ids.add(id)) problems += "$id is there twice"
                if (id.substringBefore('/') != pack.substringBefore('/')) problems += "$id is in the wrong pack"
                for (file in FinishedPage.FILES) {
                    val bytes = read("$id/$file")
                    if (bytes == null) problems += "$id has no $file" else files["$id/$file"] = sha256(bytes)
                    val fits = when {
                        bytes == null -> true
                        file == FinishedPage.SECTIONS -> bytes.size == width.toInt() * height.toInt() * 2
                        file == FinishedPage.LINES -> ImageIO.read(ByteArrayInputStream(bytes))?.let { it.width == width.toInt() && it.height == height.toInt() } == true
                        else -> ImageIO.read(ByteArrayInputStream(bytes)) != null
                    }
                    if (!fits) problems += "$id/$file doesn't fit the page"
                }
            }
        }
        names.filter { !it.endsWith("/pack.json") && it !in files }.forEach { problems += "$it belongs to no page" }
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
