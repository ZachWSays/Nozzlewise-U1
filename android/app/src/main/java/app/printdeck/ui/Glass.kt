package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import app.printdeck.Glass

private fun white(a: Float) = Color.White.copy(alpha = a)
/** The bright rim of a pane. */
val rim get() = Brush.verticalGradient(listOf(white(0.7f), white(0.22f), white(0.4f)))

/** A see-through pane: the page shows through [fill], with light on its upper part. */
fun DrawScope.pane(fill: Color, clear: Boolean = true) {
    drawRect(fill.copy(alpha = if (clear) Glass.FILL else 1f))
    val top = minOf(size.height * 0.5f, 44.dp.toPx())
    drawRect(Brush.verticalGradient(listOf(white(Glass.GLOSS), white(Glass.GLOSS * 0.35f)), 0f, top), size = Size(size.width, top))
}

/** What fills a box on the page, and its edge. The caller has clipped it. A [fill] of its own marks a box as chosen. */
@Composable
fun Modifier.box(part: Float = 1f, fill: Color = MaterialTheme.colorScheme.surfaceContainer, edged: Boolean = true): Modifier {
    if (!LocalLook.current.glass) return background(fill).let { if (edged) it.edge(part) else it }
    val clear = fill == MaterialTheme.colorScheme.surfaceContainer
    return drawBehind { pane(fill, clear) }.border(1.dp, rim, corner(part))
}

/** The bar along the bottom. */
@Composable
fun barFill() = MaterialTheme.colorScheme.surfaceContainer.let { if (LocalLook.current.glass) it.copy(alpha = 0.72f) else it }

/** A glossy button face, light on its upper half and glowing from below. */
@Composable
fun Modifier.shiny(on: Boolean, fill: Color, shape: Shape) = if (!on) this else background(fill, shape)
    .background(Brush.verticalGradient(0f to white(0.34f), 0.49f to white(Glass.GLOSS), 0.5f to white(0f), 1f to white(0.2f)), shape).border(1.dp, rim, shape)

/** Streaks of light over deep blue. Every colour is at most as bright as [Glass.SHINE], so however they mix, text can stand on them. */
fun DrawScope.glass(owl: Painter?) {
    val w = size.width; val h = size.height; val shine = rgb(Glass.SHINE); val teal = rgb(Glass.TEAL)
    drawRect(Brush.verticalGradient(listOf(rgb(Glass.DEEP), rgb(Glass.BLUE), rgb(Glass.SEA), rgb(Glass.DEEP))))
    fun glow(x: Float, y: Float, r: Float, c: Color, a: Float) = Offset(w * x, h * y).let { drawCircle(Brush.radialGradient(0f to c.copy(alpha = a), 0.45f to c.copy(alpha = a * 0.5f), 1f to c.copy(alpha = 0f), center = it, radius = h * r), h * r, it) }
    glow(0.95f, 0.4f, 0.48f, teal, 0.9f); glow(0.05f, 0.78f, 0.34f, shine, 0.6f)
    /** Light between two curves that part by [t0] on the left, [t1] in the middle and [t2] on the right, brightest at [peak] of the way across, with a sharp upper side. */
    fun streak(y0: Float, c0: Float, c1: Float, y1: Float, t0: Float, t1: Float, t2: Float, peak: Float, c: Color, a: Float) {
        val l = -w * 0.05f; val r = w * 1.05f
        fun light(a: Float) = Brush.horizontalGradient(0f to c.copy(alpha = a * 0.15f), peak to c.copy(alpha = a), 1f to c.copy(alpha = a * 0.25f), startX = 0f, endX = w)
        drawPath(Path().apply { moveTo(l, h * y0); cubicTo(w * 0.3f, h * c0, w * 0.62f, h * c1, r, h * y1); lineTo(r, h * (y1 + t2)); cubicTo(w * 0.66f, h * (c1 + t1), w * 0.34f, h * (c0 + t1), l, h * (y0 + t0)); close() }, light(a))
        drawPath(Path().apply { moveTo(l, h * y0); cubicTo(w * 0.3f, h * c0, w * 0.62f, h * c1, r, h * y1) }, light(1f), style = Stroke(w * 0.006f))
    }
    streak(0.7f, 0.74f, 0.2f, 0.12f, 0.04f, 0.2f, 0.1f, 0.6f, shine, 0.6f)
    streak(0.4f, 0.24f, 0.62f, 0.3f, 0.015f, 0.05f, 0.13f, 0.75f, teal, 0.75f)
    streak(0.98f, 0.86f, 0.5f, 0.44f, 0.13f, 0.1f, 0.015f, 0.35f, shine, 0.75f)
    streak(0.56f, 0.6f, 0.52f, 0.7f, 0.1f, 0.025f, 0.07f, 0.2f, teal, 0.6f)
    streak(0.84f, 0.66f, 0.72f, 0.22f, 0.012f, 0.035f, 0.02f, 0.55f, shine, 0.9f)
    streak(1.04f, 1.0f, 0.78f, 0.84f, 0.02f, 0.09f, 0.16f, 0.8f, teal, 0.55f)
    streak(0.16f, 0.3f, 0.1f, 0.03f, 0.05f, 0.03f, 0.01f, 0.3f, shine, 0.45f)
    if (owl != null) { val side = w.coerceAtMost(h * 0.7f) * 0.95f; translate(w * 0.6f - side / 2, h * 0.74f - side * 0.49f) { with(owl) { draw(Size(side, side), alpha = 0.6f, colorFilter = ColorFilter.tint(rgb(Glass.DEEP))) } } }
}
