package app.printdeck.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.printdeck.Vice
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The edge of a box under the Vice theme. */
val neon get() = Brush.linearGradient(listOf(rgb(Vice.ORANGE), rgb(Vice.PINK), rgb(Vice.VIOLET), rgb(Vice.CYAN)))

/** Gives a box the theme's edge, if it has one. */
@Composable
fun Modifier.edge(part: Float = 1f) = LocalLook.current.let { if (it.vice) border(1.dp, neon, corner(part)) else if (it.seventies) border(2.dp, stripes, corner(part)) else if (it.island) border(2.dp, rgb(app.printdeck.Island.RIM), corner(part)) else if (it.bean) border(1.5.dp, rgb(app.printdeck.Bean.RIM), corner(part)) else if (it.arcade) border(2.dp, rgb(app.printdeck.Arcade.RIM), corner(part)) else if (it.quest) border(1.5.dp, rgb(app.printdeck.Quest.RIM), corner(part)) else this }

/** A sunset over the sea, with the [owl] in front of the sun. Text may stand anywhere on it, so nothing here is brighter than [Vice.SUN]. */
fun DrawScope.vice(owl: Painter?) {
    val w = size.width; val h = size.height; val sea = h * 0.8f; val r = minOf(w * 0.4f, h * 0.36f); val sun = Offset(w * 0.6f, sea - r * 0.72f)
    drawRect(Brush.verticalGradient(0f to rgb(Vice.SKY), 0.42f to rgb(Vice.DUSK), 0.78f to rgb(Vice.GLOW), 1f to rgb(Vice.HORIZON), endY = sea), size = Size(w, sea))
    // The sun, cut into slices that get thinner toward the sea.
    val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(sun, r)) }; val shade = Brush.verticalGradient(listOf(rgb(Vice.SUN), rgb(Vice.MID_SUN), rgb(Vice.LOW_SUN)), sun.y - r, sun.y + r * 0.72f)
    clipPath(disc) {
        drawRect(shade, Offset(sun.x - r, sun.y - r), Size(2 * r, r))
        for (i in 0..6) { val y = sun.y + r * 0.12f * i; if (y < sea) drawRect(shade, Offset(sun.x - r, y + r * 0.012f * (i + 1)), Size(2 * r, minOf(r * (0.108f - 0.012f * i), sea - y).coerceAtLeast(0f))) }
    }
    if (owl != null) { val side = r * 1.95f; translate(sun.x - side / 2, sun.y - side * 0.52f) { with(owl) { draw(Size(side, side), alpha = 0.6f, colorFilter = ColorFilter.tint(rgb(Vice.SKY))) } } }
    drawRect(Brush.verticalGradient(listOf(rgb(Vice.SEA), rgb(Vice.DEEP)), sea, h), Offset(0f, sea), Size(w, h - sea))
    val line = (h * 0.0022f).coerceAtLeast(1f)
    drawLine(rgb(Vice.WAVE), Offset(0f, sea), Offset(w, sea), line * 1.4f)
    for (i in 1..9) { val y = sea + (h - sea) * (i / 9.5f) * (0.45f + 0.055f * i); val half = r * (0.95f - 0.07f * i) * (if (i % 2 == 0) 0.7f else 1f); drawLine(rgb(when (i % 3) { 0 -> Vice.WAVE; 1 -> Vice.SUN; else -> Vice.LOW_SUN }), Offset(sun.x - half, y), Offset(sun.x + half, y), line * 1.5f, StrokeCap.Round) }
    palm(Offset(w * 0.17f, h), Offset(w * 0.1f, h * 0.55f), w * 0.028f, minOf(w, h) * 0.27f); palm(Offset(w * 0.02f, h), Offset(w * 0.3f, h * 0.69f), w * 0.02f, minOf(w, h) * 0.18f)
}

private fun DrawScope.palm(foot: Offset, top: Offset, thick: Float, long: Float) {
    val dark = rgb(Vice.PALM); val bend = Offset((foot.x + top.x) / 2 + (foot.x - top.x) * 0.6f, (foot.y + top.y) / 2)
    drawPath(Path().apply { moveTo(foot.x - thick, foot.y); quadraticTo(bend.x - thick * 0.6f, bend.y, top.x - thick * 0.35f, top.y); lineTo(top.x + thick * 0.35f, top.y); quadraticTo(bend.x + thick * 0.6f, bend.y, foot.x + thick, foot.y); close() }, dark)
    for (deg in listOf(-172, -145, -112, -78, -48, -18, 8)) {
        val a = deg * PI.toFloat() / 180; val tip = Offset(top.x + cos(a) * long, top.y + sin(a) * long * 0.62f + long * 0.34f); val up = Offset(top.x + cos(a) * long * 0.55f, top.y + sin(a) * long * 0.75f - long * 0.12f)
        drawPath(Path().apply { moveTo(top.x, top.y); quadraticTo(up.x, up.y, tip.x, tip.y); quadraticTo(up.x - cos(a) * long * 0.06f, up.y + long * 0.24f, top.x, top.y); close() }, dark)
        // Leaflets, hanging from the rib.
        for (k in 3..9) { val t = k / 10f; val u = 1 - t; val p = Offset(u * u * top.x + 2 * u * t * up.x + t * t * tip.x, u * u * top.y + 2 * u * t * up.y + t * t * tip.y); drawLine(dark, p, Offset(p.x + cos(a) * long * 0.07f, p.y + long * 0.2f * (1.1f - t * 0.6f)), long * 0.022f, StrokeCap.Round) }
    }
}
