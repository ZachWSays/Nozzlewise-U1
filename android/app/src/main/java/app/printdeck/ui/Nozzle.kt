package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.printdeck.BuildConfig
import app.printdeck.Filaments
import app.printdeck.Fitted
import app.printdeck.Heater
import app.printdeck.Inside
import app.printdeck.PrinterState
import app.printdeck.Reel
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import app.printdeck.Roll
import app.printdeck.Slot
import app.printdeck.Tint
import androidx.compose.runtime.collectAsState
import app.printdeck.Feeder
import app.printdeck.repo
import app.printdeck.presets
import app.printdeck.Brands
import app.printdeck.FilamentCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.printdeck.tool
import kotlinx.coroutines.launch

private class Shelf(val brands: List<Brands.Brand>, val materials: Map<String, String>, val printer: String)

private enum class Page(val title: String) { All(""), Spool("Spool"), Filament("Filament"), Colour("Color"), Heat("Temperature"), Tip("Nozzle") }

/** What opens from a toolhead: the filament the printer has on record for it, its color, and the nozzle's temperature. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NozzleSheet(s: PrinterState, h: Heater, tip: Boolean = false, close: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) { NozzleMenu(s, h, tip, close) }

@Composable
fun NozzleMenu(s: PrinterState, first: Heater, tip: Boolean = false, close: () -> Unit) = OnBox { // [tip]: open at the nozzle itself
    val repo = LocalContext.current.repo; val scope = rememberCoroutineScope()
    val h = s.snap?.heaters?.find { it.name == first.name } ?: first
    val n = h.tool ?: 0; val slot = s.snap?.spools?.slots?.getOrNull(n)
    var page by remember { mutableStateOf(if (tip) Page.Tip else Page.All) }
    var saving by remember { mutableStateOf(false) }; var trouble by remember { mutableStateOf<String?>(null) }
    val store = LocalContext.current.presets; val names by store.named.collectAsState(); val named = store.nameOf(s.printer.id, n, slot, names)
    val bundles by store.bundles.collectAsState(); val size = s.snap?.nozzles?.get(n)?.size
    val shelf by produceState<Shelf?>(null, bundles, size, s.isU1) { value = if (!s.isU1) null else withContext(Dispatchers.Default) { store.forU1(s.printer.id, size)?.let { b -> val m = store.materials(b.name); Shelf(Brands.of(b.filamentNames, m, b.custom), m, b.name) } } }
    /** [name] is the preset that was chosen, if it was one. With a new color the preset stays. */
    fun save(reel: Reel?, colour: Int?, name: String? = if (reel == null) named else null) {
        page = Page.All; saving = true; trouble = null
        // Done to the end, also when the Slice tab takes over to tune it.
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { try { trouble = withContext(kotlinx.coroutines.NonCancellable) { repo.setSpool(s.printer.id, n, reel, colour, name) } } finally { saving = false } }
    }
    fun save(roll: Roll?) {
        page = Page.All; saving = true; trouble = null
        scope.launch { try { trouble = repo.setRoll(s.printer.id, n, roll) } finally { saving = false } }
    }
    Opened(page != Page.All) { page = Page.All }
    // The list of spools scrolls by itself, as it can be a long one.
    Column(Modifier.fillMaxWidth().then(if (page == Page.Spool || page == Page.Filament && shelf != null) Modifier.fillMaxHeight(0.9f).imePadding() else Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp))) {
        if (page == Page.All) Text(h.label, Modifier.padding(24.dp, 0.dp, 24.dp, 8.dp), style = MaterialTheme.typography.titleLarge)
        else Row(Modifier.fillMaxWidth().padding(8.dp, 0.dp, 24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ page = Page.All }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text(if (page == Page.Tip) h.label else "${h.label} ${page.title.lowercase()}", style = MaterialTheme.typography.titleLarge)
        }
        when (page) {
            Page.All -> {
                // The printer resets its flow tuning for a nozzle when its filament is changed, so not in the middle of a print.
                val locked = when { slot == null -> "The printer hasn't said what is loaded here."; !slot.present -> "Nothing is loaded here."; slot.spool > 0 && s.spoolman && !s.snap.busy -> "Filament and color come from Spoolman. To set them by hand, take the spool off first."; slot.tagged -> "Read from the spool's own tag, so it can't be changed here."; s.snap.busy -> "Filament and color can be changed after the print."; else -> null }
                val known = slot?.present == true && slot.type.isNotEmpty()
                if (s.spoolman) {
                    val roll = slot?.takeIf { it.present && it.spool > 0 }?.let { s.rolls[it.spool] ?: Roll(it.spool) }
                    Line("Spool", roll?.let { listOfNotNull(it.title, it.grams?.let { g -> "$g left" }).joinToString(", ") } ?: "Choose from Spoolman", slot?.present == true && s.snap?.busy == false && !saving) { page = Page.Spool }
                    HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                }
                Line("Filament", if (slot?.present == false) "Empty" else if (known) named ?: slot!!.title else "Not set", locked == null && !saving) { page = Page.Filament }
                HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                Line("Color", slot?.color?.takeIf { known }?.let(Filaments::colourName) ?: if (known) "Not set" else "", locked == null && known && !saving, slot?.color?.takeIf { known }) { page = Page.Colour }
                HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                Line("Temperature", "${Math.round(h.temp)}°, " + if (h.target > 0) "set to ${Math.round(h.target)}°" else "off", true) { page = Page.Heat }
                if (s.isU1) {
                    HorizontalDivider(Modifier.padding(horizontal = 24.dp))
                    val f = s.snap?.nozzles?.get(n)
                    Line("Nozzle", listOfNotNull((f?.size?.takeIf { it > 0 } ?: s.printer.sizes[n])?.let { "${Inside.trim(it)} mm" }, if (n in s.printer.highFlow) "high flow" else "standard flow", if (n in s.printer.hardened) "hardened" else null).joinToString(", "), true) { page = Page.Tip }
                }
                if (s.isU1 && Feeder.MACRO in s.macros) { HorizontalDivider(Modifier.padding(horizontal = 24.dp)); Feeding(s, n, slot) }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp, 12.dp).semantics { contentDescription = "Saving on the printer" })
                trouble?.let { Text(it, Modifier.padding(24.dp, 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                locked?.let { Quiet(it, Modifier.padding(24.dp, 8.dp)) }
            }
            Page.Spool -> SpoolList(s, n, slot, ::save)
            Page.Filament -> shelf?.let { l ->
                CompositionLocalProvider(LocalOwner provides Owner(l.printer, n)) { FilamentPick(null, named.orEmpty(), l.brands, Filaments.all, slot?.takeIf { named == null && it.type.isNotEmpty() }?.let { x -> Filaments.all.find { it.type == x.type && it.kind == x.kind } }, { save(it, null) }, close) { f -> save(Filaments.reel(f, (l.materials[f] ?: store.materials(l.printer)[f]).orEmpty().ifEmpty { FilamentCheck.family(f) }), null, f) } }
            } ?: FilamentList(slot) { save(it, null) }
            Page.Colour -> Colours(slot?.color) { save(null, it) }
            Page.Tip -> Column(Modifier.padding(24.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
                val size = s.snap?.nozzles?.get(n)?.size?.takeIf { it > 0 } ?: s.printer.sizes[n]; val fixed = when { s.snap == null -> "Turn the printer on to change this."; s.snap.busy -> "It's printing. This can be changed after the print."; s.snap.nozzles[n]?.high == null -> "Set this on the printer's own screen."; else -> null }
                Text("Size", style = MaterialTheme.typography.titleMedium)
                Sizes(size, fixed == null && !saving) { to -> saving = true; trouble = null; scope.launch { try { trouble = repo.setSize(s.printer.id, n, to) } finally { saving = false } } }
                Quiet(fixed ?: "Saved on the printer. Layer heights, speeds and filament settings in the slicer follow it.")
                val high = n in s.printer.highFlow; val told = s.snap?.nozzles?.get(n)?.high != null; val busy = told && s.snap?.busy == true
                fun flow(to: Boolean) { if (to == high || saving) return; saving = true; trouble = null; scope.launch { try { trouble = repo.setFlow(s.printer.id, n, to) } finally { saving = false } } }
                Text("Flow", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!high, { flow(false) }, { Text("Standard") }, enabled = !busy && !saving); FilterChip(high, { flow(true) }, { Text("High flow") }, enabled = !busy && !saving)
                }
                Quiet(if (busy) "It's printing. This can be changed after the print." else if (told) "Saved on the printer too. Slicing uses the speeds that go with it." else "Slicing uses the speeds that go with it. Choose the one that is really fitted.")
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Saving on the printer" })
                trouble?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                val hard = n in s.printer.hardened
                Row(Modifier.fillMaxWidth().toggleable(hard, role = Role.Switch) { repo.setHardened(s.printer.id, n, it) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Hardened", style = MaterialTheme.typography.titleMedium); Quiet("For filaments with carbon or glass fiber, which wear down other nozzles. The printer can't tell, so " + if (BuildConfig.U1 && !repo.settings.collectAsState().value.share) "it's kept in this app." else "say it here. Your other devices with Nozzlewise take it over.") }
                    Switch(hard, null)
                }
            }
            Page.Heat -> Column(Modifier.padding(24.dp, 8.dp), Arrangement.spacedBy(16.dp)) {
                val t = rememberTarget(h); fun set(v: Int) { close(); setTemperature(repo, s, h, v) }
                TargetFields(h, t, ::set)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (h.target > 0) Secondary("Turn off", Modifier.weight(1f)) { set(0) }
                    Primary("Set", Modifier.weight(1f), enabled = t.value.isNotEmpty()) { set(t.value.toInt()) }
                }
            }
        }
    }
}

/** What size a nozzle has, in mm. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Sizes(size: Double?, enabled: Boolean, choose: (Double) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Fitted.SIZES.forEach { x -> val on = size != null && kotlin.math.abs(size - x) < 0.01; FilterChip(on, { if (!on) choose(x) }, { Text("${Inside.trim(x)} mm") }, enabled = enabled) }
}

/** Load and Unload, and how far the printer is with it. */
@Composable
private fun Feeding(s: PrinterState, n: Int, slot: Slot?) = Column(Modifier.fillMaxWidth().padding(24.dp, 14.dp, 24.dp, 8.dp), Arrangement.spacedBy(10.dp)) {
    val repo = LocalContext.current.repo; val mine by repo.feeding.collectAsState(); val troubles by repo.feedTrouble.collectAsState(); val at = s.printer.id to n
    val f = s.snap?.feeders?.get(n); val asked = mine.any { it.first == s.printer.id }; var ask by remember { mutableStateOf<Boolean?>(null) }
    val noLoad = if (asked) "" else if (s.snap == null) "The printer isn't answering." else s.snap.noFeeding(n, true); val noUnload = if (asked) "" else if (s.snap == null) noLoad else s.snap.noFeeding(n, false)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Secondary("Load", Modifier.weight(1f), enabled = noLoad == null) { ask = true }
        Secondary("Unload", Modifier.weight(1f), enabled = noUnload == null) { ask = false }
    }
    val step = f?.doing ?: if (at in mine) "Asking the printer" else null
    if (step != null) { Text(step, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge); LinearProgressIndicator(Modifier.fillMaxWidth()) }
    else {
        troubles[at]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        listOfNotNull(noLoad, noUnload.takeIf { slot?.present != false || s.snap?.busy == true }).filter { it.isNotEmpty() }.distinct().forEach { Quiet(it) }
    }
    ask?.let { load ->
        val what = slot?.takeIf { it.present && it.type.isNotEmpty() }?.title
        val soft = if (f?.soft == true) " This filament is soft. The printer never unloads those by itself after a print, so watch it." else ""
        if (load) Confirm("Load ${what ?: "filament"} into nozzle ${n + 1}?", "The toolhead moves and gets hot. The printer feeds the filament in and pushes some through to clean the nozzle. Make sure nothing is in the way." + (if (what == null) " The printer doesn't know which filament this is, so it uses 250\u00B0." else "") + (if (f?.soft == true) " This filament is soft, so watch it go in." else ""), "Load", close = { ask = null }) { repo.feed(s.printer.id, n, true) }
        else Confirm("Unload ${what ?: "filament"} from nozzle ${n + 1}?", "The toolhead moves and gets hot, and the printer pulls the filament out of it. After that, pull it out at the feeder by hand. Make sure nothing is in the way.$soft", "Unload", close = { ask = null }) { repo.feed(s.printer.id, n, false) }
    }
}

@Composable
private fun Line(name: String, now: String, enabled: Boolean, dot: Int? = null, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = open).heightIn(min = 60.dp).padding(24.dp, 8.dp).alpha(if (enabled) 1f else 0.6f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
            dot?.let { Box(Modifier.size(20.dp).background(rgb(it), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)) }
            Text(now, Modifier.weight(1f, false), color = LocalQuiets.current.text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.alpha(if (enabled) 1f else 0f))
    }

/** Everything the person has in Spoolman. */
@Composable
private fun SpoolList(s: PrinterState, n: Int, slot: Slot?, pick: (Roll?) -> Unit) {
    val repo = LocalContext.current.repo; var ask by remember { mutableIntStateOf(0) }; var find by rememberSaveable { mutableStateOf("") }
    val got by produceState<Result<List<Roll>>?>(null, ask) { value = null; value = repo.rolls(s.printer.id) }
    val all = got?.getOrNull(); val now = slot?.spool ?: 0; val c = MaterialTheme.colorScheme
    val elsewhere = s.snap?.spools?.slots.orEmpty().withIndex().filter { (i, x) -> i != n && x.present && x.spool > 0 }.associate { (i, x) -> x.spool to i + 1 }
    if (got == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp, 12.dp).semantics { contentDescription = "Asking Spoolman" })
    got?.exceptionOrNull()?.let { Column(Modifier.padding(24.dp, 8.dp), Arrangement.spacedBy(12.dp)) { Text(it.message ?: "Spoolman didn't answer.", color = c.error); Secondary("Try again") { ask++ } } }
    if (now > 0) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { pick(null) }.heightIn(min = 56.dp).padding(24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Take this spool off", style = MaterialTheme.typography.bodyLarge)
    } else if (slot?.tagged == true) Quiet("This spool has a tag of its own. Spoolman will remember it with the spool you choose.", Modifier.padding(24.dp, 4.dp))
    if (all == null) return
    if (all.isEmpty()) { Quiet("There are no spools in Spoolman yet. Add them on its own page.", Modifier.padding(24.dp, 8.dp)); return }
    if (all.size > 5) OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(24.dp, 4.dp), placeholder = { Text("Search spools") }, singleLine = true, shape = buttonCorner())
    val shown = remember(all, find) { Roll.search(all, find) }
    if (shown.isEmpty()) Quiet("No spool fits that.", Modifier.padding(24.dp, 8.dp))
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp)) {
        items(shown, { it.id }) { r ->
            val on = r.id == now; val ink = if (on) c.onSecondaryContainer else c.onSurface
            Row(Modifier.fillMaxWidth().clip(corner(0.5f)).background(if (on) c.secondaryContainer else Color.Transparent).clickable(role = Role.Button) { pick(r) }.semantics { selected = on }.heightIn(min = 64.dp).padding(12.dp, 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).background(r.color?.let(::rgb) ?: Color.Transparent, CircleShape).border(1.dp, c.outline, CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(r.title, color = ink, style = MaterialTheme.typography.bodyLarge)
                    Text(listOfNotNull(r.name.takeIf { it.isNotEmpty() && it != r.title }, "#${r.id}", r.place.ifEmpty { null }, elsewhere[r.id]?.let { "in nozzle $it" }).joinToString(", "), color = if (on) ink else LocalQuiets.current.text, style = MaterialTheme.typography.bodyMedium)
                }
                r.grams?.let { Text(it, Modifier.semantics { contentDescription = "$it left" }, color = ink, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

@Composable
private fun FilamentList(slot: Slot?, pick: (Reel) -> Unit) = Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(4.dp)) {
    val c = MaterialTheme.colorScheme
    Filaments.all.chunked(2).forEach { two -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        two.forEach { r ->
            val on = slot != null && r.type == slot.type && r.kind == slot.kind
            Row(Modifier.weight(1f).clip(corner(0.5f)).background(if (on) c.secondaryContainer else Color.Transparent).clickable(role = Role.Button) { pick(r) }.semantics { selected = on }.heightIn(min = 48.dp).padding(12.dp, 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(r.name, Modifier.weight(1f), color = if (on) c.onSecondaryContainer else c.onSurface)
                if (on) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = c.onSecondaryContainer)
            }
        }
        if (two.size == 1) Spacer(Modifier.weight(1f))
    } }
}

@Composable
fun Colours(now: Int?, across: Int = 4, pick: (Int) -> Unit) = Column(Modifier.padding(24.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
    val c = MaterialTheme.colorScheme; val at = now?.let(Filaments::colour)
    Filaments.colours.chunked(across).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { row.forEach { x ->
        val on = x == at
        Box(Modifier.size(if (across > 4) 48.dp else 52.dp).clip(CircleShape).border(if (on) 3.dp else 0.dp, if (on) c.primary else Color.Transparent, CircleShape).clickable(role = Role.Button) { pick(x.rgb) }.semantics { contentDescription = x.name; selected = on }, Alignment.Center) {
            Box(Modifier.size(if (across > 4) 36.dp else 40.dp).background(rgb(x.rgb), CircleShape).border(1.dp, c.outline, CircleShape), Alignment.Center) { if (on) Icon(Icons.Outlined.Check, null, tint = if (Tint.isLight(x.rgb)) Color.Black else Color.White) }
        }
    } } }
    var open by remember { mutableStateOf(false) }; var mine by remember { mutableStateOf(now ?: 0xFFFFFF) }
    FoldRow("Any other color", "", open, { open = it }, small = true)
    if (open) { ColorPicker(mine, false, {}) { x, _ -> mine = x }; Primary("Use this color", Modifier.fillMaxWidth()) { pick(mine) } }
}
