package app.printdeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as Kind
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.printdeck.Bed
import app.printdeck.Form
import app.printdeck.Ghost
import app.printdeck.Inside
import app.printdeck.Layout
import app.printdeck.Mod
import app.printdeck.Placed
import app.printdeck.Pose
import app.printdeck.Role
import app.printdeck.Tested
import app.printdeck.Trial
import app.printdeck.Tryout
import app.printdeck.Turn
import app.printdeck.Turned

/** All calibration prints, with the ones that wait for an answer first. */
@Composable
fun TrialList(tested: List<Tested>, filament: String, done: Set<Trial>, enabled: Boolean, u1: Boolean, judge: (Tested) -> Unit, forget: (Tested) -> Unit, start: (Trial) -> Unit) {
    var own by remember { mutableStateOf(false) }; val day = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
    if (tested.isNotEmpty()) Panel {
        PanelTitle("Printed. Which part looks best?")
        tested.forEach { t -> Entry(t.tryout.trial.label, "${if (t.tryout.trial.filament) t.filament else t.printer}, ${Inside.trim(t.tryout.nozzle)} mm, ${day.format(java.util.Date(t.at))}", true, { judge(t) }) { IconButton({ forget(t) }) { Icon(Icons.Outlined.Close, "Take ${t.tryout.trial.label} off this list", tint = MaterialTheme.colorScheme.onSurfaceVariant) } } }
    }
    for (kind in listOf(true, false)) Panel {
        PanelTitle(if (kind) "For ${filament.substringBefore(" @")}" else "For the printer"); val next = if (kind) Trial.entries.firstOrNull { it.filament && it !in done } else null
        Trial.entries.filter { it.filament == kind }.forEach { t -> Entry(t.label, t.about + (if (t in done) ". Done" else if (t == next) (if (done.isEmpty()) ". Start here" else ". Next") else ""), enabled, { if (t == Trial.Ringing && u1) own = true else start(t) }) { if (t in done) Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary); Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.padding(12.dp), MaterialTheme.colorScheme.onSurfaceVariant) } }
        Quiet(if (kind) if (done.containsAll(Trial.entries.filter { it.filament })) "All done. You can do any of them again." else "Go from the top down, and stop wherever you like. You see what it prints before you send it, and the app keeps the result for you." else "The app shows the result and where it goes. It never changes the printer's own settings.")
    }
    if (own) AlertDialog({ own = false }, { TextButton({ own = false }) { Text("Close") } }, title = { Text("The U1 measures this itself") }, text = { Text("It has a sensor for it, which is more exact than a print. Open the U1 on the Printers tab, then Control, Calibration, and choose the vibration calibration there.") })
}

@Composable
private fun Entry(title: String, below: String, enabled: Boolean, open: () -> Unit, end: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().clickable(enabled, role = Kind.Button, onClick = open), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Text(title, style = MaterialTheme.typography.titleSmall); Quiet(below) }; end()
}

/** What the calibration print on the bed tries. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrialPanel(t: Tryout, wide: Boolean, enabled: Boolean, u1: Boolean, steps: (Boolean) -> Unit) = Panel {
    val k = t.trial; PanelTitle(k.about)
    Text((if (k == Trial.Flow || k == Trial.Fit) "" else "From the bottom up: ") + t.values.joinToString(", ") { k.words(it) })
    if (k != Trial.Fit && k != Trial.Corners) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(!wide, { steps(false) }, { Text("Small steps") }, enabled = enabled); FilterChip(wide, { steps(true) }, { Text("Large steps") }, enabled = enabled) }
    Quiet("When it's printed, open Calibration prints again and pick the part that looks best. " + k.look)
    if (k == Trial.Advance || k.reads) Quiet("The print changes this on the printer as it goes and sets it back at the end. If you stop it early, restart Klipper or switch the printer off and on.")
    if (k == Trial.Advance && u1) Quiet(MEASURES)
}
private const val MEASURES = "When \"Flow calibration\" is ticked for a print, the U1 measures pressure advance itself and uses that instead of the saved one."

/** Asks which part came out best, and answers with what to keep for the filament, or null when there is nothing to keep. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Judge(t: Tested, own: Boolean, bed: Bed?, u1: Boolean, beside: Boolean, most: Dp, again: () -> Unit, done: (Map<String, String>?) -> Unit) {
    val k = t.tryout.trial; var best by remember(t) { mutableStateOf<Int?>(null) }; val table = bed ?: remember { Bed(0.0, 0.0, 220.0, 220.0, 220.0) }
    val (model, turned, placed) = remember(t, table) { val m = t.tryout.model(); val r = Turned.of(m.mesh, Turn()); Triple(m, r, Placed.of(r, Pose(), table, Layout.NEAR)) }; val spot = placed.spots[0]; val size = placed.size.toList()
    val parts = remember(t) { t.tryout.values.indices.map { t.tryout.part(it, size) } }; val box = remember { Mod(Form.Box, Role.Zone, List(12) { 0.0 }) }
    val picture: @Composable (Modifier) -> Unit = { mod -> View3d(table, model.mesh, turned, placed, 100.0, null, 0, Finger.Look, mod, plain = 0xBDB5CC, ghosts = best?.let { listOfNotNull(Ghost.of(box, parts[it], spot, strong = true)) }.orEmpty()) { o, d ->
        val p = doubleArrayOf(o[0] - spot.x, o[1] - spot.y, o[2]); parts.indices.mapNotNull { i -> Mod.hit(parts[i], p, d)?.let { i to it } }.minByOrNull { it.second }?.let { best = it.first } } }
    val tools: @Composable (Modifier) -> Unit = { mod -> Column(mod) {
        val v = best?.let(t.tryout.values::get); val new = v?.let { t.tryout.change(it, t.was) }
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(16.dp, 12.dp, 16.dp, 4.dp), Arrangement.spacedBy(10.dp)) {
            PanelTitle("Which part looks best?"); Quiet(k.look + " Tap it in the picture or here" + (if (k == Trial.Flow || k == Trial.Fit) "." else ". The first is at the bottom."))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { t.tryout.values.forEachIndexed { i, x -> FilterChip(i == best, { best = i }, { Text((if (k.numbered) "${i + 1}:  " else "") + k.words(x)) }) } }
            if (new != null) Text(new.second.let { was -> if (was == null) "${new.first}: ${new.third}" else if (was == new.third) "${new.first} stays ${new.third}" else "${new.first} now $was, then ${new.third}" }, style = MaterialTheme.typography.titleMedium)
            if (new != null && k == Trial.Fastest) Quiet("A little less than the part you picked, as a real print has colder moments.")
            if (new != null) Quiet((if (own) "Kept in ${t.filament}." else "Kept in your own copy of ${t.filament}, under Custom.") + (if (k == Trial.Heat) "" else " It counts for ${Inside.trim(t.tryout.nozzle)} mm nozzles."))
            if (new != null && k == Trial.Advance && u1) Quiet(MEASURES)
            if (v != null && !k.filament) Text(k.advice(v))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) { Secondary("Print again", Modifier.weight(1f), onClick = again)
            Primary(if (!k.filament) "Done" else new?.let { "Save ${it.third}" } ?: "Save", Modifier.weight(1.3f), v != null) { done(if (k.filament) t.tryout.found(v!!, t.was) else null) } }
    } }
    if (beside) Row(Modifier.fillMaxSize()) { picture(Modifier.weight(1f).fillMaxHeight()); tools(Modifier.width(400.dp).fillMaxHeight()) }
    else Column(Modifier.fillMaxSize()) { picture(Modifier.fillMaxWidth().weight(1f)); tools(Modifier.fillMaxWidth().heightIn(max = most)) }
}
