package app.printdeck.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import app.printdeck.ApiError
import app.printdeck.presets
import app.printdeck.BuildConfig
import app.printdeck.FilamentCheck
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ReportGmailerrorred
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.ConsoleLine
import app.printdeck.GFile
import app.printdeck.Heater
import app.printdeck.Link
import app.printdeck.Meta
import app.printdeck.Moonraker
import app.printdeck.Notifier
import app.printdeck.Phase
import app.printdeck.Prelude
import app.printdeck.PrintWatcher
import app.printdeck.Arrange
import app.printdeck.Section
import app.printdeck.tool
import app.printdeck.PrinterState
import app.printdeck.Repo
import app.printdeck.Roll
import app.printdeck.Route
import app.printdeck.Snapshot
import app.printdeck.Spools
import app.printdeck.fileTitle
import app.printdeck.pretty
import app.printdeck.repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

private enum class Ask { Stop, Cancel, Restart }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterScreen(s: PrinterState, snack: SnackbarHostState, back: () -> Unit, edit: () -> Unit, web: () -> Unit, history: () -> Unit = {}, care: () -> Unit = {}, startTab: Int = 0, calibrate: () -> Unit = {}) {
    val repo = LocalContext.current.repo
    val id = s.printer.id
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var menu by remember { mutableStateOf(false) }
    var checking by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }; val page = if (tab == 0) Arrange.PRINT else if (tab == 1) Arrange.CONTROL else null; val movable = page != null && s.link == Link.Online && s.snap != null
    Opened(tab != 0 && s.link == Link.Online) { tab = 0; moving = false } // the arrow at the top leads straight to the list
    Scaffold(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar({
                Column {
                    Text(s.printer.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stateWord(s), color = onPage(stateColor(s)), style = MaterialTheme.typography.labelMedium)
                }
            }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "All printers") } }, actions = {
                if (movable) ArrangeButton(moving) { moving = it }
                if (!moving || !movable) RefreshButton(listOf(id))
                if (s.link == Link.Online && s.snap?.phase != Phase.Down) IconButton({ ask = Ask.Stop }) { Icon(Icons.Outlined.ReportGmailerrorred, "Emergency stop", tint = onPage(MaterialTheme.colorScheme.error)) }
                IconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Print history") }, { menu = false; history() })
                    DropdownMenuItem({ Text("Maintenance") }, { menu = false; care() })
                    if (s.isU1 && s.link == Link.Online) DropdownMenuItem({ Text("Calibration") }, { menu = false; calibrate() })
                    DropdownMenuItem({ Text("Printer settings") }, { menu = false; edit() })
                    if (s.link == Link.Online) DropdownMenuItem({ Text("Check for updates") }, { menu = false; checking = true })
                    DropdownMenuItem({ Text("Open full web interface") }, { menu = false; web() })
                    DropdownMenuItem({ Text("Restart Klipper") }, { menu = false; ask = Ask.Restart })
                }
            }, colors = barColors())
        },
        bottomBar = {
            if (s.link == Link.Online) NavigationBar(containerColor = barFill()) {
                listOf("Print" to Icons.Outlined.Layers, "Control" to Icons.Outlined.OpenWith, "Files" to Icons.Outlined.Folder, "Console" to Icons.Outlined.Terminal).forEachIndexed { i, (n, ic) ->
                    NavigationBarItem(tab == i, { tab = i; if (i > 1) moving = false }, { Icon(ic, null) }, label = { Text(n) })
                }
            }
        },
    ) { pad ->
        val m = Modifier.fillMaxSize().padding(pad)
        val n = s.snap
        when {
            s.link == Link.NeedsKey -> NeedsKey(s, m)
            s.powerStep != null && n == null || s.link == Link.Offline && (s.switchedOff || s.booting || s.powerStep != null) -> Scroll(m) { PowerPanel(s) }
            s.link == Link.Offline -> Scroll(m) {
                PowerPanel(s)
                Panel {
                    PanelTitle("Can't reach ${s.printer.name}")
                    Quiet(if (!BuildConfig.U1) "It may be off, or its Tailscale may have stopped. Nozzlewise keeps trying and will reconnect by itself." else if (!s.away) "It may be off or still starting up. Nozzlewise keeps trying and will reconnect by itself."
                        else if (s.printer.away.isEmpty()) "This phone isn't on the printer's Wi-Fi. To reach it from anywhere, set up remote access in Settings while you're at home." else "This phone isn't on the printer's Wi-Fi, and remote access isn't connected yet. Nozzlewise keeps trying.")
                    if (s.error.isNotEmpty()) Quiet(s.error)
                    Secondary("Try now") { repo.wake() }
                }
            }
            n == null -> Box(m, Alignment.Center) { Quiet("Connecting") }
            moving && page != null -> {
                fun keep(l: List<Section>?) { repo.state(id)?.printer?.let { p -> repo.edit(p.copy(layout = if (l == null) p.layout - page else p.layout + (page to Arrange.words(p.layout[page], l)))) } }
                key(page) { Arranging(Arrange.parts(page, s), m, ::keep, { keep(null) }.takeIf { page in s.printer.layout }) { moving = false } }
            }
            tab == 0 -> PrintTab(s, n, m, care, calibrate, { ask = Ask.Cancel }) { tab = 2 }
            tab == 1 -> ControlTab(s, n, m)
            tab == 2 -> FilesTab(s, n, m) { tab = 0 }
            else -> ConsoleTab(s, m)
        }
    }
    if (checking) UpdatesDialog(s, { checking = false }, web)
    when (ask) {
        Ask.Stop -> Confirm("Emergency stop?", "Heaters and motors switch off at once. The current print is lost and Klipper needs a restart afterwards.", "Stop now", true, { ask = null }) { repo.command(id, "Stopped") { emergencyStop() } }
        Ask.Cancel -> Confirm("Cancel this print?", "It can't be resumed afterwards.", "Cancel print", true, { ask = null }) { repo.command(id, "Cancelling") { cancel() } }
        Ask.Restart -> Confirm("Restart Klipper?", if (s.snap?.busy == true) "This ends the current print." else "The printer will be ready again in a few seconds.", "Restart", s.snap?.busy == true, { ask = null }) { repo.command(id, "Restarting", quiet = true) { firmwareRestart() } }
        null -> {}
    }
}

@Composable
private fun Scroll(m: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(m.verticalScroll(rememberScrollState()).padding(16.dp, 4.dp, 16.dp, 28.dp), Arrangement.spacedBy(14.dp), content = content)

@Composable
private fun NeedsKey(s: PrinterState, m: Modifier) {
    val repo = LocalContext.current.repo
    val clip = LocalClipboardManager.current
    var key by remember { mutableStateOf(s.printer.apiKey) }
    Scroll(m) {
        if (BuildConfig.U1) Panel { PanelTitle("The printer wants a key"); Quiet("Its web interface was set up to let only known devices in. Enter its key below. A printer with Snapmaker's own settings doesn't ask for one.") }
        else Panel {
            PanelTitle("Let your Tailscale devices in")
            Quiet("This printer only trusts devices at home. Add this line under trusted_clients in moonraker.conf, keeping the same indent as the lines around it, then restart Moonraker.")
            Text("100.64.0.0/10", Modifier.fillMaxWidth().clip(corner(0.5f)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(14.dp), fontFamily = FontFamily.Monospace)
            Primary("Copy line") { clip.setText(AnnotatedString("    100.64.0.0/10")) }
        }
        Panel {
            PanelTitle(if (BuildConfig.U1) "API key" else "Or use an API key")
            Quiet("In Fluidd or Mainsail, open Settings and copy the API key.")
            OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true)
            Secondary("Save key", enabled = key.isNotEmpty()) { repo.edit(s.printer.copy(apiKey = key)) }
        }
    }
}

// region Print

@Composable
private fun PrintTab(s: PrinterState, n: Snapshot, m: Modifier, care: () -> Unit, calibrate: () -> Unit, cancel: () -> Unit, files: () -> Unit) {
    val repo = LocalContext.current.repo
    val id = s.printer.id
    var full by rememberSaveable { mutableStateOf(false) }
    var again by remember { mutableStateOf(false) }
    var skip by remember { mutableStateOf(false) }
    var heat by remember { mutableStateOf<Heater?>(null) }
    val views by repo.viewing.collectAsState()
    val cam = s.webcams.find { it.name == views[id] } ?: s.webcam
    val solid = s.solidToo && (s.printer.solid || cam == null); val live = rememberLive(s, n, solid)
    Scroll(m) {
        if (n.phase == Phase.Down || n.phase == Phase.Failed) Trouble(if (n.phase == Phase.Down) "Klipper stopped" else "The print failed", n.message.trim()) {
            if (n.phase == Phase.Down) Primary("Restart Klipper") { repo.command(id, "Restarting") { firmwareRestart() } }
        }
        else if (n.faults.isNotEmpty()) Trouble("The printer reports a problem", n.faults.joinToString("\n") { it.message }) {}
        CalibrationNote(s, calibrate)
        Boxes(Arrange.parts(Arrange.PRINT, s)) { part -> when (part.substringBefore(' ')) {
            "camera" -> {
                val frame = Modifier.fillMaxWidth().aspectRatio(if (solid) livePictureShape() else if (cam?.screen == true) 1.5f else 16f / 9).clip(corner())
                // One stream at a time, which also keeps the large one smooth.
                if (cam != null || solid) Box(frame.background(Color(0xFF120B19))) { if (!full) {
                    if (solid) LivePicture(live, s, Modifier.fillMaxSize()) { full = true } else if (cam != null) ZoomCamera(s, cam, Modifier.fillMaxSize()) { full = true }
                    if (cam != null && s.solidToo) PictureChoice(solid, Modifier.align(Alignment.TopStart).padding(8.dp)) { to -> repo.state(id)?.printer?.let { repo.edit(it.copy(solid = to)) } }
                } }
            }
            "job" -> if (n.busy || n.phase == Phase.Complete || n.phase == Phase.Cancelled) Job(s, n)
            "buttons" -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (n.phase) {
                    Phase.Printing -> Beside({ Primary("Pause", it) { repo.command(id, "Pausing", quiet = true) { pause() } } }) { Secondary("Cancel", it, danger = true, onClick = cancel) }
                    Phase.Paused -> Beside({ Primary("Resume", it) { repo.command(id, "Resuming") { resume() } } }) { Secondary("Cancel", it, danger = true, onClick = cancel) }
                    Phase.Idle, Phase.Complete, Phase.Cancelled, Phase.Failed -> if (n.filename.isEmpty()) Primary("Choose a file", Modifier.fillMaxWidth(), onClick = files)
                        else Beside({ Secondary("Print again", it) { again = true } }) { Primary("Choose a file", it, onClick = files) }
                    else -> {}
                }
                if (n.busy) Secondary(if (n.skipped.isEmpty()) "Skip objects" else "Skip objects (${n.skipped.size} skipped)", Modifier.fillMaxWidth()) { skip = true }
            }
            "heads" -> if (n.phase != Phase.Down && n.phase != Phase.Starting) Heads(s.printer.id, n, s.rolls) { heat = it }
            "heat" -> if (n.phase != Phase.Down && n.phase != Phase.Starting) n.heaters.find { part == "heat ${it.name}" }?.let { h -> Temperature(h, n.spools) { heat = h } }
            "filament" -> if (s.tellsLoaded) LoadedFilament(s) else if (n.phase != Phase.Down && n.phase != Phase.Starting) SyncSpools(s, n.spools != null)
            "care" -> s.hours?.let { h -> s.printer.care.filter { it.due(h) }.takeIf { it.isNotEmpty() }?.let { due ->
                    Panel(Modifier.clip(corner()).clickable(onClickLabel = "Open maintenance", onClick = care)) { PanelTitle("Maintenance is due"); Quiet(due.joinToString(", ") { it.name }) }
                } }
            "cover" -> n.cover?.let { CoverPanel(s, it, n.chamber) }
            "filter" -> n.filters.find { part == "filter ${it.pin}" }?.let { FilterPanel(s, it) }
            "light" -> n.lights.find { part == "light ${it.id}" }?.let { LightPanel(s, it, n.lights.size == 1) }
            "tune" -> if (n.busy) Tune(s, n)
            "power" -> PowerPanel(s)
            "watching" -> if (n.phase == Phase.Printing) Watching(s)
        } }
    }
    heat?.let { SetTemperature(s, it) { heat = null } }
    if (skip && n.busy) key(n.filename) { SkipObjects(n, { skip = false }) { p -> repo.command(id, "Skipping ${p.label}") { skip(p.name) } } }
    if (again) StartDialog(s, n, n.filename, s.meta?.takeIf { it.filename == n.filename }, { again = false }) {}
    if (full && solid) FullLive(live, s) { full = false } else if (full && cam != null) FullCamera(s, cam) { full = false }
}

@Composable
private fun Trouble(title: String, text: String, action: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(corner()).background(MaterialTheme.colorScheme.errorContainer).padding(18.dp), Arrangement.spacedBy(10.dp),
) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
    if (text.isNotEmpty()) Text(text, color = MaterialTheme.colorScheme.onErrorContainer)
    action()
}

@Composable
private fun Job(s: PrinterState, n: Snapshot) = Panel {
    val thumb = rememberThumb(LocalContext.current.repo.client(s.printer.id), s.meta); val narrow = LocalNarrow.current
    val words = @Composable { m: Modifier -> Column(m) {
        Text("${(n.progress * 100).toInt()}%", style = if (narrow) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayLarge)
        Text(fileTitle(n.filename), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
    } }
    if (narrow) { GrowingPrint(thumb, n.progress.toFloat(), Modifier.width(120.dp).align(Alignment.CenterHorizontally)); words(Modifier) }
    else Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) { GrowingPrint(thumb, n.progress.toFloat(), Modifier.width(132.dp)); words(Modifier.weight(1f)) }
    val facts = listOfNotNull(n.remaining?.let { "Left" to PrintWatcher.duration(it) }, n.remaining?.takeIf { n.phase == Phase.Printing }?.let { "Done at" to Notifier.finishTime(it) }, if (!n.busy) "Took" to PrintWatcher.duration(n.totalSeconds) else null, if (n.layers > 0 && n.layer > 0 && n.busy) "Layer" to "${n.layer} of ${n.layers}" else null)
    if (narrow) facts.forEach { (k, v) -> Fact(k, v, Modifier) } else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { facts.forEach { (k, v) -> Fact(k, v, Modifier.weight(1f)) } }
}

@Composable
private fun Fact(k: String, v: String, m: Modifier) = Column(m) { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v, style = MaterialTheme.typography.titleMedium) }

@Composable
private fun Heads(id: String, n: Snapshot, rolls: Map<Int, Roll>, set: (Heater) -> Unit) { val store = LocalContext.current.presets; val named by store.named.collectAsState(); val slots = n.spools?.slots.orEmpty(); val names = slots.indices.mapNotNull { i -> store.nameOf(id, i, slots[i], named)?.let { i to it } }.toMap(); val tools = n.heaters.filter { it.tool != null }.sortedBy { it.tool }; if (tools.size > 1) Toolheads(tools, n.spools?.slots, n.activeTool, rolls, names, set) }

@Composable
private fun Temperature(h: Heater, spools: Spools?, set: () -> Unit) = Column(Modifier.fillMaxWidth().clip(corner(0.8f)).box(0.8f).clickable(onClickLabel = "Set ${h.label} temperature", onClick = set).padding(16.dp, 12.dp)) {
    val on = h.target > 0
    Text(h.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    h.tool?.let { spools?.slots?.getOrNull(it) }?.let { slot ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (slot.present) slot.color?.let { Box(Modifier.size(11.dp).background(rgb(it), CircleShape).border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)) }
            Text(if (!slot.present) "Empty" else slot.type.ifEmpty { "Not set" }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Text("${Math.round(h.temp)}°", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium)
    Text(if (on) "to ${Math.round(h.target)}°" else "Off", style = MaterialTheme.typography.bodySmall, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Reads again what is loaded, for when a spool was just changed at the printer. It only asks and changes nothing there. */
@Composable
private fun SyncSpools(s: PrinterState, known: Boolean) {
    val repo = LocalContext.current.repo; val scope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }; var fresh by remember { mutableStateOf(false) }
    LaunchedEffect(fresh) { if (fresh) { delay(6_000); fresh = false } }
    val words = @Composable { Text("Loaded filament"); Quiet(if (fresh) "Just read from the printer" else if (known) "Shown at each nozzle" else "Not read yet") }
    val button = @Composable { m: Modifier -> Secondary(if (syncing) "Reading" else "Sync", m, enabled = !syncing) {
        syncing = true; fresh = false
        scope.launch { val why = try { repo.readSpools(s.printer.id) } finally { syncing = false }; fresh = why == null; why?.let(repo.messages::tryEmit) }
    } }
    if (LocalNarrow.current) Panel { Column { words() }; button(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { words() }; button(Modifier) }
}

@Composable
private fun SetTemperature(s: PrinterState, h: Heater, close: () -> Unit) {
    if (h.tool != null && s.snap?.spools != null && s.isU1) return NozzleSheet(s, h, close = close)
    val repo = LocalContext.current.repo; val v = rememberTarget(h)
    fun set(t: Int) { close(); setTemperature(repo, s, h, t) }
    AlertDialog(close, title = { Text("${h.label} temperature") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { TargetFields(h, v, ::set) } },
        confirmButton = { Button({ set(v.value.toInt()) }, enabled = v.value.isNotEmpty(), shape = buttonCorner()) { Text("Set") } }, dismissButton = { Row { if (h.target > 0) TextButton({ set(0) }) { Text("Turn off") }; TextButton(close) { Text("Back") } } })
}

@Composable
internal fun rememberTarget(h: Heater) = remember { mutableStateOf(if (h.target > 0) h.target.toInt().toString() else "") }

internal fun setTemperature(repo: Repo, s: PrinterState, h: Heater, t: Int) { repo.command(s.printer.id, if (t == 0) "${h.label} off" else "${h.label} to $t°") { gcode("SET_HEATER_TEMPERATURE HEATER=${h.name.substringAfter(' ')} TARGET=$t") } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TargetFields(h: Heater, v: MutableState<String>, set: (Int) -> Unit) {
    val presets = when { h.name == "heater_bed" -> listOf(55, 60, 80, 100); h.name.startsWith("extruder") -> listOf(200, 215, 240, 260); else -> listOf(40, 50, 60) }
    OutlinedTextField(v.value, { x -> v.value = x.filter(Char::isDigit).take(3) }, suffix = { Text("°C") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { v.value.toIntOrNull()?.let(set) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { presets.forEach { p -> FilterChip(v.value == "$p", { v.value = "$p" }, { Text("$p°") }) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tune(s: PrinterState, n: Snapshot) {
    val repo = LocalContext.current.repo
    val id = s.printer.id
    var open by rememberSaveable { mutableStateOf(false) }
    fun send(g: String) { repo.command(id) { gcode(g) } }
    Opened(open) { open = false }
    Panel {
        FlowRow(Modifier.fillMaxWidth().clickable { open = !open }, Arrangement.SpaceBetween) { PanelTitle("Fine-tune"); Quiet(if (open) "Hide" else "Speed ${pct(n.speed)}") }
        if (open) {
            Stepper("Speed", pct(n.speed), { send("M220 S${step(n.speed, -5)}") }) { send("M220 S${step(n.speed, 5)}") }
            Stepper("Flow", pct(n.flow), { send("M221 S${step(n.flow, -1)}") }) { send("M221 S${step(n.flow, 1)}") }
            n.fan?.let { f -> Stepper("Part fan", pct(f), { send("M106 S${fan(f - 0.1)}") }) { send("M106 S${fan(f + 0.1)}") } }
            Stepper("Nozzle height", String.format(Locale.US, "%+.3f mm", n.zOffset), { send("SET_GCODE_OFFSET Z_ADJUST=-0.02 MOVE=1") }) { send("SET_GCODE_OFFSET Z_ADJUST=0.02 MOVE=1") }
        }
    }
}

private fun pct(v: Double) = "${Math.round(v * 100)}%"
private fun step(v: Double, by: Int) = (Math.round(v * 100).toInt() + by).coerceIn(10, 300)
private fun fan(v: Double) = Math.round(v.coerceIn(0.0, 1.0) * 255)

@Composable
private fun Stepper(name: String, value: String, down: () -> Unit, up: () -> Unit) = Beside(Arrangement.spacedBy(10.dp), { m -> Column(m) { Text(name); Text(value, style = MaterialTheme.typography.titleMedium) } }) { narrow ->
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val m = if (narrow) Modifier.weight(1f) else Modifier.width(64.dp)
        Secondary("−", m.semantics { contentDescription = "$name down" }, onClick = down); Secondary("+", m.semantics { contentDescription = "$name up" }, onClick = up)
    }
}

@Composable
private fun Watching(s: PrinterState) {
    val set = LocalContext.current.repo.settings.value
    val r = s.risk
    Quiet(when {
        !set.watch -> "Watching is off. Turn it on in Settings to get alerts."
        s.webcam == null -> "Watching temperatures, movement, filament and errors. Add a webcam in Klipper to watch the print itself too."
        !s.printer.watchCamera -> "Watching temperatures, movement, filament and errors. The camera check is off."
        s.cameraSilent -> "The camera isn't answering, so only temperatures, movement, filament and errors are watched."
        r == null -> "Watching the printer. The first camera check runs shortly."
        r >= set.threshold -> "The camera check thinks something may be wrong (${(r * 100).toInt()}% sure)."
        else -> "Watching the printer and the camera. All looks fine."
    }, Modifier.padding(horizontal = 4.dp))
}

// endregion
// region Control

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ControlTab(s: PrinterState, n: Snapshot, m: Modifier) {
    val repo = LocalContext.current.repo
    val id = s.printer.id
    var dist by rememberSaveable { mutableStateOf("10") }
    var run by remember { mutableStateOf<String?>(null) }
    var heat by remember { mutableStateOf<Heater?>(null) }
    fun send(g: String, done: String? = null) { repo.command(id, done) { gcode(g) } }
    fun jog(axis: String, sign: String) = send("SAVE_GCODE_STATE NAME=printdeck_move\nG91\nG1 $axis$sign$dist F${if (axis == "Z") 600 else 6000}\nRESTORE_GCODE_STATE NAME=printdeck_move")
    Scroll(m) {
        Boxes(Arrange.parts(Arrange.CONTROL, s)) { part -> when (part.substringBefore(' ')) {
            "heads" -> Heads(s.printer.id, n, s.rolls) { heat = it }
            "heat" -> n.heaters.find { part == "heat ${it.name}" }?.let { h -> Temperature(h, n.spools) { heat = h } }
            "move" -> Panel {
                PanelTitle("Move")
                if (n.phase == Phase.Printing) Quiet("Movement is locked while printing.") else {
                    val xy = "x" in n.homed && "y" in n.homed; val z = "z" in n.homed
                    Quiet(if (n.homed.isEmpty()) "Home the printer before moving it." else "X ${mm(n.pos, 0)}   Y ${mm(n.pos, 1)}   Z ${mm(n.pos, 2)}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("0.1", "1", "10", "50").forEach { d -> FilterChip(dist == d, { dist = d }, { Text("$d mm") }) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val c = Modifier.weight(1f)
                        Column(c, Arrangement.spacedBy(8.dp)) { Box(Modifier.size(52.dp)); Secondary("X−", Modifier.fillMaxWidth(), xy) { jog("X", "-") } }
                        Column(c, Arrangement.spacedBy(8.dp)) {
                            Secondary("Y+", Modifier.fillMaxWidth(), xy) { jog("Y", "") }
                            Button({ send("G28", "Homed") }, Modifier.fillMaxWidth().size(52.dp), shape = buttonCorner(), contentPadding = PaddingValues(0.dp)) { Icon(Icons.Outlined.Home, "Home all axes") }
                            Secondary("Y−", Modifier.fillMaxWidth(), xy) { jog("Y", "-") }
                        }
                        Column(c, Arrangement.spacedBy(8.dp)) { Box(Modifier.size(52.dp)); Secondary("X+", Modifier.fillMaxWidth(), xy) { jog("X", "") } }
                        Column(c, Arrangement.spacedBy(8.dp)) {
                            Secondary("Z+", Modifier.fillMaxWidth(), z) { jog("Z", "") }; Box(Modifier.size(52.dp)); Secondary("Z−", Modifier.fillMaxWidth(), z) { jog("Z", "-") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Secondary("Motors off", Modifier.weight(1f)) { send("M84", "Motors off") }
                        Secondary("Heaters off", Modifier.weight(1f)) { send("TURN_OFF_HEATERS", "Heaters off") }
                    }
                }
            }
            "fan" -> n.fan?.let { f -> Panel { Stepper("Part fan", pct(f), { send("M106 S${fan(f - 0.25)}") }) { send("M106 S${fan(f + 0.25)}") } } }
            "macros" -> if (s.macros.isNotEmpty()) Panel {
                var list by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().clip(corner(0.4f)).clickable(onClickLabel = "Choose a macro", role = Role.DropdownList) { list = true }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { PanelTitle("Macros"); Quiet("${s.macros.size} on this printer. You're asked before one runs.") }
                        Icon(Icons.Outlined.ArrowDropDown, null)
                    }
                    DropdownMenu(list, { list = false }) { s.macros.forEach { g -> DropdownMenuItem({ Text(pretty(g)) }, { list = false; run = g }) } }
                }
            }
        } }
    }
    heat?.let { SetTemperature(s, it) { heat = null } }
    run?.let { g -> Confirm("Run ${pretty(g)}?", if (n.phase == Phase.Printing) "A print is running, and this macro may disturb it." else "Runs $g on ${s.printer.name}.", "Run", n.phase == Phase.Printing, { run = null }) { send(g, "Done") } }
}

private fun mm(p: List<Double>, i: Int) = String.format(Locale.US, "%.1f", p.getOrElse(i) { 0.0 })

// endregion
// region Files

@Composable
private fun FilesTab(s: PrinterState, n: Snapshot, m: Modifier, started: () -> Unit) {
    val repo = LocalContext.current.repo
    val c = repo.client(s.printer.id)
    var reload by remember { mutableIntStateOf(0) }
    var find by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf<Pair<GFile, Meta?>?>(null) }
    var remove by remember { mutableStateOf<GFile?>(null) }
    val files by produceState<Result<List<GFile>>?>(null, c, reload) { value = try { Result.success(c!!.files()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
    val list = files?.getOrNull()
    LazyColumn(m, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search files") }, singleLine = true, shape = buttonCorner(), colors = pageField()) }
        if (files == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        files?.exceptionOrNull()?.let { e -> item { Panel { Quiet(Repo.explain(e as Exception)); Secondary("Try again") { reload++ } } } }
        val shown = list.orEmpty().filter { f -> find.isBlank() || find.trim().split(' ').all { it.lowercase() in f.path.lowercase().replace('_', ' ') } }
        if (list != null && shown.isEmpty()) item { Quiet(if (list.isEmpty()) "Nothing here yet. Files you send from your slicer show up in this list." else "No files match.") }
        items(shown, { it.path }) { f -> FileRow(c, f) { picked = f to it } }
    }
    picked?.let { (f, meta) -> StartDialog(s, n, f.path, meta, { picked = null }, { remove = f; picked = null }, started = started) }
    remove?.let { f -> Confirm("Delete this file?", "${f.path} is removed from the printer for good.", "Delete file", true, { remove = null }) { repo.command(s.printer.id, "File deleted") { deleteFile(f.path); reload++ } } }
}

/** "nozzle 2", "nozzles 1, 2 and 4". */
fun nozzleWords(all: Set<Int>) = all.sorted().map { "${it + 1}" }.let { if (it.size == 1) "nozzle ${it[0]}" else "nozzles ${it.dropLast(1).joinToString()} and ${it.last()}" }

/** The last stop before a print: what it is, whether the right filament is loaded, and a deliberate second step if it isn't. */
@Composable
fun StartDialog(s: PrinterState, n: Snapshot, path: String, known: Meta?, close: () -> Unit, delete: (() -> Unit)? = null, nozzles: Set<Int>? = null, started: () -> Unit) {
    val repo = LocalContext.current.repo
    val c = repo.client(s.printer.id)
    var ready by remember(path) { mutableStateOf(known != null) }
    // Not being able to ask is something else than a file that doesn't say.
    var tries by remember(path) { mutableIntStateOf(0) }; var lost by remember(path) { mutableStateOf(false) }
    val meta by produceState(known, path, tries) { if (known == null && value == null) { ready = false; lost = false; value = try { c?.metadata(path) } catch (e: CancellationException) { throw e } catch (e: Exception) { lost = e !is ApiError || e.code >= 500; null }; ready = true } }
    var sure by remember(path) { mutableStateOf(false) }
    var changing by remember(path) { mutableStateOf(false) }
    if (changing) { PickLoaded(s) { changing = false }; return }
    val check = if (ready) FilamentCheck.check(meta, s.spools(n)?.let { if (nozzles != null) it.straight() else it }) else null
    val wrong = check is FilamentCheck.Wrong
    LaunchedEffect(s.printer.id) { repo.weigh(s.printer.id) }
    // A U1 can send each filament of a file to any nozzle. What it says is asked for again now, so nothing old passes for what is loaded.
    val needs = remember(meta) { Route.needs(meta) }; val routed = s.isU1 && (n.spools?.slots?.size ?: 0) > 1 && !n.spools?.map.isNullOrEmpty() && !n.busy; val slots = n.spools?.slots.orEmpty()
    var chosen by remember(path) { mutableStateOf(emptyMap<Int, Int>()) }; val sliced = Route.sliced(needs, slots.size); val to = sliced + chosen
    var answer by remember(path) { mutableStateOf<String?>(null) }
    if (routed) LaunchedEffect(path, tries) { answer = null; answer = repo.readSpools(s.printer.id).orEmpty(); if (answer == "" && s.link != Link.Online) repo.wake() }
    val silent = if (!routed || answer == null) null else if (s.link != Link.Online || lost) "" else answer!!.ifEmpty { null }; val fresh = !routed || answer != null && silent == null
    val lists = routed && needs.isNotEmpty(); val notes = if (lists && fresh) Route.check(needs, to, slots, n.nozzles) else emptyList()
    val blocked = notes.any { it.how == Route.How.Block }; val unlike = notes.any { it.how == Route.How.Ask }
    val short = if (n.busy) null else Roll.short(meta, s.spools(n)?.let { if (lists) it.copy(map = List(32) { i -> to[i] ?: i }) else if (nozzles != null) it.straight() else it }, s.rolls)
    var before by remember(path) { mutableStateOf(repo.prelude) }
    val asks = s.isU1 && n.prelude != null
    val used = if (lists) to.values.filterNotNull().toSet() else nozzles ?: Prelude.nozzles(meta, s.spools(n))
    val noFlow = if (asks && ready) Prelude.noFlow(used, s.spools(n)) else null
    fun tick(p: Prelude) { before = p; repo.prelude = p }
    fun go(anyway: Boolean) { close(); repo.startPrint(s.printer.id, path, anyway, known.takeIf { nozzles != null }, nozzles, before.copy(flow = before.flow && noFlow == null).takeIf { asks }, used, if (lists) to.mapNotNull { (f, at) -> at?.let { f to it } }.toMap().let { m -> Route(m, m.values.toSet().associateWith { slots[it] }) } else null); started() }
    if (sure && lists && unlike && !blocked && fresh) {
        Confirm("Start with another material?", notes.filter { it.how == Route.How.Ask }.joinToString("\n\n") { "${it.title}.\n${it.text}" }, "Print anyway", true, { sure = false }) { go(true) }
        return
    }
    if (sure && wrong && !lists && !n.busy) {
        Confirm("Start with the wrong filament?", "${check!!.text}\n\nPrinting at the wrong temperature can clog the nozzle or ruin the print.", "Print anyway", true, { sure = false }) { go(true) }
        return
    }
    AlertDialog(close, title = { if (lists) Titled(fileTitle(path), rememberThumb(c, meta), meta) else Text(fileTitle(path)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (lists && fresh) RoutePanel(needs, to, sliced, slots, n.nozzles, notes, s.printer.name, { f, at -> chosen = chosen + (f to at) }) { chosen = emptyMap() }
            else if (routed && silent != null) RouteNote(Route.Note(Route.How.Say, if (silent.isEmpty()) "${s.printer.name} doesn't answer" else "Can't check what's loaded",
                silent.ifEmpty { "Can't check what is loaded." + if (s.offlineSince > 0 && System.currentTimeMillis() - s.offlineSince >= 60_000) " Last seen ${PrintWatcher.duration((System.currentTimeMillis() - s.offlineSince) / 1000.0)} ago, so it isn't shown here." else "" }, emptySet()))
            else if (routed && !fresh) Text("Checking what's loaded…")
            if (!wrong && !lists) rememberThumb(c, meta)?.let { GrowingPrint(it, 1f, Modifier.fillMaxWidth()) }
            if (check != null && !n.busy && !lists && fresh) Row(
                Modifier.fillMaxWidth().clip(corner(0.6f)).background(if (wrong) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest).padding(14.dp, 12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                val ink = if (wrong) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                Icon(when (check) { is FilamentCheck.Match -> Icons.Outlined.Check; is FilamentCheck.Wrong -> Icons.Outlined.ReportGmailerrorred; else -> Icons.AutoMirrored.Outlined.HelpOutline }, null, tint = ink)
                Text(check.text, color = ink)
            }
            short?.let { Text("$it\nYou can start anyway, or load a fuller spool.", color = MaterialTheme.colorScheme.onSurface) }
            nozzles?.takeIf { !lists && (n.spools?.slots?.size ?: 0) > 1 }?.let { Text("Prints with ${nozzleWords(it)}") }
            if (routed && fresh && ready && !lists) Text("Its nozzles can't be chosen here, as the file doesn't say which filaments it uses.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!lists) meta?.let { if (it.estimated > 0) Text("Takes about ${PrintWatcher.duration(it.estimated)}" + if (it.filamentG > 0) " and ${Math.round(it.filamentG)} g of filament" else "") }
            Text(if (n.busy) "Another print is running, so this can't start yet." else if (silent != null) "Nothing can be started until it answers." else if (lists || routed && !fresh) "Make sure the bed is clear. You won't be there to check." else if (wrong && s.tellsLoaded) "Load the right filament, then update what's loaded." else if (wrong) "Load the right filament, or change what the printer says is loaded, and this updates by itself." else "Make sure the bed is clear. You won't be there to check.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (asks && !n.busy && fresh) Column {
                Text("Before printing", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Tick("Bed leveling", "Measures the bed first", before.level) { tick(before.copy(level = !before.level)) }
                Tick("Flow calibration", noFlow ?: "Tunes ${used?.let(::nozzleWords) ?: "the nozzles"} for the filament", before.flow && noFlow == null, noFlow == null && ready) { tick(before.copy(flow = !before.flow)) }
                Tick("Timelapse", "Films the print with the printer's camera", before.film) { tick(before.copy(film = !before.film)) }
            }
            if (s.tellsLoaded && !n.busy) Secondary(if (s.printer.loaded.isEmpty()) "Set loaded filament" else "Change loaded filament", Modifier.fillMaxWidth()) { changing = true }
        }
    }, confirmButton = {
        if (silent != null) Button({ tries++ }, shape = buttonCorner()) { Text("Try again") }
        else if (lists && unlike && !blocked) Button({ sure = true }, enabled = fresh, shape = buttonCorner(), colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text("Print anyway") }
        else if (wrong && !lists && !n.busy) TextButton({ sure = true }) { Text("Print anyway", color = MaterialTheme.colorScheme.error) }
        else Button({ go(false) }, enabled = !n.busy && ready && fresh && !blocked, shape = buttonCorner()) { Text("Start print") }
    }, dismissButton = { Row(verticalAlignment = Alignment.CenterVertically) { delete?.let { IconButton(it) { Icon(Icons.Outlined.DeleteOutline, "Delete file") } }; TextButton(close) { Text("Back") } } })
}

@Composable
private fun FileRow(c: Moonraker?, f: GFile, open: (Meta?) -> Unit) = OnBox {
    val meta by produceState<Meta?>(null, c, f.path) { value = try { c?.metadata(f.path) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } }
    Row(Modifier.fillMaxWidth().clip(corner(0.8f)).box(0.8f, edged = false).clickable { open(meta) }.padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        GrowingPrint(rememberThumb(c, meta), 1f, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            Text(fileTitle(f.path), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date((f.modified * 1000).toLong()))
            Quiet(meta?.estimated?.takeIf { it > 0 }?.let { "${PrintWatcher.duration(it)}, added $day" } ?: "Added $day")
        }
    }
}

// endregion

@Composable
private fun ConsoleTab(s: PrinterState, m: Modifier) {
    val repo = LocalContext.current.repo
    var text by rememberSaveable { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<ConsoleLine>>(emptyList()) }
    val owner = LocalLifecycleOwner.current // not with the app in the background, where nobody reads along
    LaunchedEffect(s.printer.id, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { try { repo.client(s.printer.id)?.console()?.let { lines = it.asReversed() } } catch (e: CancellationException) { throw e } catch (_: Exception) {}; delay(1500) } } }
    fun send() { val g = text.trim(); if (g.isNotEmpty()) { text = ""; repo.command(s.printer.id) { gcode(g) } } }
    Column(m.imePadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(lines) { l -> Text(l.text.removePrefix("// "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                color = when { l.command -> LocalQuiets.current.accent; l.text.startsWith("!!") -> onPage(MaterialTheme.colorScheme.error); else -> MaterialTheme.colorScheme.onBackground }) }
        }
        Row(Modifier.padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("Type a G-code command") }, singleLine = true, shape = buttonCorner(), colors = pageField(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send), keyboardActions = KeyboardActions { send() })
            IconButton(::send) { Icon(Icons.AutoMirrored.Outlined.Send, "Send command") }
        }
    }
}
