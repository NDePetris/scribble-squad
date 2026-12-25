package com.ndepetris.coloring

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.ndepetris.coloring.core.SectionMap
import com.ndepetris.coloring.core.Sheet
import org.json.JSONObject

/** One sheet of a pack. Its files are in a folder named like the last part of [id]. */
class Page(val id: String, val title: String, val width: Int, val height: Int, private val assets: AssetManager) {
    private val folder = "packs/$id"

    /** How dark the printed line is at each pixel. */
    fun loadLines(): Bitmap = load("lines.png", Bitmap.Config.ALPHA_8)

    /** The blank sheet, a quarter of its size. */
    fun loadPreview(): Bitmap = load("thumb.png", Bitmap.Config.ARGB_8888)

    fun loadSections(): SectionMap = assets.open("$folder/sections.bin").buffered().use { SectionMap.read(it, width, height) }

    private fun load(name: String, config: Bitmap.Config): Bitmap = assets.open("$folder/$name").use {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = config
            inScaled = false
        }
        checkNotNull(BitmapFactory.decodeStream(it, null, options)) { "$folder/$name can't be read" }
    }

    /** What a picture remembers about its sheet. The version is always 1, because changed art gets a new ID. */
    fun sheet(sections: SectionMap) = Sheet(id, 1, width, height, sections.checksum)
}

/**
 * A retired pack was in an earlier version of the app. Children don't see it anymore, but its sheets stay, because
 * pictures need them.
 */
class Pack(val id: String, val title: String, val isRetired: Boolean, val pages: List<Page>)

/** The packs inside the app. SPEC.md describes `pack.json`. */
fun loadPacks(assets: AssetManager): List<Pack> = assets.list("packs").orEmpty().map { name ->
    val pack = JSONObject(assets.open("packs/$name/pack.json").reader().use { it.readText() })
    val pages = pack.getJSONArray("pages")
    Pack(
        pack.getString("id"),
        pack.getString("title"),
        pack.optBoolean("retired"),
        List(pages.length()) { i ->
            val page = pages.getJSONObject(i)
            Page(page.getString("id"), page.getString("title"), page.getInt("width"), page.getInt("height"), assets)
        },
    )
}
