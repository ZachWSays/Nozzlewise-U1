package app.printdeck.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.printdeck.Extra
import app.printdeck.Form
import app.printdeck.Ghost
import app.printdeck.Inside
import app.printdeck.Mod
import app.printdeck.Placed
import app.printdeck.Role
import app.printdeck.Turn
import app.printdeck.Turned
import kotlin.math.roundToInt

/** The shapes over the model on the bench while they are being changed. [tell] hears of every change that counts. */
class Molding(private val turned: Turned, private val percent: Double, private val placed: Placed, before: List<Mod>, private val tell: (List<Mod>) -> Unit) : Hands {
    var all by mutableStateOf(before); private set
    var at by mutableIntStateOf(0)
    val now: Mod? get() = all.getOrNull(at)
    init { if (before.isEmpty()) add() }

    private fun set(m: Mod, say: Boolean = true) { all = all.mapIndexed { i, it -> if (i == at) m else it }; if (say) tell(all) }
    private fun stands(m: Mod) = m.stands(turned, percent)
    private fun move(s: DoubleArray, say: Boolean = true) { now?.let { set(it.put(s, turned, percent), say) } }
    /** A new box in the middle, which changes nothing yet. */
    fun add() {
        val side = DoubleArray(3) { (placed.size[it] * 0.5).coerceIn(4.0, 60.0) }; val s = DoubleArray(12) { i -> if (i >= 9) placed.size[i - 9] / 2 else if (i % 4 == 0) side[i / 3] else 0.0 }
        all = all + Mod(Form.Box, Role.Zone, emptyList()).put0(s); at = all.lastIndex; tell(all)
    }
    private fun Mod.put0(s: DoubleArray) = copy(at = List(12) { 0.0 }).put(s, turned, percent)
    fun remove() { all = all.filterIndexed { i, _ -> i != at }; at = at.coerceIn(0, maxOf(0, all.lastIndex)); tell(all) }
    fun form(f: Form) { now?.let { set(it.copy(form = f, shape = null)) } }
    fun role(r: Role) { now?.let { set(it.copy(role = r)) } }
    fun extra(f: (Extra) -> Extra) { now?.let { set(it.copy(extra = f(it.extra))) } }
    val size get() = now?.let { Mod.size(stands(it)) } ?: DoubleArray(3)
    fun sized(mm: List<Double>) { val m = now ?: return; val s = stands(m); val was = Mod.size(s); move(DoubleArray(12) { i -> if (i < 9 && was[i / 3] > 0) s[i] * mm[i / 3] / was[i / 3] else s[i] }) }
    /** How far its underside is from the bed. */
    val low get() = now?.let { Mod.box(stands(it))[2] } ?: 0.0
    val top get() = placed.size[2]
    fun lift(mm: Double) { val s = stands(now ?: return); val by = mm - Mod.box(s)[2]; s[11] += by; move(s) }
    /** Around its own middle. */
    fun turn(t: Turn) { val s = stands(now ?: return); val o = s.copyOf(); for (r in 0..2) { o[3 * r] = t.x(s[3 * r], s[3 * r + 1], s[3 * r + 2]); o[3 * r + 1] = t.y(s[3 * r], s[3 * r + 1], s[3 * r + 2]); o[3 * r + 2] = t.z(s[3 * r], s[3 * r + 1], s[3 * r + 2]) }; move(o) }

    fun ghosts() = all.mapIndexedNotNull { i, m -> Ghost.of(m, stands(m), placed.spots[0], i == at) }

    private var from: DoubleArray? = null
    override fun take(o: DoubleArray, d: DoubleArray, on: Pair<Double, Double>?): Boolean {
        val spot = placed.spots[0]; val p = doubleArrayOf(o[0] - spot.x, o[1] - spot.y, o[2])
        val hits = all.indices.mapNotNull { i -> Mod.hit(stands(all[i]), p, d)?.let { i to it } }; val n = hits.find { it.first == at } ?: hits.minByOrNull { it.second } ?: return false
        at = n.first; from = stands(all[at]); return true
    }
    override fun drag(x: Double, y: Double) { val s = (from ?: return).copyOf(); s[9] = (s[9] + x).coerceIn(0.0, placed.size[0]); s[10] = (s[10] + y).coerceIn(0.0, placed.size[1]); move(s, false) }
    override fun drop() { from = null; tell(all) }
}

/** What there is to choose for a shape. [nozzles] has a name for each nozzle to choose from, or nothing with only one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModPanel(m: Molding, nozzles: List<String>, supports: Boolean, modifier: Modifier, turnOn: () -> Unit, close: () -> Unit) = Column(modifier) {
    val now = m.now; var sizing by remember { mutableStateOf(false) }; val gap = Arrangement.spacedBy(8.dp)
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(16.dp, 12.dp, 16.dp, 4.dp), Arrangement.spacedBy(10.dp)) {
        if (m.all.size > 1) FlowRow(horizontalArrangement = gap) { m.all.forEachIndexed { i, x -> FilterChip(i == m.at, { m.at = i }, { Text("${i + 1}. ${x.form.label}") }) } }
        if (now == null) Quiet("There is no shape over this model. Add one to change what is inside it.")
        else {
            PanelTitle("Shape")
            FlowRow(horizontalArrangement = gap) { Form.entries.filter { it != Form.File || now.form == it }.forEach { f -> FilterChip(now.form == f, { m.form(f) }, { Text(f.label) }) } }
            Quiet("Drag it in the picture, or set its size.")
            val (a, b, c) = m.size.map(::mm)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Size"); Text("$a x $b x $c mm", style = MaterialTheme.typography.titleMedium) }; Secondary("Change") { sizing = true } }
            val high = m.top.toFloat().coerceAtLeast(1f)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text("Height"); Slider(m.low.toFloat().coerceIn(-high, high), { m.lift((it * 10).roundToInt() / 10.0) }, Modifier.weight(1f).semantics { contentDescription = "How high the shape is" }, valueRange = -high / 2..high); Text("${mm(m.low)} mm", Modifier.widthIn(min = 64.dp)) }
            PanelTitle("Inside this shape")
            FlowRow(horizontalArrangement = gap) { ROLES.forEach { (r, w) -> FilterChip(now.role == r, { m.role(r) }, { Text(w) }) } }
            val x = now.extra
            when (now.role) {
                Role.Zone -> {
                    MorePick("Infill", x.infill?.let { "$it%" }, INFILL.map { "$it%" }) { n -> m.extra { it.copy(infill = n?.let(INFILL::get)) } }
                    MorePick("Walls", x.walls?.toString(), (1..12).map { "$it" }) { n -> m.extra { it.copy(walls = n?.plus(1)) } }
                    if (nozzles.size > 1) MorePick("Filament", x.nozzle?.let { nozzles.getOrNull(it) ?: "Nozzle ${it + 1}" }, nozzles) { n -> m.extra { it.copy(nozzle = n) } }
                    MorePick("Speed", x.speed?.let { "$it%" }, SPEED.map { "$it%" }) { n -> m.extra { it.copy(speed = n?.let(SPEED::get)) } }
                    if (x.own.isNotEmpty()) Quiet("Its file also sets ${x.own.keys.map { OWN[it] ?: it }.sorted().joinToString(" and ")} here. That stays.")
                    if (now.idle) Quiet("Nothing is different inside it yet. Change at least one of these.")
                }
                Role.Cut -> Quiet("What is inside the shape isn't printed. Walls go around the hole.")
                else -> { Quiet(if (now.role == Role.Block) "No supports are put where this shape is." else "What hangs over inside this shape gets supports, also where they wouldn't be put otherwise.")
                    if (!supports) Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically) { Quiet("Supports are off, so this does nothing now.", Modifier.weight(1f)); Secondary("Turn on", onClick = turnOn) } }
            }
            Row(Modifier.fillMaxWidth(), gap) { Secondary("Turn 15°", Modifier.weight(1f)) { m.turn(Turn.about(2, 15)) }; Secondary("Tip over", Modifier.weight(1f)) { m.turn(Turn.about(0, 90)) }
                IconButton(m::remove, Modifier.align(Alignment.CenterVertically)) { Icon(Icons.Outlined.DeleteOutline, "Take this shape away") } }
        }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) { Secondary(if (m.all.isEmpty()) "Add a shape" else "Add another", Modifier.weight(1f), m.all.size < Mod.MOST, onClick = m::add); Primary("Done", Modifier.weight(1.3f), onClick = close) }
    if (sizing && now != null) ShapeSize(m.size, { sizing = false }, m::sized)
}

private fun mm(d: Double) = String.format(java.util.Locale.ROOT, "%.1f", d).removeSuffix(".0")
private val ROLES = listOf(Role.Zone to "Change settings", Role.Cut to "Cut a hole", Role.Block to "No supports", Role.Hold to "Add supports")
private val INFILL = listOf(0, 5, 10, 15, 20, 25, 30, 40, 50, 60, 70, 80, 90, 100); private val SPEED = listOf(25, 50, 75, 125, 150)
private val OWN = mapOf("sparse_infill_pattern" to "the infill's pattern", "top_shell_layers" to "the top layers", "bottom_shell_layers" to "the bottom layers")

/** A choice that starts at "As the model", which is null. */
@Composable
private fun MorePick(what: String, now: String?, all: List<String>, pick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }; val same = "As the model"
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text(what, Modifier.weight(1f)); Box { Secondary(now ?: same) { open = true }
        DropdownMenu(open, { open = false }) { DropdownMenuItem({ Text(same) }, { open = false; pick(null) }); all.forEachIndexed { i, n -> DropdownMenuItem({ Text(n) }, { open = false; pick(i) }) } } } }
}

@Composable
private fun ShapeSize(size: DoubleArray, close: () -> Unit, set: (List<Double>) -> Unit) {
    var typed by remember { mutableStateOf(size.map { mm(it) }) }; val to = typed.mapIndexed { i, t -> if (t == mm(size[i])) size[i] else Size.read(t)?.takeIf { it in 0.1..2000.0 } }
    AlertDialog(close, title = { Text("Size of the shape") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        listOf("Width (mm)", "Depth (mm)", "Height (mm)").forEachIndexed { i, name -> OutlinedTextField(typed[i], { t -> typed = typed.mapIndexed { j, was -> if (j == i) t else was } }, Modifier.fillMaxWidth(), label = { Text(name) }, singleLine = true, isError = to[i] == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) }
    } }, confirmButton = { Button({ set(to.map { it!! }); close() }, enabled = null !in to, shape = buttonCorner()) { Text("Set size") } }, dismissButton = { TextButton(close) { Text("Back") } })
}
