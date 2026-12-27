package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.Part
import app.printdeck.Snapshot

/** Picks one object of the running print to leave out. Numbers tie the map to the list, since copies share a name. */
@Composable
fun SkipObjects(n: Snapshot, close: () -> Unit, skip: (Part) -> Unit) {
    var chosen by remember { mutableStateOf<String?>(null) }
    // Looked up afresh on every reading, so an object already skipped elsewhere can't stay chosen.
    val left = n.parts.filter { it.name !in n.skipped }
    val pick = left.find { it.name == chosen }
    val why = n.noSkipping
    AlertDialog(close, title = { Text("Skip objects") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Text(why ?: "Tap the object that has gone wrong. The rest keeps printing. A skipped object can't be brought back.", style = MaterialTheme.typography.bodyLarge)
            if (n.parts.size > 1) {
                if (n.parts.any { it.outline.isNotEmpty() }) {
                    PlateMap(n, pick) { if (why == null) chosen = it.name }
                    Quiet("Front of the printer", Modifier.align(Alignment.CenterHorizontally))
                }
                n.parts.forEachIndexed { i, p ->
                    val gone = p.name in n.skipped
                    Row(Modifier.fillMaxWidth().clip(corner(0.5f)).background(if (p == pick) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable(!gone && why == null) { chosen = p.name }.heightIn(min = 48.dp).padding(14.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        val ink = if (p == pick) MaterialTheme.colorScheme.onErrorContainer else if (gone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        Text("${i + 1}", color = ink, style = MaterialTheme.typography.titleMedium)
                        Text(p.label, Modifier.weight(1f), ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (gone) Text("Skipped", color = ink, style = MaterialTheme.typography.labelMedium)
                        else if (p.name == n.printingPart) Text("Printing now", color = ink, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }, confirmButton = {
        if (why == null) Button({ pick?.let(skip); close() }, enabled = pick != null, shape = buttonCorner(), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) {
            Text(if (pick == null) "Skip" else "Skip number ${n.parts.indexOf(pick) + 1}")
        }
    }, dismissButton = { TextButton(close) { Text("Back") } })
}

/** The objects seen from above, front of the plate at the bottom, zoomed in to fit. */
@Composable
private fun PlateMap(n: Snapshot, pick: Part?, tap: (Part) -> Unit) {
    val all = n.parts.flatMap { it.outline }
    val x0 = all.minOf { it.first }; val x1 = all.maxOf { it.first }; val y0 = all.minOf { it.second }; val y1 = all.maxOf { it.second }
    val left by rememberUpdatedState(n.parts.filter { it.name !in n.skipped })
    val onTap by rememberUpdatedState(tap)
    val ink = MaterialTheme.colorScheme; val text = rememberTextMeasurer(); val style = MaterialTheme.typography.titleMedium
    fun scale(w: Float, h: Float, edge: Float) = minOf((w - 2 * edge) / maxOf(x1 - x0, 1.0), (h - 2 * edge) / maxOf(y1 - y0, 1.0)).toFloat()
    Canvas(Modifier.fillMaxWidth().aspectRatio(((x1 - x0 + 10) / (y1 - y0 + 10)).toFloat().coerceIn(1f, 2.2f)).clip(corner(0.5f)).background(ink.surfaceContainerHighest)
        .semantics { contentDescription = "Map of the objects on the plate. The same objects are listed below." }
        .pointerInput(x0, x1, y0, y1) {
            detectTapGestures { t ->
                val k = scale(size.width.toFloat(), size.height.toFloat(), 14.dp.toPx())
                Part.at(left, (x0 + x1) / 2 + (t.x - size.width / 2f) / k, (y0 + y1) / 2 - (t.y - size.height / 2f) / k, (24.dp.toPx() / k).toDouble())?.let(onTap)
            }
        }) {
        val k = scale(size.width, size.height, 14.dp.toPx())
        fun at(p: Pair<Double, Double>) = Offset(size.width / 2 + ((p.first - (x0 + x1) / 2) * k).toFloat(), size.height / 2 - ((p.second - (y0 + y1) / 2) * k).toFloat())
        n.parts.forEachIndexed { i, p ->
            if (p.outline.isEmpty()) return@forEachIndexed
            val gone = p.name in n.skipped
            val path = Path().apply { p.outline.forEachIndexed { j, q -> at(q).let { if (j == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }; close() }
            if (!gone) drawPath(path, if (p == pick) ink.error else ink.primary)
            drawPath(path, if (gone) ink.outline else ink.surfaceContainerHighest, style = Stroke(1.5.dp.toPx()))
            val b = path.getBounds(); val t = text.measure("${i + 1}", style)
            val c = b.center - Offset(t.size.width / 2f, t.size.height / 2f)
            // A number too big for its object still has to be readable, so it gets a patch of its own.
            val tight = t.size.width > b.width * 0.8f || t.size.height > b.height * 0.9f
            if (tight) drawRoundRect(ink.surfaceContainerHighest, c - Offset(3.dp.toPx(), 0f), Size(t.size.width + 6.dp.toPx(), t.size.height.toFloat()), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            drawText(t, if (gone) ink.onSurfaceVariant else if (tight) ink.onSurface else if (p == pick) ink.onError else ink.onPrimary, c)
        }
    }
}
