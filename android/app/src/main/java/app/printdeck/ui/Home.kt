package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.BuildConfig
import app.printdeck.Link
import app.printdeck.Notifier
import app.printdeck.Phase
import app.printdeck.PrintWatcher
import app.printdeck.PrinterState
import app.printdeck.R
import app.printdeck.Section
import app.printdeck.TailState
import app.printdeck.fileTitle
import app.printdeck.repo

@Composable
fun Setup(t: TailState, opening: Boolean, signIn: () -> Unit) = Column(
    Modifier.fillMaxSize().padding(28.dp), Arrangement.Center,
) {
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_mark), null, Modifier.size(150.dp))
    Spacer(Modifier.height(24.dp))
    Text("Your printers, from anywhere", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.displayMedium)
    Spacer(Modifier.height(16.dp))
    Text("Sign in to Tailscale once. Nozzlewise joins your network as its own device and finds every Klipper printer on it.", style = MaterialTheme.typography.bodyLarge, color = LocalQuiets.current.text)
    Spacer(Modifier.height(32.dp))
    when {
        t.state == "NeedsMachineAuth" -> Text("Your network needs an admin to approve this phone. Approve it in the Tailscale admin console and this screen will move on.", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge)
        t.state == "Failed" -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.height(12.dp)); Quiet("Tailscale didn't start. Trying again."); Quiet(t.error) }
        t.needsLogin -> {
            Primary(if (opening) "Opening sign-in" else "Sign in to Tailscale", Modifier.fillMaxWidth(), !opening, signIn)
            Spacer(Modifier.height(12.dp))
            Quiet("You don't need the Tailscale app or its VPN turned on.")
        }
        else -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.height(12.dp)); Quiet("Connecting to Tailscale") }
    }
}

@Composable
fun NoNetwork(settings: () -> Unit) = Column(Modifier.fillMaxSize().padding(28.dp), Arrangement.Center) {
    Icon(Icons.Outlined.CloudOff, null, Modifier.size(56.dp), tint = LocalQuiets.current.accent)
    Spacer(Modifier.height(24.dp))
    Text("No network", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.displayMedium)
    Spacer(Modifier.height(16.dp))
    Text("Connect to Wi-Fi or mobile data to see your printers. Nozzlewise picks up again by itself, but it can't send alerts until then.", style = MaterialTheme.typography.bodyLarge, color = LocalQuiets.current.text)
    Spacer(Modifier.height(32.dp))
    Primary("Open network settings", Modifier.fillMaxWidth(), onClick = settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(printers: List<PrinterState>, t: TailState, searching: Boolean, watching: Boolean, snack: SnackbarHostState, open: (String) -> Unit, tabs: @Composable () -> Unit, add: () -> Unit, settings: () -> Unit, refresh: () -> Unit = {}, news: String? = null, update: () -> Unit = {}, notNow: () -> Unit = {}, go: (String) -> Unit = {}, hint: Boolean = false, hinted: () -> Unit = {}) { val repo = LocalContext.current.repo; var moving by rememberSaveable { mutableStateOf(false) }; Scaffold(
    containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) },
    bottomBar = tabs,
    topBar = {
        TopAppBar({ Text("Printers", style = MaterialTheme.typography.headlineMedium) }, actions = {
            if (printers.size > 1) ArrangeButton(moving) { moving = it }
            if (printers.isNotEmpty()) RefreshButton(printers.map { it.printer.id }, refresh)
            IconButton(add) { Icon(Icons.Outlined.Add, "Add a printer") }
            IconButton(settings) { Icon(Icons.Outlined.Settings, "Settings") }
        }, colors = barColors())
    },
) { pad ->
    if (moving && printers.size > 1) { Arranging(printers.map { Section(it.printer.id, it.printer.name, stateWord(it), fits = false) }, Modifier.padding(pad), { l -> repo.order(l.map { it.id }) }, null) { moving = false }; return@Scaffold }
    var held by rememberSaveable { mutableStateOf<String?>(null) }; var checking by rememberSaveable { mutableStateOf<String?>(null) }; var ending by remember { mutableStateOf<String?>(null) }
    fun find(id: String?) = printers.find { it.printer.id == id }
    find(held)?.let { s -> PrinterSheet(s, { held = null }, go, { checking = s.printer.id }) { ending = s.printer.id } }
    find(checking)?.let { s -> UpdatesDialog(s, { checking = null }) { go("web/${s.printer.id}") } }
    find(ending)?.let { s -> AskSwitchOff(s) { ending = null } }
    LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (news != null) item { News(news, update, notNow) }
        if (!t.running && !BuildConfig.U1) item { Quiet("Connecting to Tailscale. Showing the last known state.") }
        if (printers.any { it.away }) item { AwayNote(printers.any { it.away && it.printer.away.isNotEmpty() }) }
        if (printers.isEmpty()) item {
            Panel {
                PanelTitle(if (searching) "Looking for printers" else "No printers found")
                if (searching) { LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("The first search takes up to a minute.") }
                else {
                    Quiet("Check that each printer is switched on and shows as connected in your Tailscale admin page, then search again.")
                    Primary("Search again") { add() }
                }
            }
        }
        if (hint && printers.isNotEmpty()) item { HoldHint(hinted) { hinted(); go("tips") } }
        items(printers, { it.printer.id }) { PrinterCard(it, { held = it.printer.id; hinted() }) { open(it.printer.id) } }
        if (printers.isNotEmpty() && watching) item { BackgroundUse { c -> Panel { c() } } }
    }
} }

/** The U1 edition, on another network than the printer's. [set]: with remote access, which then isn't through yet. */
@Composable
private fun AwayNote(set: Boolean) = Quiet(if (set) "This phone isn't on the printer's Wi-Fi, and remote access isn't connected yet." else "This phone isn't on the printer's Wi-Fi. To use Nozzlewise from anywhere, set up remote access in Settings while you're at home.")

@Composable
private fun News(version: String, open: () -> Unit, notNow: () -> Unit) = OnBox {
    Row(Modifier.fillMaxWidth().clip(corner()).box().clickable(onClick = open).padding(18.dp, 4.dp, 8.dp, 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Text("Nozzlewise $version is available", Modifier.weight(1f)); TextButton(notNow) { Text("Not now") }; TextButton(open) { Text("See it") }
    }
}

@Composable
fun stateColor(s: PrinterState): Color = when {
    s.booting && s.link == Link.Offline || s.powerStep != null -> LocalStateColors.current.warn
    s.link == Link.Offline || s.link == Link.NeedsKey -> LocalQuiets.current.text
    s.snap?.phase == Phase.Printing || s.snap?.phase == Phase.Complete -> LocalStateColors.current.good
    s.snap?.phase == Phase.Paused || s.snap?.phase == Phase.Starting -> LocalStateColors.current.warn
    s.snap?.phase == Phase.Down || s.snap?.phase == Phase.Failed -> MaterialTheme.colorScheme.error
    else -> LocalQuiets.current.text
}

fun stateWord(s: PrinterState): String = if (s.powerStep != null) "Switching off" else when (s.link) {
    Link.Offline -> if (s.away) "This phone isn't on its Wi-Fi" else if (s.switchedOff) "Switched off" else if (s.booting) "Starting up" else "Can't be reached"
    Link.NeedsKey -> "Needs your permission"
    Link.Connecting -> "Connecting"
    Link.Online -> when (s.snap?.phase) {
        Phase.Printing -> "Printing"; Phase.Paused -> "Paused"; Phase.Complete -> "Finished"; Phase.Cancelled -> "Cancelled"
        Phase.Failed -> "Print failed"; Phase.Down -> "Klipper stopped"; Phase.Starting -> "Starting up"; else -> "Ready"
    }
}

@Composable
private fun PrinterCard(s: PrinterState, hold: () -> Unit, open: () -> Unit) = OnBox {
    val n = s.snap?.takeIf { s.link == Link.Online }
    Column(Modifier.fillMaxWidth().clip(corner(1.1f)).box(1.1f).combinedClickable(onLongClickLabel = "More options", onLongClick = hold, onClick = open)) {
        val cam = s.webcam
        if (n != null && cam != null) { val repo = LocalContext.current.repo; val set by repo.settings.collectAsState(); val metered by repo.metered.collectAsState()
            val shape = Modifier.fillMaxWidth().aspectRatio(16f / 9)
            if (n.busy) Camera(s, cam, shape) else if (set.cameras) { if (metered) StillCamera(s, cam, shape) else Camera(s, cam, shape, awake = false) }
        }
        Row(Modifier.padding(18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.printer.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stateWord(s), color = stateColor(s), style = MaterialTheme.typography.titleSmall)
                if (n?.busy == true) {
                    Text(fileTitle(n.filename), Modifier.padding(top = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    n.remaining?.let { Quiet(if (n.phase == Phase.Printing) "Done ${Notifier.finishTime(it)}, ${PrintWatcher.duration(it)} left" else "${PrintWatcher.duration(it)} of printing left") }
                } else if (n != null) {
                    if (n.phase == Phase.Complete && n.filename.isNotEmpty()) Text(fileTitle(n.filename), Modifier.padding(top = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (n.phase == Phase.Down || n.phase == Phase.Failed) Quiet(PrintWatcher.firstLine(n.message))
                    else Quiet(n.heaters.filter { it.name == n.activeTool || it.name == "heater_bed" }.joinToString("   ") { "${it.label} ${it.temp.toInt()}°" })
                }
            }
            if (s.switchedOff && s.powerStep == null) { val repo = LocalContext.current.repo; Primary("Turn on") { repo.powerOn(s.printer.id) } }
            if (n?.busy == true || n?.phase == Phase.Complete) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GrowingPrint(rememberThumb(LocalContext.current.repo.client(s.printer.id), s.meta), n.progress.toFloat(), Modifier.size(84.dp))
                if (n.busy) Text("${(n.progress * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            }
            // Last, so that it is in the same place for every printer.
            if (n != null && n.lights.isNotEmpty()) LightSwitch(s, n.lights.any { it.on })
        }
    }
}

/** All of the printer's lights at once. Their colour and brightness are on the printer's own page. */
@Composable
private fun LightSwitch(s: PrinterState, lit: Boolean) {
    val repo = LocalContext.current.repo
    var mine by remember { mutableStateOf<Boolean?>(null) } // until the printer reports it
    LaunchedEffect(mine) { if (mine != null) { delay(5000); mine = null } }
    val on = mine ?: lit
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (on) Icons.Filled.Lightbulb else Icons.Outlined.Lightbulb, null, Modifier.size(22.dp), if (on) MaterialTheme.colorScheme.primary else LocalQuiets.current.text)
        Switch(on, { mine = it; repo.lights(s.printer.id, it) }, Modifier.semantics { contentDescription = "Light on ${s.printer.name}" })
    }
}

/** The parts of the app, at the bottom of their first screens. */
@Composable
fun Tabs(at: String, go: (String) -> Unit) = NavigationBar(containerColor = barFill(), contentColor = MaterialTheme.colorScheme.onSurface) {
    NavigationBarItem(at == "home", { go("home") }, { Icon(Icons.Outlined.Print, null) }, label = { Text("Printers") })
    NavigationBarItem(at == "browse", { go("browse") }, { Icon(Icons.Outlined.TravelExplore, null) }, label = { Text("3Drop") })
    NavigationBarItem(at == "slice", { go("slice") }, { Icon(Icons.Outlined.Layers, null) }, label = { Text("Slice") })
}

/** Clear, so the backdrop shows through. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun barColors() = MaterialTheme.colorScheme.onBackground.let { TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = it, navigationIconContentColor = it, actionIconContentColor = it) }
