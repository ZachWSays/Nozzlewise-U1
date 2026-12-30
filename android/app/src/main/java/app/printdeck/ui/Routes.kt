package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.Filaments
import app.printdeck.Fitted
import app.printdeck.Labels
import app.printdeck.Meta
import app.printdeck.Need
import app.printdeck.PrintWatcher
import app.printdeck.Route
import app.printdeck.Slot

/** The top of the start window when there is a list below it: the picture small, beside the name. */
@Composable
internal fun Titled(name: String, thumb: Thumb?, meta: Meta?) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    thumb?.let { GrowingPrint(it, 1f, Modifier.size(72.dp)) }
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val words = listOfNotNull(meta?.estimated?.takeIf { it > 0 }?.let { PrintWatcher.duration(it) }, meta?.filamentG?.takeIf { it > 0 }?.let { "${Math.round(it)} g" }).joinToString(", ")
        if (words.isNotEmpty()) Text(words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Every filament of the file with the nozzle it goes to, and what there is to know about that. [to] is what is chosen, [sliced] how the file came. */
@Composable
internal fun RoutePanel(needs: List<Need>, to: Map<Int, Int?>, sliced: Map<Int, Int?>, slots: List<Slot>, fitted: Map<Int, Fitted>, notes: List<Route.Note>, printer: String, choose: (Int, Int) -> Unit, back: () -> Unit) {
    val ink = MaterialTheme.colorScheme; val changed = needs.any { to[it.n] != sliced[it.n] }
    Column(Modifier.fillMaxWidth().clip(corner(0.8f)).background(ink.surfaceContainerLow).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Column {
            Text("Which nozzle prints what", style = MaterialTheme.typography.titleSmall, color = ink.onSurface)
            Text("Loaded in $printer now", style = MaterialTheme.typography.bodyMedium, color = ink.onSurfaceVariant)
        }
        // The size is only worth its room when the nozzles aren't all alike.
        val sizes = fitted.values.map { it.size }.filter { it > 0 }.distinct().size > 1
        // Side by side, unless the letters are so large that neither would fit.
        val tall = LocalDensity.current.fontScale > 1.25f
        for (f in needs) {
            val bad = notes.any { it.how != Route.How.Say && f.n in it.at }; val at = to[f.n]
            val file = @Composable { m: Modifier -> Row(m, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Blob(f.colour); Two(f.type.ifEmpty { "Filament ${f.n + 1}" }, listOfNotNull(f.grams?.let { if (it < 1) "Under 1 g" else "${Math.round(it)} g" }).joinToString(), Modifier.weight(1f, false)) } }
            val pick = @Composable { m: Modifier -> Pick(f, at, slots, fitted, sizes, bad, at != sliced[f.n], m) { choose(f.n, it) } }
            if (tall) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { file(Modifier.fillMaxWidth()); pick(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { file(Modifier.width(86.dp)); pick(Modifier.weight(1f)) }
        }
        if (changed) TextButton(back) { Text("Back to how it was sliced") }
    }
    if (changed) Text("Only for this print. The picture keeps the colors it was sliced in.", style = MaterialTheme.typography.bodyMedium, color = ink.onSurfaceVariant)
    notes.forEach { RouteNote(it) }
}

@Composable
private fun Pick(f: Need, at: Int?, slots: List<Slot>, fitted: Map<Int, Fitted>, sizes: Boolean, bad: Boolean, changed: Boolean, modifier: Modifier, choose: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }; val ink = MaterialTheme.colorScheme; val mark = if (bad) ink.error else if (changed) ink.primary else null
    fun words(i: Int) = slots[i].let { s -> if (!s.present) "Empty" else (s.type.ifEmpty { "Unknown" }) + (fitted[i]?.size?.takeIf { sizes && it > 0 }?.let { ", ${Labels.num(it)} mm" } ?: "") }
    fun colour(i: Int) = slots[i].takeIf { it.present }?.color
    Box(modifier) {
        val slot = at?.let(slots::getOrNull); val shape = corner(0.5f)
        Row(Modifier.fillMaxWidth().clip(shape).border(if (mark != null) 2.dp else 1.dp, mark ?: ink.outlineVariant, shape).clickable(onClickLabel = "Choose the nozzle for filament ${f.n + 1}", role = Role.DropdownList) { open = true }.heightIn(min = 52.dp).padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Blob(if (slot != null) colour(at) else null)
            Two(if (slot != null) "Nozzle ${at + 1}" else "Choose", if (slot != null) words(at) else "a nozzle", Modifier.weight(1f), mark)
            Icon(Icons.Outlined.ArrowDropDown, null, tint = ink.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
            slots.indices.forEach { i ->
                DropdownMenuItem({ Two("Nozzle ${i + 1}", words(i)) }, { open = false; choose(i) }, enabled = slots[i].present, leadingIcon = { Blob(colour(i)) }, trailingIcon = if (i == at) ({ Icon(Icons.Outlined.Check, "Chosen") }) else null)
            }
        }
    }
}

@Composable
private fun Two(a: String, b: String, modifier: Modifier = Modifier, tint: Color? = null) = Column(modifier) {
    Text(a, style = MaterialTheme.typography.titleSmall, color = tint ?: Color.Unspecified, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (b.isNotEmpty()) Text(b, style = MaterialTheme.typography.bodyMedium, color = tint ?: Color.Unspecified, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A color, or an empty ring where it isn't known. */
@Composable
private fun Blob(c: Int?) = Box(Modifier.size(22.dp).then(if (c != null) Modifier.background(rgb(c), CircleShape) else Modifier).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape).semantics { contentDescription = c?.let(Filaments::colourName) ?: "Color not known" })

@Composable
internal fun RouteNote(n: Route.Note) {
    val ink = MaterialTheme.colorScheme; val red = n.how != Route.How.Say; val on = if (red) ink.onErrorContainer else ink.onSecondaryContainer
    Column(Modifier.fillMaxWidth().clip(corner(0.6f)).background(if (red) ink.errorContainer else ink.secondaryContainer).padding(14.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        Text(n.title, style = MaterialTheme.typography.titleSmall, color = on)
        if (n.text.isNotEmpty()) Text(n.text, style = MaterialTheme.typography.bodyMedium, color = on)
    }
}
