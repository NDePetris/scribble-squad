package com.ndepetris.coloring.core

/** What a person can adjust when a sheet doesn't come out right. Sizes are in pixels of the finished page. */
data class SheetSettings(
    /** How much darker than the paper around it a line must be, in percent. Lower finds fainter lines. */
    val lineDarkness: Int = 25,
    /** The widest gap in a line that still counts as closed. */
    val gapBridge: Int = 4,
    /** Marks with fewer pixels than this are treated as dirt and removed. */
    val speckSize: Int = 20,
    /** How much to cut off each side before anything else, in percent. */
    val crop: Crop = Crop(),
    /** Clockwise turn after cropping: 0, 90, 180 or 270. */
    val rotate: Int = 0,
) {
    init {
        require(lineDarkness in 5..90) { "lineDarkness must be 5 to 90, not $lineDarkness" }
        require(gapBridge in 0..12) { "gapBridge must be 0 to 12, not $gapBridge" }
        require(speckSize in 0..5000) { "speckSize must be 0 to 5000, not $speckSize" }
        require(rotate in listOf(0, 90, 180, 270)) { "rotate must be 0, 90, 180 or 270, not $rotate" }
    }
}

data class Crop(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    init {
        require(listOf(left, top, right, bottom).all { it in 0..90 } && left + right <= 90 && top + bottom <= 90) {
            "crop must leave at least a tenth of the sheet, not $left,$top,$right,$bottom"
        }
    }
}
