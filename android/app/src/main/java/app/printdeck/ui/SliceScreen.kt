package app.printdeck.ui

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.AssistChip
import app.printdeck.Heater
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.printdeck.Brands
import app.printdeck.ColourMatch
import app.printdeck.Colouring
import app.printdeck.FilamentCheck
import app.printdeck.Flat
import app.printdeck.Fitted
import app.printdeck.Heads
import app.printdeck.doubles
import app.printdeck.repo
import app.printdeck.Make
import app.printdeck.Mix
import app.printdeck.Mod
import app.printdeck.Trial
import app.printdeck.Tryout
import app.printdeck.Tested
import app.printdeck.Ghost
import app.printdeck.Dye
import app.printdeck.Paints
import app.printdeck.Link
import app.printdeck.haul
import app.printdeck.Parcel
import app.printdeck.Placed
import app.printdeck.Pose
import app.printdeck.PresetStore
import app.printdeck.PresetTrouble
import app.printdeck.PrintWatcher
import app.printdeck.PrinterState
import app.printdeck.SliceProfile
import app.printdeck.SliceState
import app.printdeck.Sliced
import app.printdeck.Slot
import app.printdeck.SpoolMatch
import app.printdeck.Spools
import app.printdeck.Supports
import androidx.compose.runtime.CompositionLocalProvider
import app.printdeck.Ramp
import app.printdeck.Shades
import app.printdeck.Toolpath
import app.printdeck.Tower
import app.printdeck.TowerWish
import app.printdeck.Copy
import app.printdeck.Turn
import app.printdeck.Inside
import app.printdeck.Finer
import app.printdeck.LayFlat
import app.printdeck.standing
import app.printdeck.Coat
import app.printdeck.Marks
import app.printdeck.Spot
import app.printdeck.matrix
import app.printdeck.Apart
import app.printdeck.Arrange
import app.printdeck.Arranged
import app.printdeck.Foot
import app.printdeck.Layout
import app.printdeck.Chunk
import app.printdeck.Turned
import app.printdeck.Item
import app.printdeck.Kept
import app.printdeck.Mesh
import app.printdeck.Plate
import app.printdeck.Slicer
import app.printdeck.faceAt
import app.printdeck.face
import app.printdeck.presets
import app.printdeck.slicer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** The complete profile for one choice of presets, or why there isn't one. */
private class Ready(val choice: PresetStore.Choice, val flat: Flat?, val profile: SliceProfile?, val trouble: String?, val heads: Heads? = null, val from: Any? = null)

/** What is being dragged by hand: copy [copy] of model [item], [x] and [y] mm from where it stood in [on], which is what was on the bed then. */
private class Held(val on: Any, val item: Int, val copy: Int, val x: Double = 0.0, val y: Double = 0.0, val down: Boolean = true) { fun to(x: Double, y: Double, down: Boolean) = Held(on, item, copy, x, y, down) }

/** A band around an outline that stands at [s], just above the bed. */
private fun band(f: Foot, s: Spot): FloatArray {
    val cx = f.wide / 2; val cy = f.deep / 2; val o = f.outline + f.outline.first()
    return o.flatMap { (x, y) -> val l = kotlin.math.hypot(x - cx, y - cy).coerceAtLeast(1e-6); listOf(3.0, 4.5).flatMap { by -> listOf((s.x + x + (x - cx) / l * by).toFloat(), (s.y + y + (y - cy) / l * by).toFloat(), 0.06f) } }.toFloatArray()
}

/** Put a model on a printer's bed, slice it and look over the layers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SliceScreen(snack: SnackbarHostState, printers: List<PrinterState>, sync: suspend (String) -> String?, parcel: Parcel?, send: (String, Sliced) -> Unit, stopSending: () -> Unit, askToStart: () -> Unit, tabs: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val slicer = ctx.slicer; val presets = remember { ctx.presets }
    val scope = rememberCoroutineScope()
    val state by slicer.state.collectAsStateWithLifecycle()
    val model by slicer.model.collectAsStateWithLifecycle()
    val pose by slicer.pose.collectAsStateWithLifecycle()
    val turned by slicer.turned.collectAsStateWithLifecycle()
    val opening by slicer.opening.collectAsStateWithLifecycle()
    val trouble by slicer.trouble.collectAsStateWithLifecycle()
    val path by slicer.path.collectAsStateWithLifecycle()
    val supports by slicer.supports.collectAsStateWithLifecycle(); val wish by slicer.tower.collectAsStateWithLifecycle()
    val inside by slicer.inside.collectAsStateWithLifecycle()
    val hanging by slicer.hanging.collectAsStateWithLifecycle()
    val pathTrouble by slicer.pathTrouble.collectAsStateWithLifecycle()
    val bundles by presets.bundles.collectAsStateWithLifecycle()
    val choice by presets.choice.collectAsStateWithLifecycle()
    // The one before stays until the next is worked out, so the picture doesn't blink.
    var fits by remember { mutableStateOf<Heads?>(null) }
    val ready by produceState<Ready?>(null, choice, bundles, fits) {
        val h = fits
        value = choice?.let { c -> withContext(Dispatchers.Default) {
            runCatching { presets.flatten(c, heads = h).let { f -> SliceProfile(f.json.toString()).let { Ready(c, f, it, it.trouble, h, bundles) } } }.getOrElse { Ready(c, null, null, it.message ?: "These presets couldn't be read.", h, bundles) }
        } }
    }
    val working = state is SliceState.Working
    // A calibration print takes the place of the person's models, and the page with the list of them that of the whole tab.
    val trial by slicer.trial.collectAsStateWithLifecycle(); val tested by slicer.tested.collectAsStateWithLifecycle(); var trying by rememberSaveable { mutableStateOf(false) }; val listing = trying && trial == null
    var wide by rememberSaveable { mutableStateOf(false) }; var readying by remember { mutableStateOf(false) }; var judging by remember { mutableStateOf<Tested?>(null) }; var changing by remember { mutableStateOf(false) }
    val asked by slicer.wish.collectAsStateWithLifecycle()
    LaunchedEffect(asked) { val w = asked ?: return@LaunchedEffect; slicer.wish.value = null; w.nozzle?.let(slicer::useNozzle); presets.last(w.printer)?.copy(filament = w.filament)?.let { c -> if (c != presets.choice.value) { slicer.cancel(); presets.choose(c) } }; judging = null; slicer.tryOut(null); trying = true }
    Opened(listing) { trying = false }; Opened(trial != null && !working) { trying = true; slicer.tryOut(null) }; Opened(judging != null) { judging = null }
    val bed = ready?.profile?.bed
    val rest by slicer.rest.collectAsStateWithLifecycle(); val seat by slicer.seat.collectAsStateWithLifecycle(); val full = rest.isNotEmpty()
    // Several models together are drawn and measured as one. The layout before stays until the next is worked out.
    val byPart by slicer.byPart.collectAsStateWithLifecycle()
    val able = remember(ready) { ready?.flat?.json?.let(Apart::of) != null }
    val apart = remember(ready, supports, inside, byPart, able) { if (byPart && able) ready?.flat?.json?.let { Apart.of(inside.into(supports.into(it))) } else null }
    val near = remember(ready, supports, inside) { ready?.flat?.json?.let { Layout.near(inside.into(supports.into(it))) } ?: Layout.NEAR }
    LaunchedEffect(able, ready) { if (ready?.flat != null && !able) slicer.oneByOne(false) }
    val laid by produceState<Pair<Plate?, String?>>(null to null, rest, seat, model, turned, pose.copy(x = 0.0, y = 0.0), bed, apart, near) {
        val all = slicer.items(); val b = bed
        if (rest.isEmpty()) value = null to null
        else if (all != null && b != null && value.first?.let { it.apart == apart && (it.layout == null || it.near == near) && Slicer.same(it.items, all) } != true) value = try { withContext(Dispatchers.Default) { Plate.of(all, b, apart, near) } to null
            } catch (e: Plate.Companion.Full) { null to e.message
            } catch (e: Mesh.TooDetailed) { null to "Together these are too detailed for a phone. Take one off, or print fewer copies."
            } catch (e: OutOfMemoryError) { null to "The phone doesn't have enough free memory for all of these." }
    }
    val plate = laid.first.takeIf { full }
    val own = remember(turned, pose, bed, near) { turned?.let { t -> bed?.let { Placed.of(t, if (full) pose.copy(copies = 1, x = 0.0, y = 0.0, by = null) else pose, it, near) } } }
    val placed = if (!full) own else remember(plate, pose.x, pose.y, bed) { plate?.let { p -> bed?.let { p.placed(pose, it) } } }

    // What is painted for supports. It is shown while there are supports, and painting goes on one model at a time.
    val marks by slicer.marks.collectAsStateWithLifecycle(); var painting by rememberSaveable { mutableStateOf(false) }
    val held = remember(supports, ready) { ready?.flat?.json?.let { supports.with(it).on == true } == true }
    LaunchedEffect(model, held, working) { if (model == null || working || ready != null && !held) painting = false }
    var cutting by remember(model) { mutableStateOf(false) }; var dyeing by rememberSaveable { mutableStateOf(false) }; val wet by slicer.wet.collectAsStateWithLifecycle(); val shaping by slicer.shaping.collectAsStateWithLifecycle(); LaunchedEffect(working) { if (working) cutting = false }
    var molding by remember(model) { mutableStateOf(false) }; val mods by slicer.mods.collectAsStateWithLifecycle(); LaunchedEffect(working) { if (working) molding = false }
    val easel = if ((painting || dyeing || cutting || molding) && own != null) turned?.takeIf { it.turn === pose.turn }?.let { t -> remember(t, bed, pose.percent) { Placed.of(t, pose.copy(copies = 1, x = 0.0, y = 0.0, by = null), bed!!) } } else null
    // The brush is round on the bed. On a stretched model it only is when the model is painted the way it stands.
    val canvas by produceState<Mesh?>(null, model, turned, pose.percent, painting || dyeing) { val m = model; val t = turned; val k = pose.percent; value = null; if ((painting || dyeing) && m != null && t != null) value = if (t.turn.rigid) m.mesh else withContext(Dispatchers.Default) { try { m.mesh.standing(t, k) } catch (e: OutOfMemoryError) { m.mesh } } }
    val painter = easel?.takeIf { painting }?.let { at -> val m = model!!; val on = canvas; if (on == null || (on === m.mesh) != turned!!.turn.rigid) null else remember(m, at, on) { val same = on === m.mesh; Painter(on, if (same) turned!! else Turned.of(on, Turn()), if (same) pose.percent else 100.0, at.spots[0], slicer.marks.value) { if (slicer.model.value === m) slicer.mark(it) } } }
    // Colors are painted in the same way. What each is printed with is settled when the page opens, and the model gets them when it closes.
    LaunchedEffect(model == null, working, full) { if (model == null || working || full) dyeing = false }; LaunchedEffect(dyeing, wet, shaping) { if (!dyeing && wet != null && !shaping) slicer.dry() }
    var inks by remember(model) { mutableStateOf<Pair<Paints, Colouring>?>(null) }; LaunchedEffect(dyeing) { if (!dyeing) inks = null }
    val dyer = easel?.takeIf { dyeing && !painting }?.let { at -> val m = model!!; val on = canvas; val p = inks; if (p == null || on == null || (on === m.mesh) != turned!!.turn.rigid) null else remember(m, at, on, p) { val same = on === m.mesh
        Painter(on, if (same) turned!! else Turned.of(on, Turn()), if (same) pose.percent else 100.0, at.spots[0], slicer.wet.value?.takeIf { it.on === m }?.dye?.marks, p.first) { now -> slicer.paint(Slicer.Wet(m, Dye(now, p.first.named(m.bare.mesh.make, now)), p.second)) } } }
    val blade = easel?.takeIf { cutting && !painting && !dyeing }?.let { at -> remember(model, at) { Cutting(model!!.mesh, turned!!, pose.percent, at) } }
    val mold = easel?.takeIf { molding && !painting && !dyeing && !cutting }?.let { at -> remember(model, at) { Molding(turned!!, pose.percent, at, slicer.mods.value, slicer::mold) } }; val aside = painter != null || dyer != null || blade != null || mold != null
    // Shapes that change nothing don't stay.
    Opened(mold != null) { molding = false }; LaunchedEffect(molding, model) { if (!molding) slicer.mold(slicer.mods.value.filter { !it.idle }) }
    Opened(blade != null) { cutting = false }
    if (painter != null) DisposableEffect(painter) { onDispose { painter.close() } }
    Opened(painter != null) { painting = false }
    if (dyer != null) DisposableEffect(dyer) { onDispose { dyer.close() } }
    Opened(dyer != null) { dyeing = false }
    val coats by produceState(emptyList<Pair<Int, Coat>>(), marks, rest, placed, plate, held, painting) {
        val p = placed; val t = turned; val all = slicer.items()
        value = if (!held || painting || p == null || t == null || all == null || all.all { it.marks == null }) emptyList() else withContext(Dispatchers.Default) { try {
            all.flatMapIndexed { i, x -> val spots = if (!full) p.spots else plate?.spots?.getOrNull(i)?.map { Spot(it.x + p.spots[0].x, it.y + p.spots[0].y) }.orEmpty(); x.marks?.drawn(x.model.mesh)?.let { d -> listOf(i to Coat(d, spots.map { x.turned.matrix(x.pose.percent, it) })) }.orEmpty() }
        } catch (e: OutOfMemoryError) { emptyList() } }
    }

    val ghosts = remember(mods, rest, placed, plate, turned) { val p = placed; val all = slicer.items(); if (p == null || all == null) emptyList() else all.flatMapIndexed { i, x ->
        val spots = if (!full) p.spots else plate?.spots?.getOrNull(i)?.map { Spot(it.x + p.spots[0].x, it.y + p.spots[0].y) }.orEmpty(); x.mods.flatMap { o -> val s = o.stands(x.turned, x.pose.percent); spots.mapNotNull { Ghost.of(o, s, it) } } } }

    // What is moved by hand is drawn where the finger has it. The plate itself is only worked out again once it is let go.
    var grip by remember { mutableStateOf<Held?>(null) }; val on: Any? = if (full) plate else model
    val feet = remember(plate, turned, pose.percent, full, model) { if (full) plate?.items?.map(Foot::of).orEmpty() else turned?.let { t -> model?.let { listOf(Foot.of(it.name, t, pose.percent)) } }.orEmpty() }
    val stand = remember(plate, placed, full) { val p = placed; if (p == null) emptyList() else if (full) plate!!.spots.map { l -> l.map { Spot(it.x + p.spots[0].x, it.y + p.spots[0].y) } } else listOf(p.spots) }
    val held2 = grip?.takeIf { it.on === on && stand.getOrNull(it.item)?.getOrNull(it.copy) != null && feet.size == stand.size }
    val moved = held2?.let { h -> stand.mapIndexed { i, l -> l.mapIndexed { c, s -> if (i == h.item && c == h.copy) Spot(s.x + h.x, s.y + h.y) else s } } }
    val wrong = remember(moved?.get(held2!!.item)?.get(held2.copy), stand, feet, bed, apart, near) { if (moved != null) Layout.check(feet, moved, bed!!, apart.takeIf { full }, near).wrong else if (full) plate?.layout?.wrong.orEmpty() else placed?.wrong.orEmpty().map { 0 to it }.toSet() }
    val pieces = remember(moved, wrong, stand, feet) {
        val at = moved ?: stand; val p = placed; if (p == null || moved == null && wrong.isEmpty()) emptyList()
        else if (!full) turned?.let { t -> at[0].mapIndexed { c, s -> Chunk(t.matrix(pose.percent, s), wrong = 0 to c in wrong) } }.orEmpty()
        else { var n = 0; plate!!.items.flatMapIndexed { i, x -> val long = x.model.mesh.triangles * 3; at[i].mapIndexed { c, s -> val from = stand[i][c]; Chunk(plate.turned.matrix(100.0, Spot(p.spots[0].x + s.x - from.x, p.spots[0].y + s.y - from.y)), n, long, i to c in wrong).also { n += long } } } }
    }
    val painted = if (held2 == null) coats.map { it.second } else coats.map { (i, k) -> if (i != held2.item) k else Coat(k.look, k.copies.mapIndexed { c, m -> if (c != held2.copy) m else m.copyOf().also { it[12] += held2.x.toFloat(); it[13] += held2.y.toFloat() } }) }

    var tidied by remember { mutableIntStateOf(0) }; var arranging by remember { mutableStateOf(false) }; val undoable by slicer.undoable.collectAsStateWithLifecycle(false)
    var holding by rememberSaveable { mutableStateOf(false) }; var moving by rememberSaveable { mutableStateOf(false) }; val boxes by slicer.boxes.collectAsStateWithLifecycle()
    var finger by rememberSaveable { mutableStateOf(Finger.Look) }
    var layers by rememberSaveable { mutableStateOf(true) }
    val shown = path.takeIf { layers }
    var layer by remember(path) { mutableIntStateOf((path?.layers ?: 1) - 1) }
    val list = rememberScrollState(); val toSupports = remember { BringIntoViewRequester() }
    LaunchedEffect(path) { if (path != null) { layers = true; list.animateScrollTo(0) } } // where the layer slider is

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) slicer.open(uri, false) }
    val pickMore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) slicer.open(uri, true) }
    var adding by remember { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { presets.import(uri) } }
            if (done.isSuccess) slicer.cancel()
            snack.showSnackbar(done.fold({ "Imported $it" }, { if (it is PresetTrouble) it.message!! else "This isn't an Orca export. Choose the .orca_printer file." }), withDismissAction = true, duration = if (done.isSuccess) SnackbarDuration.Short else SnackbarDuration.Indefinite)
        }
    }
    var filed by remember { mutableStateOf<Any?>(null) } // the G-code that was saved as a file
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { to ->
        if (to != null) scope.launch {
            val what = (slicer.state.value as? SliceState.Done)?.result?.cut
            val saved = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(to, "wt")!!.use { o -> slicer.gcode.inputStream().use { it.copyTo(o) } } } }
            if (saved.isSuccess) filed = what
            snack.showSnackbar(if (saved.isSuccess) "Saved" else "Couldn't save the file")
        }
    }
    fun choose(c: PresetStore.Choice) { if (c != choice) { if (c.printer != choice?.printer) slicer.useNozzle(null); if (c.printer != choice?.printer || c.process != choice?.process) slicer.fill(Inside()); slicer.cancel(); presets.choose(c) } }

    // What is loaded in the printer these presets are for. Only the U1 keeps a record; for one nozzle the owner may have said.
    val materials by produceState(emptyMap<String, String>(), choice?.printer, bundles) { value = choice?.let { withContext(Dispatchers.Default) { presets.materials(it.printer) } }.orEmpty() }
    val nozzles = ready?.takeIf { it.choice.printer == choice?.printer }?.flat?.json?.getJSONArray("nozzle_diameter")?.length() ?: 0
    // The presets don't say which printer they belong to. The number of nozzles usually does; a printer that is off may need pointing out once.
    fun has(p: PrinterState) = if (p.isU1) 4 else p.snap?.heaters.orEmpty().count { it.name.startsWith("extruder") }.let { if (it == 0) p.kept?.slots?.size ?: 0 else it }
    val sure = printers.filter { nozzles > 0 && has(it) == nozzles }; val possible = printers.filter { nozzles > 0 && has(it).let { n -> n == 0 || n == nozzles } }
    var pointed by remember(choice?.printer) { mutableStateOf(choice?.printer?.let(presets::printerOf)) }
    val real = possible.find { it.printer.id == pointed } ?: sure.singleOrNull() ?: possible.singleOrNull()
    LaunchedEffect(sure.singleOrNull()?.printer?.id, choice?.printer) { val id = sure.singleOrNull()?.printer?.id; val c = choice; if (id != null && c != null && pointed == null && ready?.choice?.printer == c.printer) { presets.link(c.printer, id); pointed = id } }
    val spools = real?.seen // it may be off, or not have answered since the app was started
    val nozzle by slicer.nozzle.collectAsStateWithLifecycle()
    var syncing by remember { mutableStateOf(false) }; var fresh by remember { mutableStateOf(false) }
    LaunchedEffect(fresh) { if (fresh) { delay(6_000); fresh = false } }
    val loaded = if (nozzles > 1) nozzle?.let { spools?.slots?.getOrNull(it) }?.takeIf { it.present } else spools?.slots?.singleOrNull()
    val mine = remember(bundles, choice?.printer) { bundles.find { it.name == choice?.printer }?.custom.orEmpty() }
    val brands = remember(bundles, choice?.printer, materials) { bundles.find { it.name == choice?.printer }?.let { Brands.of(it.filamentNames, materials, it.custom) }.orEmpty() }
    val named by presets.named.collectAsStateWithLifecycle()
    /** What was chosen for this nozzle, on its own screen or here, or else the preset that goes best with its spool. */
    fun told(n: Int, slot: Slot) = real?.takeIf { nozzles > 1 }?.let { presets.nameOf(it.printer.id, n, slot, named) }?.takeIf { it in materials }
    fun best(n: Int, slot: Slot, c: PresetStore.Choice) = told(n, slot) ?: SpoolMatch.pick(slot, materials, presets.usedWith(c.printer, slot), c.filament, mine)
    /** Keeps what was chosen for a spool, for the next time and for the printer's screen. */
    fun keep(n: Int, slot: Slot, f: String, c: PresetStore.Choice) { if (!SpoolMatch.suits(slot, materials[f].orEmpty())) return; presets.remember(c.printer, slot, f); if (nozzles > 1) real?.let { presets.name(it.printer.id, n, slot, f) } }
    fun use(n: Int, slot: Slot) { val c = choice ?: return; best(n, slot, c)?.let { choose(c.copy(filament = it)) } }
    // Where the filament that is chosen is loaded, that nozzle is the obvious one.
    LaunchedEffect(spools, materials, choice) {
        val c = choice; if (nozzles > 1 && nozzle == null && spools != null && c != null && materials.isNotEmpty() && slicer.state.value is SliceState.Idle)
            spools.slots.withIndex().find { (n, s) -> s.present && best(n, s, c) == c.filament }?.let { slicer.useNozzle(it.index) }
    }
    // The spool in the chosen nozzle was changed: its preset follows, but not under a slice that is running or done. With one nozzle, where
    // the owner only said a material and a color, a preset that goes with those stays unless another was used with this spool.
    // A filament that was added, renamed or taken away changes nothing about the spool, so what was chosen stays.
    val given = remember(materials) { materials.keys - choice?.let { presets.added(it.printer) }.orEmpty() }
    LaunchedEffect(loaded?.let(SpoolMatch::keys), given, nozzles, loaded?.let { told(nozzle ?: 0, it) }) {
        val c = choice; if (nozzles == 0 || c == null || loaded == null || loaded.type.isEmpty() && nozzles == 1 || materials.isEmpty() || slicer.state.value.let { it !is SliceState.Idle && it !is SliceState.Failed }) return@LaunchedEffect
        if (nozzles > 1 || presets.usedWith(c.printer, loaded) != null || !SpoolMatch.suits(loaded, materials[c.filament].orEmpty()) || SpoolMatch.colour(c.filament, loaded.color) < 0) use(nozzle ?: 0, loaded)
        else presets.remember(c.printer, loaded, c.filament) // to come back to after another spool
    }
    val view = LocalView.current
    val going = parcel is Parcel.Going

    // A model in several colors, on a printer that can: a nozzle for each of them, and for each nozzle the preset of its spool.
    val make = if (full) plate?.mesh?.make else model?.mesh?.make; val wants = make?.filaments.orEmpty(); val several = nozzles > 1 && wants.size > 1
    val chosen by slicer.colouring.collectAsStateWithLifecycle(); val fixed by slicer.sliced.collectAsStateWithLifecycle()
    fun slot(n: Int) = spools?.slots?.getOrNull(n)?.takeIf { it.present }
    // Supports and modifiers may have nozzles of their own, but not when models are printed one after another: that goes without a tower.
    val helpers = remember(supports, ready, nozzles, byPart, full, mods, rest, trial) { ready?.flat?.json?.takeIf { !(byPart && full) && trial == null }?.let { supports.nozzles(it, nozzles) + Mod.nozzles(slicer.items().orEmpty().flatMap { it.mods }, nozzles) }.orEmpty() }
    fun preset(n: Int): String { val c = choice; return chosen.filaments[n]?.takeIf { it in materials } ?: slot(n)?.takeIf { c != null && it.type.isNotEmpty() }?.let { s -> best(n, s, c!!) } ?: c?.filament.orEmpty() }
    // Mixing changes nozzle on almost every layer, which needs the tower that printing one after another doesn't have.
    val alone = byPart && full
    /** Every nozzle that prints, with its preset. Null when there is only one. */
    val team = if (nozzles < 2) null else fixed ?: remember(make, spools, nozzles, chosen, materials, choice, named, helpers, several, nozzle, alone) {
        val c = choice; val main = nozzle ?: 0; val mixes = if (alone) emptyMap() else chosen.mixes.filterValues { it.fits(nozzles) }
        if (several && !chosen.one) {
            val auto = ColourMatch.nozzles(wants.map(make!!::colour), spools?.slots.orEmpty(), nozzles); val to = wants.withIndex().associate { (i, f) -> f to (chosen.nozzles[f] ?: auto[i]) }
            Colouring(to, mixes = mixes.filterKeys { it in to }).let { it.copy(filaments = (it.model + helpers).toSortedSet().associateWith(::preset)) }
        } else mixes[Mix.WHOLE]?.let { x -> Colouring(filaments = (x.nozzles + helpers).toSortedSet().associateWith(::preset), one = true, mixes = mapOf(Mix.WHOLE to x)) } ?: (helpers - main).takeIf { it.isNotEmpty() }?.let { h -> Colouring(filaments = h.associateWith(::preset) + (main to c?.filament.orEmpty()), one = true) }
    }
    val plan = team?.takeIf { several && !it.one }; val whole = team?.mixes?.get(Mix.WHOLE); val busy = team?.filaments?.keys ?: setOf(nozzle ?: 0)
    val filaments = team?.let { p -> List(nozzles) { p.filaments[it] ?: p.filaments.values.first() } }
    // What the printer knows about its nozzles goes before what the presets say. Presets for a printer nobody pointed out stay as they are.
    val heads = real?.takeIf { (it.isU1 || it.kept != null) && nozzles > 1 && (it.printer.highFlow.isNotEmpty() || it.snap?.nozzles.orEmpty().values.any { f -> f.high != null }) }?.let { r -> Heads(List(nozzles) { it in r.printer.highFlow }, busy) }
    // The presets follow the size of the nozzles that print. One print can only have one size.
    val sizes = real?.let { r -> busy.sorted().mapNotNull { n -> (r.snap?.nozzles?.get(n)?.size?.takeIf { it > 0 } ?: r.printer.sizes[n])?.let { n to it } } }.orEmpty(); val size = sizes.firstOrNull()?.second
    val uneven = sizes.groupBy({ it.second }, { it.first }).takeIf { it.size > 1 }?.let { g -> g.entries.joinToString(" and ") { (mm, l) -> "${nozzleWords(l.toSet())} ${if (l.size == 1) "is" else "are"} ${Inside.trim(mm)} mm" } + ". All nozzles in one print have to be the same size. Choose others, or change the nozzle." }
    var fitted by remember { mutableStateOf<Pair<String?, Double?>?>(null) }
    LaunchedEffect(choice?.printer, size) { val c = choice; if (c != null) { withContext(Dispatchers.Default) { presets.fit(c.printer, size) }; fitted = c.printer to size; if (slicer.inside.value.layer != null && slicer.state.value !is SliceState.Working && presets.choice.value?.process != c.process) slicer.fill(slicer.inside.value.copy(layer = null)) } }
    LaunchedEffect(heads, size) { fits = heads; if (slicer.fitted.let { it != null && it != (heads?.high to size) }) slicer.cancel() }
    val mixed by produceState<Pair<List<String>, Ready>?>(null, choice, bundles, filaments, heads) {
        val c = choice; val f = filaments; if (c != null && f != null && f.none { it.isEmpty() }) value = f to withContext(Dispatchers.Default) {
            runCatching { presets.flatten(c, f, heads).let { r -> SliceProfile(r.json.toString()).let { Ready(c, r, it, it.trouble, heads, bundles) } } }.getOrElse { Ready(c, null, null, it.message ?: "These presets couldn't be read.", heads, bundles) }
        }
    }
    val now = (if (filaments == null) ready?.takeIf { it.choice == choice } else mixed?.takeIf { it.first == filaments && it.second.choice == choice }?.second)?.takeIf { it.heads == heads && it.from === bundles && fitted == (choice?.printer to size) }
    val count = busy.size
    fun start(t: Trial) {
        val p = now?.flat?.json ?: return; readying = true
        scope.launch { try {
            val h = if (t.reads || t == Trial.Advance) real?.let { ctx.repo.habits(it.printer.id, nozzle ?: 0) } else null
            slicer.tryOut(withContext(Dispatchers.Default) { Tryout.of(t, p, wide, h) }); trying = true; layers = false; finger = Finger.Look; list.scrollTo(0)
        } catch (e: PresetTrouble) { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(e.message!!, withDismissAction = true, duration = SnackbarDuration.Long) } finally { readying = false } }
    }
    // Another filament or nozzle has other values to try.
    LaunchedEffect(trial, now, wide, state is SliceState.Idle) { val t = trial; val p = now?.flat?.json; if (t != null && p != null && slicer.state.value is SliceState.Idle) runCatching { Tryout.of(t.trial, p, wide, t.habits) }.getOrNull()?.let { if (it != t) slicer.tryOut(it) } }
    LaunchedEffect(parcel, filed) { val t = trial; val c = choice; val s = (state as? SliceState.Done)?.result; if (t != null && c != null && s != null && (parcel is Parcel.There && parcel.cut === s.cut || filed === s.cut)) now?.flat?.json?.let { slicer.tested(Tested.of(System.currentTimeMillis(), c.printer, c.filament, nozzle, t, it)) } }
    val finally = remember(now, supports, inside) { now?.flat?.json?.let { inside.into(supports.into(it)) } }
    val tower = remember(placed, finally, count, bed, wish, plate) { val f = finally; val p = placed; val t = if (full) plate?.turned else turned; val m = model
        if (count < 2 || !wish.on || byPart && full || f == null || p == null || t == null || m == null || bed == null) null else Tower.of(f, p, bed, count, f.optString("enable_support") == "1", wish, if (full) plate!!.copies(p.spots[0]) else Copy.all(m.name, t, pose, p)) }
    val spoolTints = List(nozzles) { slot(it)?.color ?: plan?.nozzles?.entries?.find { e -> e.value == it }?.let { e -> make?.colour(e.key) } ?: 0xB0B0B0 }
    val tints = plan?.let { p -> wants.map { p.mixes[it]?.colour(spoolTints::get) ?: spoolTints[p.nozzles.getValue(it).coerceIn(0, nozzles - 1)] } }.orEmpty()
    /** What can be mixed, and what the mixing page is open for: a color of the model, or [Mix.WHOLE]. */
    val pots = if (nozzles < 2 || alone) emptyList() else List(nozzles) { n -> Pot(n, slot(n)?.color, if (spools == null) "" else slot(n)?.words, FilamentCheck.family(materials[preset(n)].orEmpty())) }.takeIf { it.mixable() }.orEmpty()
    var mixingFor by remember(model) { mutableStateOf<Int?>(null) }
    fun suggestion(want: Int?) = want?.let { w -> pots.filter { it.words != null && it.colour != null }.associate { it.nozzle to it.colour!! }.let { c -> Mix.closest(w, c) { n -> pots[n].kind } } }
    fun mix(f: Int, x: Mix?) = slicer.colour(chosen.copy(mixes = if (x == null) chosen.mixes - f else chosen.mixes + (f to x)))
    // The model's own colors go to the nozzles they'd be printed with, even while all of it is set to be printed in one.
    val canDye = nozzles > 1 && !full && !working && !shaping && !opening && turned?.turn === pose.turn && model != null
    fun dye() {
        val m = model ?: return; val main = nozzle ?: 0; val c = make?.filaments?.takeIf { it.size > 1 }?.let { f -> val auto = ColourMatch.nozzles(f.map(make::colour), spools?.slots.orEmpty(), nozzles); plan ?: Colouring(f.withIndex().associate { (i, k) -> k to (chosen.nozzles[k] ?: auto[i]) }, mixes = chosen.mixes.filterKeys { it in f }) }
        val p = Paints.of(m.mesh, c, main, whole, if (spools == null) emptyList() else List(nozzles, ::slot), nozzles)
        inks = p to chosen.copy(nozzles = p.inks.associate { it.number to (it.nozzle ?: main) }, mixes = p.inks.mapNotNull { k -> k.mix?.let { k.number to it } }.toMap(), one = false); grip = null; moving = false; dyeing = true
    }
    // Android may have stopped the app on that page.
    LaunchedEffect(dyeing, canDye, make) { if (dyeing && inks == null && canDye) dye() }
    mixingFor?.takeIf { pots.isNotEmpty() && !working }?.let { f -> MixSheet(pots, team?.mixes?.get(f) ?: suggestion(make?.colour(f).takeIf { f != Mix.WHOLE }), { mixingFor = null }) { mixingFor = null; mix(f, it) } }
    /** Where every copy's middle is, from the middle of the bed, with this one where the finger has it. */
    fun middles(h: Held?): List<List<Spot>> { val b = bed!!; val mx = (b.left + b.right) / 2; val my = (b.front + b.back) / 2; return stand.mapIndexed { i, l -> l.mapIndexed { c, s -> val k = i == h?.item && c == h.copy; Spot(s.x + (if (k) h!!.x else 0.0) + feet[i].wide / 2 - mx, s.y + (if (k) h!!.y else 0.0) + feet[i].deep / 2 - my) } } }
    /** While the next tap takes a copy off, and while the owner is asked whether all copies are meant. */
    var taking by remember { mutableStateOf(false) }; var removing by remember(model) { mutableStateOf(false) }; LaunchedEffect(model, pose, shown, working) { taking = false }
    Opened(taking) { taking = false }
    if (removing) model?.let { m -> val name = m.name.substringBeforeLast('.')
        AlertDialog({ removing = false }, { TextButton({ removing = false }) { Text("Back") } }, title = { Text("Remove $name") }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("There are ${pose.copies} of it on the bed.")
            Primary("Pick one in the picture", Modifier.fillMaxWidth()) { removing = false; layers = false; taking = true }
            Secondary("Remove all ${pose.copies}", Modifier.fillMaxWidth()) { removing = false; slicer.takeOff(seat) }
        } })
    }
    /** Drags one copy at a time, or the tower. A model on its own can be dragged from anywhere, as there's nothing else it could mean. */
    val hands = object : Hands {
        private var tall: Pair<Double, Double>? = null; private var single: Pair<Double, Double>? = null
        override fun take(o: DoubleArray, d: DoubleArray, on: Pair<Double, Double>?): Boolean {
            val p = placed; val b = bed; if (working || arranging || p == null || b == null || feet.size != stand.size || grip?.let { it.on === (if (full) plate else model) && full } == true) return false
            val one = stand.sumOf { it.size } == 1; val under = if (one) null else Layout.under(feet, stand, o, d); tall = null; single = null
            val block = tower?.room?.takeIf { r -> under == null && on != null && on.first in r[0]..r[2] && on.second in r[1]..r[3] }
            if (block != null) { tall = (block[0] + block[2]) / 2 to (block[1] + block[3]) / 2; slicer.moving(); return true }
            if (one) { single = p.x to p.y; slicer.moving(); return true }
            val (i, c) = under ?: return false
            slicer.moving(); if (full) slicer.turnTo(i); grip = Held((if (full) plate else model)!!, i, c); return true
        }
        override fun drag(x: Double, y: Double) {
            if (slicer.state.value is SliceState.Working) return; val b = bed ?: return
            tall?.let { (a, c) -> slicer.block(slicer.tower.value.copy(x = a + x, y = c + y)); return }
            single?.let { (a, c) -> val f = feet.firstOrNull() ?: return; val sx = ((b.wide - f.wide) / 2).coerceAtLeast(0.0); val sy = ((b.deep - f.deep) / 2).coerceAtLeast(0.0); slicer.change { it.copy(x = (a + x).coerceIn(-sx, sx), y = (c + y).coerceIn(-sy, sy), by = null) }; return }
            val h = grip ?: return; val f = feet.getOrNull(h.item) ?: return; val s = stand.getOrNull(h.item)?.getOrNull(h.copy) ?: return
            // Dragging stops at the edge of the bed.
            grip = h.to((s.x + x).coerceIn(b.left, maxOf(b.left, b.right - f.wide)) - s.x, (s.y + y).coerceIn(b.front, maxOf(b.front, b.back - f.deep)) - s.y, true)
        }
        override fun drop() {
            tall = null; single = null; val h = grip ?: return; val b = bed
            if (b == null || h.on !== (if (full) plate else model) || slicer.state.value is SliceState.Working || h.item !in stand.indices) { grip = null; return }
            slicer.put(middles(h))
            grip = if (full) h.to(h.x, h.y, false) else null
        }
    }
    fun arrange() {
        val all = slicer.items() ?: return; val b = bed ?: return; val f = finally; val room = f != null && count > 1 && wish.on && !(byPart && full); arranging = true
        scope.launch {
            val a = try { withContext(Dispatchers.Default) { Arranged.of(all, b, apart.takeIf { full }) { at, copies -> !room || Tower.of(f!!, at, b, count, f.optString("enable_support") == "1", wish.copy(x = null, y = null), copies).let { it != null && it.trouble == null } }
                // Planned from the outlines, and measured properly once it is chosen.
                ?.let { p -> Arranged(p.turned.mapIndexed { i, t -> if (t === all[i].turned) t else Turned.of(all[i].model.mesh, t.turn) }, p.by, p.x, p.y) } } } finally { arranging = false }
            if (slicer.items()?.let { Slicer.same(it, all) } != true || slicer.state.value is SliceState.Working) return@launch
            if (a != null) { grip = null; slicer.arrange(a); tidied++ } else snack.showSnackbar(if (all.size == 1 && all[0].pose.copies == 1) "This model is too big for the bed." else if (apart != null && full) "These don't fit one after another. Print them layer by layer, make some smaller, or take one off." else "These don't all fit on the bed, even turned. Make some smaller, print fewer copies, or take one off.")
        }
    }
    var ramp by rememberSaveable { mutableStateOf<Ramp?>(null) }
    val ramps = remember(path) { path?.let { p -> Ramp.entries.filter { if (it == Ramp.Spools) p.tools.size > 1 else it == Ramp.Kinds || p.gauge?.has(it) == true } }.orEmpty() }
    val scheme = ramp?.takeIf { it in ramps } ?: if (Ramp.Spools in ramps) Ramp.Spools else Ramp.Kinds
    val shades by produceState<Shades?>(null, path, scheme) { val p = path; value = if (p == null || scheme.plain) null else withContext(Dispatchers.Default) { Shades.of(p, scheme) } }
    DisposableEffect(working, going) { view.keepScreenOn = working || going; onDispose { view.keepScreenOn = false } } // Android may pause the slicer once the app is out of sight

    val recent by slicer.recent.collectAsStateWithLifecycle(); val again by slicer.again.collectAsStateWithLifecycle(); var shelf by remember { mutableStateOf(false) }
    if (shelf) AlertDialog({ shelf = false }, { TextButton({ shelf = false }) { Text("Close") } }, title = { Text("Recent models") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { Recent(recent, !working && !opening, slicer::forget) { shelf = false; slicer.open(it) } } })
    if (adding) AlertDialog({ adding = false }, { TextButton({ adding = false }) { Text("Back") } }, title = { Text("Add another model") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
        Secondary("Choose a file", Modifier.fillMaxWidth()) { adding = false; pickMore.launch(arrayOf("*/*")) }
        Recent(recent, true, slicer::forget) { adding = false; slicer.open(it, true) }
    } })
    val offers by slicer.offers.collectAsStateWithLifecycle()
    if (offers.isNotEmpty()) OffersDialog(offers, working, model != null, slicer.besides, slicer::choose, slicer::chooseNone)
    val waiting by ctx.haul.parts.collectAsStateWithLifecycle(); var choosing by remember { mutableStateOf(false) }
    if (choosing) HaulDialog({ choosing = false }) { choosing = false }

    Scaffold(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, bottomBar = { if (!aside && judging == null) tabs() },
        topBar = {
            TopAppBar({ Text(judging?.tryout?.trial?.label ?: if (listing) "Calibration prints" else model?.name?.substringBeforeLast('.') ?: "Slice", style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackArrow() }, actions = {
                if (aside || listing || trial != null || judging != null) return@TopAppBar
                if (model != null) ArrangeButton(moving) { moving = it }
                if (model != null && recent.isNotEmpty()) IconButton({ shelf = true }, enabled = !working && !opening) { Icon(Icons.Outlined.History, "Recent models") }
                if (model != null) IconButton({ pick.launch(arrayOf("*/*")) }, enabled = !working && !opening) { Icon(Icons.Outlined.FolderOpen, "Choose another model") }
            }, colors = barColors())
        },
    ) { pad ->
        val m = model.takeIf { !listing }; val c = choice
        val picture: @Composable (Modifier) -> Unit = { outer -> Box(outer) { val mod = Modifier.fillMaxSize()
            if (m != null && bed != null && painter != null) View3d(bed, painter.mesh, painter.turned, easel, painter.percent, null, 0, Finger.Look, mod, plain = 0xBDB5CC, painter = painter, tap = { _, _ -> })
            else if (m != null && bed != null && dyer != null) View3d(bed, dyer.mesh, dyer.turned, easel, dyer.percent, null, 0, Finger.Look, mod, plain = dyer.palette!!.colour(dyer.palette.base), painter = dyer, tap = { _, _ -> })
            else if (m != null && bed != null && blade != null) View3d(bed, m.mesh, turned, easel, pose.percent, null, 0, Finger.Look, mod, plain = 0xBDB5CC, ring = blade.frame(), knife = blade.knife(), tap = { _, _ -> })
            else if (m != null && bed != null && mold != null) View3d(bed, m.mesh, turned, easel, pose.percent, null, 0, Finger.Move, mod, plain = 0xBDB5CC, hands = mold, ghosts = mold.ghosts(), tap = { _, _ -> })
            else if (m != null && bed != null) View3d(bed, if (full) plate?.mesh else m.mesh, if (full) plate?.turned else turned, placed, if (full) 100.0 else pose.percent, shown, layer, if (shown != null || working) Finger.Look else if (taking) Finger.Face else finger, mod, tints, if (plan != null) null else whole?.colour(spoolTints::get) ?: loaded?.color, if (scheme == Ramp.Spools) spoolTints else emptyList(), tower?.room?.takeIf { shown == null }, tower?.trouble != null, painted, null, pieces, held2?.takeIf { it.down }?.let { h -> band(feet[h.item], moved!![h.item][h.copy]) }, hands, if (full) plate?.items?.map { listOf(it.model, it.pose.percent, it.pose.copies) } to tidied else m.mesh to tidied, ghosts = if (moved == null) ghosts else emptyList(), shades = shades) { o, d ->
                val t = turned; val p = placed
                if (taking) { Layout.under(feet, stand, o, d)?.let { (i, c) -> taking = false; grip = null; slicer.takeCopy(i, c, middles(null)) } }
                else if (full) { if (plate != null && p != null && !working) scope.launch {
                    val (hit, n) = withContext(Dispatchers.Default) { plate.mesh.faceAt(plate.turned, 100.0, p.spots, o, d) } ?: return@launch
                    val now = slicer.items(); if (now == null || !Slicer.same(plate.items, now)) return@launch
                    slicer.turnTo(plate.owner(hit)); slicer.change { it.copy(turn = it.turn.then(Turn.down(n[0], n[1], n[2]))) }; finger = Finger.Look
                } } else if (t != null && p != null && t.turn === pose.turn && !working) scope.launch {
                    val n = withContext(Dispatchers.Default) { m.mesh.face(t, pose.percent, p.spots, o, d) } ?: return@launch
                    slicer.change { if (it.turn === t.turn) it.copy(turn = it.turn.then(Turn.down(n[0], n[1], n[2]))) else it }
                    finger = Finger.Look
                }
            }
            if (!aside && trial == null && m != null && bed != null && shown == null && !working) FlowRow(Modifier.align(Alignment.BottomStart).padding(16.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
                // Here, because the list below may be scrolled.
                if (taking) { Surface(Modifier.align(Alignment.CenterVertically), color = MaterialTheme.colorScheme.inverseSurface, shape = buttonCorner()) { Text("Tap the copy to take off", Modifier.padding(16.dp, 10.dp), style = MaterialTheme.typography.labelLarge) }; OnView(Icons.Outlined.Close, "Never mind", true) { taking = false } }
                else { OnView(Icons.Outlined.Dashboard, "Arrange", !arranging && !opening && !shaping && turned != null, ::arrange)
                if (undoable) OnView(Icons.AutoMirrored.Outlined.Undo, "Undo", !arranging && !shaping) { grip = null; slicer.undo() } }
            }
        } }
        val controls: @Composable (Modifier) -> Unit = { mod ->
            CompositionLocalProvider(LocalOwner provides choice?.let { Owner(it.printer, nozzle) }) { Column(mod) {
                if (moving && m != null) key(nozzles) { Arranging(Arrange.slice(nozzles, boxes), Modifier.weight(1f), { slicer.order(Arrange.words(boxes, it)) }, { slicer.order(null) }.takeIf { boxes != null }) { moving = false } }
                else Column(Modifier.weight(1f).verticalScroll(list).padding(16.dp, 8.dp, 16.dp, 16.dp), Arrangement.spacedBy(14.dp)) {
                    trouble?.let { Panel { Text(it, color = MaterialTheme.colorScheme.error) } }
                    if (waiting.isNotEmpty() && !working && !opening && !listing && trial == null) Panel { HaulBar(waiting.size) { choosing = true } }
                    if (m == null && !opening && !listing) Panel {
                        PanelTitle("Slice on this phone")
                        Quiet("Choose an STL, 3MF or ZIP, or find a model on the 3Drop tab. You can also share one to Nozzlewise from another app. It's sliced with your own Orca presets, never with the settings in the file.")
                    }
                    if (listing && c != null) Panel { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { SpoolPicture(loaded?.color, 48.dp); Column(Modifier.weight(1f)) { Text(c.filament); Quiet(listOfNotNull("Nozzle ${(nozzle ?: 0) + 1}".takeIf { nozzles > 1 }, now?.flat?.json?.let { Tryout.now(it, "nozzle_diameter") }?.let { "${Inside.trim(it)} mm" }).joinToString(", ")) }; Secondary(if (changing) "Close" else "Change") { changing = !changing } } }
                    trial?.let { TrialPanel(it, wide, !working, real?.isU1 == true) { w -> wide = w } }
                    if (m == null && !opening && !listing && recent.isNotEmpty()) Panel { PanelTitle("Recent models"); Recent(recent, true, slicer::forget) { slicer.open(it) } }
                    if (m != null && again && !working) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Quiet("Set up as you left it last time.", Modifier.weight(1f)); TextButton(slicer::startFresh) { Text("Start fresh") } }
                    if (m != null && bed != null) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                            if (path != null) FilterChip(shown != null, { layers = true }, { Text("Layers") })
                            Finger.entries.filter { trial == null || it != Finger.Face }.forEach { f -> FilterChip(shown == null && finger == f, { layers = false; finger = f }, { Text(f.label) }, enabled = !working) }
                        }
                        if (shown != null) LayersPanel(shown, layer, spoolTints, ramps, scheme, shades?.takeIf { it.by == scheme && it.of === shown }, { ramp = it }) { layer = it } else {
                            if (finger != Finger.Look && !working) Quiet(if (finger == Finger.Move) "Drag ${if (stand.sumOf { it.size } > 1) "a model" else "to move the model"}${if (tower != null) (if (stand.sumOf { it.size } > 1) " or the tower" else ", or the tower") else ""}${if (stand.sumOf { it.size } > 1) " to move it, or beside them to turn the view" else ""}. Two fingers zoom and slide the view." else "Tap the side of the model that should lie on the bed.")
                            pathTrouble?.let { Quiet(it) }
                        }
                    }
                    // What it prints with comes before everything else about the print.
                    if (m != null && !full && nozzles == 1 && wants.size > 1) Panel { PanelTitle("Colors"); Quiet("This model has ${wants.size} colors. This printer has one nozzle, so it's printed in one.") }
                    if (m != null && several && c != null) ColoursPanel(make!!, plan, spools, if (spools == null) "The app doesn't know yet what's loaded in the ${real?.printer?.name ?: "printer"}. " + (if (real == null && possible.size > 1) "Choose the printer at \"Send to\" below." else "Turn it on, then press Sync below. You can also choose the filaments yourself.") else if (real?.fresh() == false) "As last seen in the ${real.printer.name}. It isn't connected now." else null, nozzles, brands, materials, !working, plate?.items?.map { it.model.name.substringBeforeLast('.') }, byPart, ::dye.takeIf { canDye }, { slicer.colour(chosen.copy(one = it)) },
                        pots, { suggestion(make.colour(it).takeIf { !full }) }, { f, x -> if (x == null) mixingFor = f else mix(f, x) }, { f, n -> slicer.colour(chosen.copy(nozzles = plan!!.nozzles + (f to n), mixes = chosen.mixes - f)) }) { n, name -> slot(n)?.let { keep(n, it, name, c) }; slicer.colour(chosen.copy(filaments = chosen.filaments + (n to name))) }
                    val b = bundles.find { it.name == c?.printer }
                    if (listing && c != null && !changing) Unit else if (c == null || b == null) Panel {
                        PanelTitle("Bring in your Orca presets")
                        Quiet("In Orca on the computer, export the printer as a \"Printer config bundle\". Copy the .orca_printer file to this phone and choose it here. Do this once for each printer.")
                        Primary("Import a printer", Modifier.fillMaxWidth()) { import.launch(arrayOf("*/*")) }
                    } else Panel {
                        PanelTitle("Print with")
                        if (nozzles > 1 && real != null) Nozzles(real, spools, team?.filaments?.keys ?: setOfNotNull(nozzle), plan != null, !working, syncing, fresh, { i, slot -> if (whole != null) mix(Mix.WHOLE, null); slicer.useNozzle(i); use(i, slot) }) {
                            syncing = true; fresh = false
                            scope.launch { val why = try { sync(real.printer.id) } finally { syncing = false }; fresh = why == null; if (why != null) { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(why) } }
                        }
                        if (nozzles > 1 && real?.isU1 == true && sizes.isNotEmpty()) {
                            var open by remember { mutableStateOf<Int?>(null) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { sizes.forEach { (n, mm) -> AssistChip({ open = n }, { Text("Nozzle ${n + 1}, ${Inside.trim(mm)} mm") }, trailingIcon = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp)) }) } }
                            open?.let { n -> NozzleSheet(real, Heater(if (n == 0) "extruder" else "extruder$n", 0.0, 0.0, true), tip = true) { open = null } }
                        }
                        if (nozzles == 1 && real != null && (loaded != null || real.tellsLoaded)) {
                            var spool by remember { mutableStateOf(false) }
                            Row(Modifier.fillMaxWidth().clip(corner(0.6f)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(!working, "Change loaded filament", Role.Button) { spool = true }.padding(12.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                SpoolPicture(loaded?.color, 48.dp)
                                Column(Modifier.weight(1f)) { Quiet("Loaded in the ${real.printer.name}"); Text(loaded?.words ?: "Not set"); if (loaded != null) SpoolColour(loaded.color); size?.let { Quiet("${Inside.trim(it)} mm nozzle") } }
                                Secondary("Change", enabled = !working) { spool = true }
                            }
                            if (spool) PickLoaded(real) { spool = false }
                        }
                        if (plan == null && whole != null) {
                            MixRow(whole, { slot(it)?.color }, !working, { mixingFor = Mix.WHOLE }) { mix(Mix.WHOLE, null) }
                            whole.nozzles.sorted().forEach { n -> NozzleFilament(n, team.filaments[n].orEmpty(), spools?.slots?.getOrNull(n), brands, materials, !working) { i, name -> slot(i)?.let { keep(i, it, name, c) }; slicer.colour(chosen.copy(filaments = chosen.filaments + (i to name))) } }
                            Unlike(whole, team, materials)
                        }
                        if (trial != null || listing) Unit else if (plan == null && nozzles > 1 && !full) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                            Secondary("Paint colors", Modifier.weight(1f), canDye, onClick = ::dye); if (whole == null && pots.isNotEmpty()) Secondary("Mix a color", Modifier.weight(1f), !working) { mixingFor = Mix.WHOLE }
                        } else if (plan == null && whole == null && pots.isNotEmpty()) Secondary("Mix a color", Modifier.fillMaxWidth(), !working) { mixingFor = Mix.WHOLE }
                        if (plan == null && whole == null) ChooseFilament("Filament", c.filament, brands, !working) { choose(c.copy(filament = it)); if (loaded != null) keep(nozzle ?: 0, loaded, it, c) }
                        if (real?.isU1 == true && now?.flat != null) NozzleNotes(real, now.flat.json, busy.sorted(), { n -> team?.filaments?.get(n) ?: c.filament }, materials) { all -> all.forEach { ctx.repo.setHardened(real.printer.id, it, true) } }
                        val type = materials[c.filament].orEmpty()
                        if (plan == null && whole == null && loaded != null && loaded.type.isNotEmpty() && type.isNotEmpty() && !SpoolMatch.suits(loaded, type)) Text(
                            (if (nozzles > 1) "Nozzle ${nozzle!! + 1} has ${loaded.words}" else "The ${real?.printer?.name} has ${loaded.words} loaded") + ", but this preset is for $type." + (if (materials.values.none { SpoolMatch.suits(loaded, it) }) " None of your presets for this printer is for ${loaded.type}." else ""),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        Choose("Printer", c.printer, bundles.map { it.name }, !working) { n -> presets.last(n)?.let(::choose) }
                        if (possible.size > 1 && sure.size != 1) Choose("Send to", real?.printer?.name ?: "Not chosen", possible.map { it.printer.name }, !working) { n -> possible.find { it.printer.name == n }?.let { presets.link(c.printer, it.printer.id); pointed = it.printer.id } }
                        Choose("Process", c.process, b.processNames, !working) { choose(c.copy(process = it)) }
                        now?.flat?.let { f ->
                            val plates = PresetStore.plates(f.json).associateBy { "${it.removeSuffix(" Plate")}, ${PresetStore.plateTemp(f.json, it)}°" }; val on = f.json.getString("curr_bed_type")
                            if (plates.isNotEmpty()) Choose("Plate", plates.entries.first { it.value == on }.key, plates.keys.toList(), !working) { choose(c.copy(plate = plates[it])) }
                            if (plan == null && whole == null && nozzles > 1 && nozzle == null) Quiet("No nozzle is picked, so this prints with nozzle 1.")
                            if (f.left.isNotEmpty()) Quiet("This slicer is older than your desktop one and doesn't know these settings of yours: ${f.left.joinToString()}.")
                            if (now.profile?.labelled == false && (pose.copies > 1 || full)) Quiet("\"Exclude objects\" is off in this process, so you won't be able to skip one of them while printing.")
                        }
                        Secondary("Import a printer", Modifier.fillMaxWidth(), enabled = !working) { import.launch(arrayOf("*/*")) }
                    }
                    if (listing && c != null) TrialList(tested, c.filament, now?.flat?.json?.let { Tryout.now(it, "nozzle_diameter") }?.let { presets.done(c.printer, c.filament, it) }.orEmpty(), !readying && now?.flat != null, real?.isU1 == true, { judging = it }, slicer::answered, ::start)
                    if (trial == null && !listing) Arrange.slice(nozzles, boxes).forEach { box -> key(box.id) { when (box.id) {
                        "trials" -> if (!box.off && !opening) Panel { PanelTitle("Calibration prints"); Quiet("Print a small test, pick the part that looks best, and the app keeps it for that filament."); tested.size.let { if (it > 0) Text(if (it == 1) "One is waiting for your pick." else "$it are waiting for your pick.") }
                            Secondary("Show them", Modifier.fillMaxWidth(), !working && !shaping && wet == null && (m == null || turned?.turn === pose.turn)) { trying = true } }
                        "bed" -> if (bed != null && shown == null) if (m != null) PlatePanel(slicer.items().orEmpty().ifEmpty { plate?.items.orEmpty() }, seat, if (rest.none { (it.model.mesh.make?.filaments?.size ?: 1) > 1 } && (m.mesh.make?.filaments?.size ?: 1) < 2) null else if (nozzles > 1) "A model with several colors of its own prints in one here." else "Everything prints in one color.", !working && !opening, slicer::turnTo, slicer::takeOff) { adding = true }
                        "place" -> if (m != null && bed != null && shown == null) if (own != null) PlacePanel(pose, own, !working && !shaping && !opening && turned?.turn === pose.turn, slicer::change, slicer::reshape, { slicer.reshape({ if (!it) scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar("It already lies the best way.") } }) { mesh, turn -> LayFlat.of(mesh, turn)?.let(turn::then) } }, { cutting = true }, { molding = true }, mods.size) { if (pose.copies > 1) removing = true else slicer.takeOff(seat) }
                        "order" -> if (m != null && full && able) Panel {
                            PanelTitle("Order")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!byPart, { slicer.oneByOne(false) }, { Text("Layer by layer") }, enabled = !working); FilterChip(byPart, { slicer.oneByOne(true) }, { Text("One after another") }, enabled = !working)
                            }
                            Quiet(if (byPart) "Each model is finished before the next is started, so there's one nozzle change for each color and no tower. The print head needs room, so they stand further apart, and tall ones may not fit. Try not to pause it: when the head moves away to park, it could hit a finished model." else "Everything grows together. With several colors, every layer changes nozzles${if (wish.on) " and a tower is printed beside the models" else ""}.")
                        }
                        "supports" -> ready?.flat?.takeIf { m != null }?.let { Box(Modifier.bringIntoViewRequester(toSupports)) { SupportsPanel(supports, it.json, !working, holding, { holding = it }, slicer::support, marks, rest.any { it.marks != null }, marks != null && marks === m?.mesh?.painted, if (full) m?.name?.substringBeforeLast('.') else null, { painting = true }) {
                            if (nozzles > 1 && byPart && full) Quiet("Supports of another material need the models printed layer by layer.")
                            else if (nozzles > 1 && c != null) SupportMaterials(supports, it.json, (plan?.model ?: whole?.nozzles ?: setOf(nozzle ?: 0)), now?.flat?.json, spools, nozzles, team, brands, materials, !working, slicer::support) { n, name -> slot(n)?.let { keep(n, it, name, c) }; slicer.colour(chosen.copy(filaments = chosen.filaments + (n to name))) }
                        } } }
                        "tower" -> if (m != null && count > 1 && !(byPart && full)) now?.flat?.let { TowerPanel(wish, it.json, tower, busy.sorted(), spools, !working, slicer::block) }
                        "basic" -> ready?.flat?.takeIf { m != null }?.let { InsidePanel(inside, it.json, !working, slicer::fill) }
                        "finer" -> ready?.flat?.takeIf { m != null }?.let { FinerPanel(inside.more, now?.flat?.json ?: it.json, busy.sorted(), nozzles, !working) { f -> slicer.fill(inside.copy(more = f)) } }
                    } } }
                }
                // Always in reach, whatever the list above is scrolled to.
                Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                    val s = state; val why = if (c == null) null else uneven ?: now?.trouble ?: Mix.UNLIKE.takeIf { team != null && team.mixes.values.any { it.unlike(team, materials) } } ?: Finer.LONE.takeIf { inside.more.vase && m != null && (full || pose.copies > 1 || (team?.model?.size ?: 1) > 1) } ?: Finer.HELD.takeIf { inside.more.vase && m != null && held } ?: laid.second.takeIf { full } ?: placed?.trouble ?: tower?.trouble ?: Tower.NO_ROOM.takeIf { count > 1 && wish.on && !(byPart && full) && placed != null && turned != null && now?.flat != null && tower == null }
                    when {
                        opening -> { Text("Opening the model"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        listing -> if (readying || c != null && now == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else now?.trouble?.let { Text(it, color = onPage(MaterialTheme.colorScheme.error)) }
                        m == null -> Primary("Choose a model", Modifier.fillMaxWidth()) { pick.launch(arrayOf("*/*")) }
                        s is SliceState.Working -> {
                            LinearProgressIndicator({ s.percent / 100f }, Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Quiet("${s.stage}. Keep Nozzlewise open.", Modifier.weight(1f)); Secondary("Stop") { slicer.cancel() } }
                        }
                        s is SliceState.Done -> {
                            Text("${PrintWatcher.duration(s.result.seconds)}, %.1f g, %.1f m".format(s.result.grams, s.result.metres) + (s.result.cut?.takeIf { it.nozzles > 1 }?.let { ", ${nozzleWords(it.with.keys)}" } ?: ""), style = MaterialTheme.typography.titleMedium)
                            if (s.result.tower >= 0.05) Quiet("%.1f g of that is the prime tower.".format(s.result.tower))
                            val mine = parcel?.takeIf { it.cut === s.result.cut }; val to = real?.printer?.name
                            val keep = @Composable { mod: Modifier -> Secondary("Save G-code", mod) { save.launch((plate?.title ?: m.name.substringBeforeLast('.')) + ".gcode") } }
                            hanging?.takeIf { mine == null || mine is Parcel.Lost }?.let { h ->
                                Hint("From layer ${h.layer + 1}, %.1f mm up, part of this seems to print on nothing. Supports may help.".format(h.height), { moving = false; layers = true; layer = h.layer; scope.launch { list.animateScrollTo(0) } }) {
                                    slicer.support(supports.copy(on = true)); moving = false; holding = true; scope.launch { toSupports.bringIntoView() }
                                }
                            }
                            when {
                                mine is Parcel.Going -> {
                                    LinearProgressIndicator({ mine.percent / 100f }, Modifier.fillMaxWidth())
                                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Quiet(if (mine.percent < 100) "Sending, ${mine.percent}%. Keep Nozzlewise open." else "The printer is reading the file.", Modifier.weight(1f)); Secondary("Stop", onClick = stopSending) }
                                }
                                mine is Parcel.There -> {
                                    Quiet("On the ${printers.find { it.printer.id == mine.id }?.printer?.name ?: "printer"} as ${mine.path}")
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { keep(Modifier.weight(1f)); Primary("Start print", Modifier.weight(1f), onClick = askToStart) }
                                }
                                real != null -> {
                                    if (mine is Parcel.Lost) Text(mine.why, color = onPage(MaterialTheme.colorScheme.error))
                                    Primary("Send to $to", Modifier.fillMaxWidth()) { presets.link(s.result.cut!!.preset, real.printer.id); send(real.printer.id, s.result) }
                                    keep(Modifier.fillMaxWidth())
                                }
                                else -> { Quiet(if (possible.size > 1) "To send this, choose the printer under \"Print with\"." else "To send this, add its printer on the Printers tab first."); keep(Modifier.fillMaxWidth()) }
                            }
                        }
                        else -> {
                            (why ?: (s as? SliceState.Failed)?.why)?.let { Text(it, color = onPage(MaterialTheme.colorScheme.error)) }
                            Primary("Slice", Modifier.fillMaxWidth(), enabled = why == null && wet == null && !shaping && now?.flat != null && turned?.turn === pose.turn && (!full || plate != null && plate.apart == apart)) { now?.flat?.let { slicer.fitted = heads?.high to size; slicer.slice(it.json, c?.printer.orEmpty(), if (plan != null || whole != null) spoolTints else if (nozzle == null) emptyList() else List(nozzles) { n -> slot(n)?.color }, team, plate) } }
                        }
                    }
                }
            } }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(pad)) {
            val high = maxHeight * 0.45f; val most = maxHeight * 0.6f
            val judged = judging
            if (judged != null) Judge(judged, judged.filament in presets.added(judged.printer), bed, real?.isU1 == true, maxWidth > maxHeight, most, { judging = null; choice?.takeIf { it.printer == judged.printer && materials.containsKey(judged.filament) }?.let { choose(it.copy(filament = judged.filament)) }; start(judged.tryout.trial) }) { found ->
                judging = null; slicer.answered(judged)
                if (found != null) scope.launch {
                    val name = withContext(Dispatchers.Default) { presets.tune(judged.printer, judged.filament, judged.tryout.nozzle, found, judged.tryout.trial) }
                    slicer.tuned(judged.printer, judged.filament, name)
                    choice?.takeIf { it.printer == judged.printer && it.filament == judged.filament }?.let { c -> choose(c.copy(filament = name)); if (loaded != null) keep(nozzle ?: 0, loaded, name, c) }
                    snack.currentSnackbarData?.dismiss(); snack.showSnackbar(if (name == judged.filament) "Saved in \"$name\"" else "Saved as \"$name\", your own copy under Custom. The original stays.", withDismissAction = true, duration = SnackbarDuration.Long)
                }
            } else if (aside) {
                val tools: @Composable (Modifier) -> Unit = { mod -> val how = "One finger paints, or turns the view when it starts beside the model. Two slide and zoom."
                    if (painter != null) PaintPanel(painter, mod, how) { painting = false } else if (dyer != null) PaintPanel(dyer, mod, how) { dyeing = false }
                    else if (mold != null) ModPanel(mold, if (nozzles < 2 || byPart && full) emptyList() else List(nozzles) { n -> "Nozzle ${n + 1}" + slot(n)?.type?.takeIf { it.isNotEmpty() }?.let { ", $it" }.orEmpty() }, held, mod, { slicer.support(supports.copy(on = true)) }) { molding = false }
                    else CutPanel(blade!!, mod, shaping, if (blade.keep == 0 && nozzles > 1 && (m?.mesh?.make?.filaments?.size ?: 1) > 1) "With both halves on the bed, each prints in one color. Keep one at a time to print it in all of its colors." else null, { cutting = false }) { slicer.divide(blade.slash, blade.keep != 2, blade.keep != 1, blade.pins()) } }
                if (maxWidth > maxHeight) Row { picture(Modifier.weight(1f).fillMaxHeight()); tools(Modifier.width(400.dp).fillMaxHeight()) }
                else Column { picture(Modifier.fillMaxWidth().weight(1f)); tools(Modifier.fillMaxWidth().heightIn(max = most)) }
            } else if (m == null || bed == null) controls(Modifier.fillMaxSize())
            else if (maxWidth > maxHeight) Row { picture(Modifier.weight(1f).fillMaxHeight()); controls(Modifier.width(400.dp).fillMaxHeight()) }
            else Column { picture(Modifier.fillMaxWidth().height(high)); controls(Modifier.weight(1f)) }
        }
    }
}

/** What is on the bed. The chosen model is the one that the panel below changes. */
@Composable
private fun PlatePanel(items: List<Item>, chosen: Int, note: String?, enabled: Boolean, choose: (Int) -> Unit, remove: (Int) -> Unit, add: () -> Unit) = Panel {
    if (items.size > 1) {
        PanelTitle("On the bed")
        items.forEachIndexed { i, x ->
            val name = x.model.name.substringBeforeLast('.')
            Row(Modifier.fillMaxWidth().selectable(i == chosen, enabled) { choose(i) }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(i == chosen, null, enabled = enabled)
                Text(name + if (x.pose.copies > 1) " × ${x.pose.copies}" else "", Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton({ remove(i) }, enabled = enabled) { Icon(Icons.Outlined.Close, "Take $name off the bed", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Quiet("Choose one to change its size, copies or turn. Supports and print settings are for all of them." + note?.let { " $it" }.orEmpty())
    }
    Secondary("Add another model", Modifier.fillMaxWidth(), enabled, onClick = add)
}

/** Models that were opened before. Opening one brings back its size, turn, supports and print settings. */
@Composable
private fun Recent(all: List<Kept>, enabled: Boolean, forget: (Kept) -> Unit, open: (Kept) -> Unit) = Column {
    val day = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
    all.forEach { k ->
        Row(Modifier.fillMaxWidth().clickable(enabled) { open(k) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(k.name.substringBeforeLast('.'), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(day.format(java.util.Date(k.at)), k.fileName.takeIf { it != k.name }).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ forget(k) }, enabled = enabled) { Icon(Icons.Outlined.Close, "Take ${k.name} off this list", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayersPanel(p: Toolpath, layer: Int, spools: List<Int>, ramps: List<Ramp>, by: Ramp, shades: Shades?, choose: (Ramp) -> Unit, set: (Int) -> Unit) = Panel {
    val at = layer.coerceIn(0, p.layers - 1)
    PanelTitle("Layer ${at + 1} of ${p.layers}, %.2f mm".format(p.heights[at]))
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ set(at - 1) }, enabled = at > 0) { Text("−", Modifier.semantics { contentDescription = "One layer down" }) }
        Slider(at.toFloat(), { set(it.roundToInt()) }, Modifier.weight(1f).semantics { contentDescription = "Layer" }, valueRange = 0f..maxOf(1, p.layers - 1).toFloat(), enabled = p.layers > 1)
        TextButton({ set(at + 1) }, enabled = at < p.layers - 1) { Text("+", Modifier.semantics { contentDescription = "One layer up" }) }
    }
    Choose("Color by", by.label, ramps.map { it.label }, true) { l -> choose(ramps.first { it.label == l }) }
    if (shades != null) Scale(shades, at) else if (by.plain) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (by == Ramp.Spools) p.tools.sorted().forEach { n -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Dot(spools.getOrNull(n)); Quiet("Nozzle ${n + 1}") } }
        else p.used.sorted().forEach { i -> val (name, color) = Toolpath.kinds[i]; Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(12.dp).background(rgb(color), CircleShape)); Quiet(name) } }
    }
}

/** What the colors of the layers stand for: each value there is, or a bar from low to high. Then what this layer has. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Scale(s: Shades, layer: Int) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    fun words(v: Double) = s.by.words(v) + s.by.unit.let { if (it.isEmpty()) "" else if (it[0] in "°%") it else " $it" }
    if (s.few != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        s.few.forEach { v -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(12.dp).background(rgb(Ramp.at(s.part(v))), CircleShape)); Quiet(words(v)) } }
    } else {
        Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.horizontalGradient(Ramp.all.map(::rgb)), CircleShape))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (k in 0..4) Quiet(s.by.words(s.low + (s.high - s.low) * k / 4)) }
    }
    val low = s.lows[layer]; val high = s.highs[layer]
    if (high >= low) Text("This layer: " + (if (low == high) words(high) else "${s.by.words(low)} to ${words(high)}"), style = MaterialTheme.typography.bodyMedium)
    if (s.by == Ramp.Time) Quiet("The time is worked out from the file, so it's about right.")
}

@Composable
private fun Dot(c: Int?) = Box(Modifier.size(16.dp).background(c?.let(::rgb) ?: Color.Transparent, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))

/** Which nozzle prints each color of the model. [plan] is null while it is to be printed in one. [mix] gets a mix for a color, or null to open the page that makes one. */
@Composable
private fun ColoursPanel(m: Make, plan: Colouring?, spools: Spools?, note: String?, nozzles: Int, brands: List<Brands.Brand>, materials: Map<String, String>, enabled: Boolean, models: List<String>?, byPart: Boolean, paint: (() -> Unit)?, one: (Boolean) -> Unit, pots: List<Pot>, closest: (Int) -> Mix?, mix: (Int, Mix?) -> Unit, to: (Int, Int) -> Unit, use: (Int, String) -> Unit) = Panel {
    PanelTitle("Colors")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(plan != null, { one(false) }, { Text(if (models != null) "A color each" else "${m.filaments.size} colors") }, enabled = enabled)
        FilterChip(plan == null, { one(true) }, { Text("One color") }, enabled = enabled)
    }
    if (plan == null) { Quiet("Printed with the nozzle and filament chosen under \"Print with\"."); return@Panel }
    if (models == null) Secondary("Paint colors", Modifier.fillMaxWidth(), paint != null) { paint?.invoke() }
    note?.let { Quiet(it) }
    if (models != null && !byPart) Quiet("With several models, each is printed in one color. To paint colors on one, have it on the bed by itself.")
    fun slot(n: Int) = spools?.slots?.getOrNull(n)
    fun name(n: Int) = nozzleName(n, spools)
    m.filaments.forEachIndexed { i, f ->
        val n = plan.nozzles.getValue(f); val x = plan.mixes[f]; val near = remember(m, f, pots.map { listOf(it.colour, it.words, it.kind) }) { closest(f) }
        fun colour(i: Int) = slot(i)?.takeIf { it.present }?.color
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (models == null) { Dot(m.colour(f)); if (spools != null) Text("→", Modifier.semantics { contentDescription = "is printed in" }) }; if (x != null) Dot(x.colour { colour(it) ?: UNKNOWN }) else if (spools != null) Dot(colour(n))
            Box(Modifier.weight(1f)) { Choose(models?.getOrNull(i) ?: "Color ${i + 1}", x?.name ?: name(n), List(nozzles, ::name), enabled, if (spools == null) null else { i -> Dot(colour(i)) }, if (pots.isEmpty()) null else { close ->
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                if (near != null) DropdownMenuItem({ Column { Text("Closest: " + near.name.replaceFirstChar { it.lowercase() }); Quiet(near.words(::colour)) } }, { close(); mix(f, near) }, leadingIcon = { Dot(near.colour { colour(it) ?: UNKNOWN }) })
                DropdownMenuItem({ Text("Mix a color…", color = MaterialTheme.colorScheme.primary) }, { close(); mix(f, null) })
            }) { s -> to(f, (0 until nozzles).first { name(it) == s }) } }
        }
        if (x != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Quiet(x.words(::colour) + ", in turn", Modifier.weight(1f)); TextButton({ mix(f, null) }, enabled = enabled) { Text("Change") } }
    }
    val used = plan.model.toSortedSet()
    used.forEach { n -> NozzleFilament(n, plan.filaments[n].orEmpty(), slot(n), brands, materials, enabled, use) }
    if (used.mapNotNull { materials[plan.filaments[it]]?.takeIf(String::isNotEmpty)?.let(FilamentCheck::family) }.distinct().size > 1) if (models == null) Text("These are different materials. They may not stick to each other.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    Quiet(if (used.size > 1 && models != null && byPart) "What shares a nozzle is printed together, and the tallest model comes last." else if (used.size > 1) "Below you can choose how the tower is printed that gets each nozzle flowing." else "All colors go to the same nozzle, so this prints in one.")
}

private fun Mix.unlike(team: Colouring, materials: Map<String, String>) = nozzles.mapNotNull { n -> materials[team.filaments[n]]?.takeIf(String::isNotEmpty)?.let(FilamentCheck::family) }.toSet().size > 1

@Composable
private fun Unlike(x: Mix, team: Colouring, materials: Map<String, String>) { if (x.unlike(team, materials)) Text(Mix.UNLIKE, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

/** The mix that a model is printed in, when all of it gets the same one. */
@Composable
private fun MixRow(x: Mix, colour: (Int) -> Int?, enabled: Boolean, change: () -> Unit, off: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Dot(x.colour { colour(it) ?: UNKNOWN }); Text(x.name, Modifier.weight(1f))
        TextButton(change, enabled = enabled) { Text("Change") }; IconButton(off, enabled = enabled) { Icon(Icons.Outlined.Close, "Print without the mix", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Quiet(x.words(colour) + ", in turn")
}

private fun nozzleName(n: Int, spools: Spools?) = "Nozzle ${n + 1}" + (spools?.slots?.getOrNull(n)?.let { ", " + if (!it.present) "empty" else it.words.ifEmpty { "not set" } } ?: "")

/** The preset for what is in this nozzle, and whether the two go together. */
@Composable
private fun NozzleFilament(n: Int, preset: String, s: Slot?, brands: List<Brands.Brand>, materials: Map<String, String>, enabled: Boolean, use: (Int, String) -> Unit) {
    CompositionLocalProvider(LocalOwner provides LocalOwner.current?.let { Owner(it.printer, n) }) { ChooseFilament("Nozzle ${n + 1}", preset, brands, enabled) { use(n, it) } }
    val type = materials[preset].orEmpty()
    val wrong = when { s == null || type.isEmpty() -> null; !s.present -> "Nothing is loaded in nozzle ${n + 1}."; s.type.isNotEmpty() && !SpoolMatch.suits(s, type) -> "Nozzle ${n + 1} has ${s.words}, but this preset is for $type."; else -> null }
    if (wrong != null) Text(wrong, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

/** The tower beside a print with several nozzles, where each gets its filament flowing: whether there is one, what it looks like and where it stands. */
@Composable
private fun TowerPanel(w: TowerWish, profile: JSONObject, tower: Tower?, used: List<Int>, spools: Spools?, enabled: Boolean, set: (TowerWish) -> Unit) = Panel {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { PanelTitle("Prime tower"); Switch(w.on, { set(w.copy(on = it)) }, Modifier.semantics { contentDescription = "Prime tower" }, enabled = enabled) }
    if (!w.on) { Quiet("Off. A nozzle that has waited then starts on the model itself, so expect blobs, gaps or weak spots where the nozzle changes."); return@Panel }
    val kind = Tower.kind(profile, w); fun name(k: String) = Tower.KINDS.find { it.first == k }?.second ?: k
    Choose("Type", name(kind), Tower.KINDS.map { it.second }, enabled) { n -> set(w.copy(kind = Tower.KINDS.first { it.second == n }.first)) }
    val any = "Automatic"; val names = used.associateBy { nozzleName(it, spools) }
    Choose("Outside printed with", w.wall?.takeIf { it in used }?.let { nozzleName(it, spools) } ?: any, listOf(any) + names.keys, enabled) { set(w.copy(wall = names[it])) }
    if (w.wall != null && w.wall in used) Quiet("Every nozzle still cleans itself on the inside. Layers that don't need this nozzle get an extra nozzle change for it.")
    Quiet(when (kind) { "cone" -> "Gets each nozzle flowing before it prints. The cone keeps a tall tower steady."; "rib" -> "Gets each nozzle flowing before it prints. Ribs at the corners make it the sturdiest, and it takes the most filament."; else -> "Gets each nozzle flowing before it prints." } + " To move it, choose Move above the settings and drag it on the bed.")
    if (tower?.trouble != null) Text(tower.trouble, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    if (w.moved) Secondary("Place automatically", Modifier.fillMaxWidth(), enabled) { set(w.copy(x = null, y = null)) }
}

/** What supports are printed with, on a printer with several nozzles. [model] are the nozzles that print the model, and [now] is the profile for all that print. */
@Composable
private fun SupportMaterials(s: Supports, profile: JSONObject, model: Set<Int>, now: JSONObject?, spools: Spools?, nozzles: Int, team: Colouring?, brands: List<Brands.Brand>, materials: Map<String, String>, enabled: Boolean, set: (Supports) -> Unit, use: (Int, String) -> Unit) {
    val same = "Same as the model"; val names = (0 until nozzles).associateBy { nozzleName(it, spools) }; fun name(n: Int?) = n?.takeIf { it < nozzles }?.let { nozzleName(it, spools) } ?: same
    Choose("Supports printed with", name(s.base), listOf(same) + names.keys, enabled) { set(s.copy(base = names[it])) }
    Choose("Layer touching the model", name(s.face), listOf(same) + names.keys, enabled) { set(s.copy(face = names[it])) }
    (s.nozzles(profile, nozzles) - model).sorted().forEach { n -> NozzleFilament(n, team?.filaments?.get(n).orEmpty(), spools?.slots?.getOrNull(n), brands, materials, enabled, use) }
    val face = s.face?.takeIf { it < nozzles && it !in model }
    if (face == null) { if (s.base == null) Quiet("For supports that come off cleanly, print the layer touching the model with something that doesn't stick to it, such as PLA under PETG.") }
    else if (now != null && Supports.close(s.into(now), model)) {
        Quiet("These don't stick to each other, so the supports go right up against the model. That makes the underside smoother. Under this layer the supports, and the tower, get a solid top first.")
        if (s.base != s.face) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Help it stick"); Quiet(if (s.gentle) "Prints this filament slower, a little hotter and with less fan where that helps, so it doesn't clump on the nozzle." else "Off. It prints as fast and as hot as its presets say.") }
            Switch(s.gentle, { set(s.copy(gentle = it)) }, Modifier.semantics { contentDescription = "Help it stick" }, enabled = enabled)
        }
    } else Quiet("These may stick to each other, so the usual gap under the model stays.")
}

/** A suggestion, never a reason to stop: what is below it works as ever. */
@Composable
private fun Hint(text: String, show: () -> Unit, add: () -> Unit) = Column(Modifier.fillMaxWidth().clip(corner()).box(edged = false).padding(16.dp, 10.dp, 8.dp, 2.dp)) {
    OnBox {
        Text(text, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.End) { TextButton(show) { Text("Show the layer") }; TextButton(add) { Text("Add supports") } }
    }
}

@Composable
private fun InsidePanel(s: Inside, profile: JSONObject, enabled: Boolean, set: (Inside) -> Unit) {
    val now = s.with(profile); val own = Inside().with(profile); var open by rememberSaveable { mutableStateOf(false) }; val plain = s.copy(more = Finer()) == Inside(); val vase = s.more.vase || Inside.vase(profile)
    FoldPanel("Basic settings", "${Inside.trim(now.layer!!)} mm layers, " + (if (Inside.vase(profile)) "vase" else "${now.walls} ${if (now.walls == 1) "wall" else "walls"}, ${now.infill}% ${Inside.name(now.pattern!!).lowercase()}").let { if (s.more.vase) "vase" else it } + (if (now.brim != "no_brim" && now.brim != "auto_brim") ", brim" else "") + if (plain) "" else ". Changed for this model", open, { open = it }) {
    // What equals the process is left to it. How many solid layers that is depends on their height, so those stay as they were unless changed.
    val same = Inside(layer = s.layer).with(profile)
    fun put(n: Inside) = set(Inside(n.walls.takeIf { it != own.walls }, n.infill.takeIf { it != own.infill }, n.pattern.takeIf { it != own.pattern }, n.layer.takeIf { it != own.layer }, n.brim.takeIf { it != own.brim }, n.brimWidth.takeIf { it != own.brimWidth },
        if (n.top == now.top) s.top else n.top.takeIf { it != same.top }, if (n.bottom == now.bottom) s.bottom else n.bottom.takeIf { it != same.bottom }, n.seam.takeIf { it != own.seam }, s.more))
    fun mm(d: Double) = "${Inside.trim(d)} mm"
    val heights = (Inside.layers(profile) + own.layer!! + now.layer!!).distinct().sorted()
    Choose("Layer height", mm(now.layer), heights.map(::mm), enabled, changed = s.layer != null) { n -> put(now.copy(layer = heights.first { mm(it) == n })) }
    val bottoms = @Composable { Choose("Bottom layers", "${now.bottom}", ((0..10) + same.bottom!! + now.bottom!!).distinct().sorted().map { "$it" }, enabled, changed = s.bottom != null) { put(now.copy(bottom = it.toInt())) } }
    if (vase) { bottoms(); Quiet(if (s.more.vase) "Vase mode is on under Advanced settings: one wall, and nothing inside." else "This process prints a vase: one wall, and nothing inside.") } else {
        val walls = ((1..8) + own.walls!! + now.walls!!).distinct().sorted()
        Choose("Walls", "${now.walls}", walls.map { "$it" }, enabled, changed = s.walls != null) { put(now.copy(walls = it.toInt())) }
        Choose("Top layers", "${now.top}", ((0..10) + same.top!! + now.top!!).distinct().sorted().map { "$it" }, enabled, changed = s.top != null) { put(now.copy(top = it.toInt())) }
        bottoms()
        val infill = ((0..100 step 5) + own.infill!! + now.infill!!).distinct().sorted()
        Choose("Infill", "${now.infill}%", infill.map { "$it%" }, enabled, changed = s.infill != null) { put(now.copy(infill = it.removeSuffix("%").toInt())) }
        val kinds = (Inside.patterns.map { it.first } + own.pattern!! + now.pattern!!).distinct()
        if (now.infill in 1..99) Choose("Pattern", Inside.name(now.pattern), kinds.map(Inside::name), enabled, changed = s.pattern != null) { n -> put(now.copy(pattern = kinds.first { Inside.name(it) == n })) }
    }
    fun brim(k: String) = Inside.brims.find { it.first == k }?.second ?: k
    val brims = (listOf("no_brim", "auto_brim", "outer_only") + own.brim!! + now.brim!!).distinct()
    // A width of nothing would be no brim after all.
    Choose("Brim", brim(now.brim), brims.map(::brim), enabled, changed = s.brim != null) { n -> val k = brims.first { brim(it) == n }; put(now.copy(brim = k, brimWidth = if (k == "outer_only" && now.brimWidth!! < 1) 5.0 else now.brimWidth)) }
    if (now.brim != "no_brim" && now.brim != "auto_brim") {
        val widths = (listOf(3.0, 5.0, 8.0, 10.0) + own.brimWidth!! + now.brimWidth!!).filter { it > 0 }.distinct().sorted()
        Choose("Brim width", mm(now.brimWidth), widths.map(::mm), enabled, changed = s.brimWidth != null) { n -> put(now.copy(brimWidth = widths.first { mm(it) == n })) }
    }
    if (!vase) { val seams = (Inside.seams + listOf(own.seam!!, now.seam!!).filter { k -> Inside.seams.none { it.first == k } }.map { it to it }).distinct()
        Choose("Seam", seams.first { it.first == now.seam }.second, seams.map { it.second }, enabled, changed = s.seam != null) { n -> put(now.copy(seam = seams.first { it.second == n }.first)) }
        Quiet("The seam is where each layer starts and ends. It leaves a thin line up the side.") }
    if (plain) Quiet("As in your process. A change here is only for this model. A brim is a thin edge around the first layer that helps small or tall parts hold on to the bed.")
    else {
        val was = listOfNotNull(s.layer?.let { mm(own.layer) + " layers" }, s.walls?.let { "${own.walls} ${if (own.walls == 1) "wall" else "walls"}" }, s.top?.let { "${same.top} top layers" }, s.bottom?.let { "${same.bottom} bottom layers" }, s.infill?.let { "${own.infill}% infill" }, s.pattern?.let { Inside.name(own.pattern!!) }, s.brim?.let { "brim: " + brim(own.brim).lowercase() }, s.brimWidth?.takeIf { s.brim == null }?.let { "a brim of " + mm(own.brimWidth!!) }, s.seam?.let { "seam: " + (Inside.seams.find { it.first == own.seam }?.second ?: own.seam!!).lowercase() })
        Quiet("Your process has ${was.joinToString()}.")
        Secondary("Back to my preset", Modifier.fillMaxWidth(), enabled) { set(Inside(more = s.more)) }
    }
    }
}

/** A setting's value, which stands out when it isn't what the preset says. */
@Composable
private fun Changed(s: String, on: Boolean, modifier: Modifier = Modifier) = Text(s, modifier.semantics { if (on) stateDescription = "$s, changed" }, style = MaterialTheme.typography.bodyLarge, color = if (on) MaterialTheme.colorScheme.primary else Color.Unspecified, fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Bold else null)

/** What few prints need, in three groups that open one by one. [profile] has the filaments that are printed with, by nozzle, of which [used] are in this print. */
@Composable
private fun FinerPanel(s: Finer, profile: JSONObject, used: List<Int>, nozzles: Int, enabled: Boolean, set: (Finer) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }; var speed by rememberSaveable { mutableStateOf(false) }; var skin by rememberSaveable { mutableStateOf(false) }; var fit by rememberSaveable { mutableStateOf(false) }
    val heats = used.mapNotNull { n -> Finer.nozzle(profile, n)?.takeIf { it > 0 }?.let { n to it } }; val bed = used.mapNotNull { Finer.bed(profile, it) }.maxOrNull()?.takeIf { it > 0 }
    fun hot(n: Int, base: Int) = (base + (s.nozzles[n] ?: 0)).coerceIn(Finer.COOL, Finer.HOT)
    fun warm(base: Int) = (base + (s.bed ?: 0)).coerceIn(0, Finer.WARM)
    fun mm(d: Double) = "${Inside.trim(d)} mm"
    val iron = profile.optString("ironing_type").ifEmpty { "no ironing" }; val fuzzy = profile.optString("fuzzy_skin").ifEmpty { "none" }
    fun words(l: List<Pair<String, String>>, k: String) = l.find { it.first == k }?.second ?: k
    val fast = listOfNotNull(s.speed?.let { "speed $it%" }) + heats.filter { (n, _) -> s.nozzles[n] != null }.map { (n, t) -> (if (nozzles > 1) "nozzle ${n + 1} " else "nozzle ") + "${hot(n, t)}°" } + listOfNotNull(s.bed?.let { bed?.let { "bed ${warm(it)}°" } })
    val look = listOfNotNull(s.iron?.let { if (it == "no ironing") "no ironing" else "ironing" }, s.fuzzy?.let { if (it == "none") "no fuzzy skin" else "fuzzy skin" }, "vase mode".takeIf { s.vase }); val size = listOfNotNull(s.holes?.let { "holes" }, s.foot?.let { "first layer edge" })
    fun said(l: List<String>) = if (l.isEmpty()) "As your preset says" else l.joinToString().replaceFirstChar { it.uppercase() }
    FoldPanel("Advanced settings", said(fast + look + size), open, { open = it }) {
        FoldRow("Speed and temperature", said(fast), speed, { speed = it }, small = true)
        if (speed) {
            val v = s.speed ?: 100
            StepRow("Speed", "$v%", s.speed != null, enabled, v > 30, v < 200) { set(s.copy(speed = (v + it * 10).coerceIn(30, 200).takeIf { n -> n != 100 })) }
            heats.forEach { (n, base) -> val t = hot(n, base)
                StepRow(if (nozzles > 1) "Nozzle ${n + 1}" else "Nozzle", "$t°", s.nozzles[n] != null, enabled, t > Finer.COOL && t > base - 50, t < Finer.HOT && t < base + 50) { val by = t + it * 5 - base; set(s.copy(nozzles = if (by == 0) s.nozzles - n else s.nozzles + (n to by))) }
                Finer.range(profile, n)?.takeIf { s.nozzles[n] != null && t !in it }?.let { Text("Unusual for this filament. Its preset says ${it.first}° to ${it.last}°.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
            bed?.let { base -> val t = warm(base); StepRow("Bed", "$t°", s.bed != null, enabled, t > 0 && t > base - 50, t < Finer.WARM && t < base + 50) { val by = t + it * 5 - base; set(s.copy(bed = by.takeIf { n -> n != 0 })) } }
            Quiet("Speed is for walls and infill. The first layer, bridges and moves keep theirs.")
        }
        FoldRow("Surface", said(look), skin, { skin = it }, small = true)
        if (skin) {
            fun List<Pair<String, String>>.and(k: String) = if (any { it.first == k }) this else this + (k to k)
            val irons = Finer.irons.and(iron); val now = s.iron ?: iron; Choose("Ironing", words(irons, now), irons.map { it.second }, enabled, changed = s.iron != null) { n -> set(s.copy(iron = irons.first { it.second == n }.first.takeIf { it != iron })) }
            Quiet("Goes over the top once more with the hot nozzle, which makes it smoother. It takes longer.")
            val fuzz = Finer.fuzz.and(fuzzy); val rough = s.fuzzy ?: fuzzy; Choose("Fuzzy skin", words(fuzz, rough), fuzz.map { it.second }, enabled, changed = s.fuzzy != null) { n -> set(s.copy(fuzzy = fuzz.first { it.second == n }.first.takeIf { it != fuzzy })) }
            Quiet("Makes the walls rough, for grip or to hide layer lines.")
            if (!Inside.vase(profile)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Changed("Vase mode", s.vase); Quiet("One continuous wall, no infill or top") }
                Switch(s.vase, { set(s.copy(vase = it)) }, Modifier.semantics { contentDescription = "Vase mode" }, enabled = enabled)
            }
        }
        FoldRow("Fit", said(size), fit, { fit = it }, small = true)
        if (fit) {
            val holes = profile.optString("xy_hole_compensation").toDoubleOrNull() ?: 0.0; val foot = profile.optString("elefant_foot_compensation").toDoubleOrNull() ?: 0.0
            fun wider(d: Double) = if (d == 0.0) "As drawn" else if (d > 0) "${mm(d)} wider all around" else "${mm(-d)} narrower all around"
            fun pulled(d: Double) = if (d == 0.0) "As drawn" else "${mm(d)} further in"
            val some = (listOf(0.0, 0.05, 0.1, 0.15, 0.2, 0.3) + holes + (s.holes ?: holes)).distinct().sorted(); Choose("Holes", wider(s.holes ?: holes), some.map(::wider), enabled, changed = s.holes != null) { n -> set(s.copy(holes = some.first { wider(it) == n }.takeIf { it != holes })) }
            Quiet("Holes tend to print a little too small. Make them wider when screws or pins don't fit.")
            val edge = (listOf(0.0, 0.1, 0.15, 0.2, 0.3) + foot + (s.foot ?: foot)).distinct().sorted(); Choose("First layer edge", pulled(s.foot ?: foot), edge.map(::pulled), enabled, changed = s.foot != null) { n -> set(s.copy(foot = edge.first { pulled(it) == n }.takeIf { it != foot })) }
            Quiet("The first layer is pressed onto the bed and spreads a little. This draws its edge in, so parts still fit together.")
        }
        if (s.none) Quiet("A change here is only for this model.") else Secondary("Back to my preset", Modifier.fillMaxWidth(), enabled) { set(Finer()) }
    }
}

@Composable
private fun StepRow(what: String, now: String, changed: Boolean, enabled: Boolean, less: Boolean, more: Boolean, step: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    // Large text gets a line each.
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f) Column(Modifier.weight(1f)) { Text(what); Changed(now, changed) } else { Text(what, Modifier.weight(1f)); Changed(now, changed) }
    Secondary("−", Modifier.width(56.dp).semantics { contentDescription = "$what lower" }, enabled && less) { step(-1) }; Secondary("+", Modifier.width(56.dp).semantics { contentDescription = "$what higher" }, enabled && more) { step(1) }
}

@Composable
private fun SupportsPanel(s: Supports, profile: JSONObject, enabled: Boolean, open: Boolean, fold: (Boolean) -> Unit, set: (Supports) -> Unit, marks: Marks? = null, others: Boolean = false, came: Boolean = false, name: String? = null, paint: () -> Unit = {}, more: @Composable () -> Unit = {}) {
    val now = s.with(profile); val on = now.on == true; val painted = marks != null || others; val bore = now.bore!!; val bores = Supports.bores.let { l -> if (l.any { it.first == bore }) l else l + (bore to bore) }
    FoldPanel("Supports", (if (!on) (if (came && marks?.wanted == true) "None, but the file has painted ones" else "None") else (if (now.tree == true) "Tree" else "Normal") + (if (now.bedOnly == true) ", only from the bed" else "") + if (painted) ", painted" else "") + if (bore == "none") "" else ". Counterbore holes: ${bores.first { it.first == bore }.second.lowercase()}", open, fold) {
    val holes = @Composable {
        HorizontalDivider()
        Text("Counterbore holes")
        Choose("Step inside", bores.first { it.first == bore }.second, bores.map { it.second }, enabled) { w -> set(s.copy(bore = bores.first { it.second == w }.first)) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Quiet(when (bore) { "sacrificiallayer" -> "One thin layer closes the hole where it gets narrower, so no supports are needed in it. Push or drill it out after printing."; "partiallybridge" -> "The step inside the hole is bridged bit by bit, without supports. The hole stays open."; else -> "Screw holes that are wider at the bottom, where the head goes in. The step inside prints on nothing." }, Modifier.weight(1f))
            BorePicture(bore, Modifier.size(72.dp, 48.dp))
        }
        if (on && bore != "none" && !(s.only && painted)) Quiet("Automatic supports can still stand inside the hole. To keep them out, paint where you want supports and choose \"Only where painted\".")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!on, { set(s.copy(on = false)) }, { Text("None") }, enabled = enabled)
        FilterChip(on && now.tree == false, { set(s.copy(on = true, tree = false)) }, { Text("Normal") }, enabled = enabled)
        FilterChip(on && now.tree == true, { set(s.copy(on = true, tree = true)) }, { Text("Tree") }, enabled = enabled)
    }
    if (!on && came && marks?.wanted == true) Quiet("This file came with painted supports. Choose Normal or Tree to use them.")
    if (!on) { Quiet("For parts that hang over nothing. Tree uses less filament and comes off more easily; Normal holds up wide, flat parts better."); holes(); return@FoldPanel }
    val places = listOf("Bed and model", "Only the bed")
    Choose("Standing on", places[if (now.bedOnly == true) 1 else 0], places, enabled) { set(s.copy(bedOnly = it == places[1])) }
    fun name(a: Int) = if (a == 0) "Automatic" else "Below $a°"
    val angles = (listOf(20, 30, 40, 50, 60) + now.angle!!).distinct().sorted()
    Choose("Overhangs", name(now.angle), angles.map(::name), enabled) { n -> set(s.copy(angle = angles.first { name(it) == n })) }
    Quiet("0° is flat and 90° is upright. A higher number supports more of the model.")
    if (painted) { val which = listOf("Automatic and painted", "Only where painted"); Choose("Where", which[if (s.only) 1 else 0], which, enabled) { set(s.copy(only = it == which[1])) } }
    if (came && marks?.wanted == true && !s.only) Quiet("This file came with painted supports. To print only those, choose \"Only where painted\".")
    if (s.only && painted && marks?.wanted != true && !others) Quiet("Nothing is painted to be supported yet, so the automatic ones are still used.")
    Secondary((if (marks == null) "Paint supports" else "Change the painting") + (name?.let { " on $it" } ?: ""), Modifier.fillMaxWidth(), enabled, onClick = paint)
    if (marks == null) Quiet("Paint on the model where supports should go, or where they mustn't.")
    more(); holes()
    }
}

/** Whether what is shown as loaded is what the printer says now. */
private fun PrinterState.fresh() = link == Link.Online && snap?.spools != null

/** The spools as the printer records them. Tapping one picks the filament preset for it. */
@Composable
private fun Nozzles(p: PrinterState, spools: Spools?, chosen: Set<Int>, several: Boolean, enabled: Boolean, syncing: Boolean, fresh: Boolean, pick: (Int, Slot) -> Unit, sync: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Loaded in the ${p.printer.name}")
            Quiet(when { spools == null -> "Not read yet"; fresh -> "Just read from the printer"; !p.fresh() -> "As last seen. It isn't connected now."; several -> "Used as chosen under Colors"; else -> "Tap the one to print with" })
        }
        Secondary(if (syncing) "Reading" else "Sync", enabled = enabled && !syncing, onClick = sync)
    }
    if (spools != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        spools.slots.forEachIndexed { i, s ->
            val on = i in chosen && s.present; val ink = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
            Column(Modifier.weight(1f).clip(corner(0.6f)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                .selectable(on, enabled && s.present && !several, Role.RadioButton) { pick(i, s) }.padding(10.dp, 10.dp), Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${i + 1}", color = ink, style = MaterialTheme.typography.titleMedium)
                    if (s.present) s.color?.let { Box(Modifier.size(14.dp).background(rgb(it), CircleShape).border(1.dp, ink, CircleShape)) }
                }
                Text(if (!s.present) "Empty" else s.words.ifEmpty { "Not set" }, color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (i in p.printer.highFlow) Text("High flow", color = ink, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** What the fitted nozzles don't go with. Suggestions: slicing works as ever. */
@Composable
private fun NozzleNotes(p: PrinterState, profile: JSONObject, used: List<Int>, preset: (Int) -> String, materials: Map<String, String>, harden: (List<Int>) -> Unit) {
    val worn = used.filter { it !in p.printer.hardened && Fitted.wears(profile, it, preset(it), materials[preset(it)].orEmpty()) }
    if (worn.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(corner()).box(edged = false).padding(16.dp, 10.dp, 8.dp, 2.dp)) { OnBox {
        Text("This filament wears down a nozzle that isn't hardened, and ${nozzleWords(worn.toSet())} ${if (worn.size == 1) "isn't" else "aren't"} marked as hardened.", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.End) { TextButton({ harden(worn) }) { Text(if (worn.size == 1) "It's hardened" else "They're hardened") } }
    } }
}

/** A button that lies on the 3D picture. */
@Composable
private fun OnView(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, enabled: Boolean, tap: () -> Unit) =
    FilledTonalButton(tap, Modifier.heightIn(min = 44.dp), enabled, contentPadding = PaddingValues(14.dp, 8.dp, 18.dp, 8.dp), elevation = ButtonDefaults.filledTonalButtonElevation(2.dp)) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(name) }

@Composable
private fun PlacePanel(pose: Pose, placed: Placed, enabled: Boolean, change: ((Pose) -> Pose) -> Unit, shape: ((Boolean) -> Unit, (Mesh, Turn) -> Turn?) -> Unit, lay: () -> Unit, cut: () -> Unit, mold: () -> Unit, mods: Int, remove: () -> Unit) = Panel {
    var sizing by remember { mutableStateOf(false) }; var flipping by remember { mutableStateOf(false) }
    fun by(t: Turn) = shape({}) { _, now -> now.then(t) }
    fun turn(axis: Int, by: Int) = change { it.copy(turn = it.turn.then(Turn.about(axis, by))) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Size ${Size.show(pose.percent)}%" + if (pose.turn.rigid) "" else ", stretched"); Text(placed.words, style = MaterialTheme.typography.titleMedium) }
        Secondary("Change", enabled = enabled) { sizing = true }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Copies"); Text("${pose.copies}", style = MaterialTheme.typography.titleMedium) }
        Secondary("−", Modifier.width(64.dp).semantics { contentDescription = "One copy fewer" }, enabled && pose.copies > 1) { change { it.copy(copies = it.copies - 1) } }
        Secondary("+", Modifier.width(64.dp).semantics { contentDescription = "One copy more" }, enabled && pose.copies < 99) { change { it.copy(copies = it.copies + 1) } }
    }
    var open by rememberSaveable { mutableStateOf(false) }
    FoldRow("Turn", if (!pose.turn.upright) "Turned" else if (pose.turn.m.any { it < 0 }) "Mirrored" else "As it came", open, { open = it }, small = true)
    if (open) listOf(listOf(Triple("Left 15°", 2, 15), Triple("Right 15°", 2, -15)), listOf(Triple("Tip forward", 0, 90), Triple("Tip sideways", 1, 90))).forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { row.forEach { (name, axis, by) -> Secondary(name, Modifier.weight(1f), enabled) { turn(axis, by) } } }
    }
    BoxWithConstraints {
        val row = Modifier.fillMaxWidth().height(IntrinsicSize.Min); val gap = Arrangement.spacedBy(8.dp); val cell: @Composable (Int, Modifier) -> Unit = { i, m -> when (i) {
            0 -> Pick(Icons.Outlined.VerticalAlignBottom, "Lay flat", null, enabled, m, lay)
            1 -> Box(m) { Pick(Icons.Outlined.Flip, "Mirror", null, enabled, Modifier.fillMaxWidth()) { flipping = true }
                DropdownMenu(flipping, { flipping = false }) { listOf("Left to right" to Turn.stretch(-1.0, 1.0, 1.0), "Front to back" to Turn.stretch(1.0, -1.0, 1.0), "Top to bottom" to Turn.stretch(1.0, 1.0, -1.0)).forEach { (n, t) -> DropdownMenuItem({ Text(n) }, { flipping = false; by(t) }) } } }
            2 -> Pick(Icons.Outlined.ContentCut, "Cut", null, enabled, m, cut)
            3 -> Pick(Icons.Outlined.Category, if (mods > 0) "Modifiers ($mods)" else "Modifiers", null, enabled, m, mold)
            else -> Pick(Icons.Outlined.DeleteOutline, "Remove", null, enabled, m, remove)
        } }
        // With large letters they need more rows.
        val rows = (maxWidth / androidx.compose.ui.platform.LocalDensity.current.fontScale).let { w -> if (w > 460.dp) listOf(listOf(0, 1, 2, 3, 4)) else if (w > 250.dp) listOf(listOf(0, 1, 4), listOf(2, 3)) else listOf(listOf(0, 1), listOf(2, 3), listOf(4)) }
        Column(verticalArrangement = gap) { rows.forEach { l -> Row(row, gap) { l.forEach { cell(it, Modifier.weight(1f)) } } } }
    }
    if (!pose.turn.none || pose.copy(x = 0.0, y = 0.0, by = null) != Pose(turn = pose.turn)) TextButton({ change { Pose(x = it.x, y = it.y, by = it.by) } }, enabled = enabled) { Text("Start over") }
    if (sizing) SizeDialog(pose.percent, placed.size, { sizing = false }, ::by) { k -> change { it.copy(percent = k) } }
}

/** Percent and millimetres of the same model, typed in any of them. */
object Size {
    fun show(v: Double): String = String.format(java.util.Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.')
    fun read(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    /** The percentage that makes a side which is [full] mm at 100% as long as what was typed, or null when that's no sensible size. */
    fun percent(typed: String, full: Double?): Double? = read(typed)?.let { if (full == null) it else if (full > 0) it / full * 100 else null }?.takeIf { it in 0.1..100_000.0 }
}

private val SIDES = listOf("Width, left to right (mm)", "Depth, front to back (mm)", "Height (mm)")

@Composable
private fun SizeDialog(percent: Double, size: DoubleArray, close: () -> Unit, stretch: (Turn) -> Unit, set: (Double) -> Unit) {
    var keep by remember { mutableStateOf(true) }; var own by remember { mutableStateOf(size.map { Size.show(it) }) }
    val to = own.mapIndexed { i, t -> Size.read(t)?.let { if (t == Size.show(size[i])) 1.0 else it / size[i] }?.takeIf { it in 0.001..1000.0 } }
    val full = remember { listOf(null) + size.map { it / percent * 100 } }
    var chosen by remember { mutableStateOf<Double?>(percent) }
    var typed by remember { mutableStateOf(full.map { Size.show(if (it == null) percent else it * percent / 100) }) }
    AlertDialog(close, title = { Text("Size") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Keep the shape"); Quiet(if (keep) "Change any of these and the others follow." else "Each side by itself.") }; Switch(keep, { keep = it }, Modifier.semantics { contentDescription = "Keep the shape" }) }
            if (!keep) SIDES.forEachIndexed { i, name -> OutlinedTextField(own[i], { t -> own = own.mapIndexed { j, was -> if (j == i) t else was } }, Modifier.fillMaxWidth(), label = { Text(name) }, singleLine = true, isError = to[i] == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) } else
            (listOf("Percent") + SIDES).forEachIndexed { i, name ->
                OutlinedTextField(typed[i], { t ->
                    val k = Size.percent(t, full[i]); chosen = k
                    typed = typed.mapIndexed { j, was -> if (j == i) t else if (k == null) was else Size.show(full[j]?.let { it * k / 100 } ?: k) }
                }, Modifier.fillMaxWidth(), label = { Text(name) }, singleLine = true, isError = Size.read(typed[i]) == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        }
    }, confirmButton = { Button({ if (keep) chosen?.let(set) else stretch(Turn.stretch(to[0]!!, to[1]!!, to[2]!!)); close() }, enabled = if (keep) chosen != null else null !in to && to.any { it != 1.0 }, shape = buttonCorner()) { Text("Set size") } }, dismissButton = { TextButton(close) { Text("Back") } })
}

/** A short list drops down; one with several brands opens as a sheet. */
@Composable
private fun ChooseFilament(what: String, now: String, brands: List<Brands.Brand>, enabled: Boolean, pick: (String) -> Unit) {
    if (brands.size < 2 && LocalOwner.current == null) return Choose(what, now, brands.flatMap { b -> b.kinds.flatMap { it.filaments } }.sorted(), enabled, pick = pick)
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(enabled, "Change $what", Role.DropdownList) { open = true }.padding(vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Quiet(what, Modifier.weight(0.4f)); Text(now, Modifier.weight(0.6f), style = MaterialTheme.typography.bodyLarge); Icon(Icons.Outlined.ArrowDropDown, null)
    }
    if (open) FilamentSheet(if (what == "Filament") what else "Filament for ${what.lowercase()}", now, brands, { open = false }) { open = false; if (it != now) pick(it) }
}

@Composable
private fun Choose(what: String, now: String, all: List<String>, enabled: Boolean, mark: (@Composable (Int) -> Unit)? = null, more: (@Composable (() -> Unit) -> Unit)? = null, changed: Boolean = false, pick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(enabled && all.size > 1, "Change $what", Role.DropdownList) { open = true }.padding(vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Quiet(what, Modifier.weight(0.4f)); Changed(now, changed, Modifier.weight(0.6f))
            if (all.size > 1) Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) { all.forEachIndexed { i, n -> DropdownMenuItem({ Text(n) }, { open = false; if (n != now) pick(n) }, leadingIcon = mark?.let { m -> { m(i) } }) }; more?.invoke { open = false } }
    }
}
