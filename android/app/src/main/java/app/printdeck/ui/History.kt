package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.ApiError
import app.printdeck.Link
import app.printdeck.Moonraker
import app.printdeck.PastPrint
import app.printdeck.PrintWatcher
import app.printdeck.PrinterState
import app.printdeck.Repo
import app.printdeck.Totals
import app.printdeck.fileTitle
import app.printdeck.repo
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.util.Date

private const val MANY = 25

@Composable
fun HistoryScreen(s: PrinterState, snack: SnackbarHostState, back: () -> Unit, printing: () -> Unit = back) {
    val c = LocalContext.current.repo.client(s.printer.id)
    var list by remember { mutableStateOf<List<PastPrint>>(emptyList()) }; var totals by remember { mutableStateOf<Totals?>(null) }
    var pages by remember { mutableIntStateOf(1) }; var more by remember { mutableStateOf(true) }; var busy by remember { mutableStateOf(true) }; var trouble by remember { mutableStateOf<String?>(null) }; var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(c, pages, again) {
        busy = true; trouble = null
        try {
            if (totals == null) totals = try { c?.totals() } catch (e: ApiError) { null }
            val new = c?.jobs((pages - 1) * MANY, MANY).orEmpty(); more = new.size == MANY
            // A print that ended meanwhile moves everything along by one.
            list = (list + new).distinctBy { it.id }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = if (e is ApiError && e.code == 404) "This printer keeps no history. Moonraker does once its configuration has a [history] section." else Repo.explain(e) }
        busy = false
    }
    Page("Print history", back, snack) {
        totals?.takeIf { it.prints > 0 }?.let { t -> Panel {
            PanelTitle(s.printer.name)
            if (list.any { it.meta != null }) Quiet("Tap a print to print it again. That works while its file is still on the printer.")
            Text("${t.prints} prints, ${PrintWatcher.duration(t.seconds)} of printing, %,.0f m of filament".format(t.filamentMm / 1000))
        } }
        var chosen by remember { mutableStateOf<PastPrint?>(null) }
        list.forEach { p -> PastRow(c, p, if (p.meta != null && s.snap != null && s.link == Link.Online) ({ chosen = p }) else null) }
        // Asks the printer about the file again, as it may have been replaced since.
        chosen?.let { p -> s.snap?.let { n -> StartDialog(s, n, p.file, null, { chosen = null }) { printing() } } }
        trouble?.let { Panel { Quiet(it); Secondary("Try again") { again++ } } }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (trouble == null) { if (list.isEmpty()) Quiet("Nothing has been printed yet."); if (more && list.isNotEmpty()) Secondary("Show older prints", Modifier.fillMaxWidth()) { pages++ } }
    }
}

@Composable
private fun PastRow(c: Moonraker?, p: PastPrint, again: (() -> Unit)?) = OnBox {
    Row(Modifier.fillMaxWidth().clip(corner(0.8f)).box(0.8f, edged = false).clickable(again != null, "Print again") { again?.invoke() }.padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        GrowingPrint(rememberThumb(c, p.meta), 1f, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            Text(fileTitle(p.file), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(p.words, color = when { p.good -> LocalStateColors.current.good; p.status == "cancelled" || p.status == "in_progress" -> LocalStateColors.current.warn; else -> MaterialTheme.colorScheme.error }, style = MaterialTheme.typography.labelLarge)
            Quiet(listOfNotNull(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date((p.began * 1000).toLong())), p.seconds.takeIf { it > 0 }?.let(PrintWatcher::duration), p.grams?.let { "%.0f g".format(it) } ?: p.filamentMm.takeIf { it > 0 }?.let { "%.1f m".format(it / 1000) }).joinToString(", "))
        }
    }
}
