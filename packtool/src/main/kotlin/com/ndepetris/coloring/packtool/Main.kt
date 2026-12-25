package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.SheetProcessor
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.system.exitProcess

private const val USAGE = """Usage:
  packtool review <sheet folder> [review page]
      Finds the sections in every PNG, JPG, WebP and PDF in the folder, and writes a page that tints each section.
      The page goes to packtool/build/review.html unless you name one.
  packtool approve <sheet folder> <review code>...
      Remembers that a person has looked at these sheets on the review page and likes them.
  packtool build <sheet folder> [packs folder]
      Makes the packs from the approved sheets. They go to private-packs/packs unless you name another folder.
  packtool check <apk> <last manifest, or none> <packs folder, or none> [new manifest]
      Checks a finished app before it is released, and lists its pages in a new manifest."""

/** Something a person has to fix. */
class Problem(message: String) : Exception(message)

fun main(args: Array<String>) {
    pdfLog.level = Level.SEVERE // It lists every font on the computer otherwise.
    val rest = args.drop(1)
    try {
        when {
            args.firstOrNull() == "review" && rest.size in 1..2 -> review(sheetFolder(rest[0]), File(rest.getOrElse(1) { "packtool/build/review.html" }))
            args.firstOrNull() == "approve" && rest.size >= 2 -> approve(sheetFolder(rest[0]), rest.drop(1))
            args.firstOrNull() == "build" && rest.size in 1..2 -> buildPacks(sheetFolder(rest[0]), File(rest.getOrElse(1) { "private-packs/packs" }))
            args.firstOrNull() == "check" && rest.size in 3..4 ->
                checkRelease(File(rest[0]), fileOrNone(rest[1]), fileOrNone(rest[2]), rest.getOrNull(3)?.let(::File))
            else -> {
                System.err.println(USAGE)
                exitProcess(2)
            }
        }
    } catch (e: Problem) {
        System.err.println(e.message)
        exitProcess(1)
    }
}

private fun sheetFolder(name: String) = File(name).also {
    if (!it.isDirectory) throw Problem("There is no folder at $it")
    if (findSheets(it).isEmpty()) throw Problem("No PNG, JPG, WebP or PDF files in $it")
}

private fun fileOrNone(name: String) = if (name == "none") null else File(name).also { if (!it.exists()) throw Problem("There is nothing at $it") }

private fun review(folder: File, output: File) {
    val sheets = findSheets(folder)
    var failed = 0
    // The sequence processes a sheet only when the page is ready to write it, so one is in memory at a time.
    writeReviewPage(output, sheets.asSequence().map(::process).onEach { if (it.page == null) failed++ })
    println("Wrote ${output.absolutePath}")
    println("Processed ${sheets.size - failed} of ${sheets.size}. Processed doesn't mean approved: a person still has to look.")
    if (failed > 0) throw Problem("$failed failed")
}

/** Kept, because Java forgets log settings that nothing holds on to. */
private val pdfLog: Logger = Logger.getLogger("org.apache.pdfbox")

/** One bad file is reported on the page and doesn't stop the rest. */
fun process(sheet: Sheet): Reviewed {
    val result = try {
        val settings = readSettings(sheet.settingsFile)
        val source = sheet.read()
        val original = SheetProcessor.prepare(source, settings)
        val page = SheetProcessor.findPage(original, settings)
        val digest = FinishedPage.of(page).digest
        Reviewed(sheet.name, settings, source.scaleToLongEdge(WHOLE_SHEET_SIZE), original, page, null, digest, isApproved = digest == sheet.notes["approved"])
    } catch (e: Exception) {
        Reviewed(sheet.name, problem = e.message ?: e.toString())
    } catch (e: OutOfMemoryError) { // A PDF can hide a huge picture that only shows up while drawing it.
        Reviewed(sheet.name, problem = "it needs too much memory. Shrink it first")
    }
    val page = result.page
    println("${sheet.name}: " + if (page == null) "FAILED, ${result.problem}" else (listOf("${page.sectionCount} sections", result.status) + page.warnings).joinToString(". "))
    return result
}
