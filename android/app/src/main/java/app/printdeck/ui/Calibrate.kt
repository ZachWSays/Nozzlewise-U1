package app.printdeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.printdeck.Calibration
import app.printdeck.Calibrator
import app.printdeck.Effort
import app.printdeck.Link
import app.printdeck.PrinterState
import app.printdeck.Tuning
import app.printdeck.repo
import kotlinx.coroutines.launch

/** The U1's calibrations, sorted by how much they need a person. Nothing starts without a question. */
@Composable
fun CalibrationScreen(s: PrinterState, snack: SnackbarHostState, back: () -> Unit) {
    val repo = LocalContext.current.repo; val id = s.printer.id; val n = s.snap.takeIf { s.link == Link.Online }; val t = n?.tuning
    val running by repo.calibrating.collectAsState(); val all by repo.calibrators.collectAsState(); val mine = all[id]
    var ask by remember { mutableStateOf<Calibration?>(null) }; var end by remember { mutableStateOf(false) }
    Page("Calibration", back, snack) {
        if (mine != null) Running(s, mine, id in running)
        else if (n == null) Panel { Quiet("The printer isn't answering. Calibrating is possible once it's on.") }
        else if (t?.running != null) Panel {
            PanelTitle(t.running!!.title); Text("The printer is in the middle of this.", style = MaterialTheme.typography.bodyLarge)
            Calibrator.words(t)?.let { Quiet(it) }
            Quiet(if (t.ends) "It was started somewhere else, such as on its screen, or before the app was closed. Go on there, or end it here." else "It ends by itself.")
            if (t.ends) Secondary("End it", danger = true) { end = true }
        }
        else n.noCalibration(Calibration.Level)?.let { Panel { Text(it, style = MaterialTheme.typography.bodyLarge) } }
        if (id !in running) Effort.entries.forEach { e -> Panel {
            PanelTitle(e.title); Quiet(e.about)
            Calibration.entries.filter { it.effort == e && (it != Calibration.Motor || t?.motor == true) }.forEach { c ->
                val can = n != null && t?.running == null && n.noCalibration(Calibration.Level) == null
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium); Quiet(c.why); Quiet("${c.time} ${c.takes}.")
                    }
                    Secondary("Start", enabled = can) { ask = c }
                }
            }
        } }
    }
    ask?.let { c -> StartCalibration(s, c, { ask = null }) { bed, nozzles -> repo.calibrate(id, c, bed, nozzles) } }
    if (end) Confirm("End ${t?.running?.title ?: "it"}?", "Only if nobody is working at the printer. It may move when it ends, and nothing new is saved.", "End it", true, { end = false }) { repo.command(id, "Ended") { endCalibration() } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartCalibration(s: PrinterState, c: Calibration, close: () -> Unit, go: (Int, List<Int>) -> Unit) {
    val n = s.snap; val loaded = (0..3).filter { n?.noFlow(it) == null }
    // The bed as warm as for what is loaded.
    val types = n?.spools?.slots.orEmpty().filter { it.present }.map { it.type.uppercase() }
    var bed by remember { mutableStateOf(if (types.any { it.startsWith("ABS") || it.startsWith("ASA") }) 100 else if (types.any { it.startsWith("PETG") || it.startsWith("PCTG") }) 80 else 60) }
    var chosen by remember { mutableStateOf(loaded.toSet()) }; val why = n?.noCalibration(c, chosen.sorted())
    AlertDialog(close, { Button({ close(); go(bed, chosen.sorted()) }, enabled = n != null && why == null, shape = buttonCorner()) { Text("Start") } }, title = { Text(c.title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(c.before, style = MaterialTheme.typography.bodyLarge)
            if (c == Calibration.Level) {
                Text("Measure it as warm as you print:", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Calibrator.BEDS.forEach { (name, warm) -> FilterChip(bed == warm, { bed = warm }, { Text("$name, $warm°") }) } }
            }
            if (c == Calibration.Flow) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (0..3).forEach { i -> FilterChip(i in chosen, { chosen = if (i in chosen) chosen - i else chosen + i }, { Text("Nozzle ${i + 1}") }, enabled = i in loaded) } }
                (0..3).filter { it !in loaded }.mapNotNull { n?.noFlow(it) }.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            if (why != null) Text(why, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Text("The printer moves${if (c in HOT) " and gets hot" else ""}. ${if (c == Calibration.Level || c == Calibration.Offsets || c == Calibration.Screws || c == Calibration.Flow) "You can stop it here." else "Once it measures, it can't be stopped from here."} The app says when it's done.", style = MaterialTheme.typography.bodyMedium)
        }
    }, dismissButton = { TextButton(close) { Text("Back") } })
}
private val HOT = setOf(Calibration.Level, Calibration.Flow, Calibration.Offsets)

/** What this phone is running, or how it went. */
@Composable
private fun Running(s: PrinterState, k: Calibrator, on: Boolean) {
    val repo = LocalContext.current.repo; val at by k.at.collectAsState(); val t = s.snap?.tuning ?: Tuning(); val scope = rememberCoroutineScope()
    var tapped by remember(at.ask, t.screws, t.corner) { mutableStateOf(false) }; var trouble by remember(at.ask, t.screws, t.corner) { mutableStateOf<String?>(null) }
    fun next() { tapped = true; trouble = null; scope.launch { trouble = k.next(); if (trouble != null) tapped = false } }
    Panel {
        val end = at.end; val ask = at.ask; PanelTitle(k.what.title)
        if (end != null) {
            Text(if (end.good) "Done" else if (end.stopped) "Stopped" else "It didn't work", color = if (end.good) LocalStateColors.current.good else LocalStateColors.current.warn, style = MaterialTheme.typography.titleLarge)
            Text(end.text, style = MaterialTheme.typography.bodyLarge)
            if (k.what == Calibration.Offsets && !end.good) Quiet("If the steel plate is off, put it back on before you print.")
            Primary("OK", Modifier.fillMaxWidth(), !on) { repo.calibrated(s.printer.id) }
            return@Panel
        }
        val turning = ask == Calibrator.Ask.Turn && t.screws == "adjust_wait_manual"
        Text(if (at.stopping) "Stopping" else if (ask == Calibrator.Ask.Turn && !turning) "The printer is measuring" else at.step, style = MaterialTheme.typography.titleLarge)
        if (at.stopping) Quiet("The printer finishes what it's doing first.") else when {
            ask is Calibrator.Ask.Wipe -> {
                Text("Nozzle ${ask.nozzle + 1} is at the front, and it's hot. Brush the old filament off its tip with the brass brush, then take your hands away.", style = MaterialTheme.typography.bodyLarge)
                Primary("It's clean, go on", Modifier.fillMaxWidth(), !tapped) { next() }
            }
            ask is Calibrator.Ask.PlateOff -> {
                if (ask.again) Text("The printer still feels the plate.", color = LocalStateColors.current.warn, style = MaterialTheme.typography.bodyLarge)
                Text("The nozzles are measured on the bare bed. The bed may be hot: lift the plate at its edge, then take your hands away.", style = MaterialTheme.typography.bodyLarge)
                Primary("The plate is off, go on", Modifier.fillMaxWidth(), !tapped) { next() }
            }
            turning -> {
                Corners(t.corner); val off = t.off
                Text("Yellow wheel under the bed, ${Tuning.corner(t.corner)}", style = MaterialTheme.typography.titleMedium)
                Text(Calibrator.turn(t), Modifier.fillMaxWidth(), color = if (off != null && Math.abs(off) <= t.near) LocalStateColors.current.good else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                if (off != null) Text("%.2f mm off".format(java.util.Locale.US, Math.abs(off)), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Quiet("Turn a little at a time. The printer keeps measuring, so wait for the new number. If it grows, turn the other way.")
                Primary("Next corner", Modifier.fillMaxWidth(), !tapped) { next() }
            }
            else -> Calibrator.words(t)?.let { Quiet(it) }
        }
        trouble?.let { Text(it, color = LocalStateColors.current.warn, style = MaterialTheme.typography.bodyLarge) }
        if (s.link != Link.Online) Text("Can't reach the printer right now. It goes on by itself.", color = LocalStateColors.current.warn, style = MaterialTheme.typography.bodyLarge)
        if (at.stops) Secondary("Stop", Modifier.fillMaxWidth(), !at.stopping, danger = true) { k.stop() } else Quiet("This part can't be stopped from here. For trouble there's the emergency stop on the printer's page.")
        if (ask == null) Quiet("You can leave this page. It goes on, and the app tells you when it needs you or is done.")
    }
}

/** The bed from above, with the wheel to turn. */
@Composable
private fun Corners(n: Int) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    listOf(listOf(4, 3), listOf(1, 2)).forEach { r -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { r.forEach { c ->
        val on = c == n; val m = MaterialTheme.colorScheme
        Text(Tuning.corner(c).replaceFirstChar { it.uppercase() }, Modifier.weight(1f).clip(buttonCorner()).box(fill = if (on) m.primary else m.surfaceContainerHighest).padding(8.dp, 14.dp), color = if (on) m.onPrimary else m.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    } } }
}

/** On the printer's page while it calibrates, or waits for someone. */
@Composable
fun CalibrationNote(s: PrinterState, open: () -> Unit) {
    val all by LocalContext.current.repo.calibrators.collectAsState(); val k = all[s.printer.id]; val t = s.snap?.tuning
    val at = k?.at?.collectAsState()?.value; val what = k?.what ?: t?.running ?: return
    Panel(Modifier.clip(corner()).clickable(onClick = open)) {
        PanelTitle(what.title)
        Text(at?.let { a -> a.end?.let { if (it.good) "Done" else if (it.stopped) "Stopped" else "It didn't work" } ?: if (a.ask != null) "Needs you: ${a.step}" else a.step } ?: "The printer is in the middle of this", color = if (at?.ask != null) LocalStateColors.current.warn else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        Quiet("Tap to open")
    }
}
