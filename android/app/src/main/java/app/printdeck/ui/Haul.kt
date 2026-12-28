package app.printdeck.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.printdeck.Offer
import app.printdeck.SliceState
import app.printdeck.haul
import app.printdeck.slicer

/** Says that downloads are waiting. */
@Composable
fun HaulBar(n: Int, modifier: Modifier = Modifier, open: () -> Unit) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Text(if (n == 1) "1 model ready" else "$n models ready", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Primary("Choose") { open() }
}

/** The download list, to put on a plate. [placed] is called once some are on their way there. */
@Composable
fun HaulDialog(close: () -> Unit, placed: () -> Unit) {
    val ctx = LocalContext.current; val parts by ctx.haul.parts.collectAsStateWithLifecycle()
    val state by ctx.slicer.state.collectAsStateWithLifecycle(); val model by ctx.slicer.model.collectAsStateWithLifecycle(); val opening by ctx.slicer.opening.collectAsStateWithLifecycle()
    LaunchedEffect(parts.isEmpty()) { if (parts.isEmpty()) close() }
    // What was tapped by itself is wanted; of a ZIP with many models, often only a few are.
    TickDialog("Your downloads", parts.map { p -> Line(p.id, p.name, p.about, p.note, p.of == 1, p.fileName.takeIf { p.of > 1 }) }, state is SliceState.Working, model != null, !opening, close, { ids -> ctx.haul.remove(ids) }) { ids, with ->
        ctx.slicer.put(ctx.haul.parts.value.filter { it.id in ids }, with); placed()
    }
}

/** Which of the models in a file to print. Also shown for a single one when there is something to know about it. */
@Composable
fun OffersDialog(offers: List<Offer>, working: Boolean, filled: Boolean, beside: Boolean, choose: (List<Offer>, Boolean) -> Unit, none: () -> Unit) {
    val one = offers.singleOrNull()
    if (one != null) AlertDialog(none, { TextButton({ choose(offers, beside) }) { Text("Open it") } }, dismissButton = { TextButton(none) { Text("Cancel") } }, title = { Text(one.name.substringBeforeLast('.')) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { if (working) Text(STOPS); one.note?.let { Text(it) } }
    }) else TickDialog("Which models?", offers.mapIndexed { i, o -> Line("$i", o.name, o.about, o.note, false, null) }, working, filled, true, none, null) { ids, with -> choose(offers.filterIndexed { i, _ -> "$i" in ids }, with) }
}

private const val STOPS = "A slice is running. Opening another model stops it."
/** [from] is the file it came in, when that had others too. */
private class Line(val id: String, val name: String, val about: String, val note: String?, val ticked: Boolean, val from: String?)

/** Models to tick. [filled] says there is something on the plate. */
@Composable
private fun TickDialog(title: String, rows: List<Line>, working: Boolean, filled: Boolean, enabled: Boolean, close: () -> Unit, remove: ((Set<String>) -> Unit)?, put: (Set<String>, Boolean) -> Unit) {
    // By what the owner changed, so one that arrives meanwhile starts as it should.
    var changed by remember { mutableStateOf(emptyMap<String, Boolean>()) }
    val on = rows.filter { changed[it.id] ?: it.ticked }.map { it.id }.toSet(); val all = on.size == rows.size; val ok = enabled && on.isNotEmpty()
    // Said once, when it goes for all of them.
    val same = rows.mapNotNull { it.note }.distinct().singleOrNull()?.takeIf { rows.all { r -> r.note == it } }
    AlertDialog(close, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (working) Text(STOPS)
            same?.let { Text(it) }
            Tick("Select all", null, all) { changed = rows.associate { it.id to !all } }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f, false)) { items(rows.size, { rows[it].id }) { i -> val r = rows[i]
                Tick(r.name, listOfNotNull(r.from?.let { "From $it" }, r.about.ifEmpty { null }, r.note?.takeIf { same == null }).joinToString(". ").ifEmpty { null }, r.id in on) { changed = changed + (r.id to (r.id !in on)) }
            } }
        }
    }, confirmButton = {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            if (!filled) Primary("Put on the plate", Modifier.fillMaxWidth(), ok) { put(on, false) }
            else { Primary("Add to plate", Modifier.fillMaxWidth(), ok) { put(on, true) }; Secondary("Start a new plate", Modifier.fillMaxWidth(), ok) { put(on, false) } }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                if (remove != null) TextButton({ remove(on) }, enabled = ok) { Text("Remove from list") } else Spacer(Modifier)
                TextButton(close) { Text("Close") }
            }
        }
    })
}

@Composable
internal fun Tick(name: String, about: String?, on: Boolean, can: Boolean = true, change: () -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, can, role = Role.Checkbox) { change() }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Checkbox(on, null, enabled = can)
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        about?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
