package com.ndepetris.coloring

import android.graphics.Color
import android.os.Build
import com.ndepetris.coloring.core.SectionMap
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Old pictures are repeated from their actions, so the brushes must keep their look. If this fails and the change was on
 * purpose, raise [Tool.LOOK] and keep the old look for older strokes. Then add the new numbers here. Each tool draws its
 * patterns over one another on one page, so a pattern also shows a little in the numbers of the ones after it.
 */
class BrushLookTest {
    @Test
    fun brushesLookAsBefore() {
        assumeTrue("Another Android version may round differently", Build.VERSION.SDK_INT == 28)
        val looks = mutableMapOf<String, String>()
        for (tool in Tool.values().filter { it.isBrush }) {
            val painting = newPainting()
            if (tool == Tool.ERASER) painting.fill(5f, 5f, Color.BLUE, Pattern.SOLID)
            val patterns = if (tool == Tool.PATTERN) Pattern.values().toList() - Pattern.SOLID else listOf(Pattern.SOLID)
            for (pattern in patterns) {
                for (size in 0..3) {
                    painting.startStroke(Brush(tool, Color.rgb(200, 40, 90), pattern, size, true), 60f, 60f + 110 * size, 0)
                    painting.moveStroke(200f, 90f + 110 * size, 40)
                    painting.moveStroke(400f, 50f + 110 * size, 300)
                    painting.finishStroke()
                }
                looks["$tool $pattern"] = look(painting)
            }
        }
        for (pattern in Pattern.values()) {
            looks["FILL $pattern"] = look(newPainting().apply { fill(5f, 5f, Color.rgb(200, 40, 90), pattern) })
        }
        for (sticker in Sticker.values()) {
            looks["STICKER $sticker"] = look(newPainting().apply { for (size in 0..3) finish(sticker, size) })
        }
        assertEquals(EXPECTED.trimIndent(), looks.entries.joinToString("\n") { "${it.key} ${it.value}" })
    }

    private fun Painting.finish(sticker: Sticker, size: Int) {
        holdSticker(sticker, Color.rgb(200, 40, 90), size, 100f + 100 * size, 256f)
        finishSticker()
    }

    private fun newPainting() = Painting(SectionMap(512, 512, ShortArray(512 * 512) { 1 }))

    private fun look(painting: Painting): String {
        val crc = CRC32()
        val pixels = ByteArray(PaintLayer.TILE_BYTES)
        for (tile in painting.copyPaint()) {
            tile.read(pixels)
            crc.update(pixels)
        }
        return "%08x".format(crc.value)
    }

    private companion object {
        const val EXPECTED = """
            PENCIL SOLID aea12b18
            MARKER SOLID 5d6a60a6
            BRUSH SOLID 4ca6e37b
            PATTERN RAINBOW 89c386b6
            PATTERN STRIPES 5ca623c6
            PATTERN DOTS bcdd950b
            PATTERN STARS e57bfc23
            PATTERN HEARTS 0e477928
            PATTERN CHECKS 57636149
            PATTERN ZIGZAG 1dcf14b4
            PATTERN WAVES 0b470046
            PATTERN FLOWERS 663f9ddf
            PATTERN PAWS bd6c16f4
            PATTERN GLITTER 7b065237
            ERASER SOLID f6559e66
            SCRATCH SOLID 94e56de8
            FILL SOLID c98f5763
            FILL RAINBOW e7c62f3f
            FILL STRIPES 2f42565d
            FILL DOTS da3e4c80
            FILL STARS f89e6d84
            FILL HEARTS 2e2f4929
            FILL CHECKS 143480fb
            FILL ZIGZAG da6e4e53
            FILL WAVES c17d03c3
            FILL FLOWERS 72e97e33
            FILL PAWS 49f371eb
            FILL GLITTER 759988cb
            STICKER STAR f3464dc3
            STICKER HEART 83fc8db1
            STICKER PAW 53f10d20
            STICKER FLOWER f7dccbda
            STICKER MOON 127aeb89
            STICKER LIGHTNING 3b0ffa35
            STICKER SMILE 3e4d84bc
            STICKER MUSIC 776d6c14
            STICKER CROWN ee6f9932
            STICKER SNOWFLAKE 7328a379
            STICKER LEAF 7b2406e4
            STICKER SPARKLES d6c05020
            STICKER PENCIL 993eb51f
            STICKER MARKER fbd14547
            STICKER BRUSH e6ccff2e
            STICKER ROLLER 8811a5b4
            STICKER BUCKET fa594d06
            STICKER ERASER 107bf389
            STICKER CAT f6bb80df
            STICKER PUPPY 38430eb0
            STICKER BUNNY e174a231
            STICKER FISH 8d6e514f
            STICKER BUTTERFLY 5a1759e4
            STICKER LADYBUG df363d58
            STICKER TURTLE 4c0ad5fc
            STICKER BEE 9517d501
            STICKER ICE_CREAM de91d398
            STICKER CUPCAKE 3c0dd510
            STICKER STRAWBERRY 8601afbc
            STICKER DONUT 1b3a5abe
            STICKER WATERMELON ef1adff8
            STICKER SUN 11e1dc90
            STICKER RAINBOW 92b4ebdc
            STICKER ROCKET 63e415bd
            STICKER BALLOON c37d8588
            STICKER DAISY c1f88771
        """
    }
}
