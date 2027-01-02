package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** Each calibration print, and what has to come out of the slicer: [check] reads the finished file the way a printer does. */
object Tried {
    val habits = Habits(5.0, 0.03, mapOf("SHAPER_TYPE_X" to "MZV", "SHAPER_FREQ_X" to "48.2", "SHAPER_TYPE_Y" to "EI", "SHAPER_FREQ_Y" to "39"))
    /** The profile for nozzles of SIZE mm, where that is set. */
    fun sized(r: PresetResolver, b: PresetBundle, process: String, filaments: List<String>): JSONObject { val mm = System.getenv("SIZE")?.toDoubleOrNull() ?: return r.flatten(b, process, filaments).json
        val now = r.resize(b, mm, process) { emptyList() }; val o = r.flatten(now, now.start!!, filaments.map { f -> f.takeIf { it in now.filamentNames } ?: now.filamentNames.first { "PLA" in it } }).json; println("TRIED with ${now.start}, ${o.optString("layer_height")} mm layers, ${Tryout.now(o, "filament_max_volumetric_speed")} mm³/s"); return o }
    class Line(val kind: String, val x: Double, val y: Double, val z: Double, val long: Double, val e: Double, val speed: Double, val heat: Int, val said: String)
    fun prepare(dir: File, t: Tryout, base: JSONObject): Cut { dir.mkdirs(); val m = t.model(); return Slicer.prepare(dir, m, Turned.of(m.mesh, Turn()), Pose(), t.into(base), "U1", emptyList(), null, 0) }
    fun check(name: String, t: Tryout, p: JSONObject, done: File, copies: List<Copy>) {
        val c = copies.first(); var x = 0.0; var y = 0.0; var z = 0.0; var f = 0.0; var kind = ""; var heat = 0; var said = ""; val all = ArrayList<Line>(); val backs = ArrayList<Pair<Double, Double>>(); val commands = ArrayList<String>(); var layer = 0.0
        done.forEachLine { l ->
            if (l.startsWith(";TYPE:")) kind = l.drop(6); if (l.startsWith(";Z:")) layer = l.drop(3).toDouble()
            if (l.startsWith("M104 ") || l.startsWith("M109 ")) Regex(" S(\\d+)").find(l)?.let { heat = it.groupValues[1].toInt() }
            if (l.startsWith("SET_") && ("ADVANCE=" in l || "SQUARE" in l || "SHAPER" in l)) { said = l; commands += l }
            if (!l.startsWith("G1 ")) return@forEachLine
            fun at(a: Char) = Regex(" $a(-?[\\d.]+)").find(l.substringBefore(';'))?.let { it.groupValues[1].toDouble() }
            val px = x; val py = y; x = at('X') ?: x; y = at('Y') ?: y; z = at('Z') ?: z; f = at('F') ?: f; val e = at('E') ?: 0.0
            if (at('X') == null && at('Y') == null && e < 0) backs += layer to -e
            if (e > 0 && (at('X') != null || at('Y') != null)) all += Line(kind, (px + x) / 2 - c.left, (py + y) / 2 - c.front, layer, hypot(x - px, y - py), e, f / 60, heat, said)
        }
        fun band(i: Int) = all.filter { it.z > t.foot + i * t.high + 2 * t.layer && it.z < t.foot + (i + 1) * t.high - 1e-6 && it.kind != "Custom" }
        fun walls(i: Int) = band(i).filter { it.kind == "Outer wall" && it.long > 5 }
        val wrong: String? = when (t.trial) {
            Trial.Heat -> t.values.indices.firstNotNullOfOrNull { i -> band(i).map { it.heat }.toSet().takeIf { it != setOf(t.values[i].toInt()) }?.let { "part $i at $it" } }
            Trial.Advance -> t.values.indices.firstNotNullOfOrNull { i -> band(i).map { it.said }.toSet().takeIf { it != setOf("SET_PRESSURE_ADVANCE ADVANCE=" + Tryout.said(t.values[i])) }?.let { "part $i said $it" } } ?: if (commands.last() != "SET_PRESSURE_ADVANCE ADVANCE=0.03") "ends with ${commands.last()}" else null
            Trial.Corners -> t.values.indices.firstNotNullOfOrNull { i -> band(i).map { it.said }.toSet().takeIf { it != setOf("SET_VELOCITY_LIMIT SQUARE_CORNER_VELOCITY=" + Tryout.said(t.values[i])) }?.let { "part $i said $it" } } ?: if (commands.last() != "SET_VELOCITY_LIMIT SQUARE_CORNER_VELOCITY=5") "ends with ${commands.last()}" else null
            Trial.Ringing -> t.values.indices.firstNotNullOfOrNull { i -> val v = Tryout.said(t.values[i]); band(i).map { it.said }.toSet().takeIf { it != setOf("SET_INPUT_SHAPER SHAPER_FREQ_X=$v SHAPER_FREQ_Y=$v") }?.let { "part $i said $it" } } ?: if (commands.last() != "SET_INPUT_SHAPER SHAPER_TYPE_X=MZV SHAPER_FREQ_X=48.2 SHAPER_TYPE_Y=EI SHAPER_FREQ_Y=39") "ends with ${commands.last()}" else null
            Trial.Rings -> t.values.indices.firstNotNullOfOrNull { i -> walls(i).map { it.speed }.let { l -> if (l.isEmpty() || l.any { abs(it - t.values[i]) > 0.05 }) "part $i at ${l.minOrNull()} to ${l.maxOrNull()}" else null } }
            Trial.Fastest -> t.values.indices.firstNotNullOfOrNull { i -> walls(i).map { it.e * 2.405 / it.long * it.speed }.let { l -> if (l.isEmpty() || l.any { abs(it / t.values[i] - 1) > 0.02 }) "part $i gives ${l.minOrNull()} to ${l.maxOrNull()}" else null } }
            Trial.Retract -> t.values.indices.firstNotNullOfOrNull { i -> val b = backs.filter { it.first > t.foot + i * t.high + t.layer && it.first < t.foot + (i + 1) * t.high - 1e-6 }.map { it.second }; if (t.values[i] == 0.0) (if (b.any { it > 1e-6 }) "part 0 pulls back" else null) else if (b.size < t.high / t.layer || abs(b.sorted()[b.size / 2] - t.values[i]) > 0.02 || b.max() > t.values[i] + 0.02) "part $i: ${b.size} times, ${b.minOrNull()} to ${b.maxOrNull()}" else null }
            Trial.Flow -> { val boxes = t.model().mesh.make!!.pieces.filter { it.xyz.filterIndexed { i, _ -> i % 3 == 2 }.max() == (7 * t.layer).toFloat() }.map { q -> q.xyz.filterIndexed { i, _ -> i % 3 == 0 } to q.xyz.filterIndexed { i, _ -> i % 3 == 1 } }
                val per = boxes.map { (a, b) -> all.filter { it.kind == "Top surface" && it.long > 3 && it.x > a.min() && it.x < a.max() && it.y > b.min() && it.y < b.max() }.let { l -> l.sumOf { it.e } / l.sumOf { it.long } } }; val mid = per[t.values.indexOf(0.0)]
                if (boxes.size != 9) "${boxes.size} tiles" else t.values.indices.firstNotNullOfOrNull { i -> if (abs(per[i] / mid - 1 - t.values[i] / 100) > 0.012) "tile $i has ${per[i] / mid}" else null } }
            Trial.Fit -> t.values.indices.firstNotNullOfOrNull { i -> val near = all.filter { it.z in 2.0..7.0 && it.kind.endsWith("all") }.minOf { l -> hypot(l.x - 17 * (i + 0.5), l.y - 9.6) }; val w = 5 + t.values[i]; if (near !in w..w + 0.5) "hole $i is $near wide" else null }
        }
        val got = t.values.indices.count { band(it).isNotEmpty() }; println("TRIED $name: ${wrong ?: "right"}, ${all.size} lines, ${all.sumOf { it.e }.toInt()} mm, $got of ${t.values.size} parts, ${Inside.trim(all.maxOf { it.z })} mm tall, ${t.values.joinToString { t.trial.words(it) }}"); assertNull("$name: $wrong", wrong)
    }
}

class TrialTest {
    private val base = JSONObject("""{"nozzle_diameter":["0.4"],"layer_height":"0.2","nozzle_temperature":["220"],"nozzle_temperature_initial_layer":["225"],"nozzle_temperature_range_low":["190"],"nozzle_temperature_range_high":["240"],"filament_flow_ratio":["0.98"],"filament_max_volumetric_speed":["12"],"enable_pressure_advance":["1"],"pressure_advance":["0.04"],"retraction_length":["0.8"],"machine_max_speed_x":["500"],"printable_height":"250","min_layer_height":["0.08"],"max_layer_height":["0.32"]}""")
    @Test fun `every shape is closed`() { for (t in Trial.entries) for (size in listOf("0.2", "0.4", "0.8")) { val m = Tryout.of(t, JSONObject(base.toString()).put("nozzle_diameter", JSONArray(listOf(size))), false, Tried.habits).model(); for (p in m.mesh.make!!.pieces) {
        val e = HashMap<Pair<Int, Int>, Int>(); for (i in p.corners.indices step 3) for (k in 0..2) e.merge(p.corners[i + k] to p.corners[i + (k + 1) % 3], 1, Int::plus); assertTrue("$t", e.all { (a, n) -> n == 1 && e[a.second to a.first] == 1 })
        var v = 0.0; for (i in p.corners.indices step 3) { val q = (0..2).map { k -> DoubleArray(3) { p.xyz[3 * p.corners[i + k] + it].toDouble() } }; v += q[0][0] * (q[1][1] * q[2][2] - q[1][2] * q[2][1]) - q[0][1] * (q[1][0] * q[2][2] - q[1][2] * q[2][0]) + q[0][2] * (q[1][0] * q[2][1] - q[1][1] * q[2][0]) }; assertTrue("$t is inside out", v > 0) } } }
    @Test fun `the values go around what the filament says now`() {
        fun of(t: Trial, wide: Boolean = false) = Tryout.of(t, base, wide, Tried.habits)
        assertEquals(listOf(240.0, 235.0, 230.0, 225.0, 220.0, 215.0, 210.0, 205.0), of(Trial.Heat).values); assertTrue(220.0 in of(Trial.Heat, true).values && of(Trial.Heat, true).values.last() >= 190); assertTrue(0.04 in of(Trial.Advance).values); assertTrue(12.0 in of(Trial.Fastest).values)
        for (t in Trial.entries) for (w in listOf(true, false)) { val x = of(t, w); assertTrue("$t", x.values.size in 5..Trial.MOST && x.values.toSet().size == x.values.size); assertEquals(x.copy(habits = null), Tryout.from(JSONObject(x.toJson().toString()))) }
        for (t in Trial.entries.filter { it.reads }) assertTrue(runCatching { Tryout.of(t, base, false, null) }.exceptionOrNull() is PresetTrouble)
    }
    @Test fun `what is kept for the filament`() {
        val t = { x: Trial -> Tryout.of(x, base, false, Tried.habits) }; assertEquals(mapOf("nozzle_temperature" to "210", "nozzle_temperature_initial_layer" to "215"), t(Trial.Heat).found(210.0, base)); assertEquals(mapOf("filament_flow_ratio" to "0.931"), t(Trial.Flow).found(-5.0, base))
        assertEquals(mapOf("enable_pressure_advance" to "1", "pressure_advance" to "0.035"), t(Trial.Advance).found(0.035, base)); assertEquals(mapOf("filament_max_volumetric_speed" to "13.5"), t(Trial.Fastest).found(15.0, base)); assertTrue(t(Trial.Rings).found(80.0, base).isEmpty())
    }
    @Test fun `what the printer goes by is read`() {
        val h = Habits.from(JSONObject("""{"toolhead":{"square_corner_velocity":8},"extruder":{"pressure_advance":0.05},"configfile":{"settings":{"input_shaper":{"shaper_type_x":"mzv","shaper_freq_x":52.4,"shaper_type_y":"bad; M112","shaper_freq_y":40}}}}"""))
        assertEquals(Habits(8.0, 0.05, mapOf("SHAPER_TYPE_X" to "MZV", "SHAPER_FREQ_X" to "52.4", "SHAPER_FREQ_Y" to "40")), h); assertEquals(Habits(), Habits.from(JSONObject()))
    }

    /** Runs only here, twice, like the one in ModTest: TRIED is a folder, and the engine leaves an "output.gcode" in each folder in between. */
    @Test fun `the engine does what each print needs`() {
        val dir = File(System.getenv("TRIED") ?: return); fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
        val presets = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else File(System.getenv("PRESETS")!!, "U1.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val pla = presets.filamentNames.firstOrNull { it == "Generic PLA" } ?: presets.filamentNames.first { "PLA" in it }; val flat = Tried.sized(resolver, presets, presets.processNames[0], List(4) { pla })
        for (kind in Trial.entries) { val name = kind.name; val t = Tryout.of(kind, flat, false, Tried.habits)
            val d = File(dir, name); val made = File(d, "output.gcode"); val again = File(d, "again").takeIf { made.exists() } ?: d; Tried.prepare(again, t, flat)
            val p = SliceProfile(File(again, "profile.json").readText()); val place = JSONObject(File(again, "place.json").readText())
            if (!made.exists()) {
                val file = place.getString("model"); File(d, file).renameTo(File(d, "m." + file.substringAfterLast('.'))); File(d, "engine.json").writeText(p.forEngine()); File(d, "start").writeText(p.config().machineStartGcode); File(d, "end").writeText(p.config().machineEndGcode)
                File(d, "facts").writeText(p.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${p.left} ${p.front}" }); File(d, "pos").writeText(p.place(place.getJSONArray("spots").let { a -> List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } } }).joinToString(" ")); continue
            }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); assertTrue(name, p.putBack(made, done, copies, null, null)); assertFalse(name, p.clash); assertEquals(name, setOf(0), p.tools); runCatching { Tried.check(name, t, flat, done, copies) }.onFailure { println("TRIED $name: ${it.message}") }
        }
    }
}
