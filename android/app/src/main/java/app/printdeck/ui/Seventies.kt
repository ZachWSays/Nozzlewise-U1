package app.printdeck.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import app.printdeck.Seventies
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The edge of a box under the Seventies theme: stripes with no blending between them. */
val stripes: Brush get() {
    val c = Seventies.edge.map(::rgb)
    return Brush.linearGradient(*c.flatMapIndexed { i, x -> listOf(i / c.size.toFloat() to x, (i + 1) / c.size.toFloat() to x) }.toTypedArray())
}

/** Lava lamp: wavy bands running down the page, blobs drifting over them, and the [owl] in the biggest. Flat colours, none brighter than [Seventies.ORANGE], since text may stand anywhere on it. */
fun DrawScope.seventies(owl: Painter?) {
    val w = size.width; val h = size.height; val turn = 2 * PI.toFloat()
    drawRect(rgb(Seventies.BROWN))
    // Each band covers everything to the right of its left side, and the next one covers that again. The shift from one to the next makes them swell and narrow.
    (Seventies.bands + Seventies.BROWN).forEachIndexed { i, color ->
        fun x(t: Float) = w * (0.02f + 0.125f * i + 0.15f * sin(turn * t * 1.15f + 0.38f * i) + 0.035f * sin(turn * t * 2.6f + 0.7f * i))
        drawPath(Path().apply { moveTo(x(0f), 0f); for (k in 1..60) lineTo(x(k / 60f), h * k / 60f); lineTo(w, h); lineTo(w, 0f); close() }, rgb(color))
    }
    val s = minOf(w, h * 0.6f)
    blob(Offset(w * 0.88f, h * 0.2f), s * 0.13f, 1f, Seventies.ORANGE); blob(Offset(w * 0.93f, h * 0.36f), s * 0.05f, 3f, Seventies.ORANGE); blob(Offset(w * 0.09f, h * 0.38f), s * 0.085f, 2f, Seventies.MUSTARD)
    blob(Offset(w * 0.13f, h * 0.87f), s * 0.12f, 4f, Seventies.ORANGE); blob(Offset(w * 0.2f, h * 0.74f), s * 0.045f, 0f, Seventies.ORANGE)
    val c = Offset(w * 0.62f, h * 0.67f); val r = s * 0.36f
    blob(c, r, 0.6f, Seventies.BROWN); blob(c, r * 0.9f, 0.6f, Seventies.ORANGE); blob(c, r * 0.74f, 0.6f, Seventies.MUSTARD)
    if (owl != null) { val side = r * 1.75f; translate(c.x - side / 2, c.y - side * 0.49f) { with(owl) { draw(Size(side, side), colorFilter = ColorFilter.tint(rgb(Seventies.BROWN))) } } }
}

/** A round of wax pulled out of shape, a different way for each [seed]. */
private fun DrawScope.blob(at: Offset, r: Float, seed: Float, color: Int) = drawPath(Path().apply {
    for (k in 0 until 72) {
        val a = 2 * PI.toFloat() * k / 72; val d = r * (1f + 0.1f * sin(2 * a + seed) + 0.06f * sin(3 * a + seed * 2.3f))
        val x = at.x + d * cos(a); val y = at.y + d * 1.12f * sin(a); if (k == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}, rgb(color))
