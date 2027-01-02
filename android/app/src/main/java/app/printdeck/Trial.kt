package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The calibration prints that OrcaSlicer has, made here: the shape comes from [Tryout.model], and where something changes on the way up, [Steps] puts that in the finished file.
 * The ideas are OrcaSlicer's; the shapes and the code are not.
 */
enum class Trial(val label: String, val about: String, val filament: Boolean, val look: String) {
    Heat("Temperature tower", "Which temperature looks best", true, "Look for clean edges and no strings. Then try to snap it."),
    Flow("Flow rate", "Too much or too little plastic", true, "Look at the tops and feel them. The best one is smooth, without gaps between the lines and without ridges."),
    Advance("Pressure advance", "Cleaner corners", true, "Look at the corners, not at the side with the numbers. They should be sharp, without bulging and without gaps just before or after them."),
    Retract("Retraction", "Less stringing", true, "Pick the lowest number from which there are no strings between the two posts."),
    Fastest("Fastest flow", "How fast this filament can go", true, "Pick the highest number where the wall is still even and shiny, without gaps or rough lines."),
    Fit("Tolerance", "How well parts fit together", false, "Try the loose piece in each hole. Pick the smallest one it goes into without force."),
    Rings("Speed rings (VFA)", "Which speeds leave ripples", false, "Turn it in the light. Pick the speed with the fewest fine upright lines."),
    Ringing("Ringing", "Input shaping", false, "Look just after the corners. Pick the part with the fewest echoes of the corner on the wall."),
    Corners("Cornering", "How hard it takes corners", false, "Pick the highest number where the corners are still sharp and the walls beside them show no echoes.");

    /** What is asked of the printer beforehand, as it is changed for the print and set back after it. */
    val reads get() = this == Ringing || this == Corners
    /** Whether its parts carry numbers that only count them. */
    val numbered get() = this != Heat && this != Flow
    /** What to do with the best one where it belongs to the printer, which the app never changes by itself. */
    fun advice(v: Double): String = when (this) {
        Fit -> "Leave ${words(v)} of room on every side between parts that have to fit together. If even the widest hole is too tight, the print may be a little too fat: try the flow rate print first."
        Rings -> "Walls look best on your printer at about ${words(v)}. In Orca that is \"Outer wall\" under Speed in the process. Import the printer again after you change it."
        Ringing -> "In printer.cfg, under [input_shaper], set shaper_freq_x and shaper_freq_y to ${Inside.trim(v)}. If the front and the side look best at different heights, the left and right sides tell shaper_freq_x, and the front and back tell shaper_freq_y."
        Corners -> "In printer.cfg, under [printer], set square_corner_velocity to ${Inside.trim(v)}."
        else -> "" }
    fun words(v: Double): String = when (this) {
        Heat -> "${v.roundToInt()}°"; Flow -> (if (v > 0) "+" else "") + Inside.trim(v) + "%"; Advance -> String.format(Locale.ROOT, "%.3f", v); Retract, Fit -> "${Inside.trim(v)} mm"
        Fastest -> "${Inside.trim(v)} mm³/s"; Rings, Corners -> "${Inside.trim(v)} mm/s"; Ringing -> "${Inside.trim(v)} Hz" }
    companion object { /** No more parts than can be told apart. */ const val MOST = 11 }
}

/** What a printer goes by now, to set it back after a print that changes it. */
data class Habits(val corner: Double? = null, val advance: Double? = null, val shaper: Map<String, String> = emptyMap()) {
    companion object {
        /** [o] is what Moonraker says about "toolhead", "extruder" and "configfile". */
        fun from(o: JSONObject): Habits {
            fun n(k: String, v: String) = o.optJSONObject(k)?.optDouble(v, Double.NaN)?.takeIf { it.isFinite() && it >= 0 }
            val s = o.optJSONObject("configfile")?.optJSONObject("settings")?.optJSONObject("input_shaper")
            val all = s?.let { c -> listOf("shaper_type", "shaper_freq", "damping_ratio").flatMap { k -> listOf("x", "y").mapNotNull { a -> c.opt("${k}_$a")?.toString()?.ifEmpty { null }?.let { "${k}_$a".uppercase() to it.uppercase() } } }.toMap() }.orEmpty()
            return Habits(n("toolhead", "square_corner_velocity"), n("extruder", "pressure_advance"), all.filterValues { v -> v.all { it.isLetterOrDigit() || it in "._-" } })
        }
    }
}

/** One calibration print: [values] from the bottom up, or from tile to tile. [nozzle] and [layer] are in mm, [high] is how tall each part is and [foot] what is below the first. */
data class Tryout(val trial: Trial, val values: List<Double>, val nozzle: Double, val layer: Double, val habits: Habits? = null) {
    private val steps get() = when (trial) { Trial.Flow, Trial.Fit -> false; else -> true }
    private val line = nozzle * 1.05
    /** Bars of the numbers have to be wide enough to be printed. */
    private val bar = max(0.9, nozzle * 2.1)
    private val digit = bar * 5
    val foot = (1.0 / layer).roundToInt().coerceAtLeast(2) * layer
    val high = (max(if (trial == Trial.Heat) 10.0 else 5.0, digit + if (trial == Trial.Heat) 3.5 else 0.8) / layer).roundToInt() * layer
    val name get() = trial.label + " " + Inside.trim(nozzle) + " mm.trial"

    fun model(): Model { val make = Make(shapes(), emptyList()); return Model(name, Mesh(make.drawn.xyz, make)) }

    private fun shapes(): List<Piece> = when (trial) {
        Trial.Heat -> { val post = max(17.0, wide("000") + 2); val gap = post + 20
            listOf(box(-3.0, -3.0, 0.0, gap + 17, 13.0, foot)) + values.indices.flatMap { i -> val z = foot + i * high; val roof = z + high - 1.2
                listOf(box(0.0, 0.0, z - IN, post, 10.0, z + high), box(gap, 0.0, z - IN, gap + 8, 10.0, z + high), box(0.0, -0.6, roof, gap + 8, 10.6, z + high), // a bridge between the two
                    across(listOf(gap + 7 to roof - 6, gap + 14 to z + high, gap + 7 to z + high), 1.0, 9.0)) + text("${values[i].roundToInt()}", 1.0, 0.0, z + 0.9) } } // and a slope
        Trial.Retract -> listOf(box(-3.0, -3.0, 0.0, post + 53, 13.0, foot), box(0.0, 0.0, 0.0, post, 10.0, top), box(post + 40, 0.0, 0.0, post + 50, 10.0, top)) + numbers(1.0)
        Trial.Rings -> { val r = 32.0; listOf(prism((0..5).map { i -> (i * PI / 3).let { r + r * cos(it) to r + r * sin(it) } }, 0.0, top)) + numbers(r / 2 + 2, r - r * sin(PI / 3)) }
        Trial.Fastest -> listOf(box(0.0, 0.0, 0.0, 70.0, 30.0, top)) + numbers(3.0)
        Trial.Advance, Trial.Ringing, Trial.Corners -> listOf(box(0.0, 0.0, 0.0, side, side, top)) + numbers(3.0)
        Trial.Flow -> { val h = 7 * layer; val deep = digit + 2; tiles().zip(values).flatMap { (t, v) -> val (x, y, far, back) = t
            listOf(box(x, y + deep - IN, 0.0, far, back, h), box(x, y, 0.0, far, y + deep, h - 3 * layer)) + flat(Inside.trim(v), x + 1, y + 1, h - 3 * layer, 2 * layer) } }
        Trial.Fit -> { val each = 17.0; val deep = 18.0; val h = 8.0
            listOf(box(0.0, 0.0, 0.0, each * values.size, deep, h)) + values.flatMapIndexed { i, v -> val x = each * (i + 0.5); listOf(prism(hex(x, deep / 2, PIN + 2 * v), -1.0, h + 1, Role.Cut)) + text("${i + 1}", x - wide("0") / 2, 0.0, (h - digit) / 2) } + prism(hex(PIN, deep + 14, PIN), 0.0, 20.0) }
    }
    /** Each tile of the flow print: left, front, right, back. */
    private fun tiles() = values.indices.map { i -> val across = max(25.0, wide("-00") + 2); val deep = digit + 22; val x = i % 3 * (across + 6); val y = (2 - i / 3) * (deep + 5); listOf(x, y, x + across, y + deep) }
    private val post get() = max(10.0, wide("00") + 2); private val side get() = max(40.0, wide("00") + 10)
    private val top get() = foot + values.size * high
    private fun numbers(x: Double, y: Double = 0.0) = values.indices.flatMap { i -> text("${i + 1}", x, y, foot + i * high + 0.4) }

    /** The settings that go with it, in place of the process's own where they would spoil the test. */
    fun into(p: JSONObject): JSONObject {
        val o = JSONObject(p.toString()); val count = o.optJSONArray("nozzle_diameter")?.length() ?: 1; fun set(vararg all: Pair<String, String>) = all.forEach { (k, v) -> o.put(k, v) }
        fun each(vararg all: Pair<String, String>) = all.forEach { (k, v) -> o.put(k, JSONArray(List(count) { v })) }
        set("layer_height" to Inside.trim(layer), "initial_layer_print_height" to Inside.trim(max(layer, min(0.25, nozzle * 0.5)).let { if (it in layer..layer * 1.5) layer else it }), "enable_support" to "0", "spiral_mode" to "0", "fuzzy_skin" to "none", "ironing_type" to "no ironing", "use_relative_e_distances" to "1",
            "raft_layers" to "0", "print_sequence" to "by layer", "adaptive_layer_height" to "0", "seam_position" to "aligned")
        if (trial != Trial.Flow && trial != Trial.Fit) set("brim_type" to "outer_only", "brim_width" to "5")
        // Nothing may slow it down on its own where the speed is what counts.
        fun steady() { each("slow_down_for_layer_cooling" to "0", "slow_down_layer_time" to "0"); set("enable_overhang_speed" to "0", "slowdown_for_curled_perimeters" to "0", "small_perimeter_speed" to "100%") }
        fun hollow(walls: Int) = set("wall_loops" to "$walls", "top_shell_layers" to "0", "top_shell_thickness" to "0", "sparse_infill_density" to "0%", "bottom_shell_layers" to "3", "bottom_shell_thickness" to "0", "detect_thin_wall" to "0", "only_one_wall_first_layer" to "0", "ensure_vertical_shell_thickness" to "none")
        when (trial) {
            Trial.Heat -> { val t = values[0].roundToInt().toString(); each("nozzle_temperature" to t, "nozzle_temperature_initial_layer" to t) }
            Trial.Flow -> { set("sparse_infill_density" to "35%", "top_shell_layers" to "4", "top_shell_thickness" to "0", "bottom_shell_layers" to "2", "bottom_shell_thickness" to "0", "top_surface_pattern" to "monotonic")
                o.put(Steps.KEY, JSONObject().put("kind", trial.name).put("values", JSONArray(values)).put("tiles", JSONArray(tiles().flatten()))) }
            Trial.Advance -> { hollow(2); steady(); each("enable_pressure_advance" to "1", "pressure_advance" to said(values[0]), "adaptive_pressure_advance" to "0") }
            Trial.Retract -> { each("retraction_length" to BASE, "filament_retraction_length" to BASE, "wipe" to "0", "filament_wipe" to "0", "retract_before_wipe" to "0%", "filament_retract_before_wipe" to "0%"); set("reduce_infill_retraction" to "0", "reduce_crossing_wall" to "0") }
            Trial.Fastest -> { hollow(1); steady(); set("outer_wall_line_width" to Inside.trim(nozzle * 1.5)); each("filament_max_volumetric_speed" to "100") }
            Trial.Rings -> { hollow(1); steady(); each("filament_max_volumetric_speed" to "100") }
            Trial.Ringing, Trial.Corners -> { hollow(2); steady(); set("default_jerk" to "0", "outer_wall_jerk" to "0", "inner_wall_jerk" to "0") }
            Trial.Fit -> Unit
        }
        if (steps) { val from = values.indices.map { foot + it * high }
            val say = when (trial) { Trial.Heat -> "M104 S"; Trial.Advance -> "SET_PRESSURE_ADVANCE ADVANCE="; Trial.Corners -> "SET_VELOCITY_LIMIT SQUARE_CORNER_VELOCITY="; Trial.Ringing -> "SET_INPUT_SHAPER"; else -> "" }
            val last = when (trial) { Trial.Advance -> (habits?.advance ?: now(p, "pressure_advance").takeIf { now(p, "enable_pressure_advance") == 1.0 })?.let { "SET_PRESSURE_ADVANCE ADVANCE=" + said(it) }; Trial.Corners -> "SET_VELOCITY_LIMIT SQUARE_CORNER_VELOCITY=" + said(habits!!.corner!!)
                Trial.Ringing -> "SET_INPUT_SHAPER " + habits!!.shaper.entries.joinToString(" ") { (k, v) -> "$k=$v" }; else -> null }
            o.put(Steps.KEY, JSONObject().put("kind", trial.name).put("say", say).put("from", JSONArray(from)).put("values", JSONArray(values)).put("last", last ?: "")) }
        return o
    }

    /** What to keep for the filament when [v] was the best, or nothing for what belongs to the printer. [p] is the profile it was printed with. */
    fun found(v: Double, p: JSONObject): Map<String, String> = when (trial) {
        Trial.Heat -> { val first = now(p, "nozzle_temperature_initial_layer") ?: v; val other = now(p, "nozzle_temperature") ?: v; mapOf("nozzle_temperature" to "${v.roundToInt()}", "nozzle_temperature_initial_layer" to "${(v + (first - other).coerceIn(0.0, 15.0)).roundToInt()}") }
        Trial.Flow -> mapOf("filament_flow_ratio" to ((now(p, "filament_flow_ratio") ?: 1.0) * (1 + v / 100)).let { String.format(Locale.ROOT, "%.3f", it) })
        Trial.Advance -> mapOf("enable_pressure_advance" to "1", "pressure_advance" to said(v)); Trial.Retract -> mapOf("filament_retraction_length" to Inside.trim(v))
        Trial.Fastest -> mapOf("filament_max_volumetric_speed" to Inside.trim(safe(v))); else -> emptyMap() }
    /** What it says for the filament now, and what it would say with [v]. */
    fun change(v: Double, p: JSONObject): Triple<String, String?, String>? { val new = found(v, p)
        fun of(what: String, key: String, words: (Double) -> String) = Triple(what, now(p, key)?.let(words), words(new.getValue(key).toDouble()))
        return when (trial) { Trial.Heat -> of("Temperature", "nozzle_temperature", trial::words); Trial.Flow -> of("Flow", "filament_flow_ratio") { said(it) }; Trial.Advance -> of("Pressure advance", "pressure_advance", trial::words).let { if (now(p, "enable_pressure_advance") == 1.0) it else it.copy(second = null) }
            Trial.Retract -> of("Retraction", "filament_retraction_length", trial::words); Trial.Fastest -> of("Fastest flow", "filament_max_volumetric_speed", trial::words); else -> null } }
    /** Where part [n] is, as [Mod.stands] says it, in a model this [size]. */
    fun part(n: Int, size: List<Double>): DoubleArray { val (x, y, z) = when (trial) {
            Trial.Flow -> tiles()[n].let { (a, b, c, d) -> Triple(a to c, b to d, 0.0 to 7 * layer) }; Trial.Fit -> Triple(17.0 * n to 17.0 * (n + 1), 0.0 to 18.6, 0.0 to 8.0)
            else -> (foot + n * high).let { Triple(0.0 to size[0], 0.0 to size[1], it to it + high) } }; val o = 0.4
        return doubleArrayOf(x.second - x.first + o, 0.0, 0.0, 0.0, y.second - y.first + o, 0.0, 0.0, 0.0, z.second - z.first, (x.first + x.second) / 2, (y.first + y.second) / 2, (z.first + z.second) / 2) }
    fun toJson(): JSONObject = JSONObject().put("trial", trial.name).put("values", JSONArray(values)).put("nozzle", nozzle).put("layer", layer)

    private fun hex(x: Double, y: Double, flats: Double) = (0..5).map { i -> val a = PI / 6 + i * PI / 3; val r = flats / 2 / cos(PI / 6); x + r * cos(a) to y + r * sin(a) }
    private fun wide(s: String) = s.length * (bar * 3 + bar * 0.9) - bar * 0.9
    /** Numbers standing out of a wall that faces the front. */
    private fun text(s: String, x: Double, y: Double, z: Double) = bars(s).map { (a, b, c, d) -> box(x + a, y - 0.6, z + b, x + c, y + 0.4, z + d) }
    /** Numbers lying on a top. */
    private fun flat(s: String, x: Double, y: Double, z: Double, h: Double) = bars(s).map { (a, b, c, d) -> box(x + a, y + b, z - IN, x + c, y + d, z + h) }
    /** The bars of each number, as on a pocket calculator: left, bottom, right, top. */
    private fun bars(s: String): List<List<Double>> = s.flatMapIndexed { i, c -> val x = i * bar * 3.9; val w = bar * 3; val h = digit; val m = (h - bar) / 2
        val on = mapOf('0' to "abcdef", '1' to "bc", '2' to "abged", '3' to "abgcd", '4' to "fgbc", '5' to "afgcd", '6' to "afgedc", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg", '-' to "g")[c].orEmpty()
        on.map { k -> when (k) { 'a' -> listOf(x, h - bar, x + w, h); 'd' -> listOf(x, 0.0, x + w, bar); 'g' -> listOf(x, m, x + w, m + bar); 'b' -> listOf(x + w - bar, m, x + w, h); 'c' -> listOf(x + w - bar, 0.0, x + w, m + bar); 'f' -> listOf(x, m, x + bar, h); else -> listOf(x, 0.0, x + bar, m + bar) } } }

    companion object {
        private const val PIN = 10.0; private const val BASE = "1"; private const val IN = 0.02
        /** A little less than the best seen, as Orca advises too: a real print has colder moments. */
        fun safe(v: Double) = (v * 0.9 * 2).roundToInt() / 2.0
        fun said(v: Double) = String.format(Locale.ROOT, "%.4f", v).trimEnd('0').trimEnd('.')
        fun now(p: JSONObject, k: String): Double? = (p.optJSONArray(k).strings().firstOrNull() ?: p.optString(k)).removeSuffix("%").toDoubleOrNull()
        private fun nice(v: Double) = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0).let { l -> l.find { it >= v - 1e-9 } ?: l.last() }

        /** One for the printer and filament of [p], where [wide] looks further around what it says now. Throws [PresetTrouble] when it can't be made. */
        fun of(trial: Trial, p: JSONObject, wide: Boolean, habits: Habits?): Tryout {
            val nozzle = now(p, "nozzle_diameter") ?: 0.4; val layer = Inside.layers(p).minByOrNull { abs(it - nozzle / 2) } ?: (nozzle / 2)
            val own = when (trial) { Trial.Retract -> now(p, "filament_retraction_length") ?: now(p, "retraction_length"); Trial.Heat -> now(p, "nozzle_temperature"); Trial.Advance -> now(p, "pressure_advance").takeIf { now(p, "enable_pressure_advance") == 1.0 }; Trial.Fastest -> now(p, "filament_max_volumetric_speed"); else -> null }
            fun row(from: Double, step: Double, n: Int) = List(n) { ((from + it * step) * 10000).roundToInt() / 10000.0 }
            val values = when (trial) {
                Trial.Heat -> { val t = own ?: 220.0; val least = (now(p, "nozzle_temperature_range_low") ?: (t - 30)).coerceIn(150.0, t); val most = (now(p, "nozzle_temperature_range_high") ?: (t + 20)).coerceIn(t, 320.0)
                    val step = if (wide) 10.0 else 5.0; val hot = min((t + 4 * step) / 5, most / 5).toInt() * 5.0; row(hot, -step, 8).filter { it >= least - 0.1 }.ifEmpty { listOf(t) } }
                Trial.Flow -> row(if (wide) -20.0 else -8.0, if (wide) 5.0 else 2.0, 9)
                Trial.Advance -> { val step = (if (wide) 0.01 else 0.005) * if (nozzle < 0.3) 2 else 1; row(if (wide) 0.0 else max(0.0, (own ?: 0.03).let { (it / 0.005).roundToInt() * 0.005 } - 5 * step), step, 11) }
                Trial.Retract -> { val step = if (wide) 0.4 else 0.2; row(0.0, step, if (wide) 11 else 9) }
                Trial.Fastest -> { val v = (own ?: 12.0).coerceIn(1.0, 60.0); val step = nice(v / if (wide) 5 else 10); row(max(step, ((v * if (wide) 0.3 else 0.7) / step).roundToInt() * step), step, 11) }
                Trial.Fit -> listOf(0.05, 0.1, 0.15, 0.2, 0.3, 0.4)
                Trial.Rings -> { val flow = now(p, "filament_max_volumetric_speed") ?: 12.0; val most = min(now(p, "machine_max_speed_x") ?: 300.0, flow / (nozzle * 1.05 * layer)).coerceIn(40.0, 400.0); val step = ((most - 20) / 10 / 5).toInt().coerceAtLeast(1) * 5.0; row(20.0, step, 11).filter { it <= most + 0.1 } }
                Trial.Ringing -> { if (habits == null || habits.shaper.none { it.key.startsWith("SHAPER_FREQ") }) throw PresetTrouble(NO_SHAPER); row(if (wide) 15.0 else 25.0, if (wide) 10.0 else 5.0, 11) }
                Trial.Corners -> { if (habits?.corner == null) throw PresetTrouble(NO_WORD); listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0, 12.0, 15.0) }
            }
            val t = Tryout(trial, values, nozzle, layer, habits); if (t.top > (p.optString("printable_height").toDoubleOrNull() ?: 200.0)) throw PresetTrouble("This print would be taller than the printer.")
            return t
        }
        const val NO_WORD = "The printer has to be on and connected for this one. Its own value is read first, so it can be set back after the print."
        const val NO_SHAPER = "The printer has to be on and connected for this one, and have an [input_shaper] section with a frequency in printer.cfg. The app reads it first, so it can be set back after the print."
        fun from(o: JSONObject): Tryout? { val t = Trial.entries.find { it.name == o.optString("trial") } ?: return null; val v = o.optJSONArray("values").doubles(); return if (v.isEmpty() || v.size > 20) null else Tryout(t, v, o.optDouble("nozzle", 0.4), o.optDouble("layer", 0.2)) }

        private fun piece(v: List<Double>, f: List<Int>, role: Role) = Piece(role, 1, FloatArray(v.size) { v[it].toFloat() }, f.toIntArray(), null, Piece.HERE)
        private fun box(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) = prism(listOf(x0 to y0, x1 to y0, x1 to y1, x0 to y1), z0, z1)
        /** [poly] goes around against the clock and has no dents. */
        private fun prism(poly: List<Pair<Double, Double>>, z0: Double, z1: Double, role: Role = Role.Solid) = solid(poly.map { (x, y) -> listOf(x, y, z0) }, poly.map { (x, y) -> listOf(x, y, z1) }, role)
        /** The same, seen from the front: [poly] has places across and up, and it goes from [y0] to [y1]. */
        private fun across(poly: List<Pair<Double, Double>>, y0: Double, y1: Double) = solid(poly.map { (x, z) -> listOf(x, y1, z) }, poly.map { (x, z) -> listOf(x, y0, z) })
        private fun solid(low: List<List<Double>>, top: List<List<Double>>, role: Role = Role.Solid): Piece { val n = low.size; val f = ArrayList<Int>()
            for (i in 1 until n - 1) f += listOf(0, i + 1, i, n, n + i, n + i + 1); for (i in 0 until n) { val j = (i + 1) % n; f += listOf(i, j, n + j, i, n + j, n + i) }; return piece((low + top).flatten(), f, role) }
    }
}

/** A calibration print that was made, until the person says which part came out best. [was] is what the filament said then. */
class Tested(val at: Long, val printer: String, val filament: String, val nozzle: Int?, val tryout: Tryout, val was: JSONObject) {
    fun toJson(): JSONObject = JSONObject().put("at", at).put("printer", printer).put("filament", filament).put("tryout", tryout.toJson()).put("was", was).apply { nozzle?.let { put("nozzle", it) } }
    companion object {
        private val KEYS = listOf("nozzle_temperature", "nozzle_temperature_initial_layer", "filament_flow_ratio", "enable_pressure_advance", "pressure_advance", "filament_retraction_length", "filament_max_volumetric_speed")
        fun of(at: Long, printer: String, filament: String, nozzle: Int?, t: Tryout, p: JSONObject) = Tested(at, printer, filament, nozzle, t.copy(habits = null), JSONObject().apply { KEYS.forEach { k -> (p.optJSONArray(k).strings().firstOrNull() ?: p.optString(k)).takeIf { it.isNotEmpty() && it != "nil" }?.let { put(k, it) } } })
        fun from(o: JSONObject): Tested? = o.optJSONObject("tryout")?.let(Tryout::from)?.let { Tested(o.optLong("at"), o.optString("printer"), o.optString("filament"), if (o.has("nozzle")) o.optInt("nozzle") else null, it, o.optJSONObject("was") ?: JSONObject()) }
    }
}

/** Changes a finished file on the way up, as a [Tryout] asks. The engines can't do that by themselves without their windows. */
class Steps private constructor(private val kind: Trial, private val say: String, private val from: List<Double>, private val values: List<Double>, private val last: String, private val tiles: List<List<Double>>, private val left: Double, private val front: Double) {
    /** How many seconds longer it takes now. */
    var seconds = 0.0; private set
    private val part = Regex("([XYZEF])(-?\\d*\\.?\\d+)")
    private val drops = when (kind) { Trial.Heat -> listOf("M104 ", "M109 "); Trial.Advance -> listOf("SET_PRESSURE_ADVANCE"); Trial.Ringing -> listOf("SET_INPUT_SHAPER"); else -> emptyList() }
    private val corner = Regex(" SQUARE_CORNER_VELOCITY=\\S+")

    fun lines(all: Sequence<String>) = sequence {
        var own = false; var begun = false; var step = -1; var z = 0.0; var high = 0.2; var type = ""; var x = 0.0; var y = 0.0; var asked = 0.0; var told = 0.0; var closed = false; var waiting = false
        for (l in all) {
            if (l.startsWith("; PRINTER'S OWN CODE")) { if (begun && !closed && step >= 0 && last.isNotEmpty()) yield(last); closed = begun; own = true; yield(l); continue }
            if (l.startsWith("; END OF PRINTER'S OWN CODE")) own = false
            if (own || closed) { yield(l); continue }
            if (l.startsWith(";LAYER_CHANGE")) { begun = true; waiting = true }
            if (l.startsWith(";Z:")) z = l.substring(3).toDoubleOrNull() ?: z
            if (l.startsWith(";HEIGHT:")) { high = l.substring(8).toDoubleOrNull() ?: high
                if (waiting) { waiting = false; val now = from.indexOfLast { z - high / 2 >= it - 1e-6 }; if (now > step) { step = now; yield(l); if (say.isNotEmpty()) yield(line(values[now])); continue } } }
            if (l.startsWith(";TYPE:")) type = l.substring(6).trim()
            if (step >= 0 && drops.any(l::startsWith)) continue
            if (step >= 0 && kind == Trial.Corners && "SQUARE_CORNER_VELOCITY=" in l) { val rest = corner.replace(l, ""); if (rest.trim() != "SET_VELOCITY_LIMIT") yield(rest); continue }
            if (l.length < 4 || l[0] != 'G' || l[1] !in '0'..'3' || l[2] != ' ' || kind != Trial.Retract && kind != Trial.Fastest && kind != Trial.Rings && kind != Trial.Flow) { yield(l); continue }
            var a = x; var b = y; var e = 0.0; var f = 0.0; var goes = false
            part.findAll(l.substringBefore(';')).forEach { m -> val v = m.groupValues[2].toDoubleOrNull() ?: return@forEach; when (m.groupValues[1]) { "X" -> { a = v; goes = true }; "Y" -> { b = v; goes = true }; "E" -> e = v; "F" -> f = v } }
            if (kind == Trial.Flow) { val p = (x + a) / 2 - left; val q = (y + b) / 2 - front; x = a; y = b
                val t = if (goes && e > 0) tiles.indexOfFirst { p > it[0] - NEAR && q > it[1] - NEAR && p < it[2] + NEAR && q < it[3] + NEAR } else -1; yield(if (t < 0) l else EXTRUDES.replace(l) { " E" + String.format(Locale.ROOT, "%.5f", e * (1 + values[t] / 100)).trimStart('0') }); continue }
            val long = hypot(a - x, b - y); x = a; y = b
            if (kind == Trial.Retract) { if (step >= 0 && !goes && e != 0.0) yield(EXTRUDES.replace(l) { " E" + num(e * values[step]) }) else yield(l); continue }
            if (f > 0) asked = f
            // The speed that gives this much plastic, or the speed itself.
            val want = if (step >= 0 && goes && e > 0 && long > 1e-6 && type == "Outer wall") (if (kind == Trial.Rings) values[step] else values[step] / (e * AREA / long)) * 60 else asked
            if (want != asked && asked > 0) seconds += long / want * 60 - long / asked * 60
            if (want <= 0 || abs(want - told) < 0.5 && f == 0.0) yield(l) else { val (code, note) = l.indexOf(';').let { if (it < 0) l to "" else l.substring(0, it) to " " + l.substring(it) }; yield(SPEED.replace(code, "").trimEnd() + " F" + num(want) + note) }
            if (want > 0) told = want
        }
    }
    private fun line(v: Double) = if (kind == Trial.Ringing) "$say SHAPER_FREQ_X=${Tryout.said(v)} SHAPER_FREQ_Y=${Tryout.said(v)}" else say + Tryout.said(v)
    private fun num(v: Double) = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }

    companion object {
        const val KEY = "nozzlewise_steps"; private const val AREA = PI * 1.75 * 1.75 / 4; private val SPEED = Regex(" F-?\\d*\\.?\\d+"); private val EXTRUDES = Regex(" E-?\\d*\\.?\\d+")
        private const val NEAR = 2.0
        /** [left] and [front] are where the corner of the model stands in the file as the engine wrote it. */
        fun of(p: JSONObject, left: Double, front: Double): Steps? = p.optJSONObject(KEY)?.let { o -> Trial.entries.find { it.name == o.optString("kind") }?.let { Steps(it, o.optString("say"), o.optJSONArray("from").doubles(), o.optJSONArray("values").doubles(), o.optString("last"), o.optJSONArray("tiles").doubles().chunked(4), left, front) } }
    }
}
