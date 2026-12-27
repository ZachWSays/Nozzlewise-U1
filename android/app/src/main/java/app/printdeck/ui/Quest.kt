package app.printdeck.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import app.printdeck.Quest

/** A fairy village in an old forest at dusk: homes in tree stumps and mushrooms, lanterns, and fairies about. The [owl] watches over it. Text may stand anywhere on it, so nothing is brighter than [Quest.GOLD]. */
fun DrawScope.quest(owl: Painter?) {
    val w = size.width; val h = size.height; val s = minOf(w, h * 0.6f)
    fun ground(c: Int, vararg p: Float) = drawPath(Path().apply { moveTo(w * p[0], h * p[1]); for (i in 2 until p.size step 4) quadraticTo(w * p[i], h * p[i + 1], w * p[i + 2], h * p[i + 3]); lineTo(w, h); lineTo(0f, h); close() }, rgb(c))
    drawRect(Brush.verticalGradient(0f to rgb(Quest.NIGHT), 0.3f to rgb(Quest.SKY), 0.64f to rgb(Quest.GLOW), 1f to rgb(Quest.GLOW)))
    // Rows of trunks, paler the further off.
    for ((x, a) in listOf(0.1f to 0.035f, 0.27f to 0.05f, 0.4f to 0.03f, 0.55f to 0.045f, 0.68f to 0.03f, 0.84f to 0.05f)) trunk(w * x, s * a, h * 0.7f, Quest.PEAK)
    for ((x, a) in listOf(0.19f to 0.07f, 0.48f to 0.06f, 0.77f to 0.075f)) trunk(w * x, s * a, h * 0.72f, Quest.FAR)
    val haze = Offset(w * 0.5f, h * 0.68f); drawCircle(Brush.radialGradient(listOf(rgb(Quest.LIGHT).copy(alpha = 0.55f), rgb(Quest.LIGHT).copy(alpha = 0f)), haze, s * 0.7f), s * 0.7f, haze)
    // Leaves overhead.
    for ((c, y, r) in listOf(Triple(Quest.FAR, 0.03f, 0.17f), Triple(Quest.SHADE, 0f, 0.15f))) for (i in 0..7) drawCircle(rgb(c), s * (r + 0.03f * ((i * 5) % 3)), Offset(w * i / 7f, h * y - s * 0.03f * ((i * 3) % 4)))
    // Lanterns strung between the trees.
    val a = Offset(-w * 0.02f, h * 0.44f); val b = Offset(w * 1.02f, h * 0.42f); val low = Offset(w * 0.48f, h * 0.53f)
    drawPath(Path().apply { moveTo(a.x, a.y); quadraticTo(low.x, low.y, b.x, b.y) }, rgb(Quest.BARK), style = Stroke(s * 0.007f))
    for (i in 1..6) { val t = i / 7f; val o = 1 - t; val p = Offset(o * o * a.x + 2 * o * t * low.x + t * t * b.x, o * o * a.y + 2 * o * t * low.y + t * t * b.y + s * 0.034f); glow(p, s * 0.075f); drawLine(rgb(Quest.BARK), Offset(p.x, p.y - s * 0.034f), p, s * 0.006f); drawOval(rgb(if (i % 2 == 0) Quest.GEM else Quest.GOLD), Offset(p.x - s * 0.018f, p.y - s * 0.014f), Size(s * 0.036f, s * 0.044f)) }
    ground(Quest.MEADOW, 0f, 0.7f, 0.25f, 0.66f, 0.5f, 0.69f, 0.78f, 0.715f, 1f, 0.68f)
    stump(Offset(w * 0.54f, h * 0.708f), s * 0.18f, false)
    ground(Quest.GRASS, 0f, 0.775f, 0.3f, 0.745f, 0.55f, 0.77f, 0.8f, 0.79f, 1f, 0.755f)
    // A path from door to door.
    drawPath(Path().apply { moveTo(w * 0.3f, h * 0.815f); quadraticTo(w * 0.52f, h * 0.835f, w * 0.52f, h * 0.875f); quadraticTo(w * 0.52f, h * 0.9f, w * 0.42f, h * 0.93f); lineTo(w * 0.66f, h * 0.93f); quadraticTo(w * 0.66f, h * 0.86f, w * 0.78f, h * 0.815f); lineTo(w * 0.7f, h * 0.812f); quadraticTo(w * 0.6f, h * 0.835f, w * 0.54f, h * 0.83f); quadraticTo(w * 0.42f, h * 0.812f, w * 0.34f, h * 0.805f); close() }, rgb(Quest.TRACK))
    stump(Offset(w * 0.24f, h * 0.81f), s * 0.36f, true); toadstool(Offset(w * 0.8f, h * 0.815f), s * 0.33f)
    for (i in 0 until 24) { val x = w * ((i * 29 + 5) % 100) / 100f; if (x < w * 0.38f || x > w * 0.68f) tuft(Offset(x, h * (0.845f + 0.06f * ((i * 17) % 10) / 10f)), s * 0.02f) }
    for ((x, y, r) in listOf(Triple(0.06f, 0.862f, 0.05f), Triple(0.11f, 0.875f, 0.034f), Triple(0.95f, 0.868f, 0.045f), Triple(0.38f, 0.872f, 0.034f))) cap(Offset(w * x, h * y), s * r)
    if (owl != null) { val side = s * 0.3f; translate(w * 0.8f - side / 2, h * 0.815f - s * 0.33f * 0.99f - side * 0.8f) { with(owl) { draw(Size(side, side), colorFilter = ColorFilter.tint(rgb(Quest.OWL))) } } }
    for ((i, f) in listOf(Triple(0.62f, 0.55f, 1f), Triple(0.08f, 0.545f, 0.8f), Triple(0.93f, 0.55f, 0.8f), Triple(0.58f, 0.775f, 0.9f), Triple(0.34f, 0.3f, 0.7f), Triple(0.72f, 0.22f, 0.8f), Triple(0.45f, 0.86f, 0.75f)).withIndex()) fairy(Offset(w * f.first, h * f.second), s * 0.034f * f.third, listOf(Quest.CYAN, Quest.ROSE, Quest.GOLD)[i % 3], if (i % 2 == 0) 14f else -14f)
}

private fun DrawScope.glow(at: Offset, r: Float, c: Int = Quest.GOLD) = drawCircle(Brush.radialGradient(listOf(rgb(c).copy(alpha = 0.8f), rgb(c).copy(alpha = 0f)), at, r), r, at)

private fun DrawScope.trunk(x: Float, a: Float, foot: Float, c: Int) = drawPath(Path().apply { moveTo(x - a * 0.7f, 0f); quadraticTo(x - a * 0.4f, foot * 0.7f, x - a * 1.5f, foot); lineTo(x + a * 1.5f, foot); quadraticTo(x + a * 0.4f, foot * 0.7f, x + a * 0.7f, 0f); close() }, rgb(c))

/** A light with four wings and a trail of dust. */
private fun DrawScope.fairy(at: Offset, r: Float, c: Int, turn: Float) {
    glow(at, r * 2.6f, c)
    rotate(turn, at) { for (m in listOf(-1f, 1f)) { rotate(m * 38f, at) { drawOval(rgb(Quest.WING), Offset(at.x - r * 0.33f, at.y - r * 2f), Size(r * 0.66f, r * 1.7f)) }; rotate(m * 122f, at) { drawOval(rgb(Quest.WING), Offset(at.x - r * 0.26f, at.y - r * 1.45f), Size(r * 0.52f, r * 1.2f)) } } }
    drawCircle(rgb(c), r * 0.52f, at); for (i in 1..3) drawCircle(rgb(c), r * (0.2f - i * 0.04f), Offset(at.x + r * (if (turn > 0) -1 else 1) * (0.5f + i * 0.7f), at.y + r * (1.3f + i * 0.55f)))
}

/** A lit window with a cross in it. */
private fun DrawScope.window(at: Offset, r: Float) { glow(at, r * 2.4f); drawCircle(rgb(Quest.BARK), r * 1.25f, at); drawCircle(rgb(Quest.GOLD), r, at); drawLine(rgb(Quest.BARK), Offset(at.x - r, at.y), Offset(at.x + r, at.y), r * 0.2f); drawLine(rgb(Quest.BARK), Offset(at.x, at.y - r), Offset(at.x, at.y + r), r * 0.2f) }

private fun DrawScope.door(at: Offset, a: Float, b: Float) {
    fun arch(k: Float, c: Int) = drawPath(Path().apply { moveTo(at.x - a * k, at.y); lineTo(at.x - a * k, at.y - b * 0.55f); quadraticTo(at.x - a * k, at.y - b * k, at.x, at.y - b * k); quadraticTo(at.x + a * k, at.y - b * k, at.x + a * k, at.y - b * 0.55f); lineTo(at.x + a * k, at.y); close() }, rgb(c))
    arch(1.2f, Quest.BARK); arch(1f, Quest.DOOR); drawLine(rgb(Quest.BARK), Offset(at.x, at.y), Offset(at.x, at.y - b), a * 0.08f); drawCircle(rgb(Quest.GOLD), a * 0.13f, Offset(at.x + a * 0.5f, at.y - b * 0.42f))
}

/** A home in a tree stump, [at] being its foot and [k] its height without the roof. */
private fun DrawScope.stump(at: Offset, k: Float, near: Boolean) {
    fun p(x: Float, y: Float) = Offset(at.x + k * x, at.y - k * y)
    fun blob(c: Int, vararg v: Float) = drawPath(Path().apply { p(v[0], v[1]).let { moveTo(it.x, it.y) }; for (i in 2 until v.size step 4) { val q = p(v[i], v[i + 1]); val e = p(v[i + 2], v[i + 3]); quadraticTo(q.x, q.y, e.x, e.y) }; close() }, rgb(c))
    blob(Quest.WOOD, -0.72f, -0.06f, -0.4f, 0.08f, -0.38f, 0.8f, 0f, 0.95f, 0.38f, 0.8f, 0.4f, 0.08f, 0.74f, -0.07f, 0.4f, -0.02f, 0.26f, -0.07f, 0f, 0f, -0.28f, -0.07f, -0.4f, 0f, -0.72f, -0.06f)
    for ((x, y) in listOf(-0.27f to 0.2f, 0.3f to 0.12f, 0.24f to 0.72f)) drawLine(rgb(Quest.BARK), p(x, y), p(x * 0.96f, y + 0.16f), k * 0.022f, StrokeCap.Round)
    // A chimney, and a roof of leaves with a curl at the tip.
    if (near) { drawLine(rgb(Quest.BARK), p(0.3f, 0.9f), p(0.3f, 1.2f), k * 0.1f); for (i in 0..2) drawCircle(rgb(Quest.PEAK), k * (0.045f + i * 0.018f), p(0.33f + i * 0.06f, 1.3f + i * 0.13f)) }
    blob(Quest.SHADE, -0.66f, 0.66f, -0.3f, 0.9f, -0.1f, 1.32f, 0f, 1.5f, 0.16f, 1.5f, 0.08f, 1.4f, 0.12f, 1.28f, 0.34f, 0.88f, 0.68f, 0.68f, 0.5f, 0.6f, 0.4f, 0.68f, 0.26f, 0.56f, 0.12f, 0.68f, 0f, 0.56f, -0.14f, 0.68f, -0.28f, 0.56f, -0.42f, 0.68f, -0.54f, 0.58f, -0.66f, 0.66f)
    blob(Quest.LEAF, -0.54f, 0.75f, -0.26f, 0.94f, -0.08f, 1.3f, 0.02f, 1.44f, 0.08f, 1.26f, 0.26f, 0.94f, 0.5f, 0.77f, 0.36f, 0.72f, 0.26f, 0.8f, 0.13f, 0.7f, 0f, 0.8f, -0.13f, 0.7f, -0.27f, 0.8f, -0.4f, 0.7f, -0.54f, 0.75f)
    door(p(-0.1f, -0.02f), k * 0.13f, k * 0.44f); window(p(0.2f, 0.42f), k * 0.085f)
}

/** A home in a mushroom. */
private fun DrawScope.toadstool(at: Offset, k: Float) {
    fun p(x: Float, y: Float) = Offset(at.x + k * x, at.y - k * y)
    drawPath(Path().apply { val o = p(-0.42f, -0.04f); moveTo(o.x, o.y); for ((q, e) in listOf(p(-0.24f, 0.2f) to p(-0.28f, 0.6f), p(0f, 0.7f) to p(0.28f, 0.6f), p(0.24f, 0.2f) to p(0.42f, -0.04f), p(0f, -0.1f) to p(-0.42f, -0.04f))) quadraticTo(q.x, q.y, e.x, e.y) }, rgb(Quest.STEM))
    cap(p(0f, 0.5f), k * 0.62f, false); door(p(0.06f, -0.04f), k * 0.12f, k * 0.4f); window(p(-0.17f, 0.32f), k * 0.065f)
}

/** The cap of a mushroom, on a stalk or not; [r] is half its width. */
private fun DrawScope.cap(at: Offset, r: Float, stalk: Boolean = true) {
    if (stalk) drawLine(rgb(Quest.STEM), Offset(at.x, at.y + r * 0.9f), at, r * 0.5f, StrokeCap.Round)
    drawPath(Path().apply { moveTo(at.x - r, at.y); cubicTo(at.x - r * 0.9f, at.y - r * 1.05f, at.x + r * 0.9f, at.y - r * 1.05f, at.x + r, at.y); quadraticTo(at.x, at.y + r * 0.3f, at.x - r, at.y); close() }, rgb(Quest.GEM))
    for ((x, y, k) in listOf(Triple(-0.5f, 0.3f, 0.13f), Triple(0.02f, 0.5f, 0.16f), Triple(0.52f, 0.27f, 0.12f), Triple(0.16f, 0.12f, 0.09f), Triple(-0.22f, 0.1f, 0.08f))) drawOval(rgb(Quest.SPOT), Offset(at.x + r * (x - k), at.y - r * (y + k * 0.8f)), Size(r * 2 * k, r * 1.6f * k))
}

private fun DrawScope.tuft(at: Offset, r: Float) { for ((x, y) in listOf(-0.8f to 0.9f, 0f to 1.4f, 0.8f to 0.9f)) drawLine(rgb(Quest.BLADES), at, Offset(at.x + r * x, at.y - r * y), r * 0.32f, StrokeCap.Round) }
