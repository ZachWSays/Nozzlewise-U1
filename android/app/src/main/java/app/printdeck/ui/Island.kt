package app.printdeck.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import app.printdeck.Island
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A sunny island: clouds, the sea, and a meadow with fruit trees where the [owl] sits. Text is dark here, so nothing is darker than [Island.LEAF]. */
fun DrawScope.island(owl: Painter?) {
    val w = size.width; val h = size.height; val s = minOf(w, h * 0.62f); val shore = h * 0.55f
    drawRect(Brush.verticalGradient(listOf(rgb(Island.SKY), rgb(Island.HAZE)), endY = shore))
    cloud(Offset(w * 0.22f, h * 0.1f), s * 0.15f); cloud(Offset(w * 0.84f, h * 0.24f), s * 0.18f); cloud(Offset(w * 0.12f, h * 0.41f), s * 0.12f); cloud(Offset(w * 0.6f, h * 0.45f), s * 0.09f)
    // The sea, with a few glints, and a strip of beach.
    drawRect(rgb(Island.SEA), Offset(0f, shore), Size(w, h * 0.12f))
    for ((x, y, l) in listOf(Triple(0.1f, 0.018f, 0.12f), Triple(0.42f, 0.03f, 0.09f), Triple(0.72f, 0.014f, 0.15f), Triple(0.26f, 0.045f, 0.07f), Triple(0.9f, 0.04f, 0.08f))) drawLine(rgb(Island.HAZE), Offset(w * x, shore + h * y), Offset(w * (x + l), shore + h * y), s * 0.009f, StrokeCap.Round)
    fun ground(y: Float) = Path().apply { moveTo(0f, h * (0.625f + y)); cubicTo(w * 0.3f, h * (0.575f + y), w * 0.62f, h * (0.665f + y), w, h * (0.6f + y)); lineTo(w, h); lineTo(0f, h); close() }
    drawPath(ground(0f), rgb(Island.CLOUD)); drawPath(ground(0.006f), rgb(Island.SAND)); val meadow = ground(0.03f); drawPath(meadow, rgb(Island.GRASS))
    clipPath(meadow) { // little triangles woven through the grass
        val d = s * 0.075f; var y = h * 0.6f; var row = 0
        while (y < h) { var x = if (row % 2 == 0) 0f else d / 2; while (x < w + d) { drawPath(Path().apply { moveTo(x, y); lineTo(x + d * 0.2f, y + d * 0.34f); lineTo(x - d * 0.2f, y + d * 0.34f); close() }, rgb(Island.BLADE)); x += d }; y += d * 0.62f; row++ }
    }
    tree(Offset(w * 0.13f, h * 0.7f), s * 0.17f, Island.PEACH); tree(Offset(w * 0.93f, h * 0.665f), s * 0.13f, Island.LEMON)
    if (owl != null) { val side = s * 0.85f; translate(w * 0.58f - side / 2, h * 0.79f - side * 0.49f) { with(owl) { draw(Size(side, side), colorFilter = ColorFilter.tint(rgb(Island.LEAF))) } } }
    for ((x, y, c) in listOf(Triple(0.08f, 0.8f, Island.PINK), Triple(0.2f, 0.845f, Island.LEMON), Triple(0.9f, 0.77f, Island.CLOUD), Triple(0.94f, 0.87f, Island.PINK), Triple(0.3f, 0.73f, Island.CLOUD), Triple(0.1f, 0.94f, Island.CLOUD), Triple(0.5f, 0.95f, Island.PEACH))) flower(Offset(w * x, h * y), s * 0.026f, c)
}

private fun DrawScope.cloud(at: Offset, r: Float) {
    val c = rgb(Island.CLOUD)
    drawCircle(c, r * 0.62f, at); drawCircle(c, r * 0.44f, Offset(at.x - r * 0.68f, at.y + r * 0.18f)); drawCircle(c, r * 0.48f, Offset(at.x + r * 0.66f, at.y + r * 0.14f))
    drawLine(c, Offset(at.x - r * 0.95f, at.y + r * 0.38f), Offset(at.x + r * 0.95f, at.y + r * 0.38f), r * 0.48f, StrokeCap.Round)
}

/** [foot] is where it stands. */
private fun DrawScope.tree(foot: Offset, r: Float, fruit: Int) {
    drawLine(rgb(Island.BARK), foot, Offset(foot.x, foot.y - r), r * 0.32f, StrokeCap.Round)
    val top = Offset(foot.x, foot.y - r * 1.55f)
    for ((c, dx, dy) in listOf(Triple(Island.LEAF, 0f, 0f), Triple(Island.TREE, -0.07f, -0.1f))) for ((x, y, k) in listOf(Triple(0f, -0.42f, 0.62f), Triple(-0.5f, 0.12f, 0.58f), Triple(0.5f, 0.12f, 0.58f), Triple(0f, 0.2f, 0.62f)))
        drawCircle(rgb(c), r * k * (if (dx == 0f) 1f else 0.88f), Offset(top.x + r * (x + dx), top.y + r * (y + dy)))
    for ((x, y) in listOf(-0.5f to 0.15f, 0.42f to 0.02f, -0.05f to -0.5f)) { val p = Offset(top.x + r * x, top.y + r * y); drawCircle(rgb(fruit), r * 0.19f, p); drawLine(rgb(Island.LEAF), Offset(p.x, p.y - r * 0.18f), Offset(p.x + r * 0.09f, p.y - r * 0.3f), r * 0.07f, StrokeCap.Round) }
}

private fun DrawScope.flower(at: Offset, r: Float, petals: Int) {
    for (i in 0..4) { val a = 2 * PI.toFloat() * i / 5 - 1.57f; drawCircle(rgb(petals), r * 0.55f, Offset(at.x + r * 0.62f * cos(a), at.y + r * 0.62f * sin(a))) }
    drawCircle(rgb(if (petals == Island.LEMON) Island.CLOUD else Island.LEMON), r * 0.42f, at)
}
