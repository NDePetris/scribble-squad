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
 * purpose, raise [Tool.LOOK] and keep the old look for older strokes. Then add the new numbers here.
 */
class BrushLookTest {
    @Test
    fun brushesLookAsBefore() {
        assumeTrue("Another Android version may round differently", Build.VERSION.SDK_INT == 28)
        val looks = mutableMapOf<String, String>()
        for (tool in Tool.values().toList() - Tool.FILL) {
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
        assertEquals(EXPECTED.trimIndent(), looks.entries.joinToString("\n") { "${it.key} ${it.value}" })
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
            PATTERN ZIGZAG 65cae709
            PATTERN WAVES a9660e81
            PATTERN FLOWERS 20cc9c8c
            PATTERN PAWS 317e8786
            PATTERN GLITTER 591afe4c
            ERASER SOLID f6559e66
            FILL SOLID c98f5763
            FILL RAINBOW e7c62f3f
            FILL STRIPES 2f42565d
            FILL DOTS da3e4c80
            FILL STARS f89e6d84
            FILL HEARTS 2e2f4929
            FILL CHECKS 143480fb
            FILL ZIGZAG 3891768d
            FILL WAVES cac8f985
            FILL FLOWERS 72e97e33
            FILL PAWS 49f371eb
            FILL GLITTER 759988cb
        """
    }
}
