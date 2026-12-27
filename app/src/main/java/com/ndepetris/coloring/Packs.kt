package com.ndepetris.coloring

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.ndepetris.coloring.core.GrayImage
import com.ndepetris.coloring.core.ImportedSheets
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import com.ndepetris.coloring.core.SheetKind
import com.ndepetris.coloring.core.SheetProcessor
import java.io.IOException
import org.json.JSONObject

/** One sheet that can be colored. Its [id] stays the same forever, because pictures remember it. */
abstract class Page(val id: String, val title: String, val width: Int, val height: Int, val kind: SheetKind, val shownIn: String? = null) {
    /** How dark the printed line is at each pixel. */
    abstract fun loadLines(): Bitmap

    /** The blank sheet, a quarter of its size. */
    abstract fun loadPreview(): Bitmap

    /** What a gallery shows of a sheet that isn't started. */
    open fun loadCover(): Bitmap = loadPreview()
    abstract fun loadSections(): SectionMap

    /** What a picture remembers about its sheet. The version is always 1, because changed art gets a new ID. */
    fun sheet(sections: SectionMap) = Sheet(id, 1, width, height, sections.checksum)
}

/**
 * A sheet that comes with the app. Its files are in the folder that [id] names. If the sheet has moved, children find it
 * in the pack [shownIn].
 */
private class BuiltInPage(id: String, title: String, width: Int, height: Int, kind: SheetKind, shownIn: String?, private val assets: AssetManager) : Page(id, title, width, height, kind, shownIn) {
    private val folder = "packs/$id"

    override fun loadLines() = load("lines.png", Bitmap.Config.ALPHA_8)
    override fun loadPreview() = load("thumb.png", Bitmap.Config.ARGB_8888)

    /** Blank paper has a decorated cover, which never gets into a picture. */
    override fun loadCover() = if (kind.isOpen) load("cover.png", Bitmap.Config.ARGB_8888) else loadPreview()
    override fun loadSections() = assets.open("$folder/sections.bin").buffered().use { SectionMap.read(it, width, height) }

    private fun load(name: String, config: Bitmap.Config): Bitmap = assets.open("$folder/$name").use {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = config
            inScaled = false
        }
        checkNotNull(BitmapFactory.decodeStream(it, null, options)) { "$folder/$name can't be read" }
    }
}

/**
 * A sheet that a parent has added on this tablet. Its files are only unpacked when they are needed, so damage may show
 * late. [noteDamage] then hears about it, on whatever thread that was.
 */
class ImportedPage(val sheet: ImportedSheets.Entry, private val noteDamage: (String) -> Unit = {}) : Page(sheet.id, sheet.title, sheet.width, sheet.height, SheetKind.LINES) {
    override fun loadLines() = alphaBitmap(noted { sheet.readLines() }, width, height)
    override fun loadPreview() = GrayImage(sheet.thumbWidth, sheet.thumbHeight, noted { sheet.readThumb() }).toBitmap()
    override fun loadSections() = noted { sheet.readSections() }

    private fun <T> noted(read: () -> T): T = try {
        read()
    } catch (e: IOException) {
        noteDamage(id)
        throw e
    }

    /** Unpacks all of it. Only for a sheet that has failed before. */
    fun canBeRead() = try {
        sheet.readThumb()
        sheet.readLines()
        sheet.readSections()
        true
    } catch (_: IOException) {
        false
    }
}

/** Everything that can be colored. It is made anew when a parent adds or changes a sheet. */
class Catalog(builtIn: List<Pack>, val imported: List<ImportedPage>) {
    /** The parent's own sheets come first. Without any that children see, there is no such pack. */
    val packs: List<Pack> = listOfNotNull(imported.filter { !it.sheet.isHidden }.takeIf { it.isNotEmpty() }?.let { Pack(ImportedSheets.PACK, "My Sheets", isRetired = false, it) }) + builtIn

    /** All sheets by ID, also hidden ones. A picture can be opened even if children don't see its sheet anymore. */
    val pages: Map<String, Page> = (builtIn.flatMap { it.pages } + imported).associateBy { it.id }
}

/**
 * A retired pack was in an earlier version of the app. Children don't see it anymore, but its sheets stay, because
 * pictures need them.
 */
class Pack(val id: String, val title: String, val isRetired: Boolean, val pages: List<Page>) {
    /** Whether it holds the Art Studio's sheets. Home shows a button for each [Art] instead of the pack. */
    val isArt get() = pages.isNotEmpty() && pages.all { it.kind.isOpen }
}

/** What a child can make in the Art Studio, with a [picture] that was painted in the app. */
enum class Art(val title: String, val picture: Int, vararg val kinds: SheetKind) {
    DRAW("Draw", R.drawable.art_draw, SheetKind.BLANK),
    MIRROR("Mirror", R.drawable.art_mirror, SheetKind.MIRROR),
    KALEIDOSCOPE("Kaleidoscope", R.drawable.art_kaleidoscope, SheetKind.KALEIDOSCOPE),
    SCRATCH("Scratch", R.drawable.art_scratch, SheetKind.RAINBOW_SCRATCH, SheetKind.SUNSET_SCRATCH),
    ;

    /** The sheet for a new picture, in the shape that fits the tablet. If there are several kinds, they take turns after the [last] one. */
    fun next(pages: List<Page>, isWide: Boolean, last: SheetKind?): Page? {
        val kind = kinds[(kinds.indexOf(last) + 1) % kinds.size]
        val fitting = pages.filter { it.kind == kind }.ifEmpty { pages.filter { it.kind in kinds } }
        return fitting.find { it.width > it.height == isWide } ?: fitting.firstOrNull()
    }
}

/** Puts each moved sheet at the end of its new pack. If that pack is missing, the sheet stays where it was. */
internal fun List<Pack>.withMovedPages(): List<Pack> {
    val moved = flatMap { it.pages }.filter { page -> any { it.id == page.shownIn } }
    return map { pack -> Pack(pack.id, pack.title, pack.isRetired, pack.pages - moved + moved.filter { it.shownIn == pack.id }) }
}

/**
 * The packs inside the app. SPEC.md describes `pack.json`. The pack tool refuses to release a damaged one. If one gets
 * here all the same, only its own sheets are missing, and the parent area names it once a picture needs it.
 */
fun loadPacks(assets: AssetManager): List<Pack> = assets.list("packs").orEmpty().mapNotNull { name ->
    try {
        readPack(name, assets.open("packs/$name/pack.json").reader().use { it.readText() }, assets)
    } catch (e: Exception) { // Also an IllegalArgumentException, or whatever else a damaged file leads to.
        null.also { Log.e("ScribbleSquad", "The pack $name can't be read", e) }
    }
}.withMovedPages()

internal fun readPack(name: String, json: String, assets: AssetManager): Pack {
    val pack = JSONObject(json)
    require(pack.getInt("format") == 1) { "It is from a newer version" }
    require(pack.getString("id") == name) { "It doesn't fit its folder" }
    require(name != ImportedSheets.PACK) { "This name is for the parent's own sheets" }
    val pages = pack.getJSONArray("pages")
    return Pack(
        name,
        pack.getString("title"),
        pack.optBoolean("retired"),
        List(pages.length()) { i ->
            val page = pages.getJSONObject(i)
            val sizes = 1..SheetProcessor.LONG_EDGE
            BuiltInPage(page.getString("id"), page.getString("title"), page.getInt("width"), page.getInt("height"), kindOf(page), if (page.has("shownIn")) page.getString("shownIn") else null, assets).also {
                // A page of another pack would take the place of the real one.
                require(it.id.startsWith("$name/") && it.width in sizes && it.height in sizes) { "${it.id} is damaged" }
            }
        },
    )
}

private fun kindOf(page: JSONObject): SheetKind =
    if (page.has("kind")) requireNotNull(SheetKind.of(page.getString("kind"))) { "It has a kind of sheet that is from a newer version" } else SheetKind.LINES
