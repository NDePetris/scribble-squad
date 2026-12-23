package com.ndepetris.coloring.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.Paint
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.awt.image.ConvolveOp
import java.awt.image.Kernel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * A generated sheet and one point inside each area a child would tap.
 * Every point must land in its own section, and there must be no other sections.
 */
class TestSheet(
    val name: String,
    val image: BufferedImage,
    val points: List<Pair<Double, Double>>,
    val settings: SheetSettings = SheetSettings(),
    val warnings: Int = 0,
) {
    fun gray(): GrayImage = image.toGray()

    /** Where a point on the sheet ends up on the page. Every sheet has the same frame, which sets the trim. */
    fun onPage(point: Pair<Double, Double>, page: ColorablePage): Pair<Int, Int> {
        val margin = max(WIDTH, HEIGHT) - 2 * FRAME + LINE
        val left = FRAME - LINE / 2 - margin * 0.01
        val scale = page.height / (HEIGHT - 2 * left)
        return ((point.first - left) * scale).toInt() to ((point.second - left) * scale).toInt()
    }
}

const val WIDTH = 1536
const val HEIGHT = 2048
const val FRAME = 60.0
const val LINE = 8.0

fun BufferedImage.toGray() = GrayImage.fromArgb(width, height, getRGB(0, 0, width, height, null, 0, width))

fun testSheets(): List<TestSheet> = listOf(
    TestSheet("01-clean-shapes", shapes(), shapePoints),
    TestSheet("02-gaps-in-lines", shapes(gap = 3.0), shapePoints),
    TestSheet("03-gray-paper", shapes(paper = Color(190, 188, 182)), shapePoints),
    TestSheet("04-shadow-across-page", shapes(paper = GradientPaint(0f, 0f, Color(250, 250, 250), 1536f, 2048f, Color(120, 120, 120))), shapePoints),
    TestSheet("05-blurry-lines", shapes().blurred(), shapePoints),
    TestSheet("06-small-low-quality-jpg", shapes().smallJpg(), shapePoints),
    TestSheet("07-corners-touch", checkerboard(), checkerPoints, SheetSettings(gapBridge = 0), warnings = 1),
    TestSheet("08-dust-on-clear-paper", dusty(), shapePoints),
    TestSheet("09-under-the-sea", underTheSea(), seaPoints),
    TestSheet("10-rocket-trip", rocketTrip(), rocketPoints),
)

private class Pen(val g: Graphics2D) {
    fun stroke(shape: Shape, width: Double = LINE) {
        g.color = Color.BLACK
        g.stroke = BasicStroke(width.toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(shape)
    }

    /** Covers what is behind the shape, then draws its outline. */
    fun outline(shape: Shape, width: Double = LINE) {
        g.color = Color.WHITE
        g.fill(shape)
        stroke(shape, width)
    }

    fun solid(shape: Shape) {
        g.color = Color.BLACK
        g.fill(shape)
    }
}

private fun sheet(paper: Paint? = Color.WHITE, draw: Pen.() -> Unit): BufferedImage {
    val image = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    if (paper != null) {
        g.paint = paper
        g.fillRect(0, 0, WIDTH, HEIGHT)
    }
    Pen(g).apply {
        draw()
        stroke(Rectangle2D.Double(FRAME, FRAME, WIDTH - 2 * FRAME, HEIGHT - 2 * FRAME))
    }
    g.dispose()
    return image
}

private fun circle(x: Double, y: Double, r: Double) = Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r)
private fun oval(x: Double, y: Double, rx: Double, ry: Double) = Ellipse2D.Double(x - rx, y - ry, 2 * rx, 2 * ry)

/** A closed shape through the points, with smooth corners if [smooth]. */
private fun closed(vararg p: Double, smooth: Boolean = false): Path2D {
    val path = Path2D.Double()
    val n = p.size / 2
    fun x(i: Int) = p[(i + n) % n * 2]
    fun y(i: Int) = p[(i + n) % n * 2 + 1]
    if (smooth) {
        path.moveTo((x(0) + x(1)) / 2, (y(0) + y(1)) / 2)
        for (i in 1..n) path.quadTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2)
    } else {
        path.moveTo(x(0), y(0))
        for (i in 1 until n) path.lineTo(x(i), y(i))
    }
    path.closePath()
    return path
}

private fun star(x: Double, y: Double, r: Double, turn: Double = 0.0): Path2D = closed(
    *(0 until 10).flatMap {
        val radius = if (it % 2 == 0) r else r * 0.5
        val angle = turn - PI / 2 + it * PI / 5
        listOf(x + radius * cos(angle), y + radius * sin(angle))
    }.toDoubleArray(),
)

private val outside = FRAME - LINE / 2 - 8 to 1000.0

// Two circles, one inside another, a square, a triangle and a bar split in two.
private val shapePoints = listOf(
    outside, 768.0 to 100.0, 300.0 to 400.0, 420.0 to 400.0, 1080.0 to 420.0, 430.0 to 1050.0, 1080.0 to 1150.0,
    400.0 to 1650.0, 1100.0 to 1650.0,
)

/** With a [gap], one slit is cut through every outline except the frame. Without [paper], the sheet is transparent. */
private fun shapes(gap: Double = 0.0, paper: Paint? = Color.WHITE): BufferedImage = sheet(null) {
    val lines = Area()
    val pen = BasicStroke(LINE.toFloat())
    val outlines = listOf(
        circle(420.0, 400.0, 220.0), circle(420.0, 400.0, 70.0), Rectangle2D.Double(860.0, 200.0, 440.0, 440.0),
        closed(430.0, 820.0, 680.0, 1240.0, 180.0, 1240.0), circle(1080.0, 1050.0, 230.0),
        Rectangle2D.Double(200.0, 1500.0, 1130.0, 300.0), Rectangle2D.Double(200.0, 1500.0, 560.0, 300.0),
    )
    for (outline in outlines) lines.add(Area(pen.createStrokedShape(outline)))
    if (gap > 0) {
        val slits = listOf(420.0 to 400.0, 1080.0 to 420.0, 430.0 to 1100.0, 1080.0 to 1050.0, 480.0 to 1650.0, 1000.0 to 1650.0)
        for ((x, y) in slits) lines.subtract(Area(Rectangle2D.Double(x - gap / 2, y, gap, 400.0)))
    }
    if (paper != null) {
        g.paint = paper
        g.fillRect(0, 0, WIDTH, HEIGHT)
    }
    solid(lines)
}

/** A clean transparent sheet with dust that must not become lines. */
private fun dusty(): BufferedImage {
    val image = shapes(paper = null)
    val g = image.createGraphics()
    val random = Random(7)
    g.color = Color(70, 70, 70)
    repeat(250) { g.fillRect(80 + random.nextInt(1370), 80 + random.nextInt(1880), 1 + random.nextInt(3), 1 + random.nextInt(3)) }
    g.dispose()
    return image
}

private fun checkerboard() = sheet {
    for (row in 0 until 4) for (column in 0 until 4) {
        if ((row + column) % 2 == 0) solid(Rectangle2D.Double(268.0 + column * 250, 400.0 + row * 250, 250.0, 250.0))
    }
    stroke(Rectangle2D.Double(268.0, 400.0, 1000.0, 1000.0))
}

private val checkerPoints = listOf(outside, 768.0 to 200.0) +
    (0 until 16).filter { (it / 4 + it % 4) % 2 == 1 }.map { 393.0 + it % 4 * 250 to 525.0 + it / 4 * 250.0 }

private fun BufferedImage.blurred(): BufferedImage {
    val size = 13
    val weights = FloatArray(size * size) { 1f / (size * size) }
    val rgb = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().drawImage(this, 0, 0, null) }
    return ConvolveOp(Kernel(size, size, weights), ConvolveOp.EDGE_NO_OP, null).filter(rgb, null)
}

private fun BufferedImage.smallJpg(): BufferedImage {
    val small = BufferedImage(width * 3 / 8, height * 3 / 8, BufferedImage.TYPE_INT_RGB)
    small.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        drawImage(this@smallJpg.getScaledInstance(small.width, small.height, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null)
    }
    val bytes = ByteArrayOutputStream()
    val writer = ImageIO.getImageWritersByFormatName("jpg").next()
    writer.output = ImageIO.createImageOutputStream(bytes)
    val quality = writer.defaultWriteParam.apply {
        compressionMode = ImageWriteParam.MODE_EXPLICIT
        compressionQuality = 0.3f
    }
    writer.write(null, IIOImage(small, null, null), quality)
    (writer.output as javax.imageio.stream.ImageOutputStream).flush()
    return ImageIO.read(ByteArrayInputStream(bytes.toByteArray()))
}

private val seaPoints = listOf(
    outside,
    300.0 to 200.0, // water
    760.0 to 1920.0, // sand
    420.0 to 850.0, 640.0 to 720.0, 800.0 to 700.0, 950.0 to 700.0, // fish: face, stripe, middle, stripe
    1060.0 to 800.0, 1270.0 to 800.0, // back end, tail
    760.0 to 440.0, 790.0 to 900.0, // top fin, side fin
    800.0 to 1015.0, // the part of the middle below the side fin
    468.0 to 742.0, // eye
    250.0 to 480.0, 330.0 to 330.0, 220.0 to 300.0, // bubbles
    230.0 to 1500.0, 1330.0 to 1450.0, // seaweed
    700.0 to 1660.0, // starfish
    1080.0 to 1610.0, // crab body
    920.0 to 1500.0, 1240.0 to 1500.0, // crab claws
)

private fun underTheSea() = sheet {
    // Seaweed grows out of the sand, so the sand covers its foot.
    outline(closed(180.0, 1800.0, 300.0, 1650.0, 170.0, 1500.0, 290.0, 1350.0, 210.0, 1180.0, 330.0, 1350.0, 240.0, 1500.0, 370.0, 1650.0, 290.0, 1800.0, smooth = true))
    outline(closed(1290.0, 1800.0, 1400.0, 1620.0, 1270.0, 1450.0, 1390.0, 1300.0, 1300.0, 1130.0, 1440.0, 1290.0, 1350.0, 1450.0, 1470.0, 1620.0, 1400.0, 1800.0, smooth = true))
    val sand = Path2D.Double().apply {
        moveTo(FRAME, 1790.0)
        curveTo(400.0, 1700.0, 600.0, 1860.0, 800.0, 1790.0)
        curveTo(1000.0, 1720.0, 1250.0, 1850.0, WIDTH - FRAME, 1770.0)
        lineTo(WIDTH - FRAME, HEIGHT - FRAME)
        lineTo(FRAME, HEIGHT - FRAME)
        closePath()
    }
    outline(sand)
    // Fish
    outline(closed(1080.0, 780.0, 1400.0, 520.0, 1330.0, 790.0, 1400.0, 1080.0, smooth = true))
    outline(closed(560.0, 620.0, 760.0, 300.0, 1000.0, 620.0, smooth = true))
    val body = oval(740.0, 790.0, 420.0, 270.0)
    outline(body)
    g.clip(body)
    for (x in listOf(560.0, 700.0, 880.0, 1000.0)) stroke(Path2D.Double().apply { moveTo(x, 480.0); quadTo(x + 70, 790.0, x, 1100.0) })
    g.clip = null
    outline(closed(740.0, 830.0, 900.0, 860.0, 900.0, 980.0, 740.0, 960.0, smooth = true))
    outline(circle(460.0, 730.0, 50.0))
    solid(circle(445.0, 725.0, 20.0))
    stroke(Path2D.Double().apply { moveTo(352.0, 860.0); quadTo(430.0, 930.0, 480.0, 880.0) })
    for ((x, y, r) in listOf(Triple(250.0, 480.0, 60.0), Triple(330.0, 330.0, 42.0), Triple(220.0, 300.0, 28.0))) outline(circle(x, y, r))
    // Starfish and crab
    outline(star(700.0, 1660.0, 110.0, 0.2))
    for (side in listOf(-1, 1)) {
        for (leg in 0..2) stroke(Path2D.Double().apply {
            moveTo(1080.0 + side * (110 - leg * 12), 1630.0 + leg * 15)
            quadTo(1080.0 + side * (195 - leg * 30), 1610.0 + leg * 25, 1080.0 + side * (205 - leg * 35), 1690.0 + leg * 12)
        })
        stroke(Path2D.Double().apply { moveTo(1080.0 + side * 100, 1580.0); lineTo(1080.0 + side * 145, 1535.0) })
        outline(circle(1080.0 + side * 160, 1500.0, 45.0))
        solid(circle(1080.0 + side * 40, 1500.0, 16.0))
        stroke(Path2D.Double().apply { moveTo(1080.0 + side * 40, 1500.0); lineTo(1080.0 + side * 30, 1560.0) })
    }
    outline(oval(1080.0, 1610.0, 130.0, 75.0))
}

private val rocketPoints = listOf(
    outside,
    250.0 to 1000.0, // sky
    768.0 to 480.0, 768.0 to 650.0, 768.0 to 1100.0, 768.0 to 1330.0, // rocket: nose, upper body, lower body, base
    768.0 to 850.0, 768.0 to 738.0, // window glass, window ring
    540.0 to 1250.0, 996.0 to 1250.0, // side fins
    768.0 to 1450.0, 768.0 to 1590.0, // inner flame, outer flame
    1250.0 to 400.0, 1180.0 to 330.0, 1290.0 to 510.0, // moon and two craters
    300.0 to 1672.0, 300.0 to 1470.0, 105.0 to 1580.0, // planet lower, planet upper, planet ring
    146.0 to 1558.0, 454.0 to 1558.0, // sky showing through the ring
    768.0 to 1930.0, // ground
    280.0 to 300.0, 420.0 to 650.0, 1300.0 to 900.0, 1200.0 to 1550.0, // stars
)

private fun rocketTrip() = sheet {
    for ((x, y, r) in listOf(Triple(280.0, 300.0, 90.0), Triple(420.0, 650.0, 55.0), Triple(1300.0, 900.0, 80.0), Triple(1200.0, 1550.0, 100.0))) {
        outline(star(x, y, r, x / 500))
    }
    outline(circle(1230.0, 420.0, 170.0))
    outline(circle(1180.0, 330.0, 40.0))
    outline(circle(1290.0, 510.0, 30.0))
    g.clip(Rectangle2D.Double(FRAME, FRAME, WIDTH - 2 * FRAME, HEIGHT - 2 * FRAME))
    outline(oval(768.0, 2300.0, 1100.0, 480.0))
    g.clip = null
    // A planet whose ring passes in front
    outline(circle(300.0, 1560.0, 140.0))
    val ring = Area(oval(300.0, 1580.0, 220.0, 62.0)).apply { subtract(Area(oval(300.0, 1562.0, 170.0, 30.0))) }
    val behind = Area(circle(300.0, 1560.0, 140.0)).apply { intersect(Area(Rectangle2D.Double(0.0, 0.0, 600.0, 1562.0))) }
    ring.subtract(behind)
    outline(ring)
    // Rocket
    outline(closed(620.0, 1350.0, 768.0, 1900.0, 916.0, 1350.0, smooth = true))
    outline(closed(690.0, 1350.0, 768.0, 1640.0, 846.0, 1350.0, smooth = true))
    outline(closed(600.0, 1050.0, 470.0, 1200.0, 470.0, 1400.0, 610.0, 1300.0))
    outline(closed(936.0, 1050.0, 1066.0, 1200.0, 1066.0, 1400.0, 926.0, 1300.0))
    val body = Path2D.Double().apply {
        moveTo(768.0, 340.0)
        curveTo(1000.0, 560.0, 980.0, 1100.0, 910.0, 1380.0)
        lineTo(626.0, 1380.0)
        curveTo(556.0, 1100.0, 536.0, 560.0, 768.0, 340.0)
        closePath()
    }
    outline(body)
    g.clip(body)
    for (y in listOf(560.0, 960.0, 1280.0)) stroke(Path2D.Double().apply { moveTo(500.0, y); quadTo(768.0, y + 40, 1036.0, y) })
    g.clip = null
    outline(circle(768.0, 830.0, 115.0))
    outline(circle(768.0, 830.0, 75.0))
}

/** Blank paper with one dark square, for tests that need something simple. */
fun square(gap: Int = 0): GrayImage {
    val image = BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.color = Color.WHITE
    g.fillRect(0, 0, 1000, 1000)
    g.color = Color.BLACK
    g.stroke = BasicStroke(6f)
    g.drawRect(100, 100, 800, 800)
    g.color = Color.WHITE
    g.fillRect(500, 890, gap, 20)
    g.dispose()
    return image.toGray()
}
