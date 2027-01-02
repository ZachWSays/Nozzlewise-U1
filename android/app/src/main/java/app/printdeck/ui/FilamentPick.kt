package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.printdeck.Brands
import app.printdeck.Reel
import app.printdeck.Slicer
import app.printdeck.presets
import app.printdeck.slicer

/** The filaments by brand. One brand is open at a time, at first the one of the filament in use. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilamentSheet(title: String, now: String, brands: List<Brands.Brand>, close: () -> Unit, pick: (String) -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) { OnBox { FilamentPick(title, now, brands, close = close, pick = pick) } }

/** Whose filaments are being chosen from: the presets [printer], and the nozzle they are for. With this, filaments can be added, tuned, renamed and taken away in the list. */
class Owner(val printer: String, val nozzle: Int?)
val LocalOwner = compositionLocalOf<Owner?> { null }

@Composable
fun FilamentPick(title: String?, now: String, brands: List<Brands.Brand>, /** The printer's own short list, shown last. */ plain: List<Reel> = emptyList(), plainNow: Reel? = null, pickPlain: (Reel) -> Unit = {}, close: () -> Unit = {}, pick: (String) -> Unit): Unit = Column {
    val owner = LocalOwner.current; val store = LocalContext.current.presets; val slicer = LocalContext.current.slicer; var adding by remember { mutableStateOf(false) }; var fresh by remember { mutableStateOf<String?>(null) }
    val own = remember(brands) { brands.find { it.name == Brands.CUSTOM }?.kinds?.flatMap { it.filaments }.orEmpty().toSet() }; val added = remember(brands, owner) { owner?.let { store.added(it.printer) }.orEmpty() }
    fun tune(f: String) { owner?.let { slicer.wish.value = Slicer.Wish(it.printer, f, it.nozzle) } }
    val menu: (@Composable (String) -> Unit)? = owner?.let { o -> { f -> if (f in own) OwnMenu(o, f, f in added, { close(); tune(f) }) } }
    fresh?.let { f -> AlertDialog({ fresh = null; pick(f) }, { Button({ fresh = null; pick(f); tune(f) }, shape = buttonCorner()) { Text("Proceed") } }, dismissButton = { TextButton({ fresh = null; pick(f) }) { Text("Skip") } }, title = { Text("Tune this filament now?") },
        text = { Text("Small test prints find the best temperature, flow and more for \"$f\". Each result is saved in it. You can also do this later, with Tune beside its name.") }) }
    if (adding && owner != null) { AddFilament(owner, now, brands, { adding = false }) { adding = false; fresh = it }; return@Column }
    var find by remember { mutableStateOf("") }; var open by remember { mutableStateOf(brands.find { it.has(now) }?.name ?: PLAIN.takeIf { plainNow != null }) }
    val first = remember { open }; Opened(open != null && open != first) { open = null }; Opened(find.isNotEmpty()) { find = "" }
    if (title != null) Text(title, Modifier.padding(24.dp, 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(24.dp, 4.dp), placeholder = { Text("Search filaments") }, singleLine = true, shape = buttonCorner())
    if (owner != null) Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(corner(0.5f)).clickable(role = Role.Button) { adding = true }.heightIn(min = 56.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary); Text("Add filament", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium) }
    val hits = remember(brands, find) { if (find.isBlank()) null else Brands.search(brands, find) }
    val plainHits = remember(plain, find) { find.lowercase().split(' ').filter { it.isNotEmpty() }.let { w -> plain.filter { r -> w.all { it in r.name.lowercase() } } } }
    if (hits?.isEmpty() == true && plainHits.isEmpty()) Quiet("No filament fits that.", Modifier.padding(24.dp, 8.dp))
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp)) {
        if (hits != null) { items(hits) { One(it, it == now, menu) { pick(it) } }; items(plainHits) { One(it.name, it == plainNow) { pickPlain(it) } } }
        else brands.forEach { b ->
            val on = open == b.name
            item(b.name) { Head(b.name, b.count, on) { open = if (on) null else b.name } }
            if (on) b.kinds.forEach { k ->
                if (b.kinds.size > 1 && b.name != Brands.CUSTOM) item("${b.name}/${k.name}") { Text(k.name, Modifier.padding(24.dp, 12.dp, 24.dp, 4.dp).semantics { heading() }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
                items(k.filaments, { "${b.name}/$it" }) { One(it, it == now, menu.takeIf { b.name == Brands.CUSTOM }) { pick(it) } }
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
private fun One(name: String, on: Boolean, menu: (@Composable (String) -> Unit)? = null, pick: () -> Unit) = Row(Modifier.fillMaxWidth().clip(corner(0.5f)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).clickable(role = Role.Button, onClick = pick).semantics { selected = on }.heightIn(min = 48.dp).padding(24.dp, if (menu == null) 8.dp else 0.dp, if (menu == null) 24.dp else 4.dp, if (menu == null) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge); menu?.invoke(name)
}

/** What can be done with a filament of the person's own. One out of an Orca export can be tuned, which makes a copy; its name belongs to Orca. */
@Composable
private fun OwnMenu(o: Owner, f: String, added: Boolean, tune: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    val store = LocalContext.current.presets; val slicer = LocalContext.current.slicer; var open by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var going by remember { mutableStateOf(false) }
    TextButton(tune) { Text("Tune") }
    if (added) Box { IconButton({ open = true }) { Icon(Icons.Outlined.MoreVert, "Rename or delete $f") }
        DropdownMenu(open, { open = false }) { DropdownMenuItem({ Text("Rename") }, { open = false; naming = true }); DropdownMenuItem({ Text("Delete") }, { open = false; going = true }) } }
    if (naming) { var name by remember { mutableStateOf(f) }; val why = if (name.trim().equals(f, true)) null else store.taken(o.printer, name)
        AlertDialog({ naming = false }, { Button({ store.rename(o.printer, f, name)?.let { slicer.renamed(o.printer, f, it) }; naming = false }, enabled = why == null && name.trim() != f, shape = buttonCorner()) { Text("Rename") } }, dismissButton = { TextButton({ naming = false }) { Text("Back") } }, title = { Text("Rename filament") },
            text = { Column { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, isError = why != null); why?.takeIf { name.isNotBlank() }?.let { Quiet(it) } } }) }
    if (going) Confirm("Delete \"$f\"?", "Its settings and everything you tuned for it are gone for good.", "Delete", true, { going = false }) { store.forget(o.printer, f); slicer.renamed(o.printer, f, null) }
}

/** A name, and the filament it starts out like. */
@Composable
private fun AddFilament(o: Owner, now: String, brands: List<Brands.Brand>, back: () -> Unit, done: (String) -> Unit): Unit = Column(Modifier.padding(bottom = 20.dp)) {
    val store = LocalContext.current.presets; var name by remember { mutableStateOf("") }; var chosen by remember { mutableStateOf<String?>(null) }; var choosing by remember { mutableStateOf(false) }
    val all = remember(brands) { brands.flatMap { b -> b.kinds.flatMap { it.filaments } } }; val base = chosen ?: remember(name, all) { Brands.closest(name, all) }
    Opened(true) { if (choosing) choosing = false else back() }
    Row(Modifier.fillMaxWidth().padding(8.dp, 0.dp, 24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ if (choosing) choosing = false else back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }; Text(if (choosing) "Closest to" else "Add filament", style = MaterialTheme.typography.titleLarge)
    }
    if (choosing) { CompositionLocalProvider(LocalOwner provides null) { FilamentPick(null, base ?: now, brands) { chosen = it; choosing = false } }; return@Column }
    Column(Modifier.padding(24.dp, 4.dp), Arrangement.spacedBy(12.dp)) {
        val why = store.taken(o.printer, name)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text("Such as Elegoo Rapid PETG Black") }, singleLine = true, isError = why != null && name.isNotBlank())
        if (why != null && name.isNotBlank()) Text(why, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().clip(corner(0.5f)).clickable(role = Role.Button) { choosing = true }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Quiet("Closest to"); Text(base ?: "Choose a filament") }; Icon(Icons.Outlined.ArrowDropDown, null) }
        Quiet("It starts with the settings of that one, which are safe to print with. Yours is kept under Custom, and the other stays as it is.")
        Primary("Save", Modifier.fillMaxWidth(), why == null && base != null) { base?.let { b -> store.add(o.printer, name, b)?.let(done) } }
    }
}
