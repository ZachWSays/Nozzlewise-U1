package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.printdeck.Brands
import app.printdeck.Reel

/** The filaments by brand. One brand is open at a time, at first the one of the filament in use. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilamentSheet(title: String, now: String, brands: List<Brands.Brand>, close: () -> Unit, pick: (String) -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) { OnBox { FilamentPick(title, now, brands, pick = pick) } }

@Composable
fun FilamentPick(title: String?, now: String, brands: List<Brands.Brand>, /** The printer's own short list, shown last. */ plain: List<Reel> = emptyList(), plainNow: Reel? = null, pickPlain: (Reel) -> Unit = {}, pick: (String) -> Unit) = Column {
    var find by remember { mutableStateOf("") }; var open by remember { mutableStateOf(brands.find { it.has(now) }?.name ?: PLAIN.takeIf { plainNow != null }) }
    val first = remember { open }; Opened(open != null && open != first) { open = null }; Opened(find.isNotEmpty()) { find = "" }
    if (title != null) Text(title, Modifier.padding(24.dp, 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(24.dp, 4.dp), placeholder = { Text("Search filaments") }, singleLine = true, shape = buttonCorner())
    val hits = remember(brands, find) { if (find.isBlank()) null else Brands.search(brands, find) }
    val plainHits = remember(plain, find) { find.lowercase().split(' ').filter { it.isNotEmpty() }.let { w -> plain.filter { r -> w.all { it in r.name.lowercase() } } } }
    if (hits?.isEmpty() == true && plainHits.isEmpty()) Quiet("No filament fits that.", Modifier.padding(24.dp, 8.dp))
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp)) {
        if (hits != null) { items(hits) { One(it, it == now) { pick(it) } }; items(plainHits) { One(it.name, it == plainNow) { pickPlain(it) } } }
        else brands.forEach { b ->
            val on = open == b.name
            item(b.name) { Head(b.name, b.count, on) { open = if (on) null else b.name } }
            if (on) b.kinds.forEach { k ->
                if (b.kinds.size > 1 && b.name != Brands.CUSTOM) item("${b.name}/${k.name}") { Text(k.name, Modifier.padding(24.dp, 12.dp, 24.dp, 4.dp).semantics { heading() }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
                items(k.filaments, { "${b.name}/$it" }) { One(it, it == now) { pick(it) } }
            }
        }
        if (hits == null && plain.isNotEmpty()) {
            val on = open == PLAIN; item(PLAIN) { Head(PLAIN, plain.size, on) { open = if (on) null else PLAIN } }
            if (on) items(plain, { "$PLAIN/${it.name}" }) { One(it.name, it == plainNow) { pickPlain(it) } }
        }
    }
}

private const val PLAIN = "Other"

@Composable
private fun Head(name: String, count: Int, on: Boolean, tap: () -> Unit) = Row(Modifier.fillMaxWidth().clip(corner(0.5f)).clickable(role = Role.Button, onClick = tap).semantics { stateDescription = if (on) "Open" else "Closed" }.heightIn(min = 56.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Quiet("$count"); Icon(if (on) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
}

@Composable
private fun One(name: String, on: Boolean, pick: () -> Unit) = Row(Modifier.fillMaxWidth().clip(corner(0.5f)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).clickable(role = Role.Button, onClick = pick).semantics { selected = on }.heightIn(min = 48.dp).padding(24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
}
