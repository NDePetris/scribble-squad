package com.ndepetris.coloring.core

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SheetKindTest {
    @Test
    fun everyMarkHasOneCopyInEachWedge() {
        for (symmetry in listOf(Symmetry.MIRROR, Symmetry.SIX)) {
            assertEquals(symmetry.copies.size, symmetry.wedges.size)
            for ((x, y) in listOf(100f to 30f, -250f to 400f, 7f to -300f, -90f to -10f, 300f to 300f)) {
                val places = symmetry.copies.map { it.x(x, y) to it.y(x, y) }
                assertEquals(x to y, places[0])
                val found = places.map { (x, y) -> symmetry.wedgeOf(x, y) }
                assertEquals(symmetry.wedges.indices.toList(), found.sorted())
                assertEquals(found, symmetry.wedgeOfCopy[found[0]])
                for ((copyX, copyY) in places) assertEquals(hypot(x, y), hypot(copyX, copyY), 0.01f)
                // Copying a copy leads to the same places again, so it doesn't matter where a child draws.
                for ((copyX, copyY) in places) {
                    val again = symmetry.copies.map { it.x(copyX, copyY) to it.y(copyX, copyY) }
                    for ((toX, toY) in places) assertTrue(again.any { hypot(it.first - toX, it.second - toY) < 0.01f })
                }
            }
        }
    }

    @Test
    fun knowsTheLinesBetweenWedges() {
        assertEquals(20f, Symmetry.MIRROR.distanceToLine(-20f, 500f), 0f)
        assertEquals(20f, Symmetry.SIX.distanceToLine(20f, 500f), 0.01f)
        assertEquals(0f, Symmetry.SIX.distanceToLine(866.0254f, -500f), 0.01f)
        assertTrue(Symmetry.NONE.distanceToLine(0f, 0f) > 10000)
    }

    @Test
    fun halfOfTheKaleidoscopeCopiesAreReflected() =
        assertEquals(listOf(1f, -1f, 1f, -1f, 1f, -1f), Symmetry.SIX.copies.map { Math.round(it.xx * it.yy - it.xy * it.yx).toFloat() })

    /** Pictures depend on these. If one changes for a released sheet, undo the change or make a new kind for a new sheet. */
    @Test
    fun contractsStay() = assertEquals(
        """
            blank 1536 2048, copies 1.0,0.0,0.0,1.0, soft brush as usual, building marks cut at none, paper ffffffff, scratch none, fill c4b3bc97
            mirror 1536 2048, copies 1.0,0.0,0.0,1.0 -1.0,0.0,0.0,1.0, soft brush as usual, building marks cut at 0.0,-1.0 0.0,1.0, paper ffffffff, scratch none, fill c4b3bc97
            kaleidoscope 1536 2048, copies 1.0,-0.0,0.0,1.0 -1.0,-0.0,-0.0,1.0 -0.5,-0.8660254,0.8660254,-0.5 0.5,-0.8660254,-0.8660254,-0.5 -0.5,0.8660254,-0.8660254,-0.5 0.5,0.8660254,0.8660254,-0.5, soft brush every 2 dots at 106, building marks cut at 0.0,-1.0 0.8660254,-0.5 0.8660254,0.5 0.0,1.0 -0.8660254,0.5 -0.8660254,-0.5, paper ffffffff, scratch none, fill c4b3bc97
            scratch-rainbow 1536 2048, copies 1.0,0.0,0.0,1.0, soft brush as usual, building marks cut at none, paper ff17171b, scratch ffe8363c ffff8a1f ffffdc32 ff4cc95a ff22b8e6 ff4666f0 ffb04ae0 evenly from 0,0 to 1536,2048, fill none
            scratch-sunset 1536 2048, copies 1.0,0.0,0.0,1.0, soft brush as usual, building marks cut at none, paper ff17171b, scratch ff6a3fd0 ffc63fb8 ffff4f86 ffff7a4a ffffb02e ffffe45c evenly from 0,0 to 1536,2048, fill none
        """.trimIndent(),
        SheetKind.values().filter { it.isOpen }.joinToString("\n") { it.contract(1536, 2048) },
    )
}
