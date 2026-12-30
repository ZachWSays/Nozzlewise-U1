package app.printdeck.ui

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.printdeck.Bed
import app.printdeck.Eye
import app.printdeck.Follow
import app.printdeck.LiveDrawer
import app.printdeck.LiveFiles
import app.printdeck.LiveScene
import app.printdeck.Now
import app.printdeck.Phase
import app.printdeck.PrinterState
import app.printdeck.Snapshot
import app.printdeck.Toolpath
import app.printdeck.repo
import app.printdeck.tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private val INK = Color(0xCC120B19); private val ACCENT = Color(0xFFCFBCFF); private val HOT = Color(0xFFFF8A50)

private sealed interface Got {
    data class Getting(val at: Float?) : Got
    data class Asking(val size: Long) : Got
    data class Trouble(val why: String, val again: Boolean) : Got
    class Ready(val drawn: LiveFiles.Drawn, val bed: Bed) : Got { val follow = Follow(drawn.path) }
}

/** The print that is shown in 3D, for its box on the page and for the full screen alike. */
class Live {
    internal var got by mutableStateOf<Any>(Unit)
    internal var agreed by mutableStateOf(""); internal var tries by mutableIntStateOf(0)
    /** The layer that is looked back at, or null to go along with the printer. */
    var past by mutableStateOf<Int?>(null)
    /** Whether the view stays with the nozzle. */
    var near by mutableStateOf(false)
    /** The layer the printer is at. */
    var layer by mutableIntStateOf(0)
}

private fun clock() = SystemClock.elapsedRealtime() / 1000.0

/** Gets the file and listens to where the nozzle is, but only while it is [shown]. */
@Composable
fun rememberLive(s: PrinterState, n: Snapshot, shown: Boolean): Live {
    val context = LocalContext.current; val repo = context.repo; val id = s.printer.id; val live = remember(id, n.filename) { Live() }; val owner = LocalLifecycleOwner.current
    LaunchedEffect(live, shown, n.busy, live.tries) {
        if (!shown || live.got is Got.Ready && !n.busy) return@LaunchedEffect
        val c = repo.client(id) ?: return@LaunchedEffect; val before = live.got as? Got.Ready
        try {
            val d = LiveFiles(File(context.cacheDir, "live")).get(c, id, n.filename, repo.metered.value && live.agreed != n.filename) { live.got = Got.Getting(it) }
            if (before?.drawn === d) { live.got = before; return@LaunchedEffect }
            val reach = if (s.isU1) null else try { c.reach() } catch (e: java.io.IOException) { null }; val a = d.path.around
            val bed = if (s.isU1) Bed(0.5, 1.0, 270.5, 271.0, 270.0) else if (reach != null) Bed(reach[0], reach[2], reach[1], reach[3], reach[4]) else Bed(a[0] - 20.0, a[1] - 20.0, a[2] + 20.0, a[3] + 20.0, 150.0)
            live.past = null; live.got = Got.Ready(d, bed)
        } catch (e: CancellationException) { throw e } catch (e: LiveFiles.Ask) { live.got = Got.Asking(e.size) } catch (e: LiveFiles.Never) { live.got = Got.Trouble(e.message!!, false)
        } catch (e: java.io.IOException) { Log.i("PrintDeck", "live view: $e"); live.got = Got.Trouble("The print file couldn't be fetched.", true) }
    }
    val ready = live.got as? Got.Ready
    LaunchedEffect(ready, shown, n.phase, s.away) {
        if (ready == null || !shown || !n.busy) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) {
            val from = clock()
            try { repo.client(id)?.motion()?.let { ready.follow.heard(it, (from + clock()) / 2) } } catch (e: java.io.IOException) { delay(1_000) }
            delay(if (n.phase == Phase.Paused) 1_000 else 250)
        } }
    }
    return live
}

/** As wide as it is high, times this. */
@Composable
fun livePictureShape(): Float { val w = LocalConfiguration.current.screenWidthDp; return if (LocalNarrow.current) 0.8f else if (w >= 700) 1.7f else if (w >= 480) 1.3f else 0.92f }

/** Camera or 3D, on the picture itself. */
@Composable
fun PictureChoice(solid: Boolean, modifier: Modifier, choose: (Boolean) -> Unit) = Row(modifier.clip(RoundedCornerShape(22.dp)).background(INK).padding(4.dp)) {
    for ((to, icon, name) in listOf(Triple(false, Icons.Outlined.Videocam, "Camera"), Triple(true, Icons.Outlined.ViewInAr, "3D print"))) Box(
        Modifier.clip(CircleShape).background(if (to == solid) ACCENT else Color.Transparent).selectable(to == solid) { if (to != solid) choose(to) }.heightIn(min = 36.dp).padding(horizontal = if (LocalNarrow.current) 9.dp else 13.dp), Alignment.Center) {
        val ink = if (to == solid) Color(0xFF2C1F55) else Color.White
        if (LocalNarrow.current) Icon(icon, name, Modifier.size(20.dp), ink) else Text(name, color = ink, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Knob(icon: androidx.compose.ui.graphics.vector.ImageVector, what: String, on: Boolean = false, tap: () -> Unit) = IconButton(tap, Modifier.size(44.dp)) { Icon(icon, what, Modifier.size(23.dp), if (on) ACCENT else Color.White) }

@Composable
fun FullLive(live: Live, s: PrinterState, close: () -> Unit) = FullPage(false, close) { LivePicture(live, s, Modifier.fillMaxSize(), close, true) }

/** What is printed so far, with the toolhead at work. [full] opens the full screen, or closes it when this [fills] it. */
@Composable
fun LivePicture(live: Live, s: PrinterState, modifier: Modifier, full: () -> Unit) = LivePicture(live, s, modifier, full, false)

@Composable
private fun LivePicture(live: Live, s: PrinterState, modifier: Modifier, full: () -> Unit, fills: Boolean) {
    val got = live.got; val ready = got as? Got.Ready; val state by rememberUpdatedState(s); val owner = LocalLifecycleOwner.current; var broken by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }; var eye by remember(ready) { mutableStateOf<Eye?>(null) }; val busy = s.snap?.busy == true
    /** Whether the view was turned by hand, and stays that way. Until then it moves back a little as the print grows. */
    var own by remember(ready) { mutableStateOf(false) }; val density = LocalDensity.current
    fun whole(dock: Double): Eye? {
        val r = ready ?: return null; if (size.height == 0) return null
        val a = r.drawn.path.around; val tall = r.drawn.path.heights.last().toDouble(); val heads = state.snap?.heaters.orEmpty().count { it.tool != null }; val x = (a[0] + a[2]) / 2.0; val y = (a[1] + a[3]) / 2.0
        val all = ArrayList<DoubleArray>(); for (px in listOf(a[0], a[2])) for (py in listOf(a[1], a[3])) for (pz in listOf(0.0, tall)) all += doubleArrayOf(px.toDouble(), py.toDouble(), pz)
        if (heads > 1) for (i in listOf(0, heads - 1)) { val at = LiveDrawer.waiting(r.bed, i, heads, dock); for (dx in listOf(-11, 11)) for (dz in listOf(0, 48)) all += doubleArrayOf(at[0] + dx.toDouble(), at[1].toDouble(), at[2] + dz.toDouble()) }
        else for (dx in listOf(-22, 22)) for (dz in listOf(0.0, tall + 50)) all += doubleArrayOf(x + dx, y, dz)
        val bar = with(density) { 60.dp.toPx() } * 2 / size.height
        return Eye(-14.0, 25.0, 300.0, x, y, tall / 2).framed(all, size.width.toDouble() / size.height, -0.92, 0.92, -1.0 + bar, 1.0 - bar * if (heads > 1) 0.95 else 0.4)
    }
    fun fit() { own = false; live.near = false }

    Box(modifier.then(if (busy && ready != null) Modifier.keepScreenOn() else Modifier).clipToBounds().background(Color(0xFF16111D)).onSizeChanged { size = it }) {
        if (ready != null && !broken) {
            GlPicture(Modifier.fillMaxSize(), { broken = true }) { draw ->
                var was: LiveScene? = null; var dock = Double.NaN; var tried: Any? = null; var goal: Eye? = null
                owner.repeatOnLifecycle(Lifecycle.State.STARTED) { was = null; while (true) {
                    if (dock.isNaN()) dock = ready.follow.at(clock())?.let { ready.drawn.path.top(it.line.coerceAtMost(ready.drawn.path.total - 1)) + 24.0 } ?: if (state.snap?.busy == true) 24.0 else ready.drawn.path.heights.last() + 24.0
                    val key = Triple(size, dock, own); if (!own && key != tried) { goal = whole(dock); tried = key }
                    goal?.takeIf { !own && !(live.near && live.past == null) }?.let { g -> val c = eye; eye = if (c == null || c.close(g)) g else c.towards(g) }
                    var e = eye
                    if (e != null) {
                        val now = if (state.snap?.busy == true) ready.follow.at(clock()) else null; val past = live.past
                        if (now != null && past == null && live.near) { val c = e; e = c.copy(far = c.far + (minOf(c.far, 150.0) - c.far) * 0.05, x = c.x + (now.x - c.x) * 0.05, y = c.y + (now.y - c.y) * 0.05, z = c.z + (now.z - c.z) * 0.05); if (abs(e.x - c.x) + abs(e.y - c.y) + abs(e.z - c.z) + abs(e.far - c.far) > 0.02) eye = e else e = c }
                        val line = now?.line ?: if (state.snap?.busy == true) 0 else ready.drawn.path.total; val layer = ready.drawn.path.layerOf(line.coerceAtMost(ready.drawn.path.total - 1)); if (live.layer != layer) live.layer = layer
                        val z = if (past != null) ready.drawn.path.heights[past.coerceIn(0, layer)].toDouble() else if (now != null) ready.drawn.path.heights[layer].toDouble() else ready.drawn.path.heights.last().toDouble()
                        (z + 24).let { to -> dock = if (abs(to - dock) < 0.05) to else dock + (to - dock) * 0.08 }
                        val sc = scene(state, ready, e, now, past?.coerceIn(0, layer), dock)
                        if (!sc.same(was) && draw(sc)) was = sc
                    }
                    delay(if (ready.drawn.path.total > 500_000) 50 else 33)
                } }
            }
            Box(Modifier.fillMaxSize().semantics { contentDescription = "The print in 3D" }.wheel3d(fills) { by -> own = true; eye = eye?.pinch(by, 0.0, 0.0, size.height) }
                .pointerInput(ready) { detectTapGestures(onDoubleTap = { fit() }) }
                .pointerInput(ready, fills) { awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false); val free = fills || down.type == PointerType.Mouse; var ours = false; var many = false; var moved = Offset.Zero
                    do {
                        val ev = awaitPointerEvent(); val on = ev.changes.filter { it.pressed }; if (!ours && ev.changes.any { it.isConsumed }) break
                        if (on.size > 1) { ours = true; many = true; own = true; val by = ev.calculatePan(); eye = eye?.pinch(ev.calculateZoom().toDouble(), by.x.toDouble(), by.y.toDouble(), this.size.height) }
                        else if (on.size == 1 && !many) {
                            val d = on[0].positionChange(); moved += d
                            if (!ours) { if (moved.getDistance() < viewConfiguration.touchSlop) continue
                                if (!free && abs(moved.x) <= abs(moved.y)) break // up or down scrolls the page
                                ours = true }
                            own = true; eye = eye?.orbit(d.x.toDouble(), d.y.toDouble())
                        }
                        if (ours) ev.changes.forEach { it.consume() }
                    } while (on.isNotEmpty())
                } })
        }
        val edge = if (fills) Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp) else Modifier.fillMaxSize().padding(8.dp)
        if (ready == null || broken) Column(Modifier.align(Alignment.Center).padding(20.dp, 56.dp, 20.dp, 20.dp).widthIn(max = 360.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            @Composable fun say(t: String) = Text(t, color = Color(0xFFDCCFE4), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            @Composable fun press(t: String, f: () -> Unit) = Button(f, shape = buttonCorner()) { Text(t) }
            when {
                broken -> say("This phone couldn't draw the 3D picture. The print itself is fine.")
                got is Got.Trouble -> { say(got.why); if (got.again) press("Try again") { live.tries++ } }
                got is Got.Asking -> { say(if (got.size > 0) "The print file is ${(got.size / 1e6).roundToInt()} MB, and you're on mobile data." else "The print file has to be downloaded first, and you're on mobile data."); press("Download it") { live.agreed = s.snap?.filename.orEmpty(); live.tries++ } }
                got is Got.Getting && got.at != null -> say("Getting the print file, ${(got.at * 100).toInt()}%")
                got is Got.Getting -> say("Reading the print file")
                else -> say("Looking for the print file")
            }
        }
        Box(edge) {
            if (fills) Box(Modifier.align(Alignment.TopStart).background(INK, CircleShape)) { Knob(Icons.Outlined.Close, "Close full screen", tap = full) }
            if (!(LocalNarrow.current && !fills)) Row(Modifier.align(Alignment.TopEnd).background(INK, CircleShape)) {
                if (busy && ready != null) Knob(if (live.near) Icons.Outlined.CenterFocusStrong else Icons.Outlined.CenterFocusWeak, if (live.near) "Show the whole print" else "Follow the nozzle", live.near) { if (live.near) fit() else { live.near = true; live.past = null } }
                if (!fills) Knob(Icons.Outlined.Fullscreen, "Full screen", tap = full)
            } else Box(Modifier.align(Alignment.TopEnd).background(INK, CircleShape)) { Knob(Icons.Outlined.Fullscreen, "Full screen", tap = full) }
            if (ready != null && !broken) Layers(live, ready.drawn.path, busy, Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp))
        }
    }
}

/** Which layer is shown, and a slider to look back. */
@Composable
private fun Layers(live: Live, p: Toolpath, busy: Boolean, m: Modifier) = Row(m.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(INK).heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val at = (live.past ?: live.layer).coerceIn(0, live.layer); val narrow = LocalNarrow.current
    Text(if (narrow) "${at + 1} of ${p.layers}" else "Layer ${at + 1} of ${p.layers}", color = Color.White, style = MaterialTheme.typography.labelLarge)
    if (!narrow && live.layer > 0) Slider(at.toFloat(), { live.past = it.roundToInt().takeIf { v -> v < live.layer } }, Modifier.weight(1f).semantics { contentDescription = "Layer" }, valueRange = 0f..live.layer.toFloat(),
        colors = SliderDefaults.colors(thumbColor = ACCENT, activeTrackColor = ACCENT, inactiveTrackColor = Color(0x44FFFFFF), activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent)) else Spacer(Modifier.weight(1f))
    if (busy) Row(Modifier.clip(CircleShape).clickable(enabled = live.past != null, onClickLabel = "Back to now") { live.past = null }.heightIn(min = 44.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        val c = if (live.past == null) HOT else Color(0xFFB9B2C0); Box(Modifier.size(9.dp).background(c, CircleShape)); Text("Live", color = c, style = MaterialTheme.typography.labelLarge)
    }
}

/** A step of the way there, for a view that glides. */
private fun Eye.towards(o: Eye): Eye { val d = { a: Double, b: Double -> a + (b - a) * 0.12 }; return Eye(yaw + ((o.yaw - yaw + 540) % 360 - 180) * 0.12, d(pitch, o.pitch), d(far, o.far), d(x, o.x), d(y, o.y), d(z, o.z)) }
private fun Eye.close(o: Eye) = abs((o.yaw - yaw + 540) % 360 - 180) + abs(o.pitch - pitch) + abs(o.far - far) + abs(o.x - x) + abs(o.y - y) + abs(o.z - z) < 0.1

private fun scene(s: PrinterState, r: Got.Ready, eye: Eye, now: Now?, past: Int?, dock: Double): LiveScene {
    val p = r.drawn.path; val n = s.snap!!; val spools = s.spools(); val many = n.heaters.count { it.tool != null }.coerceAtLeast(1)
    val slots = List(many) { i -> spools?.slots?.getOrNull(i) }; val plain = 0x9A80E0
    val ways = if (n.busy) spools?.map else s.ways?.takeIf { it.first == n.filename }?.second ?: spools?.map
    /** The toolhead that a filament of the file is printed with. */
    fun head(t: Int) = if (many > 1) ways?.getOrNull(t)?.takeIf { it in 0 until many } ?: t.coerceIn(0, many - 1) else 0
    val gone = IntArray(8); if (n.skipped.isNotEmpty()) p.objects.forEachIndexed { i, o -> if (n.skipped.any { it.equals(o, true) }) gone[(i + 1) shr 5] = gone[(i + 1) shr 5] or (1 shl ((i + 1) and 31)) }
    val at = if (past != null) null else now
    return LiveScene(eye, r.bed, p, r.drawn.shell, if (past != null) p.starts[past + 1] else now?.line ?: if (n.busy) 0 else p.total, at?.part ?: 0f, at, at?.let { it.head ?: head(it.tool) } ?: -1,
        slots.map { if (it != null && it.present) it.color ?: plain else if (spools == null) plain else null }, dock, List(16) { slots.getOrNull(head(it))?.color ?: plain }, gone)
}
