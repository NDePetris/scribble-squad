package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.SheetProcessor
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.system.exitProcess

private const val USAGE = """Usage: packtool review <sheet folder> [review page]

Finds the sections in every PNG, JPG, WebP and PDF in the folder, and writes a page
that tints each section. The page goes to packtool/build/review.html unless you name one."""

fun main(args: Array<String>) {
    if (args.size !in 2..3 || args[0] != "review") {
        System.err.println(USAGE)
        exitProcess(2)
    }
    pdfLog.level = Level.SEVERE // It lists every font on the computer otherwise.
    val folder = File(args[1])
    if (!folder.isDirectory) {
        System.err.println("There is no folder at $folder")
        exitProcess(2)
    }
    val output = File(args.getOrElse(2) { "packtool/build/review.html" })
    val sheets = findSheets(folder)
    if (sheets.isEmpty()) {
        System.err.println("No PNG, JPG, WebP or PDF files in $folder")
        exitProcess(2)
    }
    var failed = 0
    // The sequence processes a sheet only when the page is ready to write it, so one is in memory at a time.
    writeReviewPage(output, sheets.asSequence().map(::process).onEach { if (it.page == null) failed++ })
    println("Wrote ${output.absolutePath}")
    println("Processed ${sheets.size - failed} of ${sheets.size}. Processed doesn't mean approved: a person still has to look.")
    if (failed > 0) exitProcess(1)
}

/** Kept, because Java forgets log settings that nothing holds on to. */
private val pdfLog: Logger = Logger.getLogger("org.apache.pdfbox")

/** One bad file is reported on the page and doesn't stop the rest. */
fun process(sheet: Sheet): Reviewed {
    val result = try {
        val settings = readSettings(sheet.settingsFile)
        val source = sheet.read()
        val original = SheetProcessor.prepare(source, settings)
        Reviewed(sheet.name, settings, source.scaleToLongEdge(WHOLE_SHEET_SIZE), original, SheetProcessor.findPage(original, settings), null)
    } catch (e: Exception) {
        Reviewed(sheet.name, problem = e.message ?: e.toString())
    } catch (e: OutOfMemoryError) { // A PDF can hide a huge picture that only shows up while drawing it.
        Reviewed(sheet.name, problem = "it needs too much memory. Shrink it first")
    }
    val page = result.page
    println("${sheet.name}: " + if (page == null) "FAILED, ${result.problem}" else (listOf("${page.sectionCount} sections") + page.warnings).joinToString(". "))
    return result
}
