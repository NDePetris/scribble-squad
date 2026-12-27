package com.ndepetris.coloring.packtool

import com.ndepetris.coloring.core.ImportedSheets
import com.ndepetris.coloring.core.SheetKind
import com.ndepetris.coloring.core.SheetProcessor

val ID = Regex("[a-z0-9]+(-[a-z0-9]+)*")

/** What `pack.json` says about one page. */
class PackedPage(val id: String, val width: Int, val height: Int, val sections: Int, val kind: SheetKind, val shownIn: String?) {
    /** The files it has to have. */
    val files get() = if (kind.isOpen) FinishedPage.FILES + COVER else FinishedPage.FILES

    companion object {
        const val COVER = "cover.png"
    }
}

/** Reads the whole `pack.json` of the pack in the folder [name]. Throws a [Problem] if the app couldn't rely on it. */
fun readPack(name: String, text: String): List<PackedPage> {
    fun refuse(why: String): Nothing = throw Problem("$name/pack.json: $why")
    fun Map<*, *>.text(key: String, where: String) = (get(key) as? String)?.takeIf { it.isNotBlank() } ?: refuse("$where has no \"$key\"")
    fun Map<*, *>.number(key: String, where: String, allowed: IntRange) =
        (get(key) as? Long)?.takeIf { it in allowed.first..allowed.last }?.toInt() ?: refuse("$where needs a \"$key\" from ${allowed.first} to ${allowed.last}")

    val pack = try {
        JsonReader(text).read()
    } catch (e: IllegalArgumentException) {
        refuse(e.message!!)
    } as? Map<*, *> ?: refuse("It isn't an object")
    if (pack["format"] != 1L) refuse("\"format\" must be 1")
    val id = pack.text("id", "The pack")
    if (id != name || !ID.matches(id)) refuse("\"$id\" doesn't fit the folder")
    if (id == ImportedSheets.PACK) refuse("\"$id\" is the pack for sheets that parents add on their tablet")
    pack.text("title", "The pack")
    if ("retired" in pack && pack["retired"] !is Boolean) refuse("\"retired\" must be true or false")
    val pages = (pack["pages"] as? List<*>)?.takeIf { it.isNotEmpty() } ?: refuse("The pack has no \"pages\"")
    val sizes = 1..SheetProcessor.LONG_EDGE
    return pages.mapIndexed { i, page ->
        if (page !is Map<*, *>) refuse("Page ${i + 1} isn't an object")
        val pageId = page.text("id", "Page ${i + 1}")
        if (pageId.substringBefore('/') != id || !ID.matches(pageId.substringAfter('/'))) refuse("\"$pageId\" can't be a page of this pack")
        page.text("title", pageId)
        val kind = if ("kind" in page) SheetKind.of(page.text("kind", pageId)) ?: refuse("$pageId has an unknown \"kind\"") else SheetKind.LINES
        val shownIn = if ("shownIn" in page) page.text("shownIn", pageId) else null
        if (shownIn == id) refuse("$pageId is already in this pack, so it needs no \"shownIn\"")
        PackedPage(pageId, page.number("width", pageId, sizes), page.number("height", pageId, sizes), page.number("sections", pageId, if (kind.isOpen) 1..1 else 1..0xFFFF), kind, shownIn)
    }.also { all -> all.groupBy { it.id }.values.find { it.size > 1 }?.let { refuse("${it[0].id} is there twice") } }
}

/** Reads JSON as strictly as its standard. Whole numbers become a [Long] and others a [Double]. */
internal class JsonReader(private val text: String) {
    private var at = 0

    fun read(): Any? = value().also {
        space()
        if (at < text.length) fail("something follows the end")
    }

    private fun fail(why: String): Nothing = throw IllegalArgumentException("It isn't valid JSON at character ${at + 1}: $why")

    private fun space() {
        while (at < text.length && text[at] in " \t\r\n") at++
    }

    private fun take(wanted: Char): Boolean {
        space()
        return (text.getOrNull(at) == wanted).also { if (it) at++ }
    }

    private fun need(wanted: Char) {
        if (!take(wanted)) fail("'$wanted' is missing")
    }

    private fun value(): Any? {
        space()
        return when (text.getOrNull(at)) {
            '{' -> map()
            '[' -> list()
            '"' -> string()
            else -> {
                val word = WORD.matchAt(text, at)?.value ?: fail("a value is missing")
                val value = when (word) {
                    "true" -> true
                    "false" -> false
                    "null" -> null
                    else -> if (NUMBER.matches(word)) word.toLongOrNull() ?: word.toDouble() else fail("\"$word\" is no value")
                }
                at += word.length
                value
            }
        }
    }

    private fun map(): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        need('{')
        if (take('}')) return map
        do {
            space()
            val key = string()
            need(':')
            if (key in map) fail("\"$key\" is there twice")
            map[key] = value()
        } while (take(','))
        need('}')
        return map
    }

    private fun list(): List<Any?> {
        val list = ArrayList<Any?>()
        need('[')
        if (take(']')) return list
        do list += value() while (take(','))
        need(']')
        return list
    }

    private fun string(): String {
        need('"')
        val string = StringBuilder()
        while (true) {
            val c = text.getOrNull(at++) ?: fail("a text doesn't end")
            when {
                c == '"' -> return string.toString()
                c < ' ' -> fail("a text has a line break or another control character")
                c != '\\' -> string.append(c)
                else -> {
                    val escaped = text.getOrNull(at++) ?: fail("a text doesn't end")
                    if (escaped == 'u') {
                        val code = text.drop(at).take(4)
                        if (!HEX.matches(code)) fail("\"\\u$code\" is no character")
                        string.append(code.toInt(16).toChar())
                        at += 4
                    } else {
                        val i = "\"\\/bfnrt".indexOf(escaped)
                        if (i == -1) fail("\"\\$escaped\" is no character")
                        string.append("\"\\/\b\u000C\n\r\t"[i])
                    }
                }
            }
        }
    }

    private companion object {
        val WORD = Regex("[-+.a-zA-Z0-9]+")
        val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][-+]?[0-9]+)?")
        val HEX = Regex("[0-9a-fA-F]{4}")
    }
}
