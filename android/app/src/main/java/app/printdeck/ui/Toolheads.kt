package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.Heater
import app.printdeck.Roll
import app.printdeck.Slot
import app.printdeck.Tint
import app.printdeck.tool

/** The toolheads side by side, as they hang in the printer: filament on top, nozzle below. Two in a row where large text needs the room. */
@Composable
fun Toolheads(tools: List<Heater>, slots: List<Slot>?, active: String?, rolls: Map<Int, Roll> = emptyMap(), /** The presets chosen for them, by nozzle. */ names: Map<Int, String> = emptyMap(), set: (Heater) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val gap = 8.dp; val fits = (maxWidth - gap * (tools.size - 1)) / tools.size / LocalDensity.current.fontScale >= 72.dp
    fun left(h: Heater) = slots?.getOrNull(h.tool ?: -1)?.takeIf { it.present }?.let { rolls[it.spool]?.grams }
    val weighed = tools.any { left(it) != null }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tools.chunked(if (fits) tools.size else 2).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap)) {
            row.forEach { h -> Toolhead(h, slots?.getOrNull(h.tool ?: -1), slots != null, h.name == active, if (weighed) left(h).orEmpty() else null, names[h.tool ?: -1], names.isNotEmpty(), Modifier.weight(1f)) { set(h) } }
            if (!fits && row.size == 1) Spacer(Modifier.weight(1f))
        } }
    }
}

@Composable
private fun Toolhead(h: Heater, slot: Slot?, known: Boolean, active: Boolean, /** What Spoolman says is left. Empty keeps the room, as the others have it. */ left: String?, name: String?, /** Room for a name, as another one has one. */ tall: Boolean, m: Modifier, set: () -> Unit) {
    val c = MaterialTheme.colorScheme; val on = h.target > 0
    val ink = if (active) c.onSecondaryContainer else c.onSurface; val faint = if (active) ink else c.onSurfaceVariant
    val metal = c.outline; val spool = slot?.takeIf { it.present }?.color?.let(::rgb)
    Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
        // The filament going in, or an open hole where there is none.
        Canvas(Modifier.size(24.dp, 13.dp)) {
            val x = size.width / 2; val w = 6.dp.toPx(); val lip = 4.dp.toPx()
            if (spool != null) { drawRect(metal, Offset(x - w / 2 - 1.dp.toPx(), 0f), Size(w + 2.dp.toPx(), size.height)); drawRect(spool, Offset(x - w / 2, 0f), Size(w, size.height)) }
            drawRect(metal, Offset(0f, size.height - lip), Size(size.width, lip))
        }
        Column(Modifier.fillMaxWidth().clip(corner(0.7f)).box(0.7f, if (active) c.secondaryContainer else c.surfaceContainer).clickable(onClickLabel = if (known) "Set ${h.label} filament and temperature" else "Set ${h.label} temperature", onClick = set).padding(4.dp, 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val empty = slot != null && !slot.present
            Box(Modifier.size(38.dp).background(spool ?: Color.Transparent, CircleShape).border(1.5.dp, if (spool != null) faint else metal, CircleShape), Alignment.Center) {
                if (empty) Canvas(Modifier.size(38.dp)) { val r = size.width / 2; val d = r * 0.7071f; val s = 1.5.dp.toPx()
                    drawLine(metal, Offset(r + d, r - d), Offset(r + d * 0.42f, r - d * 0.42f), s); drawLine(metal, Offset(r - d * 0.42f, r + d * 0.42f), Offset(r - d, r + d), s) }
                Text("${(h.tool ?: 0) + 1}", Modifier.semantics { contentDescription = h.label }, color = slot?.takeIf { it.present }?.color?.let { if (Tint.isLight(it)) Color.Black else Color.White } ?: if (empty) faint else ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            if (known) Text(if (slot == null) "Not set" else if (empty) "Empty" else name ?: slot.type.ifEmpty { "Not set" }, textAlign = TextAlign.Center, color = if (empty) faint else ink, style = MaterialTheme.typography.labelMedium, minLines = if (tall) 2 else 1, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
            left?.let { Text(it, if (it.isEmpty()) Modifier else Modifier.semantics { contentDescription = "$it left" }, color = faint, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false) }
            Text("${Math.round(h.temp)}°", color = ink, style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false)
            Text(if (on) "to ${Math.round(h.target)}°" else "Off", style = MaterialTheme.typography.bodySmall, color = if (on && !active) c.primary else faint, maxLines = 1, softWrap = false)
        }
        // The nozzle, in the accent colour while it heats.
        val tip = if (on) c.primary else metal
        Canvas(Modifier.size(22.dp, 15.dp)) {
            val w = size.width; val x = w / 2; val a = 6.dp.toPx(); val t = 1.5.dp.toPx()
            drawRect(tip, Offset(0f, 0f), Size(w, a))
            drawPath(Path().apply { moveTo(w * 0.2f, a + 1.dp.toPx()); lineTo(w * 0.8f, a + 1.dp.toPx()); lineTo(x + t, size.height); lineTo(x - t, size.height); close() }, tip)
        }
    }
}
