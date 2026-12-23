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
    val sheets = review(folder)
    if (sheets.isEmpty()) {
        System.err.println("No PNG, JPG, WebP or PDF files in $folder")
        exitProcess(2)
    }
    writeReviewPage(output, sheets)
    println("Wrote ${output.absolutePath}")
    if (sheets.any { it.page == null }) exitProcess(1)
}

/** Kept, because Java forgets log settings that nothing holds on to. */
private val pdfLog: Logger = Logger.getLogger("org.apache.pdfbox")

/** Processes every sheet. One bad file is reported on the page and doesn't stop the rest. */
fun review(folder: File): List<Reviewed> = findSheets(folder).map { sheet ->
    val result = try {
        val settings = readSettings(sheet.settingsFile)
        Reviewed(sheet.name, settings, SheetProcessor.process(sheet.read(), settings), null)
    } catch (e: Exception) {
        Reviewed(sheet.name, null, null, e.message ?: e.toString())
    }
    val page = result.page
    println("${sheet.name}: " + if (page == null) "FAILED, ${result.problem}" else (listOf("${page.sectionCount} sections") + page.warnings).joinToString(". "))
    result
}
