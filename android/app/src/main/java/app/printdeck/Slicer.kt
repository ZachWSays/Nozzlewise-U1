package app.printdeck

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.provider.OpenableColumns
import com.u1.slicer.NativeLibrary
import com.u1.slicer.data.SliceConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A complete Orca profile, made ready for the engine, and the few facts about the printer it wants repeated next to it.
 *
 * The engine only takes beds that start at zero or above. A bed with its zero in the middle is moved up for the slice,
 * and [putBack] moves the finished G-code to where the printer expects it.
 */
class SliceProfile(json: String) {
    private val all = JSONObject(json)
    private val corners = all.getJSONArray("printable_area").strings().map { p -> p.split('x').let { it[0].toDouble() to it[1].toDouble() } }
    private val moveX = -minOf(0.0, corners.minOf { it.first }); private val moveY = -minOf(0.0, corners.minOf { it.second })
    val moved = moveX != 0.0 || moveY != 0.0
    val left = (corners.minOf { it.first } + moveX).toFloat(); val right = (corners.maxOf { it.first } + moveX).toFloat()
    val front = (corners.minOf { it.second } + moveY).toFloat(); val back = (corners.maxOf { it.second } + moveY).toFloat()
    val height = all.getString("printable_height").toFloat()
    private val nozzles = all.getJSONArray("nozzle_diameter").strings().map { it.toFloat() }
    val nozzleCount get() = nozzles.size
    /** The nozzles the last file from [putBack] switches to, counted from 0, and the grams it says each one uses. */
    var tools: Set<Int> = emptySet(); private set
    var grams: List<Double> = emptyList(); private set
    /** The metres of filament that went into its tower. */
    var block = 0.0; private set
    /** Whether something in that file was printed where the tower stands, or the tower where it shouldn't. */
    var clash = false; private set
    /** What made the walls in that file rough, if they are. */
    private var rough: Rough? = null
    /** What gave the filaments in that file that don't stick to each other something solid to lie on, if there are any. */
    private var floors: Floors? = null
    /** What changes on the way up in a calibration print. */
    private var steps: Steps? = null
    /** How many seconds and metres of filament those added. */
    val more get() = (rough?.seconds ?: 0.0) + (floors?.seconds ?: 0.0) + (steps?.seconds ?: 0.0) to ((rough?.fed ?: 0.0) + (floors?.fed ?: 0.0)) / 1000
    /** Whether this is a U1, which has a chute at the back to drip into, and moves of its own to get there and back. Not when models are printed one after another: finished ones may stand in the way there. */
    private val chute = nozzles.size > 1 && "SM_PRINT_" in all.optString("change_filament_gcode") && all.optString("print_sequence") != "by object"
    private val start = own("machine_start_gcode"); private val end = own("machine_end_gcode")

    /** What stops this printer from being used, or null. */
    val trouble: String? = when {
        corners.size != 4 || corners.toSet().size != 4 || corners.any { (x, y) -> x !in listOf(corners.minOf { it.first }, corners.maxOf { it.first }) || y !in listOf(corners.minOf { it.second }, corners.maxOf { it.second }) } -> "Only printers with a rectangular bed work here."
        all.optString("gcode_flavor") != "klipper" -> "Only Klipper printers work here. In Orca this one's G-code flavour is ${all.optString("gcode_flavor")}."
        nozzles.size !in 1..4 || nozzles.toSet().size != 1 -> "Only printers with one to four nozzles of the same size work here."
        moved && GCODE.any { k -> all.optString(k).let { it.contains(POSITION) || (k != "machine_start_gcode" && k != "machine_end_gcode" && it.contains(MOVE)) } } -> "This printer's own G-code uses positions on the bed. With the bed's zero in the middle, Nozzlewise can't move those safely."
        else -> null
    }

    /** The profile as the engine takes it. */
    fun forEngine() = JSONObject(all.toString()).apply { remove(Steps.KEY) }.put("machine_start_gcode", start.replace("\\", "\\\\")).put("machine_end_gcode", end.replace("\\", "\\\\"))
        .put("printable_area", JSONArray(listOf(left to front, right to front, right to back, left to back).map { "${it.first}x${it.second}" })).toString()

    /**
     * The engine's "generic" route takes every setting from the profile file. Its Snapmaker U1 route would replace many
     * of them with values fixed in its code, and could never match the desktop slicer. It checks that these agree with the file.
     */
    fun config() = SliceConfig(
        machineTarget = "GENERIC_KLIPPER", extruderCount = nozzles.size, nozzleDiameter = nozzles[0],
        bedSizeX = right, bedSizeY = back, maxPrintHeight = height, machineStartGcode = start, machineEndGcode = end,
    )

    /** The bed where the printer has it. */
    val bed = Bed(corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second }, height.toDouble())
    fun place(spots: List<Spot>) = FloatArray(spots.size * 2) { i -> spots[i / 2].let { if (i % 2 == 0) it.x + moveX else it.y + moveY }.toFloat() }
    /** Whether the owner's process asks for objects that can be skipped. */
    val labelled = all.optString("exclude_object") == "1"

    /** The printer's own start and end code is written for its real coordinates, so it is marked to be left alone. */
    private fun own(key: String) = unescape(all.optString(key)).let { "$OWN\n$it\n$NOT_OWN" }

    /** Some presets hold line breaks as "\\n". The engine turns those into real ones as it reads, and compares after that. */
    private fun unescape(s: String) = Regex("\\\\(.)", RegexOption.DOT_MATCHES_ALL).replace(s) { when (val c = it.groupValues[1]) { "n" -> "\n"; "r" -> "\r"; else -> c } }

    /** The colors by nozzle, to say in the file which is which. The engine only gets white, as a color has no part in slicing. */
    var colours: List<Int?> = emptyList()
    private fun named(l: String) = l.substring(COLOURS.length).split(';').mapIndexed { i, c -> colours.getOrNull(i)?.let(Tint::hex) ?: c }.joinToString(";", COLOURS)

    /**
     * Moves the finished G-code from the engine's coordinates to the printer's, and names the [copies] in it.
     * [picture] is what [Preview.block] made, for the top of the file.
     * False means that something, usually a brim, skirt or support, is printed over the edge of the bed.
     */
    fun putBack(from: File, to: File, copies: List<Copy> = emptyList(), picture: String? = null, tower: DoubleArray? = null, sweep: Sweep? = null): Boolean {
        var x = bed.left; var y = bed.front; var inside = true; var kind = ""; clash = false; grams = emptyList(); block = 0.0; var fed = 0.0
        // Which half millimetres of the bed something is printed on, and from where to where the tower really came out.
        val row = (bed.wide * 2).toInt() + 2; val printed = java.util.BitSet(); val stood = doubleArrayOf(1e9, 1e9, -1e9, -1e9)
        fun check(l: String) {
            if (l.length < 4 || l[0] != 'G' || l[1] !in '0'..'3' || l[2] != ' ') return
            XY.findAll(l.substringBefore(';')).forEach { m -> m.groupValues[2].toDoubleOrNull()?.let { if (m.groupValues[1] == "X") x = it else y = it } }
            val over = x < bed.left - 0.05 || x > bed.right + 0.05 || y < bed.front - 0.05 || y > bed.back + 0.05
            if (!over && tower == null || !PRINTS.containsMatchIn(l)) return
            if (over) { inside = false; return }; if (tower == null || kind == "Skirt" || kind == "Custom" || kind == "") return
            if (kind != "Prime tower") printed.set(((y - bed.front + 0.05) * 2).toInt() * row + ((x - bed.left + 0.05) * 2).toInt())
            else { stood[0] = min(stood[0], x); stood[1] = min(stood[1], y); stood[2] = max(stood[2], x); stood[3] = max(stood[3], y); fed += FED.find(l)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0 }
        }
        val area = corners.joinToString(",") { "${num(it.first)}x${num(it.second)}" }
        var own = false; val seen = HashSet<Int>(); var last = -1; var begun = false
        to.bufferedWriter().use { w ->
            val labels = if (copies.isEmpty()) null else Labels(copies) { w.write(it); w.write("\n") }
            fun write(l: String) { if (!own) { check(l); sweep?.line(l) }; if (labels == null || own) { w.write(l); w.write("\n") } else labels.line(l) }
            from.bufferedReader().useLines { lines ->
                for (l in (Rough.of(all).also { rough = it }?.lines(lines) ?: lines).let { r -> Floors.of(all).also { floors = it }?.lines(r) ?: r }.let { r -> Steps.of(all, (copies.firstOrNull()?.left ?: 0.0) + moveX, (copies.firstOrNull()?.front ?: 0.0) + moveY).also { steps = it }?.lines(r) ?: r }) {
                    if (l.length > 1 && l[0] == 'T' && l[1] in '0'..'9') TOOL.find(l)?.let { last = it.groupValues[1].toInt(); seen += last }
                    if (l.startsWith(";LAYER_CHANGE")) begun = true
                    if (l.startsWith(";TYPE:")) kind = l.substring(6).trim()
                    if (l.startsWith(GRAMS)) grams = l.substring(GRAMS.length).split(',').map { it.trim().toDoubleOrNull() ?: 0.0 }
                    if (l == OWN) { labels?.finish(); own = true; continue }
                    if (l == NOT_OWN) { own = false; continue }
                    // Snapmaker's code waits for the next nozzle with this one still above the tower, or the model, where it drips. Over the chute it may.
                    if (chute && begun && !own && l.startsWith("M109 ")) WAIT.find(l)?.let { if (it.groupValues[1].toInt() != last) { write("MOVE_TO_DISCARD_FILAMENT_POSITION"); write(l); write("MOVE_TO_XY_IDLE_POSITION_EXTRUDER"); continue } }
                    write(when {
                        own -> l
                        moved && l.startsWith("G") && MOVE.containsMatchIn(l) -> l.substringBefore(';').let { XY.replace(it) { m -> m.groupValues[1] + num(m.groupValues[2].toDouble() - if (m.groupValues[1] == "X") moveX else moveY) } + l.substring(it.length) }
                        moved && l.startsWith("; printable_area = ") -> "; printable_area = $area"
                        moved && l.startsWith("; bed_shape = ") -> "; bed_shape = $area"
                        l.startsWith("; machine_start_gcode = ") || l.startsWith("; machine_end_gcode = ") -> l.replace("$OWN\\n", "").replace("\\n$NOT_OWN", "")
                        l.startsWith(COLOURS) -> named(l)
                        l == "; exclude_object = 0" && copies.isNotEmpty() -> "; exclude_object = 1"
                        else -> l
                    })
                    if (picture != null && l == "; HEADER_BLOCK_END") { w.write("\n"); w.write(picture) }
                }
            }
        }
        block = fed / 1000; floors?.let { f -> grams = grams.mapIndexed { i, g -> g + f.grams(i) } }
        if (stood[2] >= stood[0]) {
            fun cell(v: Double, from: Double) = ((v - from + 0.05) * 2).toInt()
            for (r in cell(stood[1] - 0.5, bed.front).coerceAtLeast(0)..cell(stood[3] + 0.5, bed.front)) { val a = r * row + cell(stood[0] - 0.5, bed.left).coerceAtLeast(0); val b = r * row + cell(stood[2] + 0.5, bed.left).coerceAtMost(row - 1); if (printed.nextSetBit(a) in a..b) clash = true }
        }
        if (sweep != null && (sweep.hit || !sweep.whole)) clash = true
        tools = seen
        return inside
    }

    companion object {
        private const val COLOURS = "; filament_colour = "
        private const val GRAMS = "; filament used [g] ="
        private val WAIT = Regex("^M109 S\\d+ T(\\d+)\\s*(;.*)?$")
        private val TOOL = Regex("^T(\\d+)\\s*(;.*)?$")
        private val PRINTS = Regex(" [XY][^;]* E\\d*\\.?\\d")
        private val FED = Regex(" E(\\d*\\.?\\d+)")
        private const val OWN = "; PRINTER'S OWN CODE"; private const val NOT_OWN = "; END OF PRINTER'S OWN CODE"
        val GCODE = listOf("machine_start_gcode", "machine_end_gcode", "before_layer_change_gcode", "layer_change_gcode", "change_filament_gcode", "machine_pause_gcode", "template_custom_gcode",
            "time_lapse_gcode", "printing_by_object_gcode", "change_extrusion_role_gcode", "filament_start_gcode", "filament_end_gcode")
        private val POSITION = Regex("first_layer_print_|first_layer_center|\\bposition\\[|print_bed_(min|max|size)")
        private val MOVE = Regex("(?m)^\\s*G[0-3] .*[XY]")
        private val XY = Regex("(?<= )([XY])(-?[\\d.]+)")
        private fun num(v: Double) = Labels.num(v)
    }
}

object Stl {
    /** Binary STL says how many triangles it has, at 50 bytes each after an 84 byte start; the text kind opens with "solid". */
    fun looksRight(head: ByteArray, size: Long): Boolean {
        if (size > 84 && head.size >= 84) {
            val n = (0..3).sumOf { (head[80 + it].toLong() and 0xFF) shl (8 * it) }
            if (n > 0 && abs(size - (84 + n * 50)) <= 512) return true // some programs add a little at the end
        }
        return String(head, Charsets.ISO_8859_1).trimStart().startsWith("solid", true) && String(head, Charsets.ISO_8859_1).contains("facet")
    }
}

/**
 * What a slice was made for: whose presets, how many nozzles that printer has and which ones print, counted from 0, with what material,
 * and the room everything takes up, as x and y from and to and the height.
 */
class Cut(val title: String, val preset: String, val nozzles: Int, val with: Map<Int, String>, val room: List<Double>, /** By nozzle: the color that was loaded, and the size. */ val colours: List<Int?> = emptyList(), val sizes: List<Double> = emptyList())

/** [each] is the grams for every nozzle, where the engine said. */
data class Sliced(val seconds: Double, val grams: Double, val metres: Double, val layers: Int, val took: Double, val cut: Cut? = null, val each: List<Double> = emptyList(), val block: Double = 0.0) {
    /** The grams that go into the tower. */
    val tower get() = if (metres > 0) grams * (block / metres).coerceIn(0.0, 1.0) else 0.0
    /** What the printer would say about this file. */
    fun meta(path: String) = cut?.let { c -> Meta(path, estimated = seconds, layers = layers, filamentMm = metres * 1000, filamentG = grams, materials = List(c.nozzles) { c.with[it] ?: c.with.values.first() }, used = List(c.nozzles) { if (it in c.with) (each.getOrNull(it)?.takeIf { c.with.size > 1 } ?: grams).coerceAtLeast(0.01) else 0.0 }, colours = c.colours, sizes = c.sizes) }
}

sealed interface SliceState {
    data object Idle : SliceState
    data class Working(val percent: Int, val stage: String) : SliceState
    data class Done(val result: Sliced) : SliceState
    data class Failed(val why: String) : SliceState
}

/** How a model in several colors is printed. [nozzles] has the nozzle, from 0, for each filament in the file, and [filaments] the preset for each nozzle.
 * [mixes] has the filaments that are mixed from several nozzles instead, with [Mix.WHOLE] for a model printed in one color. */
data class Colouring(val nozzles: Map<Int, Int> = emptyMap(), val filaments: Map<Int, String> = emptyMap(), val one: Boolean = false, val mixes: Map<Int, Mix> = emptyMap()) {
    /** The nozzles that print the model, without those that only print supports. */
    val model: Set<Int> get() = if (one) mixes[Mix.WHOLE]?.nozzles.orEmpty() else nozzles.flatMap { (f, n) -> mixes[f]?.nozzles ?: setOf(n) }.toSet()
}

/** The model on the bench. One the owner painted colors on has them as its [dye], and [file] is what it was before. */
class Model(val name: String, val mesh: Mesh, val dye: Dye? = null, private val file: Model? = null) {
    val bare: Model get() = file ?: this
    /** This model in other colors. */
    fun painted(d: Dye) = if (d.marks.none && bare.mesh.make?.pieces.orEmpty().none { it.paint != null }) bare else Model(name, mesh.dyed(d), d, bare)
    /** The filament it is printed in where nothing is painted. */
    val filament get() = bare.mesh.make?.pieces?.firstOrNull { it.role == Role.Solid }?.filament ?: 1
    /** Whether it is the same shape, whatever its colors. */
    fun like(o: Model?) = o != null && o.mesh.xyz === mesh.xyz
}

/** Holds the model being prepared, and runs one slice at a time in [SliceService]'s own process. */
class Slicer(private val ctx: Context, private val scope: CoroutineScope = MainScope()) {
    val state = MutableStateFlow<SliceState>(SliceState.Idle)
    val model = MutableStateFlow<Model?>(null)
    val pose = MutableStateFlow(Pose())
    /** The model measured the way it is turned. For a moment after a turn it is still the turn before. */
    val turned = MutableStateFlow<Turned?>(null)
    val opening = MutableStateFlow(false)
    /** The nozzle to print with, counted from 0, on a printer with several. Null until one is picked, which prints with the first. */
    val nozzle = MutableStateFlow<Int?>(null)
    /** What the owner chose for the colors of this model. The rest follows from what is loaded. */
    val colouring = MutableStateFlow(Colouring())
    /** The colors of the slice that is running or done, which stay as they are when a spool is changed. */
    val sliced = MutableStateFlow<Colouring?>(null)
    private var cut: Cut? = null
    private val prefs = ctx.getSharedPreferences("slicing", Context.MODE_PRIVATE)
    /** Walls and infill, chosen for each model. */
    val inside = MutableStateFlow(Inside())
    /** Where the finished slice prints on nothing, if it seems to. Only looked for while supports are off. */
    val hanging = MutableStateFlow<Hanging?>(null)
    private var supported = false
    /** What is painted on the model on the bench for its supports. The others on the plate have theirs with them. */
    val marks = MutableStateFlow<Marks?>(null)
    fun mark(now: Marks?) { val m = now?.takeIf { !it.none }; if (m !== marks.value) { cancel(); marks.value = m } }
    /** The shapes that were put over the model on the bench, see [Mod]. */
    val mods = MutableStateFlow<List<Mod>>(emptyList())
    fun mold(now: List<Mod>) { if (now != mods.value) { cancel(); mods.value = now } }
    /** Colors as they are being painted on [on], with how they are to be printed. The model gets them once the page for it is closed: that takes a moment. */
    class Wet(val on: Model, val dye: Dye, val colours: Colouring)
    val wet = MutableStateFlow<Wet?>(null)
    fun paint(now: Wet) { if (model.value?.like(now.on) == true && rest.value.isEmpty()) { cancel(); wet.value = now } }
    /** Gives the model the colors that were painted. */
    fun dry() {
        if (wet.value == null || shaping.value) return
        shaping.value = true; trouble.value = null
        scope.launch { try { trouble.value = saying { dried(); null } } finally { shaping.value = false } }
    }
    private suspend fun dried() {
        while (true) {
            val w = wet.value ?: return; val m = model.value; if (m == null || !m.like(w.on) || rest.value.isNotEmpty()) { wet.value = null; return }
            val new = try { withContext(Dispatchers.Default) { m.painted(w.dye) } } catch (e: OutOfMemoryError) { wet.value = null; throw e }
            // More may have been painted meanwhile.
            if (wet.value !== w || model.value !== m) continue
            cancel(); moving(); wet.value = null; model.value = new; if (turned.value?.turn !== pose.value.turn) turn()
            val used = new.mesh.make?.filaments ?: listOf(new.filament); val c = w.colours
            colouring.value = if (used.size > 1) c.copy(nozzles = c.nozzles.filterKeys { it in used }, mixes = c.mixes.filterKeys { it in used }, one = false)
            else Colouring(filaments = c.filaments, mixes = c.mixes[used[0]]?.let { mapOf(Mix.WHOLE to it) }.orEmpty()).also { c.nozzles[used[0]]?.let { n -> nozzle.value = n } }
            remember()
        }
    }
    /** The calibration print that is on the bench in place of the person's own models, which are [parked] until it is over. */
    val trial = MutableStateFlow<Tryout?>(null)
    private class Parked(val items: List<Item>, val seat: Int, val x: Double, val y: Double, val supports: Supports, val inside: Inside, val tower: TowerWish, val colouring: Colouring, val byPart: Boolean)
    private var parked: Parked? = null
    /** Puts a calibration print on the bench, or with null everything back as it was. */
    fun tryOut(t: Tryout?) {
        if (t == trial.value || opening.value || shaping.value || state.value is SliceState.Working) return
        if (trial.value == null) { val all = items(); if (all == null && model.value != null) return; remember()
            parked = all?.let { Parked(it, seat.value, pose.value.x, pose.value.y, supports.value, inside.value, tower.value, colouring.value, byPart.value) } }
        cancel(); before.value = emptyList(); wet.value = null; trouble.value = null; trial.value = t
        if (t != null) {
            val m = t.model(); val p = Pose(); here = null; turning?.cancel(); rest.value = emptyList(); seat.value = 0; again.value = false; turned.value = Turned.of(m.mesh, p.turn); model.value = m; marks.value = null; mods.value = emptyList(); pose.value = p
            byPart.value = false; colouring.value = Colouring(); set(Setup()); inside.value = Inside(); return
        }
        val p = parked; parked = null
        if (p == null) return clear()
        seats(p.items, p.seat, p.x, p.y); supports.value = p.supports; inside.value = p.inside; tower.value = p.tower; colouring.value = p.colouring; byPart.value = p.byPart
    }
    /** The calibration prints that wait for an answer, the newest first. */
    val tested = MutableStateFlow(runCatching { JSONArray(prefs.getString("tested", "[]").orEmpty()).objects().mapNotNull(Tested::from) }.getOrDefault(emptyList()))
    fun tested(t: Tested) = tests((listOf(t) + tested.value.filter { it.printer != t.printer || it.filament != t.filament || it.tryout.trial != t.tryout.trial || it.tryout.nozzle != t.tryout.nozzle }).take(12))
    fun answered(t: Tested) = tests(tested.value - t)
    /** What still waits for [filament] goes into the copy that was just made of it, [copy], too. */
    fun tuned(printer: String, filament: String, copy: String) { if (copy != filament) tests(tested.value.map { if (it.printer == printer && it.filament == filament) Tested(it.at, printer, copy, it.nozzle, it.tryout, it.was) else it }) }
    /** What goes on under [old] here goes on under [new], or not at all when that is null. */
    fun renamed(printer: String, old: String, new: String?) { if (new != null) tuned(printer, old, new) else tests(tested.value.filter { it.printer != printer || it.filament != old })
        colouring.value.let { c -> if (old in c.filaments.values) colouring.value = c.copy(filaments = if (new == null) c.filaments.filterValues { it != old } else c.filaments.mapValues { if (it.value == old) new else it.value }) } }
    /** A filament to calibrate, asked for somewhere else in the app. [nozzle] is where it is loaded, if that is known. The Slice tab opens with it. */
    class Wish(val printer: String, val filament: String, val nozzle: Int?)
    val wish = MutableStateFlow<Wish?>(null)
    private fun tests(l: List<Tested>) { tested.value = l; prefs.edit().putString("tested", JSONArray(l.map(Tested::toJson)).toString()).apply() }
    /** Whether to use supports is chosen for each model. The kind, once chosen, stays. */
    val supports = MutableStateFlow(kinds())
    /** The tower beside a model printed with several nozzles. Its kind, once chosen, stays; the rest is for each model. */
    val tower = MutableStateFlow(towers())
    fun block(now: TowerWish) { if (now == tower.value) return; cancel(); tower.value = now; if (now.kind != null) prefs.edit().putString("tower kind", now.kind).apply() }
    private fun towers() = TowerWish(kind = prefs.getString("tower kind", null)?.takeIf { k -> Tower.KINDS.any { it.first == k } })
    /** The Slice tab's boxes in the owner's order, or null for the usual one. */
    val boxes = MutableStateFlow(prefs.getString("boxes", null)?.split(','))
    fun order(l: List<String>?) { boxes.value = l; prefs.edit().apply { if (l == null) remove("boxes") else putString("boxes", l.joinToString(",")) }.apply() }
    /** Supports and tower the way this model had them. */
    private fun set(s: Setup) { supports.value = supports.value.copy(on = s.supports, base = s.base, face = s.face, only = s.only, bore = s.bore); tower.value = s.tower.copy(kind = tower.value.kind) }
    private fun <T> SharedPreferences.kept(name: String, f: SharedPreferences.(String) -> T): T? = "supports $name".let { if (contains(it)) f(it) else null }
    /** The models that were opened before, the newest first, and which of them is on the bench. */
    val shelf = Shelf(File(ctx.filesDir, "models")); val recent = MutableStateFlow<List<Kept>>(emptyList())
    private var here: Kept? = null
    /** True when the model came back the way it was set up last time. */
    val again = MutableStateFlow(false)
    /** The other models on the plate, and where the one on the bench comes among them. */
    val rest = MutableStateFlow<List<Item>>(emptyList()); val seat = MutableStateFlow(0)
    private var beside = false
    /** Whether the models on the plate are printed one after another, on a printer that can. */
    val byPart = MutableStateFlow(false)
    fun oneByOne(on: Boolean) { if (on != byPart.value) { cancel(); byPart.value = on; if (on) colouring.value = colouring.value.copy(one = false, mixes = emptyMap()) } }
    /** Everything on the plate in order, or null while the one on the bench is still being measured. */
    fun items(): List<Item>? {
        val m = model.value ?: return null; val p = pose.value; val t = turned.value?.takeIf { it.turn === p.turn } ?: return null
        return rest.value.toMutableList().apply { add(seat.value.coerceIn(0, size), Item(m, here, t, p.copy(x = 0.0, y = 0.0), marks.value, mods.value)) }
    }
    /** The plate before each move, [arrange], [reshape], [divide] or removal, the latest last. Any other change to it ends this. */
    private class Was(val items: List<Item>, val seat: Int, val x: Double, val y: Double, val towerX: Double?, val towerY: Double?, val colouring: Colouring)
    private val before = MutableStateFlow<List<Was>>(emptyList()); val undoable = before.map { it.isNotEmpty() }
    /** To be called before something is moved, so it can be undone. */
    fun moving() {
        val all = items() ?: return; val w = Was(all, seat.value, pose.value.x, pose.value.y, tower.value.x, tower.value.y, colouring.value)
        // Models that aren't on the plate any more take memory, so not too many of them.
        var l = (before.value + w).takeLast(30); while (l.size > 1 && l.flatMap { x -> x.items.map { it.model.mesh } }.toSet().sumOf { it.triangles.toLong() } > 2L * Mesh.MOST) l = l.drop(1); before.value = l
    }
    fun undo() {
        val w = before.value.lastOrNull() ?: return; if (state.value is SliceState.Working || shaping.value) return
        val now = items() ?: return; before.value = before.value.dropLast(1)
        if (w.items.size == now.size && w.items.indices.all { w.items[it].model === now[it].model }) return lay(w.items.map { it.turned }, w.items.map { it.pose }, w.x, w.y, w.towerX, w.towerY)
        // What was painted since stays.
        remember(); seats(w.items.map { x -> now.find { it.model.like(x.model) }?.let { x.copy(marks = it.marks, mods = it.mods) } ?: x }, w.seat, w.x, w.y); tower.value = tower.value.copy(x = w.towerX, y = w.towerY); colouring.value = w.colouring
    }
    /** Fills the plate anew. */
    private fun seats(all: List<Item>, at: Int, x: Double, y: Double) {
        cancel(); val now = all[at]; rest.value = all.filterIndexed { i, _ -> i != at }; seat.value = at; here = now.kept?.let { k -> recent.value.find { it.id == k.id } ?: k }; turning?.cancel()
        turned.value = now.turned; model.value = now.model; marks.value = now.marks; mods.value = now.mods; pose.value = now.pose.copy(x = x, y = y); again.value = false
    }
    /** True while a model is being cut or laid flat, which takes a moment. */
    val shaping = MutableStateFlow(false)
    /** Turns, stretches or mirrors the model on the bench, so that it can be undone. [f] gets its mesh and how it lies, and answers with null when there's nothing to do, which [after] is told. */
    fun reshape(after: (Boolean) -> Unit = {}, f: (Mesh, Turn) -> Turn?) {
        val all = items() ?: return; if (shaping.value || opening.value || state.value is SliceState.Working) return
        val n = seat.value; val was = all[n]; shaping.value = true
        scope.launch {
            val new = try { withContext(Dispatchers.Default) { f(was.model.mesh, was.turned.turn)?.let { Turned.of(was.model.mesh, it) } } } finally { shaping.value = false }
            if (new != null && items()?.let { same(it, all) } == true) { moving(); lay(all.mapIndexed { i, it -> if (i == n) new else it.turned }, all.mapIndexed { i, it -> if (i == n) it.pose.copy(turn = new.turn) else it.pose }, pose.value.x, pose.value.y, tower.value.x, tower.value.y) }
            after(new != null)
        }
    }
    /** Cuts the model on the bench in two and keeps the [low] half, the [high] one or both. [at] is in mm as it is printed. */
    fun divide(at: Slash, low: Boolean, high: Boolean, pins: Pins?) {
        val all = items() ?: return; if (shaping.value || opening.value || state.value is SliceState.Working || !low && !high) return
        val n = seat.value; val was = all[n]; shaping.value = true; trouble.value = null
        scope.launch {
            try {
                trouble.value = saying {
                    val new = withContext(Dispatchers.Default) {
                        val (a, b) = Cutter.cut(was.model.mesh, was.marks, was.turned, at.axis, at.at * 100 / was.pose.percent, low, high, pins, was.pose.percent); val both = a != null && b != null
                        val name = was.model.name.substringBeforeLast('.'); val end = was.model.name.substringAfterLast('.', "stl")
                        val halves = listOfNotNull(a, b).mapIndexed { i, m -> Item(Model(if (both) "$name part ${i + 1}.$end" else "$name cut.$end", m), null, Turned.of(m, was.pose.turn), was.pose.copy(by = was.pose.by.takeIf { i == 0 }), m.painted, was.mods) }
                        val rod = pins?.takeIf { it.loose && both && it.at.isNotEmpty() }?.let { p -> val m = p.one(); Item(Model("$name pin.stl", m), null, Turned.of(m, Turn()), Pose(copies = (p.at.size * was.pose.copies).coerceAtMost(99))) }
                        halves + listOfNotNull(rod)
                    }
                    if (new.isEmpty() || items()?.let { same(it, all) } != true) return@saying null
                    val now = all.take(n) + new + all.drop(n + 1); if (now.size > Plate.MOST) throw NoModel("There are too many models on the bed to add another half. Take one off first.")
                    if (now.sumOf { it.model.mesh.triangles.toLong() * it.pose.copies } > Mesh.MOST) throw Mesh.TooDetailed()
                    moving(); remember(); val of = colouring.value; val more = new.size - 1; val (x, y) = pose.value.let { it.x to it.y }; seats(now, n, x, y)
                    // Every half keeps the color, and the choices for what comes after them move along.
                    fun <T> Map<Int, T>.on() = entries.flatMap { (k, v) -> if (k < n + 1) listOf(k to v) else if (k == n + 1) List(more + 1) { k + it to v } else listOf(k + more to v) }.toMap()
                    if (more > 0) colouring.value = if (all.size == 1) Colouring(one = !byPart.value, mixes = of.mixes.filterKeys { it == Mix.WHOLE && !byPart.value }) else of.copy(nozzles = of.nozzles.on(), mixes = of.mixes.on())
                    null
                }
            } finally { shaping.value = false }
        }
    }
    /** Takes one copy of a model off, and leaves all others where they are. [by] is where everything is, as for [put]. */
    fun takeCopy(n: Int, copy: Int, by: List<List<Spot>>) {
        val all = items() ?: return; if (state.value is SliceState.Working || by.size != all.size || n !in all.indices || copy !in by[n].indices) return
        if (all[n].pose.copies < 2) return takeOff(n)
        moving(); lay(all.map { it.turned }, all.mapIndexed { i, it -> if (i == n) it.pose.copy(copies = by[i].size - 1, by = by[i].filterIndexed { j, _ -> j != copy }) else it.pose.copy(by = by[i]) }, 0.0, 0.0, tower.value.x, tower.value.y)
    }
    /** Takes the last model off, so the bed is empty. It is still under the recent ones. */
    private fun clear() {
        remember(); cancel(); turning?.cancel(); here = null; before.value = emptyList(); model.value = null; wet.value = null; turned.value = null; marks.value = null; mods.value = emptyList(); seat.value = 0; pose.value = Pose(); again.value = false; trouble.value = null
        byPart.value = false; colouring.value = Colouring(); set(Setup()); inside.value = Inside()
    }
    private fun lay(t: List<Turned>, p: List<Pose>, x: Double, y: Double, towerX: Double?, towerY: Double?) {
        val all = items() ?: return; val n = seat.value; cancel()
        rest.value = all.mapIndexed { i, it -> it.copy(turned = t[i], pose = p[i]) }.filterIndexed { i, _ -> i != n }; turned.value = t[n]; pose.value = p[n].copy(x = x, y = y); tower.value = tower.value.copy(x = towerX, y = towerY)
    }
    /** Puts every copy of every model where the owner wants it, as the middles from the middle of the bed. */
    fun put(by: List<List<Spot>>) { val all = items() ?: return; if (all.size == by.size) lay(all.map { it.turned }, all.mapIndexed { i, it -> it.pose.copy(by = by[i]) }, 0.0, 0.0, tower.value.x, tower.value.y) }
    /** The app's own layout, with the tower back where the app puts it. */
    fun arrange(a: Arranged) { val all = items() ?: return; if (all.size != a.turned.size) return; moving(); lay(a.turned, all.mapIndexed { i, it -> it.pose.copy(turn = a.turned[i].turn, by = a.by?.get(i)) }, a.x, a.y, null, null) }
    /** Puts another model of the plate on the bench, to change it. What is printed stays the same. */
    fun turnTo(n: Int) {
        val all = items() ?: return; if (n == seat.value || n !in all.indices || opening.value) return
        remember(); val i = all[n]; here = i.kept?.let { k -> recent.value.find { it.id == k.id } ?: k }; turned.value = i.turned; model.value = i.model; marks.value = i.marks; mods.value = i.mods
        pose.value = pose.value.let { i.pose.copy(x = it.x, y = it.y) }; seat.value = n; rest.value = all.filterIndexed { j, _ -> j != n }; again.value = false
    }
    fun takeOff(n: Int) {
        if (state.value is SliceState.Working || shaping.value) return; if (rest.value.isEmpty()) return clear()
        if (items() == null) before.value = emptyList() else moving()
        if (n == seat.value) turnTo(if (n == 0) 1 else n - 1); if (n == seat.value) return
        // The choices for the others move along with them.
        val of = colouring.value; fun <T> Map<Int, T>.on() = filterKeys { it != n + 1 }.mapKeys { (k, _) -> if (k > n + 1) k - 1 else k }
        cancel(); rest.value = rest.value.filterIndexed { j, _ -> j != if (n < seat.value) n else n - 1 }; if (n < seat.value) seat.value -= 1
        colouring.value = if (rest.value.isEmpty()) Colouring(one = here?.setup?.optBoolean("one") == true) else of.copy(nozzles = of.nozzles.on(), mixes = of.mixes.on())
    }
    private var arrived: Triple<File, String, List<Offer>>? = null
    val trouble = MutableStateFlow<String?>(null)
    /** The finished layers, once they have been read back. */
    val path = MutableStateFlow<Toolpath?>(null)
    val pathTrouble = MutableStateFlow<String?>(null)
    private val dir = File(ctx.cacheDir, "slice")
    val gcode get() = File(dir, SliceService.FINISHED)
    private var link: ServiceConnection? = null
    private var job: Job? = null
    private var turning: Job? = null

    /** The models in the file that arrived last, when there is something to choose or to know first. */
    val offers = MutableStateFlow<List<Offer>>(emptyList())

    init {
        scope.launch { recent.value = withContext(Dispatchers.IO) { shelf.all() } }
        scope.launch { combine(listOf(pose, supports, inside, colouring, tower, marks, model, wet, mods)) { }.collectLatest { delay(700); remember() } }
    }
    /** Writes down how the model on the bench is set up, for the next time it is opened. */
    private fun remember() {
        val k = here ?: return; val dye = wet.value?.takeIf { model.value?.like(it.on) == true }?.dye ?: model.value?.dye; val s = Setup(if (rest.value.isEmpty()) pose.value else pose.value.copy(x = 0.0, y = 0.0, by = null), supports.value.on, inside.value, if (rest.value.isEmpty()) colouring.value.one else k.setup?.optBoolean("one") == true,
            supports.value.base, supports.value.face, tower.value.copy(kind = null).let { if (rest.value.isEmpty()) it else it.copy(x = null, y = null) }, supports.value.only, supports.value.bore, marks.value.let { now -> val file = model.value?.mesh?.painted; if (now === file) null else now?.kept ?: Setup.CLEARED },
            dye?.marks?.let { if (it.none) Setup.CLEARED else it.kept }, dye?.inks.orEmpty(), mods.value.let { now -> if (now == model.value?.mesh?.mods.orEmpty()) null else JSONArray(now.map(Mod::toJson)).toString() }); val o = if (s.plain) null else s.toJson(); if (o?.toString() == k.setup?.toString()) return
        here = k.copy(setup = o); scope.launch { recent.value = withContext(Dispatchers.IO) { shelf.set(k.id, o); shelf.all() } }
    }
    /** [with] puts it beside what is there. */
    fun open(k: Kept, with: Boolean = false) = work(with) {
        val f = File(ctx.cacheDir, "opening"); shelf.file(k).copyTo(f, overwrite = true)
        val room = File(ctx.cacheDir, "arrived"); offers.value = emptyList(); room.deleteRecursively(); room.mkdirs(); val to = File(room, "file"); if (!f.renameTo(to)) throw java.io.IOException("the phone may be full")
        val all = Arrivals.look(to, k.fileName, room); arrived = Triple(to, k.fileName, all)
        (all.getOrNull(k.index) ?: throw NoModel("This model can't be found in its file any more.")).let(::bench)
    }
    fun forget(k: Kept) { if (here?.id == k.id) here = null; scope.launch { recent.value = withContext(Dispatchers.IO) { shelf.remove(k.id); shelf.all() } } }
    fun startFresh() { if (model.value?.dye != null) { cancel(); before.value = emptyList(); wet.value = null; model.value = model.value?.bare }; change { Pose() }; mark(model.value?.mesh?.painted); again.value = false; if (rest.value.isNotEmpty()) return; support(supports.value.copy(on = null, base = null, face = null, only = false, bore = null)); block(TowerWish(kind = tower.value.kind)); fill(Inside()); colour(Colouring()) }
    /** Reads this model and puts it on the shelf. Not being able to keep it is no reason not to print it. */
    private fun bench(o: Offer): Pair<Model, Kept?> {
        val m = Model(o.name, o.read()); val (f, name, all) = arrived ?: return m to null
        return m to try { shelf.keep(f, name, all.indexOf(o), o.name, System.currentTimeMillis()) } catch (e: java.io.IOException) { null }
    }
    /** After a backup was put back. */
    fun reload() { supports.value = kinds().let { val s = supports.value; it.copy(on = s.on, base = s.base, face = s.face, only = s.only, bore = s.bore) }; tower.value = tower.value.copy(kind = towers().kind) }
    private fun kinds() = Supports(null, prefs.kept("tree") { getBoolean(it, false) }, prefs.kept("bed only") { getBoolean(it, false) }, prefs.kept("angle") { getInt(it, 30) }, gentle = prefs.kept("gentle") { getBoolean(it, true) } ?: true)

    /** Puts the model in this file on the bench, asks through [offers] which one is meant, or says in [trouble] why it can't. */
    fun open(uri: Uri, with: Boolean = rest.value.isNotEmpty()) = work(with) {
        val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Model.stl"
        val f = File(ctx.cacheDir, "opening")
        (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("it isn't there any more")).use { Arrivals.copy(it, f, Arrivals.MOST_BYTES) }
        look(f, name)
    }
    /** The same for a file that Nozzlewise fetched itself. It is taken away from where it is. */
    fun open(f: File, name: String) = work(rest.value.isNotEmpty()) { look(f, name) }

    private fun look(from: File, name: String): Pair<Model, Kept?>? {
        val room = File(ctx.cacheDir, "arrived"); offers.value = emptyList(); room.deleteRecursively(); room.mkdirs()
        val f = File(room, "file"); if (!from.renameTo(f)) throw java.io.IOException("the phone may be full")
        val all = Arrivals.look(f, name, room); arrived = Triple(f, name, all)
        // A slice that is running is only given up when the owner says so.
        if (all.size == 1 && all[0].note == null && state.value !is SliceState.Working) return bench(all[0])
        offers.value = all; return null
    }
    /** Whether the file with the [offers] was meant to go beside what is there. */
    val besides get() = beside
    fun choose(which: List<Offer>, with: Boolean = beside) {
        if (opening.value || which.isEmpty()) return
        val (f, name, all) = arrived ?: return; offers.value = emptyList()
        if (which.size == 1 && !(with && model.value != null)) return work(with) { bench(which[0]) }
        val batch = Batch(f, name, which.map { all.indexOf(it) }) { all }
        together(with, listOf(batch)) { left -> if (left.isNotEmpty()) File(ctx.cacheDir, "opening").let { copy -> f.copyTo(copy, overwrite = true); ctx.haul.add(copy, name, left.map { it.second }.toSet()) } }
    }
    /** Puts these from the download list on the plate. What doesn't fit stays in the list. */
    fun put(parts: List<Found>, with: Boolean) {
        if (opening.value || parts.isEmpty()) return
        offers.value = emptyList(); val haul = ctx.haul; val room = File(ctx.cacheDir, "arrived")
        fun look(p: Found): List<Offer> { room.deleteRecursively(); room.mkdirs(); return Arrivals.look(haul.file(p), p.fileName, room) }
        if (parts.size == 1 && !(with && model.value != null)) return parts[0].let { p -> work(with, { haul.remove(setOf(p.id)) }) {
            val all = look(p); arrived = Triple(haul.file(p), p.fileName, all); bench(all.getOrNull(p.index) ?: throw NoModel("This model can't be found in its file any more.")).also { arrived = null }
        } }
        val groups = parts.groupBy { it.file }.values.toList()
        together(with, groups.map { g -> Batch(haul.file(g[0]), g[0].fileName, g.map { it.index }) { look(g[0]) } }) { left ->
            val stay = left.map { (b, i) -> groups[b].first { it.index == i }.id }.toSet(); haul.remove(parts.map { it.id }.toSet() - stay)
        }
    }
    /** Some models of one file. */
    private class Batch(val file: File, val name: String, val which: List<Int>, val look: () -> List<Offer>)

    /** Puts several models on the plate at once, as many as fit. [after] is told which were left over, as the batch and the model in it. */
    private fun together(with: Boolean, batches: List<Batch>, after: (List<Pair<Int, Int>>) -> Unit) {
        opening.value = true; trouble.value = null; beside = with
        scope.launch {
            trouble.value = saying {
                val before = if (with) items() else emptyList(); if (before == null && model.value != null) throw NoModel("The model before this one was still being measured. Try again.")
                val there = before.orEmpty(); var room = Mesh.MOST - there.sumOf { it.model.mesh.triangles.toLong() * it.pose.copies }
                val was = pose.value; val left = ArrayList<Pair<Int, Int>>(); var bad: String? = null; var heavy = false
                val placed = withContext(Dispatchers.IO) {
                    val got = ArrayList<Pair<Pair<Int, Int>, Item>>()
                    batches.forEachIndexed { b, batch ->
                        val all = try { batch.look() } catch (e: NoModel) { bad = e.message; batch.which.forEach { left += b to it }; return@forEachIndexed }
                        for (i in batch.which) {
                            if (room <= 0) { heavy = true; left += b to i; continue }
                            try {
                                val o = all.getOrNull(i) ?: throw NoModel("This model can't be found in its file any more."); val m = Model(o.name, o.read())
                                if (m.mesh.triangles > room) { heavy = true; left += b to i } else { room -= m.mesh.triangles; val p = Pose(); got += (b to i) to Item(m, null, Turned.of(m.mesh, p.turn), p, m.mesh.painted, m.mesh.mods) }
                            } catch (e: NoModel) { bad = e.message; left += b to i } catch (e: Mesh.TooDetailed) { heavy = true; left += b to i } catch (e: OutOfMemoryError) { heavy = true; room = 0; left += b to i }
                        }
                    }
                    if (got.isEmpty()) return@withContext emptyList<Item>()
                    val (bed, apart) = table(with && byPart.value)
                    var on = if (bed == null) got.map { it.second }.take(Plate.MOST - there.size) else fitting(there, got.map { it.second }, bed, apart)
                    // One that is too big is still opened when there is nothing else, so it can be made smaller.
                    if (on.isEmpty() && there.isEmpty()) on = listOf(got[0].second)
                    val taken = got.filter { (_, x) -> on.any { it === x } }; left += got.filter { g -> taken.none { it === g } }.map { it.first }
                    val kept = HashMap<Pair<Int, Int>, Kept>()
                    taken.groupBy { it.first.first }.forEach { (b, l) ->
                        try { shelf.keep(batches[b].file, batches[b].name, l.map { (at, x) -> at.second to x.model.name }, System.currentTimeMillis())?.forEach { kept[b to it.index] = it } } catch (e: java.io.IOException) { } // no reason not to print it
                    }
                    taken.map { (at, x) -> x.copy(kept = kept[at]) }
                }
                if (placed.isNotEmpty()) {
                    remember(); cancel(); this@Slicer.before.value = emptyList()
                    val all = there + placed; val at = there.size; val now = all[at]
                    rest.value = all.filterIndexed { i, _ -> i != at }; seat.value = at; here = now.kept; turned.value = now.turned; model.value = now.model; marks.value = now.marks; mods.value = now.mods
                    pose.value = if (there.isEmpty()) now.pose else now.pose.copy(x = was.x, y = was.y); again.value = false
                    if (there.isEmpty()) { byPart.value = false; set(Setup()); inside.value = Inside() }
                    if (there.size < 2) colouring.value = Colouring(one = all.size > 1 && !byPart.value)
                }
                withContext(Dispatchers.IO) { after(left); recent.value = shelf.all() }
                val n = left.size; val total = batches.sumOf { it.which.size }
                when {
                    n == 0 -> null
                    total == 1 && bad != null -> bad
                    else -> when { total == 1 -> "This model wasn't added."; n == total -> "None of these were added."; n == 1 -> "1 model is still waiting in your download list."; else -> "$n models are still waiting in your download list." } +
                        " " + (bad?.let { "At least one couldn't be opened: $it" } ?: if (heavy) "Together they are too detailed for a phone." else "There isn't enough room for it on the bed${if (items().orEmpty().any { it.pose.by != null }) " as things stand now. Arrange may make some" else ""}.".let { if (n == 1) it else it.replace("it on", "them on") })
                }
            }
            opening.value = false
        }
    }
    /** The bed of the chosen printer, and the room its head needs when models are printed one after another. */
    private fun table(byPart: Boolean): Pair<Bed?, Apart?> = runCatching {
        val c = ctx.presets.choice.value ?: return null to null; val flat = ctx.presets.flatten(c).json
        SliceProfile(flat.toString()).bed to if (byPart) Apart.of(inside.value.into(supports.value.into(flat))) else null
    }.getOrDefault(null to null)

    fun chooseNone() { offers.value = emptyList() }

    /** Runs this and answers with what went wrong, in words. */
    private suspend fun saying(f: suspend () -> String?): String? = try { f()
        } catch (e: NoModel) { e.message
        } catch (e: Mesh.TooDetailed) { "This model is too detailed for a phone. Try a simpler version of it."
        } catch (e: OutOfMemoryError) { "The phone doesn't have enough free memory for this model."
        } catch (e: java.io.IOException) { "Couldn't open the file: ${e.message}"
        } catch (e: SecurityException) { "Android wouldn't let Nozzlewise read this file. Copy it to Downloads and choose it there." }

    /** [after] runs once the model is on the bench. */
    private fun work(with: Boolean, after: () -> Unit = {}, f: () -> Pair<Model, Kept?>?) {
        if (opening.value) return
        tryOut(null); opening.value = true; trouble.value = null; beside = with
        scope.launch {
            trouble.value = saying {
                withContext(Dispatchers.IO) { f()?.let { (file, k) -> val s = k?.setup?.let(Setup::from); val m = s?.dyed(file.mesh.triangles)?.let(file::painted) ?: file; Triple(m, k, s?.marks.let { if (it == null) m.mesh.painted else if (it == Setup.CLEARED) null else Marks.of(it, m.mesh.triangles) } to (s?.mods?.let { runCatching { Mod.from(JSONArray(it), file.mesh.mods) }.getOrNull() } ?: file.mesh.mods)) } }?.let { (m, k, over) -> val (painted, shapes) = over
                    // What is still being painted belongs to the model that was there.
                    if (with) dried()
                    val before = if (with) items() else emptyList(); if (before == null && model.value != null) throw NoModel("The model before this one was still being measured. Try again.")
                    remember(); this@Slicer.before.value = emptyList(); val was = k?.setup?.let(Setup::from) ?: Setup(); val more = !before.isNullOrEmpty(); val there = pose.value
                    cancel(); wet.value = null; rest.value = before.orEmpty(); seat.value = rest.value.size; here = k; turned.value = null; model.value = m; marks.value = painted; mods.value = shapes; pose.value = if (more) was.pose.copy(x = there.x, y = there.y, by = null) else was.pose; again.value = if (more) was.pose.copy(by = null) != Pose(turn = was.pose.turn) || !was.pose.turn.none || was.marks != null || was.dye != null || was.mods != null else !was.plain
                    // On a plate, supports and print settings are for all of it and stay.
                    if (more && rest.value.size == 1) colouring.value = Colouring(one = !byPart.value)
                    if (!more) { byPart.value = false; colouring.value = Colouring(one = was.one); set(was); inside.value = was.inside }
                    turn()
                    recent.value = withContext(Dispatchers.IO) { after(); shelf.all() }
                }
                null
            }
            opening.value = false
        }
    }

    /** Any change makes an earlier result wrong, so it is dropped. */
    fun change(f: (Pose) -> Pose) {
        val was = pose.value; val now = f(was); if (now == was) return
        if (now.copy(x = was.x, y = was.y) != was) before.value = emptyList()
        cancel(); pose.value = now
        if (now.turn !== was.turn) turn()
    }
    fun support(now: Supports) {
        if (now == supports.value) return
        cancel(); supports.value = now
        prefs.edit().apply { now.tree?.let { putBoolean("supports tree", it) }; now.bedOnly?.let { putBoolean("supports bed only", it) }; now.angle?.let { putInt("supports angle", it) }; putBoolean("supports gentle", now.gentle) }.apply()
    }
    fun fill(now: Inside) { if (now != inside.value) { cancel(); inside.value = now } }
    /** Which nozzles were high flow for the slice there is now. */
    var fitted: Any? = null

    fun useNozzle(n: Int?) { if (n != nozzle.value) { cancel(); nozzle.value = n } }
    fun colour(now: Colouring) { if (now != colouring.value) { cancel(); colouring.value = now } }
    private fun turn() {
        val m = model.value ?: return; val t = pose.value.turn
        turning?.cancel()
        turning = scope.launch { val r = withContext(Dispatchers.Default) { Turned.of(m.mesh, t) }; if (pose.value.turn === t && model.value === m) turned.value = r }
    }

    /** [tints] are the colors of the spools by nozzle, where known, for the picture in the file. [with] says how to print the model's colors; null prints it in one. */
    fun slice(from: JSONObject, preset: String = "", tints: List<Int?> = emptyList(), with: Colouring? = null, plate: Plate? = null) {
        val colours = with?.takeIf { !it.one }?.nozzles; val all = items() ?: return; val painted = all.map { it.marks }; val shapes = all.map { it.mods }
        if (if (plate == null) all.size > 1 else !same(plate.items, all)) return // an older layout
        if (plate != null && (plate.apart != null) != byPart.value) return
        val m = plate?.model ?: model.value ?: return; val p = pose.value.let { if (plate == null) it else Pose(x = it.x, y = it.y) }; val t = plate?.turned ?: turned.value ?: return
        if (state.value is SliceState.Working) return
        // One after another there is no tower, so nothing else may change nozzles.
        val test = trial.value; val profile = test?.into(from) ?: inside.value.into(supports.value.on(painted, shapes.flatten()).let { if (plate?.apart == null) it else it.copy(base = null, face = null) }.into(from)); val wish = tower.value; supported = test != null || profile.optString("enable_support") == "1"; val picked = nozzle.value ?: 0
        cancel(); sliced.value = with; state.value = SliceState.Working(0, "Getting the model ready")
        job = scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    dir.deleteRecursively(); dir.mkdirs()
                    cut = prepare(dir, m, t, p, profile, preset, tints, colours, picked, plate, wish, with?.mixes.orEmpty(), painted, shapes)
                }
            }.onSuccess { state.value = SliceState.Working(0, "Starting the slicer"); start() }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    state.value = SliceState.Failed(if (it is PresetTrouble) it.message!! else "Couldn't get the model ready: ${it.message}")
                }
        }
    }

    /** Lets the owner look at the layers. Without them the result is still good, so a failure here only takes the picture away. */
    private fun show() {
        job = scope.launch {
            try { path.value = withContext(Dispatchers.IO) { Toolpath.read(gcode, true) } } catch (e: Toolpath.TooDetailed) { pathTrouble.value = "This print has too many lines to draw on a phone. The file itself is fine."
            } catch (e: OutOfMemoryError) { pathTrouble.value = "The phone doesn't have enough free memory to draw the layers. The file itself is fine."
            } catch (e: java.io.IOException) { pathTrouble.value = "The layers couldn't be read back: ${e.message}" }
            // Only a suggestion, so if it can't be worked out nothing is said.
            val p = path.value; if (p != null && !supported) try { hanging.value = withContext(Dispatchers.Default) { Hanging.of(p) } } catch (e: OutOfMemoryError) { }
        }
    }

    /** The process of a slice that was just stopped can take this one down with it, so one that ends before it gets going is tried [again]. */
    private fun start(again: Boolean = true) {
        val began = System.currentTimeMillis(); var going = false
        val replies = Messenger(Handler(Looper.getMainLooper()) { m ->
            if (link == null) return@Handler true
            val d = m.data; going = true
            when (m.what) {
                SliceService.PROGRESS -> state.value = SliceState.Working(d.getInt("percent"), d.getString("stage").orEmpty())
                SliceService.DONE -> { stop(); state.value = SliceState.Done(Sliced(d.getDouble("seconds"), d.getDouble("grams"), d.getDouble("metres"), d.getInt("layers"), d.getDouble("took"), cut?.let { c -> Cut(c.title, c.preset, c.nozzles, c.with.filterKeys { it in d.getIntArray("tools")!! }, c.room, c.colours, c.sizes) }, d.getDoubleArray("each")!!.toList(), d.getDouble("block"))); show() }
                SliceService.FAILED -> { stop(); state.value = SliceState.Failed(d.getString("why").orEmpty()) }
            }
            true
        })
        val c = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) {
                if (link !== this) return
                val m = Message.obtain(null, SliceService.SLICE).apply { replyTo = replies; data = Bundle().apply { putString("dir", dir.path) } }
                runCatching { Messenger(b).send(m) }.onFailure { onServiceDisconnected(n) }
            }
            override fun onServiceDisconnected(n: ComponentName) {
                if (link !== this) return
                stop() // or Android would start it again
                if (again && !going) { job = scope.launch { delay(600); start(false) }; return }
                state.value = SliceState.Failed(why(began))
            }
        }
        link = c
        if (!ctx.bindService(Intent(ctx, SliceService::class.java), c, Context.BIND_AUTO_CREATE)) { stop(); state.value = SliceState.Failed("Android wouldn't start the slicer. Try again.") }
    }

    companion object {
        private const val PLAIN = 0xF2C14E
        fun same(a: List<Item>, b: List<Item>) = a.size == b.size && a.zip(b).all { (x, y) -> x.model === y.model && x.turned === y.turned && x.pose == y.pose }

        /** Puts everything [SliceService] needs into [dir]. [profile] is changed where the job needs it. [colours] is the nozzle for each filament of the model, or null for [picked] alone. [mixes] go before both, by the same numbers. [marks] are what is painted for supports on each model, and [mods] the shapes put over it. */
        fun prepare(dir: File, m: Model, t: Turned, p: Pose, profile: JSONObject, preset: String, tints: List<Int?>, colours: Map<Int, Int>?, picked: Int, plate: Plate? = null, wish: TowerWish = TowerWish(), mixes: Map<Int, Mix> = emptyMap(), marks: List<Marks?> = emptyList(), mods: List<List<Mod>> = emptyList()): Cut {
            if (plate != null) { profile.put("print_sequence", if (plate.apart != null) "by object" else "by layer"); if (plate.apart != null && Apart.of(profile) != plate.apart) throw PresetTrouble("The settings changed meanwhile. Try again.") }
            Rough.ready(profile); val f = SliceProfile(profile.toString()); f.trouble?.let { throw PresetTrouble(it) }
            val near = Layout.near(profile); val at = plate?.placed(p, f.bed) ?: Placed.of(t, p, f.bed, near); at.trouble?.let { throw PresetTrouble(it) }
            if (plate?.layout != null && plate.near < near) Layout.check(plate.items.map(Foot::of), plate.layout.spots, f.bed, plate.apart, near).trouble?.let { throw PresetTrouble(it) }
            // A mix is a filament of its own that follows the real ones. One after another there is no tower, which it needs.
            val count = f.nozzleCount; val asked = mixes.takeIf { count > 1 && plate?.apart == null }.orEmpty().filter { (n, x) -> (n == Mix.WHOLE) == (colours == null) && x.fits(count) }; val mixed = asked.values.distinct()
            val tool = asked[Mix.WHOLE]?.let { count + mixed.indexOf(it) } ?: if (count > 1) picked.coerceIn(0, count - 1) else 0; val make = m.mesh.make
            val plan = make?.filaments?.associateWith { n -> asked[n]?.let { count + mixed.indexOf(it) } ?: colours?.get(n)?.coerceIn(0, count - 1) ?: tool }.orEmpty(); val own = plan.values.toSet().ifEmpty { setOf(tool) }.flatMap { if (it < count) setOf(it) else mixed[it - count].nozzles }.toSet(); val shapes = mods.map { l -> l.mapNotNull { it.piece(profile, if (plate?.apart == null) count else 1) } }; val inked = shapes.flatten().mapNotNull { it.tool }.toSet(); val tools = own + inked + Supports.named(profile); Supports.close(profile, own + inked)
            val kinds = profile.optJSONArray("filament_type").strings(); if (mixed.any { x -> x.nozzles.mapNotNull(kinds::getOrNull).map(FilamentCheck::family).toSet().size > 1 }) throw PresetTrouble(Mix.UNLIKE)
            Mix.into(profile, mixed)
            val copies = plate?.copies(at.spots[0]) ?: Copy.all(m.name, t, p, at)
            val tower = if (tools.size > 1 && plate?.apart == null && wish.on) Tower.of(profile, at, f.bed, tools.size, profile.optString("enable_support") == "1", wish.copy(wall = wish.wall?.takeIf { it in tools }), copies) ?: throw PresetTrouble(Tower.NO_ROOM) else null
            tower?.trouble?.let { throw PresetTrouble(it) }
            tower?.into(profile, f.nozzleCount, f.place(listOf(Spot(tower.x, tower.y))))
            // A plain model in one color, with nothing painted, goes the way it always has.
            val painted = marks.takeIf { l -> profile.optString("enable_support") == "1" && l.any { it?.none == false } }.orEmpty()
            val parts = make?.takeIf { it.cuts || tools.size > 1 } ?: if ((tools.size > 1 || painted.isNotEmpty() || shapes.any { it.isNotEmpty() }) && plate == null) Make(listOf(Piece(Role.Solid, 1, m.mesh.xyz.let { b -> FloatArray(b.capacity()) { b.get(it) } }, IntArray(m.mesh.triangles * 3) { it }, null, Piece.HERE)), emptyList()) else null; val file = if (parts != null || plate != null) "model.3mf" else "model.stl"
            if (plate != null) plate.write(File(dir, file), plate.items.indices.map { plan[it + 1] ?: tool }, painted, shapes) else if (parts != null) parts.write(File(dir, file), t, p.percent, plan.ifEmpty { mapOf(1 to tool) }, painted.firstOrNull(), shapes.firstOrNull().orEmpty()) else m.mesh.write(File(dir, file), t, p.percent)
            // A print without its picture is still a good print.
            try {
                val drawn = make?.drawn?.takeIf { plan.values.toSet().size > 1 }; fun ink(n: Int) = if (n < count) tints.getOrNull(n) else mixed[n - count].colour { tints.getOrNull(it) ?: PLAIN }
                val colour = if (drawn != null) make.filaments.map { n -> ink(plan.getValue(n)) ?: make.colour(n) ?: PLAIN } else listOf(ink(plan.values.firstOrNull() ?: tool) ?: PLAIN)
                File(dir, SliceService.PICTURE).writeText(Preview.of(drawn?.xyz ?: m.mesh.xyz, t, p.percent / 100, at.spots, drawn?.tone, colour).block(Preview.sizes(profile.optString("thumbnails"))))
            } catch (e: OutOfMemoryError) { File(dir, SliceService.PICTURE).delete() }
            File(dir, "profile.json").writeText(profile.toString())
            File(dir, "place.json").writeText(JSONObject().put("model", file).put("nozzles", JSONArray(tools.sorted())).put("size", JSONArray(at.size.toList())).put("spots", JSONArray(at.spots.map { JSONArray(listOf(it.x, it.y)) }))
                .put("copies", JSONArray(copies.map { it.toJson() })).apply { tower?.let { put("tower", JSONArray(it.room.toList())) }; plate?.apart?.let { put("apart", JSONArray(listOf(it.radius, it.rod))) } }.toString())
            // What was loaded, or else the model's own color where a nozzle prints only one.
            val shades = List(count) { n -> tints.getOrNull(n) ?: plan.filterValues { it == n }.keys.singleOrNull()?.let { make?.colour(it) } }
            File(dir, "place.json").let { f -> f.writeText(JSONObject(f.readText()).put("colours", JSONArray(shades.map { it?.let(Tint::hex) ?: "" })).toString()) }
            val room = listOf(at.spots.minOf { it.x }, at.spots.maxOf { it.x } + at.size[0], at.spots.minOf { it.y }, at.spots.maxOf { it.y } + at.size[1], at.size[2]); val r = tower?.room
            return Cut(m.name.substringBeforeLast('.'), preset, f.nozzleCount, tools.sorted().associateWith { n -> profile.optJSONArray("filament_type")?.strings()?.getOrNull(n) ?: profile.optString("filament_type") },
                if (r == null) room else listOf(minOf(room[0], r[0]), maxOf(room[1], r[2]), minOf(room[2], r[1]), maxOf(room[3], r[3]), room[4]), shades, profile.optJSONArray("nozzle_diameter").doubles().let { l -> List(count) { l.getOrNull(it) ?: l.firstOrNull() ?: 0.0 } })
        }
    }

    /** What Android says ended the slicing process. */
    private fun why(since: Long): String {
        val end = if (Build.VERSION.SDK_INT >= 30) runCatching {
            ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(ctx.packageName, 0, 5).find { it.processName.endsWith(":slicer") && it.timestamp >= since }
        }.getOrNull() else null
        return if (end?.reason == ApplicationExitInfo.REASON_LOW_MEMORY) "The phone ran out of memory for this model. Close other apps and try again, or use a simpler model."
        else "The slicer stopped unexpectedly" + (end?.description?.let { " ($it)" } ?: "") + ". Print watching isn't affected."
    }

    fun cancel() { job?.cancel(); stop(); sliced.value = null; path.value = null; pathTrouble.value = null; hanging.value = null; state.value = SliceState.Idle }

    /** Letting go of the service ends its process, and with it the slice and all its memory. */
    private fun stop() { link?.let { link = null; runCatching { ctx.unbindService(it) } } }
}

/**
 * Slices in a process of its own ("android:process" in the manifest): the engine needs a lot of memory and can crash,
 * and neither may stop print watching. The process serves one slice and then ends, so nothing piles up.
 */
class SliceService : Service() {
    private val inbox by lazy {
        Messenger(Handler(Looper.getMainLooper()) { m ->
            if (m.what == SLICE) { val to = m.replyTo; val dir = File(m.data.getString("dir")!!); Thread(null, { run(dir, to) }, "slice", 16L shl 20).start() }
            true
        })
    }

    override fun onBind(intent: Intent): IBinder = inbox.binder
    override fun onDestroy() { super.onDestroy(); Process.killProcess(Process.myPid()) }

    private fun run(dir: File, to: Messenger) {
        fun tell(what: Int, fill: Bundle.() -> Unit) { runCatching { to.send(Message.obtain(null, what).apply { data = Bundle().apply(fill) }) } }
        fun fail(why: String) = tell(FAILED) { putString("why", why) }
        runCatching {
            if (!NativeLibrary.isLoaded) return fail("The slicer can't run on this device. It needs a 64-bit ARM phone.")
            val began = System.nanoTime()
            val engine = NativeLibrary()
            val profile = File(dir, "profile.json")
            val p = SliceProfile(profile.readText())
            p.trouble?.let { return fail(it) }
            val ready = File(dir, "engine.json"); ready.writeText(p.forEngine())
            val place = JSONObject(File(dir, "place.json").readText()); val size = place.getJSONArray("size").doubles(); val tools = place.getJSONArray("nozzles").doubles().map { it.toInt() }.toSet()
            val file = place.getString("model")
            if (!engine.loadModel(File(dir, file).path)) return fail("The slicer couldn't read this model. It may be damaged.")
            val m = engine.getModelInfo() ?: return fail("The slicer couldn't measure this model.")
            // A model the engine read differently would be put, and labelled, in the wrong place.
            if (listOf(m.sizeX, m.sizeY, m.sizeZ).zip(size).any { (a, b) -> abs(a - b) > 0.05 + b / 1000 }) return fail("The slicer measured this model differently from Nozzlewise. The file may be damaged.")
            val spots = place.getJSONArray("spots").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { Spot(it.getDouble(0), it.getDouble(1)) } } }
            if (!engine.setModelInstances(p.place(spots))) return fail("The slicer couldn't place this model on the bed.")
            if (!engine.loadProfile(ready.path)) return fail("The slicer didn't accept the printer profile.")
            // In a 3MF, every part already says which nozzle it is for.
            val tool = tools.first()
            if (tool > 0 && file == "model.stl" && !(engine.nativeSetVolumeExtruder(0, 0, tool + 1) && engine.nativeGetVolumeExtruder(0, 0) == tool + 1)) return fail("The slicer couldn't use nozzle ${tool + 1}.")
            engine.progressListener = { percent, stage -> tell(PROGRESS) { putInt("percent", percent); putString("stage", stage) } }
            val r = engine.slice(p.config())
            if (r == null || !r.success) return fail(r?.errorMessage?.ifBlank { null }?.let { if ("printable volume" in it) OVER else if ("collisions" in it) CLOSE else if ("empty initial layer" in it) FLOATS else it } ?: "The slicer gave no reason.")
            val made = File(dir, "output.gcode"); val finished = File(dir, FINISHED)
            val sweep = place.optJSONArray("apart")?.doubles()?.let { (r, rod) -> Sweep(place.getJSONArray("copies").objects().map(Copy::from), r, rod) }
            p.colours = place.optJSONArray("colours").strings().map { Tint.parse(it).takeIf { _ -> it.isNotEmpty() } }
            val inside = p.putBack(made, finished, if (p.labelled) place.getJSONArray("copies").objects().map(Copy::from) else emptyList(), File(dir, PICTURE).takeIf { it.exists() }?.readText(), place.optJSONArray("tower")?.doubles()?.toDoubleArray(), sweep); made.delete()
            if (!inside) { finished.delete(); return fail(OVER) }
            // Another nozzle would be hot for another filament, so this is never taken on trust.
            if (p.nozzleCount > 1 && (p.tools.isEmpty() || !tools.containsAll(p.tools))) { finished.delete(); return fail("The slicer made a file for nozzle ${p.tools.sorted().joinToString { "${it + 1}" }.ifEmpty { "?" }} instead of nozzle ${tools.sorted().joinToString { "${it + 1}" }}, so it was thrown away.") }
            if (p.clash) { finished.delete(); return fail(if (sweep != null) CLOSE else Tower.TOUCH) }
            tell(DONE) {
                val (longer, more) = p.more; val metres = r.estimatedFilamentMm / 1000.0; putDouble("seconds", r.estimatedTimeSeconds + longer); putDouble("grams", r.estimatedFilamentGrams * if (metres > 0) 1 + more / metres else 1.0); putDouble("metres", metres + more)
                putInt("layers", r.totalLayers); putIntArray("tools", (if (p.nozzleCount > 1) p.tools else tools).toIntArray()); putDoubleArray("each", p.grams.toDoubleArray()); putDouble("block", p.block); putDouble("took", (System.nanoTime() - began) / 1e9)
            }
        }.onFailure { fail("The slicer stopped: ${it.message ?: it.javaClass.simpleName}") }
    }

    companion object {
        private const val FLOATS = "Almost nothing of this model touches the bed, so the first layer would be empty. Lay it on a flat face, turn it, or turn supports on."
        private const val CLOSE = "The print head would come too close to a model that is already finished. Print these layer by layer, or take one off."
        private const val OVER = "Something would be printed over the edge of the bed, probably the brim, skirt or supports around the model. Move the model further in, or make it smaller."
        const val PICTURE = "picture.txt"
        const val SLICE = 1; const val PROGRESS = 2; const val DONE = 3; const val FAILED = 4; const val FINISHED = "finished.gcode"
    }
}
