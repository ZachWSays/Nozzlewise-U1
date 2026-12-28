package app.printdeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.printdeck.BuildConfig
import app.printdeck.Link
import app.printdeck.Power
import app.printdeck.PowerOff
import app.printdeck.PrinterState
import app.printdeck.PrinterUpdates
import app.printdeck.Unauthorized
import app.printdeck.repo
import kotlinx.coroutines.CancellationException

/** What holding a printer in the list brings up. [go] takes a screen's name, as in `MainActivity`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterSheet(s: PrinterState, close: () -> Unit, go: (String) -> Unit, updates: () -> Unit, off: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) { PrinterMenu(s, close, go, updates, off) }

@Composable
fun PrinterMenu(s: PrinterState, close: () -> Unit, go: (String) -> Unit, updates: () -> Unit, off: () -> Unit) = OnBox {
    val repo = LocalContext.current.repo; val id = s.printer.id; val here = s.link == Link.Online
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
        Column(Modifier.padding(24.dp, 0.dp, 24.dp, 10.dp)) { Text(s.printer.name, style = MaterialTheme.typography.titleLarge); Text(stateWord(s), color = stateColor(s), style = MaterialTheme.typography.titleSmall) }
        Choice(Icons.Outlined.Language, "Open web interface", if (here) null else "The printer isn't answering", here) { close(); go("web/$id") }
        Choice(Icons.Outlined.SystemUpdateAlt, "Check for updates", if (here) null else "The printer isn't answering", here) { close(); updates() }
        Choice(Icons.Outlined.History, "Print history") { close(); go("history/$id") }
        Choice(Icons.Outlined.Build, "Maintenance") { close(); go("care/$id") }
        if (s.isU1) Choice(Icons.Outlined.Straighten, "Calibration", if (here) null else "The printer isn't answering", here) { close(); go("tune/$id") }
        Choice(Icons.Outlined.Settings, "Printer settings") { close(); go("edit/$id") }
        if (BuildConfig.U1) Choice(Icons.Outlined.CellTower, "Remote access", if (s.printer.away.isEmpty()) "Not set up" else null) { close(); go("remote/$id") }
        if (s.printer.plug != null) {
            val known = here && PowerOff.known(s.snap); val wait = if (known) PowerOff.blocker(s.snap!!) else null
            when {
                s.powerStep != null -> Choice(Icons.Outlined.PowerSettingsNew, "Switching off", s.powerStep, false) {}
                s.switchedOff -> Choice(Icons.Outlined.PowerSettingsNew, "Turn on") { close(); repo.powerOn(id) }
                s.booting && s.link == Link.Offline -> Choice(Icons.Outlined.PowerSettingsNew, "Starting up", "The power is on", false) {}
                else -> {
                    if (!known && s.link == Link.Offline && s.power != Power.On) Choice(Icons.Outlined.PowerSettingsNew, "Turn on") { close(); repo.powerOn(id) }
                    Choice(Icons.Outlined.PowerSettingsNew, "Switch off", wait ?: if (known) null else "The printer can't confirm it's safe", wait == null, danger = true) { close(); off() }
                }
            }
        }
    }
}

@Composable
private fun Choice(icon: ImageVector, name: String, note: String? = null, enabled: Boolean = true, danger: Boolean = false, pick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = pick).heightIn(min = 56.dp).padding(24.dp, 8.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        val c = if (danger && enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface; val m = Modifier.alpha(if (enabled) 1f else 0.5f)
        Icon(icon, null, m, tint = c)
        Column { Text(name, m, color = c, style = MaterialTheme.typography.bodyLarge); note?.let { Quiet(it) } }
    }

/** The question before the power goes. Everything is checked again after the yes. */
@Composable
fun AskSwitchOff(s: PrinterState, close: () -> Unit) {
    val repo = LocalContext.current.repo; val id = s.printer.id; val plug = s.printer.plug ?: return
    when {
        !(s.link == Link.Online && PowerOff.known(s.snap)) -> Confirm("Switch off without checking?", "${s.printer.name} isn't reporting its state. It could be printing or still hot, and cutting power stops the fan that protects the nozzle." + (if (s.isU1) "" else " It can also damage the files on its Pi."), "Switch off anyway", true, close) { repo.powerOff(id, blind = true) }
        s.isU1 -> Confirm("Switch off ${s.printer.name}?", "Cuts the power at ${plug.name}.", "Switch off", true, close) { repo.powerOff(id, blind = false) }
        else -> Confirm("Switch off ${s.printer.name}?", "Shuts down its Pi first, then cuts the power at ${plug.name}. This takes about 20 seconds.", "Switch off", true, close) { repo.powerOff(id, blind = false) }
    }
}

/** Shows what the printer knew already, then has it look again. */
@Composable
fun UpdatesDialog(s: PrinterState, close: () -> Unit, web: () -> Unit) {
    val client = LocalContext.current.repo.client(s.printer.id)
    var found by remember { mutableStateOf<PrinterUpdates?>(null) }
    var looking by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(s.printer.id) {
        try {
            val first = client?.updates()
            if (first == null) note = "This printer has no list of updates. Look for new firmware on its own screen, or where its firmware came from."
            else {
                found = first
                if (s.snap?.busy == true) note = "It's printing, so this is what it found last time."
                else if (first.busy) note = "An update is being installed right now."
                else try { found = client.updates(again = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { note = "It couldn't look again just now, so this is what it found last time." }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { note = if (e is Unauthorized) "The printer didn't let this phone in." else "The printer didn't answer. Try again in a moment." }
        looking = false
    }
    AlertDialog(close, { TextButton(close) { Text("Close") } }, dismissButton = { if ((found?.waiting ?: 0) > 0) TextButton({ close(); web() }) { Text("Open web interface") } },
        title = { Text(s.printer.name) }, text = { UpdatesList(found, looking, note) })
}

@Composable
fun UpdatesList(found: PrinterUpdates?, looking: Boolean, note: String?) = Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
    if (looking) { LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("Looking for updates. This can take a minute.") }
    else if (found != null) Text(when (found.waiting) { 0 -> if (found.parts.any { it.trouble == "Couldn't be checked" }) "No updates found" else "Everything is up to date"; 1 -> "1 update is available"; else -> "${found.waiting} updates are available" }, style = MaterialTheme.typography.titleMedium)
    note?.let { Quiet(it) }
    found?.parts?.forEach { p ->
        Column {
            Text(p.name, style = MaterialTheme.typography.bodyLarge)
            if (p.next != null) Text(if (p.now.isEmpty()) p.next else "${p.now} → ${p.next}", color = LocalStateColors.current.warn, style = MaterialTheme.typography.bodyMedium)
            else Quiet(listOf(p.now, p.trouble ?: "Up to date").filter { it.isNotEmpty() }.joinToString(", "))
            if (p.next != null) p.trouble?.let { Quiet(it) }
        }
    }
    if ((found?.waiting ?: 0) > 0) Quiet("Updates are installed from the printer's web interface. Don't start one just before a print.")
}
