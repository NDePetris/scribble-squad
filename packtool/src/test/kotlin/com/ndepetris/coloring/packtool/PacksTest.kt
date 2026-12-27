package com.ndepetris.coloring.packtool

import java.awt.BasicStroke
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PacksTest {
    private val folder = createTempDirectory("packs").toFile()
    private val sheets = File(folder, "sheets/zoo").apply { mkdirs() }
    private val packs = File(folder, "packs")
    private val apk = File(folder, "app.apk")
    private val manifest = File(folder, "last.sha256")

    init {
        File(sheets, "pack.properties").writeText("id=zoo\ntitle=At the \"Zoo\"\n")
        draw("cat", 100)
        draw("dog", 160)
    }

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun draw(name: String, split: Int) {
        val image = BufferedImage(400, 500, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, 400, 500)
            color = Color.BLACK
            stroke = BasicStroke(4f)
            drawRect(50, 50, 300, 400)
            drawLine(50, split, 350, split)
        }
        ImageIO.write(image, "png", File(sheets, "$name.png"))
        val notes = File(sheets, "$name.png.properties")
        if (!notes.exists()) notes.writeText("id=$name\ntitle=The $name\nsource=https://example.com\nrights=ours\n")
    }

    private fun code(name: String) = process(findSheets(sheets).single { it.name == "$name.png" }).digest!!.take(CODE_LENGTH)
    private fun build() = buildPacks(sheets.parentFile, packs)
    private fun packJson() = File(packs, "zoo/pack.json").readText()
    private fun bytes() = packs.walk().filter { it.isFile }.associate { it.relativeTo(packs).path to it.readBytes().toList() }

    @Test
    fun `only approved sheets go into a pack`() {
        build()
        assertFalse(packs.exists())
        approve(sheets, listOf(code("cat")))
        assertTrue(process(findSheets(sheets).first()).isApproved)
        assertContains(File(sheets, "cat.png.properties").readText(), "rights=ours")
        build()
        assertContains(packJson(), "\"id\": \"zoo/cat\", \"title\": \"The cat\"")
        assertContains(packJson(), "At the \\\"Zoo\\\"")
        assertFalse("dog" in packJson())
        assertFalse("example.com" in packJson() || "ours" in packJson(), "sources stay on the computer")
        assertEquals(setOf("zoo/pack.json", "zoo/cat/lines.png", "zoo/cat/sections.bin", "zoo/cat/thumb.png"), bytes().keys)
        assertFailsWith<Problem> { approve(sheets, listOf("0123456789")) }
        assertFailsWith<Problem> { approve(sheets, listOf("0")) }
    }

    @Test
    fun `an approval holds only for what was looked at`() {
        approve(sheets, listOf(code("cat"), code("dog")))
        draw("cat", 200)
        File(sheets, "dog.png.properties").appendText("lineDarkness=60\nrotate=90\n")
        build()
        assertFalse(File(packs, "zoo/pack.json").exists())
    }

    @Test
    fun `a finished page never changes or goes away by accident`() {
        approve(sheets, listOf(code("cat"), code("dog")))
        build()
        val before = bytes()
        build()
        assertEquals(before, bytes())
        draw("cat", 200)
        approve(sheets, listOf(code("cat")))
        assertContains(assertFailsWith<Problem> { build() }.message!!, "needs a new id")
        File(sheets, "cat.png").delete()
        assertContains(assertFailsWith<Problem> { build() }.message!!, "[cat]")
        assertEquals(before, bytes())
    }

    @Test
    fun `a retired pack keeps its pages, and a lost one is noticed`() {
        approve(sheets, listOf(code("cat")))
        build()
        File(sheets, "pack.properties").appendText("retired=true\n")
        build()
        assertContains(packJson(), "\"retired\": true")
        assertContains(packJson(), "zoo/cat")
        File(sheets, "pack.properties").writeText("id=farm\ntitle=Farm\n")
        assertContains(assertFailsWith<Problem> { build() }.message!!, "[zoo]")
    }

    @Test
    fun `a sheet can move to another pack and keeps its ID and files`() {
        approve(sheets, listOf(code("cat"), code("dog")))
        build()
        makeApk()
        checkRelease(apk, null, packs, manifest)
        val before = bytes() - "zoo/pack.json"
        File(sheets, "cat.png.properties").appendText("shownIn=farm\n")
        build()
        assertContains(packJson(), Regex("\"id\": \"zoo/cat\".*\"shownIn\": \"farm\""))
        assertEquals(before, bytes() - "zoo/pack.json")
        makeApk()
        assertContains(assertFailsWith<Problem> { checkRelease(apk, manifest, packs, null) }.message!!, "zoo/cat is shown in farm, which isn't in the app")

        val farm = File(sheets.parentFile, "farm").apply { mkdirs() }
        File(farm, "pack.properties").writeText("id=farm\ntitle=Farm\n")
        File(sheets, "dog.png").copyTo(File(farm, "dog.png"))
        File(sheets, "dog.png.properties").copyTo(File(farm, "dog.png.properties"))
        build()
        makeApk()
        checkRelease(apk, manifest, packs, null)
        File(sheets, "cat.png.properties").appendText("shownIn=zoo\n")
        assertContains(assertFailsWith<Problem> { build() }.message!!, "needs no \"shownIn\"")
    }

    private fun makeApk(change: (String, ByteArray) -> ByteArray? = { _, bytes -> bytes }) = ZipOutputStream(apk.outputStream()).use { zip ->
        for (file in packs.walk().filter { it.isFile }) {
            val name = file.relativeTo(packs).invariantSeparatorsPath
            val bytes = change(name, file.readBytes()) ?: continue
            zip.putNextEntry(ZipEntry("assets/packs/$name"))
            zip.write(bytes)
        }
    }

    @Test
    fun `JSON is read as it is written`() {
        val text = """ { "a" : [ 1 , -2.5e1, true, null, "\u00e9\n\"/" ], "b": {}, "c": [] } """
        assertEquals(mapOf("a" to listOf(1L, -25.0, true, null, "\u00e9\n\"/"), "b" to emptyMap<String, Any>(), "c" to emptyList<Any>()), JsonReader(text).read())
        for (wrong in listOf("", "{", "[1,]", "{a:1}", "\"a", "\"\\x\"", "nul", "+1", "1 2", "\"\n\"")) assertFailsWith<IllegalArgumentException>(wrong) { JsonReader(wrong).read() }
    }

    @Test
    fun `a release has every page of the last one, unchanged`() {
        approve(sheets, listOf(code("cat")))
        build()
        makeApk()
        checkRelease(apk, null, packs, manifest)
        assertEquals(3, manifest.readLines().size)
        approve(sheets, listOf(code("dog")))
        build()
        assertContains(assertFailsWith<Problem> { checkRelease(apk, manifest, packs, null) }.message!!, "zoo/dog/lines.png didn't make it")
        makeApk()
        checkRelease(apk, manifest, packs, null)

        fun refuses(why: String, change: (String, ByteArray) -> ByteArray?) {
            makeApk(change)
            val new = File(folder, "new.sha256")
            assertContains(assertFailsWith<Problem> { checkRelease(apk, manifest, null, new) }.message!!, why)
            assertFalse(new.exists())
        }
        refuses("zoo/cat/sections.bin has changed") { name, bytes -> if (name == "zoo/cat/sections.bin") bytes.also { it[9] = 2 } else bytes }
        refuses("zoo/cat/thumb.png was in the last release and is gone") { name, bytes -> bytes.takeIf { name != "zoo/cat/thumb.png" } }
        refuses("zoo/dog/sections.bin doesn't fit") { name, bytes -> if (name == "zoo/dog/sections.bin") bytes.copyOf(100) else bytes }
        refuses("zoo/cat/lines.png belongs to no page") { name, bytes -> if (name == "zoo/pack.json") bytes.decodeToString().replace("zoo/cat", "zoo/cow").toByteArray() else bytes }
        fun json(why: String, from: String, to: String) = refuses(why) { name, bytes ->
            if (name == "zoo/pack.json") bytes.decodeToString().also { assertContains(it, from) }.replaceFirst(from, to).toByteArray() else bytes
        }
        json("isn't valid JSON", "\n  ]\n}", "\n  ]")
        json("isn't valid JSON", "},", "},,")
        json("isn't valid JSON", "\"format\": 1", "\"format\": 01")
        json("\"id\" is there twice", "\"id\": \"zoo\",", "\"id\": \"zoo\", \"id\": \"zoo\",")
        json("\"format\" must be 1", "\"format\": 1", "\"format\": 2")
        json("The pack has no \"title\"", "\"title\"", "\"name\"")
        json("doesn't fit the folder", "\"id\": \"zoo\"", "\"id\": \"farm\"")
        json("The pack has no \"pages\"", "\"pages\"", "\"sheets\"")
        json("\"retired\" must be", "\"format\"", "\"retired\": \"yes\", \"format\"")
        json("zoo/dog has no \"title\"", "\"title\": \"The dog\"", "\"title\": \"\"")
        json("zoo/cat is there twice", "zoo/dog", "zoo/cat")
        json("can't be a page of this pack", "zoo/dog", "farm/dog")
        json("can't be a page of this pack", "zoo/dog", "zoo/../dog")
        json("needs a \"width\"", "\"width\": ", "\"width\": 9")
        json("needs a \"height\"", "\"height\": 2048", "\"height\": \"2048\"")
        json("needs a \"sections\"", "\"sections\"", "\"areas\"")
        json("doesn't fit the page: it should have the sections", "\"sections\": ", "\"sections\": 1")
        refuses("zoo/dog/sections.bin doesn't fit the page: Pixel 0, 0 has no section") { name, bytes ->
            if (name == "zoo/dog/sections.bin") bytes.also { it[0] = 0; it[1] = 0 } else bytes
        }
        refuses("zoo/dog/lines.png doesn't fit the page: it isn't a whole picture") { name, bytes -> if (name == "zoo/dog/lines.png") bytes.copyOf(40) else bytes }
        json("is the pack for sheets that parents add", "\"id\": \"zoo\"", "\"id\": \"my-sheets\"")
        refuses("The app has no pages") { name, bytes -> bytes.takeIf { !name.startsWith("zoo") } }
        assertContains(assertFailsWith<Problem> { checkRelease(apk, null, File(folder, "nothing"), null) }.message!!, "There are no finished pages")
    }

    /** The art pack is in the repo, so this is the one that children get. */
    @Test
    fun `how a sheet paints is locked with the first release that has it`() {
        File("../app/src/main/assets/packs/art-studio").copyRecursively(File(packs, "art-studio"))
        makeApk()
        checkRelease(apk, null, packs, manifest)
        val lines = manifest.readLines()
        assertEquals(8 * 5, lines.size)
        assertEquals(8, lines.count { it.endsWith("/painting") })
        checkRelease(apk, manifest, packs, null)

        fun refuses(why: String, last: List<String> = lines, change: (String, ByteArray) -> ByteArray? = { _, bytes -> bytes }) {
            makeApk(change)
            manifest.writeText(last.joinToString("\n"))
            assertContains(assertFailsWith<Problem> { checkRelease(apk, manifest, null, null) }.message!!, why)
        }
        fun json(why: String, from: String, to: String) = refuses(why) { name, bytes ->
            if (name == "art-studio/pack.json") bytes.decodeToString().also { assertContains(it, from) }.replaceFirst(from, to).toByteArray() else bytes
        }
        json("art-studio/mirror/painting has changed", "\"kind\": \"mirror\"", "\"kind\": \"blank\"")
        json("art-studio/sunset-scratch/painting has changed", "scratch-sunset", "scratch-rainbow")
        json("art-studio/mirror/painting was in the last release and is gone", ", \"kind\": \"mirror\"", "")
        json("unknown \"kind\"", "\"kind\": \"mirror\"", "\"kind\": \"mirrors\"")
        json("needs a \"sections\" from 1 to 1", "\"sections\": 1", "\"sections\": 2")
        // The app itself paints differently, while all files are the same.
        refuses("art-studio/kaleidoscope/painting has changed", lines.map { if (it.endsWith("kaleidoscope/painting")) sha256(byteArrayOf(4)) + "  art-studio/kaleidoscope/painting" else it })
        refuses("art-studio/mirror/painting is new, but the page isn't", lines.filterNot { it.endsWith("mirror/painting") })
        refuses("art-studio/mirror has no cover.png", lines) { name, bytes -> bytes.takeIf { name != "art-studio/mirror/cover.png" } }
        refuses("blank paper can't have lines") { name, bytes ->
            if (name == "art-studio/mirror/lines.png") File(packs, "art-studio/mirror/lines.png").let { file ->
                val image = ImageIO.read(file).apply { raster.setSample(70, 80, 0, 200) }
                ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
            } else bytes
        }
    }
}
