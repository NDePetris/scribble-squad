package com.ndepetris.coloring

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.util.LruCache

/**
 * What the sticker tool can put on a page. Old pictures are repeated from their actions, so neither an ID nor its art
 * ever changes. New art gets a new ID.
 */
enum class Sticker(
    /** Written in saved pictures, so it never changes. */
    val id: Int,
    val label: String,
    /** Has only a shape, and takes the chosen color. It becomes a part of the paint, and other stickers lie on top. */
    val isStamp: Boolean = false,
) {
    STAR(1, "Star", isStamp = true),
    HEART(2, "Heart", isStamp = true),
    PAW(3, "Paw", isStamp = true),
    FLOWER(4, "Flower", isStamp = true),
    MOON(5, "Moon", isStamp = true),
    LIGHTNING(6, "Lightning", isStamp = true),
    SMILE(7, "Smile", isStamp = true),
    MUSIC(8, "Music", isStamp = true),
    CROWN(9, "Crown", isStamp = true),
    SNOWFLAKE(10, "Snowflake", isStamp = true),
    LEAF(11, "Leaf", isStamp = true),
    SPARKLES(12, "Sparkles", isStamp = true),
    PENCIL(101, "Pencil"),
    MARKER(102, "Marker"),
    BRUSH(103, "Brush"),
    ROLLER(104, "Roller"),
    BUCKET(105, "Bucket"),
    ERASER(106, "Eraser"),
    CAT(107, "Cat"),
    PUPPY(108, "Puppy"),
    BUNNY(109, "Bunny"),
    FISH(110, "Fish"),
    BUTTERFLY(111, "Butterfly"),
    LADYBUG(112, "Ladybug"),
    TURTLE(113, "Turtle"),
    BEE(114, "Bee"),
    ICE_CREAM(115, "Ice cream"),
    CUPCAKE(116, "Cupcake"),
    STRAWBERRY(117, "Strawberry"),
    DONUT(118, "Donut"),
    WATERMELON(119, "Watermelon"),
    SUN(120, "Sun"),
    RAINBOW(121, "Rainbow"),
    ROCKET(122, "Rocket"),
    BALLOON(123, "Balloon"),
    DAISY(124, "Daisy"),
    ;

    /** For its button. */
    val small: Bitmap by lazy { load(4) }

    fun draw(canvas: Canvas, place: RectF, color: Int) {
        val art = cache.get(this) ?: load(1).also { cache.put(this, it) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (isStamp) paint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(art, null, place, paint)
    }

    /** Not from Android's resources, because a painting knows nothing of the app around it. [shrink] is a power of 2. */
    private fun load(shrink: Int): Bitmap = checkNotNull(Sticker::class.java.getResourceAsStream("/stickers/$id.webp")) { "$this has no art" }.use {
        val options = BitmapFactory.Options().apply {
            inSampleSize = shrink
            inScaled = false
        }
        checkNotNull(BitmapFactory.decodeStream(it, null, options)) { "$this has damaged art" }
    }

    companion object {
        fun of(id: Int) = values().find { it.id == id }

        fun loadSmall() = values().forEach { it.small }

        /** Each takes about 1 MB, and a child often uses one several times in a row. */
        private val cache = LruCache<Sticker, Bitmap>(4)
    }
}
