package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.printdeck.Inside
import app.printdeck.Knife
import app.printdeck.Mesh
import app.printdeck.Pinning
import app.printdeck.Pins
import app.printdeck.Placed
import app.printdeck.Slash
import app.printdeck.Turned
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** Where and how the model on the bench is going to be cut. Nothing happens to it before the owner says so. */
class Cutting(val mesh: Mesh, val turned: Turned, val percent: Double, private val placed: Placed) {
    var axis by mutableIntStateOf(2); private set
    val size get() = placed.size[axis]
    /** In mm from the lower, left or front side. */
    var at by mutableDoubleStateOf(placed.size[2] / 2); private set
    /** Which halves stay: both (0), the lower, left or front one (1), or the other (2). */
    var keep by mutableIntStateOf(0)
    var pins by mutableStateOf(false); private set
    var loose by mutableStateOf(false)
    var wide by mutableDoubleStateOf(5.0); var deep by mutableDoubleStateOf(6.0); var gap by mutableDoubleStateOf(0.15); var wanted by mutableIntStateOf(2)
    /** What fits here, once it has been worked out, and where the pins go. */
    var room by mutableStateOf<Pinning?>(null); var spots by mutableStateOf<List<Pair<Double, Double>>>(emptyList())
    /** The first time, the size is chosen to suit the model. */
    var fitting = true
    val slash get() = Slash(axis, at)
    fun lie(n: Int) { if (n == axis) return; axis = n; at = size / 2; loose = n != 2 }
    fun go(mm: Double) { at = ((mm.coerceIn(least, size - least)) * 100).roundToInt() / 100.0 }
    fun pinned(on: Boolean) { pins = on }
    private val least get() = min(0.2, size / 4)
    val with get() = pins && keep == 0
    fun pins() = if (with && spots.isNotEmpty()) Pins(spots, wide, deep, gap, loose) else null

    fun knife(): Knife { val s = placed.spots[0]; return Knife(axis, (if (axis == 0) s.x else if (axis == 1) s.y else 0.0) + at, keep != 2, keep != 1) }
    /** A frame around the model where the cut is, as a strip. */
    fun frame(): FloatArray {
        val s = placed.spots[0]; val low = doubleArrayOf(s.x, s.y, 0.0); val (a, b) = slash.across; val out = ArrayList<Float>(); val wide = (placed.size.max() * 0.012).coerceIn(0.4, 2.0); val off = wide * 2
        for ((i, j) in listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1, 0 to 0)) for (by in listOf(off, off + wide)) { val p = DoubleArray(3); p[axis] = low[axis] + at; p[a] = low[a] + (if (i == 0) -by else placed.size[a] + by); p[b] = low[b] + (if (j == 0) -by else placed.size[b] + by); p.forEach { out += it.toFloat() } }
        return out.toFloatArray()
    }
    companion object { val WIDTHS = listOf(2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0, 12.0); val DEPTHS = listOf(3.0, 4.0, 6.0, 8.0, 10.0, 15.0)
        val GAPS = listOf(0.1 to "Tight", 0.15 to "Normal", 0.25 to "Easy") }
}

/** What there is to choose before cutting. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CutPanel(c: Cutting, modifier: Modifier, busy: Boolean, note: String?, close: () -> Unit, cut: () -> Unit) = Column(modifier) {
    LaunchedEffect(c.axis, c.at, c.with, c.loose, c.wide, c.deep, c.gap, c.wanted) {
        c.room = null; if (!c.with) return@LaunchedEffect
        kotlinx.coroutines.delay(250); val s = c.slash
        fun look(w: Double, d: Double) = Pinning(c.mesh, c.turned, c.percent, s, w, d, c.gap, c.loose).let { it to it.best(c.wanted) }
        val (p, at, size) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (c.fitting) for ((w, d) in listOf(6.0 to 8.0, 5.0 to 6.0, 4.0 to 6.0, 3.0 to 4.0, 2.0 to 3.0)) { val (a, b) = look(w, d); if (b.size >= c.wanted || w == 2.0) return@withContext Triple(a, b, w to d) }
            val (a, b) = look(c.wide, c.deep); Triple(a, b, null)
        }
        // Setting the size starts this once more, with the same outcome.
        if (size != null) { c.fitting = false; c.wide = size.first; c.deep = size.second }
        c.spots = at; c.room = p
    }
    val sides = listOf("left" to "right", "front" to "back", "bottom" to "top")[c.axis]; fun big(s: String) = s.replaceFirstChar { it.uppercase() }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(16.dp, 12.dp, 16.dp, 4.dp), Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(2 to "Top and bottom", 0 to "Left and right", 1 to "Front and back").forEach { (n, w) -> FilterChip(c.axis == n, { c.lie(n) }, { Text(w) }, enabled = !busy) } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val step = if (c.size < 10) 0.1 else 0.5
            Secondary("−", Modifier.width(56.dp).semantics { contentDescription = "Cut nearer to the ${sides.first}" }, !busy) { c.go(c.at - step) }
            Slider(c.at.toFloat(), { c.go((it * 10).roundToInt() / 10.0) }, Modifier.weight(1f).semantics { contentDescription = "Where to cut" }, !busy, 0f..c.size.toFloat())
            Secondary("+", Modifier.width(56.dp).semantics { contentDescription = "Cut nearer to the ${sides.second}" }, !busy) { c.go(c.at + step) }
        }
        Quiet("%.1f mm from the ${sides.first}, of %.1f mm".format(c.at, c.size))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("Keep", Modifier.align(Alignment.CenterVertically)); listOf("Both", big(sides.first), big(sides.second)).forEachIndexed { i, w -> FilterChip(c.keep == i, { c.keep = i }, { Text(w) }, enabled = !busy) } }
        if (c.keep == 0) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Pins"); if (!c.pins) Quiet("Round pins and holes that line the halves up when you put them back together.") }
                Switch(c.pins, { c.pinned(it) }, Modifier.semantics { contentDescription = "Pins" }, enabled = !busy)
            }
            if (c.pins) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(!c.loose, { c.loose = false }, { Text("On the ${sides.first} half") }, enabled = !busy); FilterChip(c.loose, { c.loose = true }, { Text("Loose") }, enabled = !busy) }
                Quiet(if (c.loose) "Both halves get holes, and the pins are put on the bed as models of their own." else "The ${sides.first} half gets the pins and the ${sides.second} half the holes." + if (c.axis != 2) " They stick out sideways, so lay that half down before printing, or choose Loose." else "")
                val p = c.room
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("How many"); Text(if (p == null) "Finding room" else "${c.spots.size}", style = MaterialTheme.typography.titleMedium) }
                    Secondary("−", Modifier.width(56.dp).semantics { contentDescription = "One pin fewer" }, !busy && c.wanted > 1) { c.wanted-- }
                    Secondary("+", Modifier.width(56.dp).semantics { contentDescription = "One pin more" }, !busy && c.wanted < 12) { c.wanted++ }
                }
                if (p != null) {
                    if (c.spots.isEmpty()) Text(if (p.short) "One of the halves is too thin for pins this long. Make them shorter, or cut somewhere else." else "There's no room for a pin here. Make them thinner or shorter, or cut somewhere else.", color = onPage(MaterialTheme.colorScheme.error))
                    else if (c.spots.size < c.wanted) Quiet("There's room for ${c.spots.size} of this size.")
                    if (!p.short && p.section.shapes.isNotEmpty()) { CutPicture(c, p, !busy); Quiet("The cut, seen from the ${if (c.axis == 1) sides.first else sides.second}. Tap to add a pin, or tap one to take it away.") }
                }
                fun mm(d: Double) = "${Inside.trim(d)} mm"
                Pick("Width", mm(c.wide), Cutting.WIDTHS.map(::mm), !busy) { n -> c.fitting = false; c.wide = Cutting.WIDTHS[n] }
                Pick("Length in each half", mm(c.deep), Cutting.DEPTHS.map(::mm), !busy) { n -> c.fitting = false; c.deep = Cutting.DEPTHS[n] }
                val fit = { g: Double -> Cutting.GAPS.first { it.first == g }.let { (v, w) -> "$w, ${mm(v)} around" } }
                Pick("Fit", fit(c.gap), Cutting.GAPS.map { fit(it.first) }, !busy) { n -> c.gap = Cutting.GAPS[n].first }
            }
        }
        note?.let { Quiet(it) }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) { Secondary("Back", Modifier.weight(1f), !busy, onClick = close); Primary(if (busy) "Cutting" else "Cut here", Modifier.weight(1.3f), !busy && (!c.with || c.room != null && c.spots.isNotEmpty()), onClick = cut) }
}

@Composable
private fun Pick(what: String, now: String, all: List<String>, enabled: Boolean, pick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text(what, Modifier.weight(1f)); Box { Secondary(now, enabled = enabled) { open = true }; DropdownMenu(open, { open = false }) { all.forEachIndexed { i, n -> DropdownMenuItem({ Text(n) }, { open = false; pick(i) }) } } } }
}

/** The cut from straight on, with the pins in it. */
@Composable
private fun CutPicture(c: Cutting, p: Pinning, enabled: Boolean) {
    // From the front, left to right goes across and the height up, which are the other way around in the cut.
    val swap = c.axis == 1; fun Pair<Double, Double>.seen() = if (swap) second to first else this
    val all = p.section.shapes.flatMap { l -> l.map { r -> r.map { it.seen() } } }; val x0 = all.minOf { l -> l.minOf { it.first } }; val x1 = all.maxOf { l -> l.maxOf { it.first } }; val y0 = all.minOf { l -> l.minOf { it.second } }; val y1 = all.maxOf { l -> l.maxOf { it.second } }
    val ink = MaterialTheme.colorScheme; val spots = c.spots; val high = 170.dp; val text = LocalQuiets.current.text
    fun scale(w: Float, h: Float) = min((w - 24) / (x1 - x0).coerceAtLeast(0.1), (h - 24) / (y1 - y0).coerceAtLeast(0.1))
    Canvas(Modifier.fillMaxWidth().height(high).semantics { contentDescription = "The cut with ${spots.size} pins" }.pointerInput(p, enabled) {
        if (enabled) detectTapGestures { o -> val k = scale(size.width.toFloat(), size.height.toFloat()); val at = ((x0 + x1) / 2 + (o.x - size.width / 2) / k to (y0 + y1) / 2 - (o.y - size.height / 2) / k).seen(); val near = c.spots.minByOrNull { hypot(it.first - at.first, it.second - at.second) }
            if (near != null && hypot(near.first - at.first, near.second - at.second) < maxOf(c.wide / 2, 18.dp.toPx() / k)) { if (c.spots.size > 1) c.spots -= near } else if (p.fits(at, c.spots) && c.spots.size < 12) c.spots += at }
    }) {
        val k = scale(size.width, size.height); fun o(q: Pair<Double, Double>) = Offset((size.width / 2 + (q.first - (x0 + x1) / 2) * k).toFloat(), (size.height / 2 - (q.second - (y0 + y1) / 2) * k).toFloat())
        val path = Path().apply { fillType = PathFillType.EvenOdd; for (l in all) { l.forEachIndexed { i, q -> val a = o(q); if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y) }; close() } }
        drawPath(path, ink.surfaceContainerHighest); drawPath(path, text, style = Stroke(1.5.dp.toPx()))
        for (s in spots) { drawCircle(ink.primary, (c.wide / 2 * k).toFloat(), o(s.seen())); drawCircle(text, ((c.wide / 2 + c.gap) * k).toFloat(), o(s.seen()), style = Stroke(1.dp.toPx())) }
    }
}
