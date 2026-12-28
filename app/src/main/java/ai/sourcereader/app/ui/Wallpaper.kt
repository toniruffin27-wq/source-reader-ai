package ai.sourcereader.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Sampled top to bottom from the lock-screen reference. */
private val fade = arrayOf(
    0f to Color(0xFFE2C581), 0.1f to Color(0xFFE8CA8F), 0.2f to Color(0xFFEAD29E), 0.3f to Color(0xFFEFCFA3), 0.4f to Color(0xFFF0CAA6),
    0.5f to Color(0xFFECBB96), 0.6f to Color(0xFFE7A781), 0.7f to Color(0xFFDC936A), 0.8f to Color(0xFFD4794D), 0.9f to Color(0xFFC2663A), 1f to Color(0xFFB6592E),
)

fun DrawScope.drawWallpaper(highContrast: Boolean) {
    val w = size.width
    val h = size.height
    if (highContrast) drawRect(Color(0xFFFFF7F0)) else drawRect(Brush.verticalGradient(*fade))
    val strength = if (highContrast) 0.25f else 1f

    val random = java.util.Random(19)
    val specks = ((w * h) / (26.dp.toPx() * 26.dp.toPx())).toInt()
    repeat(specks) {
        val x = random.nextFloat() * w
        val y = random.nextFloat() * h
        val r = (0.5f + random.nextFloat() * 1.1f).dp.toPx()
        val dark = random.nextFloat() < 0.7f
        drawCircle((if (dark) Color(0xFF9C5A2E) else Color(0xFFFFF1D6)).copy(alpha = (0.18f + random.nextFloat() * 0.3f) * strength), r, Offset(x, y))
    }

    val unit = min(w, h)
    val line = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val fine = Stroke(0.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val upper = Color(0xFFA8703C).copy(alpha = 0.55f * strength)
    val middle = Color(0xFFA86A48).copy(alpha = 0.42f * strength)
    val lower = Color(0xFFFFE2C4).copy(alpha = 0.6f * strength)

    val landscape = w > h
    val center = Offset(w / 2, h * if (landscape) 0.52f else 0.49f)
    val mandala = unit * if (landscape) 0.36f else 0.4f

    // Enclosure square with side tabs.
    val box = mandala * 1.02f
    drawRect(middle, Offset(center.x - box, center.y - box * 1.08f), Size(box * 2, box * 2.16f), style = line)
    val tab = box * 0.1f
    drawRect(middle, Offset(center.x - box - tab, center.y - tab * 1.6f), Size(tab, tab * 3.2f), style = line)
    drawRect(middle, Offset(center.x + box, center.y - tab * 1.6f), Size(tab, tab * 3.2f), style = line)
    drawRect(middle, Offset(center.x - tab * 1.6f, center.y + box * 1.08f), Size(tab * 3.2f, tab), style = line)

    // Lotus mandala around interlocking triangles.
    circle(center, mandala, middle, line)
    circle(center, mandala * 0.9f, middle, line)
    circle(center, mandala * 0.74f, middle, line)
    circle(center, mandala * 0.62f, middle, fine)
    val petals = 16
    for (i in 0 until petals) {
        val a = i * 2 * PI / petals
        val base = polar(center, mandala * 0.74f, a)
        val tip = polar(center, mandala * 0.9f, a + PI / petals)
        val next = polar(center, mandala * 0.74f, a + 2 * PI / petals)
        val c1 = polar(center, mandala * 0.9f, a)
        val c2 = polar(center, mandala * 0.9f, a + 2 * PI / petals)
        val petal = Path().apply {
            moveTo(base.x, base.y)
            quadraticTo(c1.x, c1.y, tip.x, tip.y)
            quadraticTo(c2.x, c2.y, next.x, next.y)
        }
        drawPath(petal, middle, style = line)
    }
    for (k in 0 until 3) {
        val r = mandala * (0.6f - k * 0.14f)
        polygon(center, r, 3, -90.0, middle, line)
        polygon(center, r, 3, 90.0, middle, line)
    }
    for (i in 0 until 12) {
        val a = i * PI / 6
        drawLine(middle.copy(alpha = middle.alpha * 0.5f), polar(center, mandala * 0.62f, a), polar(center, mandala * 0.74f, a), fine.width)
    }

    // Winged lattice above the enclosure.
    val wingY = center.y - box * 1.08f - unit * 0.12f
    for (side in listOf(-1f, 1f)) {
        for (i in 0 until 7) {
            val t = i / 6f
            val path = Path().apply {
                moveTo(center.x + side * unit * 0.03f, wingY + unit * 0.03f)
                quadraticTo(center.x + side * unit * 0.14f, wingY - unit * (0.06f - t * 0.05f), center.x + side * unit * (0.26f - t * 0.1f), wingY - unit * (0.02f - t * 0.06f))
            }
            drawPath(path, upper.copy(alpha = upper.alpha * 0.6f), style = fine)
        }
    }

    // Flower of Life, top left.
    val flower = Offset(w * if (landscape) 0.1f else 0.12f, h * 0.17f)
    val fr = unit * 0.17f
    flowerOfLife(flower, fr / 3.2f, upper, line)
    circle(flower, fr, upper, line)
    circle(flower, fr * 1.07f, upper, line)

    // Seed of Life, top centre.
    val seed = Offset(w / 2, h * 0.075f)
    val sr = unit * 0.085f
    seedOfLife(seed, sr / 2, upper, line)
    circle(seed, sr, upper, line)

    // Metatron's cube in a hexagon, top right.
    val cube = Offset(w * if (landscape) 0.9f else 0.88f, h * 0.165f)
    val cr = unit * 0.15f
    polygon(cube, cr, 6, -90.0, upper, line)
    val nodes = buildList {
        add(cube)
        for (i in 0 until 6) add(polar(cube, cr * 0.36f, -PI / 2 + i * PI / 3))
        for (i in 0 until 6) add(polar(cube, cr * 0.72f, -PI / 2 + i * PI / 3))
    }
    for (i in nodes.indices) for (j in i + 1 until nodes.size) drawLine(upper.copy(alpha = upper.alpha * 0.7f), nodes[i], nodes[j], fine.width)
    nodes.forEach { circle(it, cr * 0.14f, upper, fine) }

    // Star tetrahedron, bottom left.
    val star = Offset(w * if (landscape) 0.1f else 0.17f, h * 0.8f)
    val tr = unit * 0.15f
    val up = listOf(polar(star, tr, -PI / 2), polar(star, tr, PI / 6), polar(star, tr, PI * 5 / 6))
    val down = listOf(polar(star, tr, PI / 2), polar(star, tr, PI * 7 / 6), polar(star, tr, -PI / 6))
    val core = (0 until 6).map { polar(star, tr * 0.5f, it * PI / 3) }
    outline(up, lower, line)
    outline(down, lower, line)
    outline(core, lower, line)
    outline(listOf(core[0], core[2], core[4]), lower, fine)
    outline(listOf(core[1], core[3], core[5]), lower, fine)

    // Icosahedron in a circle, bottom right.
    val ico = Offset(w * if (landscape) 0.9f else 0.84f, h * 0.8f)
    val ir = unit * 0.17f
    circle(ico, ir, lower, line)
    val outer = (0 until 6).map { polar(ico, ir * 0.82f, -PI / 2 + it * PI / 3) }
    val inner = (0 until 3).map { polar(ico, ir * 0.42f, PI / 2 + it * 2 * PI / 3) }
    outline(outer, lower, line)
    outline(inner, lower, line)
    inner.forEachIndexed { i, p ->
        for (k in -1..1) drawLine(lower, p, outer[(3 + i * 2 + k + 6) % 6], line.width)
    }

    // Seed of Life, bottom centre.
    val base = Offset(w / 2, h * 0.9f)
    val br = unit * 0.11f
    seedOfLife(base, br / 2, lower, line)
    circle(base, br, lower, line)
}

private fun polar(c: Offset, r: Float, a: Double) = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())

private fun DrawScope.circle(c: Offset, r: Float, color: Color, stroke: Stroke) = drawCircle(color, r, c, style = stroke)

private fun DrawScope.outline(points: List<Offset>, color: Color, stroke: Stroke) {
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, color, style = stroke)
}

private fun DrawScope.polygon(c: Offset, r: Float, sides: Int, start: Double, color: Color, stroke: Stroke) =
    outline((0 until sides).map { polar(c, r, Math.toRadians(start + it * 360.0 / sides)) }, color, stroke)

private fun DrawScope.seedOfLife(c: Offset, r: Float, color: Color, stroke: Stroke) {
    circle(c, r, color, stroke)
    for (i in 0 until 6) circle(polar(c, r, -PI / 2 + i * PI / 3), r, color, stroke)
}

private fun DrawScope.flowerOfLife(c: Offset, r: Float, color: Color, stroke: Stroke) {
    seedOfLife(c, r, color, stroke)
    for (i in 0 until 6) {
        circle(polar(c, r * 2, -PI / 2 + i * PI / 3), r, color, stroke)
        circle(polar(c, r * 1.732f, -PI / 3 + i * PI / 3), r, color, stroke)
    }
}

