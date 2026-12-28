package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.printdeck.R

/** One printed row of the owl in `ic_mark`: which of its shapes, how high, and from where to where. */
private class Row(val shapes: IntRange, val y: Float, val left: Float, val right: Float)

/** Bottom to top, as it would be printed. */
private val ROWS = listOf(Row(28..28, 81.5f, 35.5f, 72.5f), Row(12..12, 67.1f, 38.5f, 69.5f), Row(11..11, 63.1f, 33.5f, 74.5f), Row(10..10, 59.1f, 30.5f, 77.5f), Row(9..9, 55.1f, 29f, 79f), Row(8..8, 51.1f, 28.5f, 79.5f),
    Row(7..7, 47.1f, 28.5f, 79.5f), Row(6..6, 43.1f, 28.5f, 79.5f), Row(5..5, 39.1f, 29f, 79f), Row(4..4, 35.1f, 30f, 78f), Row(2..3, 31.1f, 31.5f, 76.5f), Row(0..1, 27.1f, 33.5f, 74.5f))
private val EYES = listOf(13..17 to 42f, 18..22 to 66f); private val BEAK = 23..27; private val DROP = 29..30
/** How many shapes `ic_mark` has. Should it ever change, the owl is drawn whole instead of row by row. */
internal const val SHAPES = 31
internal const val PRINTED = 0.78f; internal const val STAYS = 1.45f; internal const val ENDS = 1.63f

private fun part(t: Float, from: Float, long: Float) = ((t - from) / long).coerceIn(0f, 1f)
private fun soft(x: Float) = 1 - (1 - x) * (1 - x) * (1 - x)
/** Goes a little too far, then back. */
private fun springy(x: Float) = (x - 1).let { 1 + 2.2f * it * it * it + 1.2f * it * it }

/** The owl's own beak prints the owl, once, while the app starts behind it. A tap skips it. */
@Composable
fun Splash(done: () -> Unit) {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        // A slow frame, common while an app starts, holds it up instead of skipping a part of it.
        while (t < ENDS) withFrameNanos { now -> t += ((now - last) / 1e9f).coerceAtMost(0.05f); last = now }
        done()
    }
    SplashAt({ t }, done)
}

@Composable
internal fun SplashAt(time: () -> Float, skip: () -> Unit) {
    val mark = ImageVector.vectorResource(R.drawable.ic_mark)
    val shapes = remember(mark) { mark.root.filterIsInstance<VectorPath>().map { Shape(it.pathData.toPath(), it.fill, it.fillAlpha) } }
    Column(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - part(time(), STAYS, ENDS - STAYS) }.background(MaterialTheme.colorScheme.background).clickable(remember { MutableInteractionSource() }, null, onClick = skip).clearAndSetSemantics { },
        Arrangement.Center, Alignment.CenterHorizontally) {
        Canvas(Modifier.size(220.dp)) { withTransform({ scale(size.width / 72f, size.width / 72f, Offset.Zero); translate(-18f, -18f) }) { owl(shapes, time()) } }
        Spacer(Modifier.height(18.dp))
        Text("Nozzlewise", Modifier.graphicsLayer { val f = soft(part(time(), PRINTED + 0.12f, 0.3f)); alpha = f; translationY = (1 - f) * 10.dp.toPx() }, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.displayMedium.copy(fontSize = 38.sp, fontWeight = FontWeight.Bold))
    }
}

private class Shape(val path: Path, val fill: Brush?, val alpha: Float)

private fun DrawScope.owl(all: List<Shape>, t: Float) {
    fun draw(r: IntRange) = r.forEach { i -> all.getOrNull(i)?.let { s -> s.fill?.let { drawPath(s.path, it, s.alpha) } } }
    if (all.size != SHAPES) return draw(all.indices)
    val each = PRINTED / ROWS.size; val now = (t / each).toInt().coerceIn(0, ROWS.lastIndex); var x = 54f; var y = 79f
    ROWS.forEachIndexed { i, r ->
        val f = part(t, i * each, each); val wide = (r.right - r.left) * f; val from = if (i % 2 == 0) r.left else r.right - wide
        if (f > 0) clipRect(from, r.y - 3, from + wide, r.y + 3) { draw(r.shapes) }
        if (i == now) { x = if (i % 2 == 0) r.left + wide else r.right - wide; y = r.y - 2 }
    }
    val open = part(t, PRINTED + 0.06f, 0.26f)
    if (open > 0) EYES.forEach { (e, middle) -> scale(springy(open).coerceAtLeast(0f), Offset(middle, 45f)) { draw(e) } }
    val home = soft(part(t, PRINTED, 0.2f)) // the nozzle becomes the beak; its tip belongs at 54, 72
    translate((x - 54) * (1 - home), (y - 72) * (1 - home)) { draw(BEAK) }
    val drop = part(t, PRINTED + 0.24f, 0.16f)
    if (drop > 0) clipRect(38f, 70f, 60f, 70 + 10 * drop) { draw(DROP) }
}
