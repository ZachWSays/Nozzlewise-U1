package app.printdeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.printdeck.Care
import app.printdeck.Link
import app.printdeck.PrinterState
import app.printdeck.repo
import kotlin.math.ceil

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaintenanceScreen(s: PrinterState, snack: SnackbarHostState, back: () -> Unit) {
    val repo = LocalContext.current.repo; val h = s.hours; val all = s.printer.care
    var edit by remember { mutableStateOf<Care?>(null) }; var add by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(s.printer.id, s.link == Link.Online) { repo.countHours(s.printer.id) }
    fun save(l: List<Care>) { repo.state(s.printer.id)?.printer?.let { repo.edit(it.copy(care = l)) } }
    Page("Maintenance", back, snack) {
        Panel {
            PanelTitle(s.printer.name)
            Quiet(if (h != null) "Has printed for %,d hours, by its own count.".format(h.toInt()) else if (s.link == Link.Online) "This printer keeps no history, so Nozzlewise can't count its hours." else "Its hours can be read once it's on.")
            Quiet("Nozzlewise counts printing hours and tells you when something is due.")
        }
        (if (h == null) all else all.sortedBy { it.left(h) }).forEach { c -> Panel {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(onClickLabel = "Change ${c.name}") { edit = c }) {
                    Text(c.name, style = MaterialTheme.typography.titleSmall)
                    if (h != null && c.due(h)) Text("Due now", color = LocalStateColors.current.warn, style = MaterialTheme.typography.labelLarge)
                    else Quiet(if (h == null) "Every ${c.every} hours" else ceil(c.left(h)).toInt().let { "In $it ${if (it == 1) "hour" else "hours"} of printing" })
                }
                Secondary("Done", enabled = h != null) { save(all.map { if (it == c) c.copy(since = h!!, told = false) else it }) }
            }
        } }
        Panel {
            PanelTitle("Add a reminder")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Care.ideas.filter { (n, _) -> all.none { it.name == n } }.forEach { i -> FilterChip(false, { add = i }, { Text(i.first) }, enabled = h != null) }; FilterChip(false, { add = "" to 100 }, { Text("Something else") }, enabled = h != null) }
            Quiet("The hours are only a place to start. Your printer's manual knows better.")
        }
    }
    add?.let { (n, e) -> CareDialog(n, e, null, { add = null }) { name, every -> save(all + Care(name, every, h!!)) } }
    edit?.let { c -> CareDialog(c.name, c.every, { save(all - c) }, { edit = null }) { name, every -> save(all.map { if (it == c) c.copy(name = name, every = every, told = c.told && h != null && c.copy(every = every).due(h)) else it }) } }
}

@Composable
private fun CareDialog(name: String, every: Int, remove: (() -> Unit)?, close: () -> Unit, save: (String, Int) -> Unit) {
    var n by remember { mutableStateOf(name) }; var e by remember { mutableStateOf("$every") }; val hours = e.toIntOrNull()?.takeIf { it in 1..20_000 }
    AlertDialog(close, { Button({ save(n.trim(), hours!!); close() }, enabled = n.isNotBlank() && hours != null, shape = buttonCorner()) { Text("Save") } }, title = { Text(if (remove == null) "Add a reminder" else "Change this reminder") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(n, { n = it.take(60) }, label = { Text("What to do") }, singleLine = true)
            OutlinedTextField(e, { e = it.filter(Char::isDigit).take(5) }, label = { Text("Every so many hours of printing") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
    }, dismissButton = { Row { if (remove != null) TextButton({ remove(); close() }) { Text("Remove") }; TextButton(close) { Text("Back") } } })
}
