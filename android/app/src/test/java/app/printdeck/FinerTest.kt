package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** A small print with some settings of its own, for either engine, and what must come of it. [than] is the same print as the presets say. */
class Tuned(val inside: Inside, val holed: Boolean = true, val cut: Boolean = false, val turn: Turn = Turn(), val supports: Supports = Supports(on = false), val arm: Boolean = false, val check: (Print, Print, JSONObject) -> Unit) {
    /** What the file does, read back. [lines] has kind, layer height, speed in mm/s, and from where to where. */
    class Print(f: File) {
        class Line(val kind: String, val z: Double, val speed: Double, val x0: Double, val y0: Double, val x: Double, val y: Double, val climbs: Boolean, val tool: Int = 0, val fan: Double = 0.0)
        val lines = ArrayList<Line>(); val heat = HashSet<String>(); val names = HashSet<String>(); val order = ArrayList<String>()
        init {
            var kind = ""; var x = 0.0; var y = 0.0; var z = 0.0; var f1 = 0.0; val num = Regex("([XYZEF])(-?\\d*\\.?\\d+)"); var on = false; var tool = 0; var fan = 0.0; var begun = false
            f.forEachLine { l ->
                if (Regex("^T\\d").containsMatchIn(l)) tool = l[1].digitToInt(); if (l.startsWith("M106 S")) fan = l.substring(6).substringBefore(' ').toDouble() / 2.55; if (l.startsWith(";LAYER_CHANGE")) begun = true; if (begun && Regex("^(T\\d|M109|MOVE_TO)").containsMatchIn(l)) order += l.substringBefore(';').trim()
                if (l.startsWith(";TYPE:")) { kind = l.substring(6); on = kind != "Custom" } else if (Regex("^(M10[49]|M1[49]0|SET_HEATER|START_PRINT|PRINT_START)").containsMatchIn(l)) heat += l.substringBefore(';').trim() else if (l.startsWith("EXCLUDE_OBJECT_START")) names += l.substringAfter("NAME=")
                if (l.length > 2 && l[0] == 'G' && l[1] in '0'..'3' && l[2] == ' ') { var a = x; var b = y; var c = z; var e = false
                    num.findAll(l.substringBefore(';')).forEach { m -> val v = m.groupValues[2].toDouble(); when (m.groupValues[1]) { "X" -> a = v; "Y" -> b = v; "Z" -> c = v; "F" -> f1 = v; else -> e = v > 0 } }
                    if (on && e && (a != x || b != y)) lines += Line(kind, c, f1 / 60, x, y, a, b, c != z, tool, fan); x = a; y = b; z = c }
            }
        }
        val low = lines.filter { it.kind == "Outer wall" }.minOf { it.z }
        fun kind(k: String) = lines.filter { it.kind == k }
        /** The fastest it goes above the first layer. */
        fun fast(k: String) = kind(k).filter { it.z > low + 0.5 }.maxOfOrNull { it.speed } ?: 0.0
        /** How wide the outer walls are apart, on the outside or in the hole in the middle. */
        fun wide(z: ClosedFloatingPointRange<Double>, hole: Boolean): Double { val l = kind("Outer wall").filter { it.z in z }; val mid = (l.minOf { it.x } + l.maxOf { it.x }) / 2; val x = l.filter { abs(it.x - it.x0) < 0.01 && abs(it.y - it.y0) > 3 }.map { it.x - mid }; return if (hole) x.filter { abs(it) < 9 }.let { it.max() - it.min() } else x.max() - x.min() }
        /** The most points a layer's outer walls have on the outside and in the hole. */
        fun around(): Pair<Int, Int> { val l = kind("Outer wall"); val mx = (l.minOf { it.x } + l.maxOf { it.x }) / 2; return l.groupBy { it.z }.values.map { all -> all.count { abs(it.x - mx) > 10 } to all.count { abs(it.x - mx) < 7 && it.y != all.maxOf { b -> b.y } && it.y > all.minOf { b -> b.y } + 5 && it.y < all.maxOf { b -> b.y } - 5 } }.let { r -> r.maxOf { it.first } to r.maxOf { it.second } } }
        fun starts(): List<Pair<Double, Double>> { val out = ArrayList<Pair<Double, Double>>(); var was: Line? = null; for (l in lines) { if (l.kind == "Outer wall" && (was?.kind != "Outer wall" || was.z != l.z)) out += l.x0 to l.y0; was = l }; return out }
    }
    fun prepare(dir: File, flat: JSONObject): Cut {
        val whole = (if (arm) listOf(block(-20.0, -15.0, 0.0, 20.0, 15.0, 8.0), block(19.0, -15.0, 5.0, 40.0, 15.0, 8.0)) else listOf(block(-20.0, -15.0, 0.0, 20.0, 15.0, 8.0))) + if (holed) listOf(block(-5.0, -5.0, -1.0, 5.0, 5.0, 9.0, Role.Cut)) else emptyList()
        // For these, nozzle 2 has a PETG.
        val petg = mapOf("filament_type" to "PETG", "nozzle_temperature" to "235", "nozzle_temperature_initial_layer" to "235", "nozzle_temperature_range_low" to "220", "nozzle_temperature_range_high" to "250", "fan_min_speed" to "80", "fan_max_speed" to "100", "filament_max_volumetric_speed" to "12") + PresetStore.PLATES.values.flatMap { listOf(it, "${it}_initial_layer") }.associateWith { "100" }
        if (arm) for ((k, x) in petg) { if ("plate" in k && flat.optJSONArray(k)?.optString(0)?.toDoubleOrNull() == null) continue; val was = flat.optJSONArray(k)?.strings() ?: listOf(flat.optString(k)); flat.put(k, JSONArray(List(4) { if (it == 1) x else was.getOrElse(it) { was[0] } })) }
        val make = Make(whole, listOf(1)); val solid = whole.filter { it.role == Role.Solid }; val mesh = Mesh(Mesh.room(solid.sumOf { it.corners.size } * 3).apply { solid.forEach { v -> v.corners.forEach { c -> v.point(c).toList().forEach { put(it.toFloat()) } } }; rewind() }, make.takeIf { holed || arm }); val t = Turned.of(mesh, turn); val p = inside.into(supports.into(flat))
        if (!cut) return Slicer.prepare(dir, Model("Block.stl", mesh), t, Pose(turn = turn), p, "", emptyList(), null, 0)
        val pin = Pinning(mesh, t, 200.0, Slash(0, 40.0), 6.0, 8.0, 0.15, true); val at = pin.best(2); assertEquals(2, at.size); val pins = Pins(at, 6.0, 8.0, 0.15, true); val (a, b) = Cutter.cut(mesh, null, t, 0, 20.0, pins = pins, percent = 200.0); val one = pins.one()
        val items = listOf(a!!, b!!).mapIndexed { i, m -> Item(Model("Block part ${i + 1}.stl", m), null, Turned.of(m, turn), Pose(turn = turn, percent = 200.0)) } + Item(Model("Block pin.stl", one), null, Turned.of(one, Turn()), Pose(copies = 2))
        val plate = Plate.of(items, SliceProfile(p.toString()).bed); return Slicer.prepare(dir, plate.model, plate.turned, Pose(), p, "", emptyList(), null, 0, plate)
    }

    companion object {
        fun block(x: Double, y: Double, z: Double, a: Double, b: Double, c: Double, role: Role = Role.Solid) = MarksTest.block(1, listOf(x, y, z).map { it.toFloat() }, listOf(a, b, c).map { it.toFloat() }).let { Piece(role, 1, it.xyz, it.corners, null, Piece.HERE) }
        private fun with(f: Finer) = Inside(more = f); private fun first(o: JSONObject, k: String) = o.optJSONArray(k)?.optString(0) ?: o.optString(k)
        const val PLAIN = "as it is"
        /** The most mm² of nozzle 2 in one layer that has nothing right below it, in the tower and on the supports. */
        private fun air(p: Print): Pair<Double, Double> { val z = p.lines.map { Math.round(it.z * 1000) }.distinct().sorted(); val by = p.lines.groupBy { Math.round(it.z * 1000) }.mapValues { (_, l) -> l.map { FloorsTest.Line(it.z, it.tool, it.kind, it.x0, it.y0, it.x, it.y, 1.0, false) } }
            fun most(k: String) = z.indices.drop(1).maxOf { i -> val top = by.getValue(z[i]).filter { it.kind == k && it.tool == 1 }; if (top.isEmpty()) 0.0 else FloorsTest.bare(top, by.getValue(z[i - 1])) }
            return most("Prime tower") to most("Support interface") }
        private fun other(help: Boolean, tree: Boolean = false) = Tuned(Inside(), holed = false, supports = Supports(on = true, tree = tree, face = 1, gentle = help), arm = true) { p, _, o ->
            val (tall, held) = air(p); println("OTHER tree $tree: in the air %.1f mm2 in the tower, %.1f on the supports".format(tall, held)); assertTrue("tower $tall", tall < 5); assertTrue("supports $held", held < 25)
            val face = p.kind("Support interface").filter { it.tool == 1 }; val tower = p.kind("Prime tower").filter { it.tool == 1 }; val now = p.heat.joinToString(" "); val own = o.getJSONArray("nozzle_temperature").optInt(0)
            println("OTHER $help face ${face.map { it.z }.distinct()} ${face.maxOf { it.speed }} mm/s fan ${face.maxOf { it.fan }}, tower ${tower.maxOf { it.speed }} mm/s fan ${tower.maxOf { it.fan }}; ${p.order}")
            assertTrue(face.map { it.z }.distinct().size in 1..2) // OrcaSlicer makes the lower one of the supports' own filament
           ; assertTrue("$now", "M109 S${if (help) 245 else 235} T1" in now); assertTrue("${p.order}", p.order.filter { it.startsWith("M109") && it.endsWith("T0") }.let { l -> l.isNotEmpty() && l.all { it == "M109 S$own T0" } })
            assertTrue(now, p.heat.any { it.startsWith("M190") } && p.heat.none { Regex("^M1[49]0 S100").containsMatchIn(it) }) // the bed is for the model
            if (help) { assertTrue("speed", face.maxOf { it.speed } < 31 && tower.maxOf { it.speed } < 35); assertTrue("fan", face.maxOf { it.fan } < 41 && tower.maxOf { it.fan } < 41) } else assertTrue(face.maxOf { it.speed } > 60)
            // OrcaSlicer says the temperature once more after the change, when there is nothing left to wait for.
            val waits = p.order.indices.filter { p.order[it].startsWith("M109") && p.order.getOrNull(it - 1) != p.order[it].takeLast(2) }; assertTrue(waits.size >= 2); assertTrue(waits.isNotEmpty()); for (i in waits) assertEquals(listOf("MOVE_TO_DISCARD_FILAMENT_POSITION", "MOVE_TO_XY_IDLE_POSITION_EXTRUDER", p.order[i].takeLast(2)), listOf(p.order[i - 1], p.order[i + 1], p.order[i + 2]))
        }
        val cases = linkedMapOf(
            PLAIN to Tuned(Inside()) { p, _, _ -> assertTrue(p.fast("Inner wall") > 60); assertEquals(0, p.kind("Ironing").size) },
            "slow" to Tuned(with(Finer(speed = 50))) { p, was, o -> var less = 0 // the filament's own limit may hold the first print back already
                for ((k, key) in listOf("Inner wall" to "inner_wall_speed", "Outer wall" to "outer_wall_speed", "Sparse infill" to "sparse_infill_speed", "Internal solid infill" to "internal_solid_infill_speed", "Top surface" to "top_surface_speed")) { val most = first(o, key).toDouble() / 2; assertTrue("$k ${p.fast(k)} of $most", p.fast(k) <= most + 1); if (was.fast(k) > most + 1) less++ }; assertTrue("$less", less > 2) },
            "heat" to Tuned(with(Finer(nozzles = mapOf(0 to 15), bed = 10))) { p, was, o -> val t = first(o, "nozzle_temperature").toInt() + 15; val b = first(o, PresetStore.PLATES.getValue(o.getString("curr_bed_type"))).toInt() + 10; val now = p.heat.joinToString(" "); val before = was.heat.joinToString(" ")
                for (x in listOf(t, b)) { assertTrue("$x in $now", Regex("[S=]$x(\\D|$)").containsMatchIn(now)); assertFalse("$x in $before", Regex("[S=]$x(\\D|$)").containsMatchIn(before)) } },
            "ironing" to Tuned(with(Finer(iron = "top"))) { p, _, _ -> assertTrue(p.kind("Ironing").size > 50) },
            "fuzzy" to Tuned(with(Finer(fuzzy = "external"))) { p, was, _ -> val (o, i) = p.around(); assertTrue("$o $i", o > 100 && i <= 24); assertEquals(was.kind("Inner wall").size.toDouble(), p.kind("Inner wall").size.toDouble(), was.kind("Inner wall").size * 0.06); for (hole in listOf(false, true)) assertEquals(was.wide(0.0..was.low + 0.01, hole), p.wide(0.0..p.low + 0.01, hole), 0.02)
                val far = p.kind("Outer wall").filter { it.z in 3.0..5.0 }; val w = was.kind("Outer wall").filter { it.z in 3.0..5.0 }; assertEquals(w.maxOf { it.x }, far.maxOf { it.x }, 0.31); assertTrue(far.maxOf { it.x } > w.maxOf { it.x } + 0.05) },
            "rough" to Tuned(with(Finer(fuzzy = "allwalls"))) { p, was, _ -> for (k in listOf("Outer wall", "Inner wall")) assertTrue(k, p.kind(k).size > was.kind(k).size * 5) },
            "rough holes" to Tuned(with(Finer(fuzzy = "all"))) { p, was, _ -> val (o, i) = p.around(); assertTrue("$o $i", o > 100 && i > 30); assertEquals(was.kind("Inner wall").size.toDouble(), p.kind("Inner wall").size.toDouble(), was.kind("Inner wall").size * 0.06) },
            "vase" to Tuned(with(Finer(vase = true)), holed = false) { p, _, _ -> val up = p.lines.filter { it.z > p.low + 2 }; assertTrue(up.size > 50 && up.all { it.kind == "Outer wall" }); assertTrue(up.count { it.climbs } > up.size * 0.9); assertEquals(8.0, p.lines.maxOf { it.z }, 0.3) },
            "holes" to Tuned(with(Finer(holes = 0.2))) { p, was, _ -> assertEquals(0.4, p.wide(3.0..5.0, true) - was.wide(3.0..5.0, true), 0.06); assertEquals(0.0, p.wide(3.0..5.0, false) - was.wide(3.0..5.0, false), 0.03) },
            "foot" to Tuned(with(Finer(foot = 0.3))) { p, was, o -> val by = 0.6 - 2 * (o.optString("elefant_foot_compensation").toDoubleOrNull() ?: 0.0); assertEquals(-by, p.wide(0.0..p.low + 0.01, false) - was.wide(0.0..was.low + 0.01, false), 0.08); assertEquals(0.0, p.wide(3.0..5.0, false) - was.wide(3.0..5.0, false), 0.03) },
            "seam" to Tuned(Inside(seam = "back"), holed = false) { p, _, _ -> val y = p.kind("Outer wall").maxOf { it.y }; val s = p.starts().drop(1); assertTrue("${s.count { y - it.second < 1.5 }} of ${s.size}", s.count { y - it.second < 1.5 } >= s.size * 0.9) },
            "stretched" to Tuned(Inside(), turn = Turn.stretch(-1.5, 1.0, 2.0)) { p, was, _ -> assertEquals(16.0, p.lines.maxOf { it.z }, 0.25); assertEquals(20.0, p.wide(3.0..5.0, false) - was.wide(3.0..5.0, false), 0.1) },
            "other filament" to other(true), "other filament as it is" to other(false), "other filament tree" to other(true, true),
            "halves" to Tuned(Inside(), cut = true) { p, _, _ -> assertEquals(4, p.names.size); assertEquals(16.0, p.lines.maxOf { it.z }, 0.25) },
        )
    }
}

class FinerTest {
    @Test fun `rough walls keep to their place and close`() {
        val p = JSONObject("""{"fuzzy_skin":"external","fuzzy_skin_thickness":"0.3","fuzzy_skin_point_distance":"0.8","initial_layer_print_height":"0.2"}"""); assertNull(Rough.of(JSONObject("""{"fuzzy_skin":"none"}""")))
        fun square(r: Int, kind: String) = listOf("G1 E-0.8 F1800", "G1 X-$r Y-$r F30000", ";TYPE:$kind", "G1 F6000", "G1 E0.8 F1800", "G1 F6000", "G1 X$r Y-$r E${r / 10.0}", "M106 S99", "G1 X$r Y$r E${r / 10.0} F3000", "G1 X-$r Y$r E${r / 10.0}", "G1 X-$r Y-$r E${r / 10.0}")
        fun layer(z: Double) = listOf(";LAYER_CHANGE", ";Z:$z", "G1 Z$z F9000") + square(20, "Outer wall") + square(19, "Inner wall") + square(5, "Outer wall")
        val from = listOf("; PRINTER'S OWN CODE", "G1 X9 Y9 E9", "; END OF PRINTER'S OWN CODE", "M83") + layer(0.2) + layer(0.4) + "END"; if (!Rough.NEEDED) return
        for (kind in listOf("external", "all", "allwalls")) {
            val rough = Rough.of(p.put("fuzzy_skin", kind))!!; val out = rough.lines(from.asSequence()).toList(); val cut = out.lastIndexOf(";LAYER_CHANGE"); assertEquals(from.take(from.lastIndexOf(";LAYER_CHANGE")), out.take(cut)); val rest = out.drop(cut); assertEquals("END", rest.last()); assertEquals(3, rest.count { it == "M106 S99" })
            val num = Regex("([XYE])(-?[\\d.]+)"); var r = 0.0; var fed = 0.0; val worst = HashMap<Double, Double>(); val points = HashMap<Double, Int>(); var last = 0.0 to 0.0
            for (l in rest) if (l.startsWith("G1 X")) { val m = num.findAll(l).associate { it.groupValues[1] to it.groupValues[2].toDouble() }; last = m.getValue("X") to m.getValue("Y"); if ("E" !in m) r = -m.getValue("X") else { fed += m.getValue("E"); points.merge(r, 1, Int::plus); worst.merge(r, abs(maxOf(abs(last.first), abs(last.second)) - r), ::maxOf) } }
            assertTrue(points.getValue(20.0) > 150); assertEquals(kind == "allwalls", points.getValue(19.0) > 100); assertEquals(kind != "external", points.getValue(5.0) > 30); assertTrue("$worst", worst.values.all { it < 1.2 }); assertEquals(-5.0 to -5.0, last)
            assertEquals(4 * 4.4, fed - rough.fed, 0.02); assertTrue(rough.seconds > 0); assertTrue(rest.any { it.endsWith("F3000") })
        }
        // Counted extrusion can't be followed, so then nothing is touched.
        assertEquals(from.map { if (it == "M83") "M82" else it }, Rough.of(p)!!.lines(from.asSequence().map { if (it == "M83") "M82" else it }).toList()); assertEquals("0", JSONObject(p.toString()).also(Rough::ready).getString("enable_arc_fitting"))
    }

    private val flat get() = JSONObject("""{"nozzle_diameter":["0.4","0.4"],"nozzle_temperature":["220","250"],"nozzle_temperature_initial_layer":["225","255"],"nozzle_temperature_range_low":["190","230"],"nozzle_temperature_range_high":["240","270"],"curr_bed_type":"High Temp Plate","hot_plate_temp":["60","75"],"hot_plate_temp_initial_layer":["60","75"],
        "outer_wall_speed":["120","100"],"inner_wall_speed":"200","sparse_infill_speed":"300","support_speed":"80%","initial_layer_speed":"50","travel_speed":"500","bridge_speed":"25","layer_height":"0.2","wall_loops":"3","top_shell_layers":"5","bottom_shell_layers":"3","sparse_infill_density":"15%","enable_support":"1","seam_position":"aligned"}""")

    @Test fun `only what was changed changes`() {
        val was = flat; val a = Inside().into(flat); assertEquals(was.toString(), a.toString())
        val o = Inside(seam = "back", more = Finer(speed = 50, nozzles = mapOf(1 to 60), bed = -10, holes = 0.1)).into(flat)
        assertEquals("""["60","50"]""", o.getJSONArray("outer_wall_speed").toString()); assertEquals("100", o.getString("inner_wall_speed")); assertEquals("80%", o.getString("support_speed")); for (k in listOf("initial_layer_speed", "travel_speed", "bridge_speed")) assertEquals(was.getString(k), o.getString(k))
        assertEquals("""["220","300"]""", o.getJSONArray("nozzle_temperature").toString()); assertEquals("""["225","300"]""", o.getJSONArray("nozzle_temperature_initial_layer").toString()); assertEquals("""["50","65"]""", o.getJSONArray("hot_plate_temp_initial_layer").toString()); assertEquals("back", o.getString("seam_position")); assertEquals("0.1", o.getString("xy_hole_compensation"))
        assertEquals(190..240, Finer.range(flat, 0)); assertEquals(75, Finer.bed(flat, 1)); assertEquals(250, Finer.nozzle(flat, 3)); assertNull(Finer.range(JSONObject(), 0))
        // One temperature for all of them becomes one for each.
        assertEquals("""["210","200"]""", Finer(nozzles = mapOf(0 to 10)).let { f -> JSONObject("""{"nozzle_diameter":["0.4","0.4"],"nozzle_temperature":["200"]}""").also(f::into).getJSONArray("nozzle_temperature").toString() })
        val v = Inside(walls = 4, infill = 30, more = Finer(vase = true)).into(flat); assertEquals(listOf("1", "1", "0", "0%", "0"), listOf("spiral_mode", "wall_loops", "top_shell_layers", "sparse_infill_density", "enable_support").map(v::getString))
    }

    @Test fun `it comes back with the model`() {
        for (i in listOf(Inside(), Inside(seam = "back", walls = 2, more = Finer(120, mapOf(0 to 5, 3 to -10), 5, "top", "external", true, 0.15, 0.2)))) { val s = Setup(inside = i); assertEquals(i, Setup.from(JSONObject(s.toJson().toString()))!!.inside); assertEquals(i == Inside(), s.plain) }
        val t = Turn.stretch(-1.0, 2.0, 1.0); assertTrue(Setup.from(JSONObject(Setup(Pose(turn = t)).toJson().toString()))!!.pose.turn.let { it.mirrored && !it.rigid })
    }

    /** Runs only here, twice, as the one in MakeTest: TUNED is a folder, and the engine leaves an "output.gcode" in each folder in between. */
    @Test fun `the engine does what was chosen`() {
        val dir = File(System.getenv("TUNED") ?: return); val by = System.getenv("TUNED_BY") ?: "U1"; val presets = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else File(System.getenv("PRESETS")!!, "$by.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val pla = System.getenv("TUNED_WITH") ?: presets.filamentNames.firstOrNull { it == "Generic PLA" } ?: presets.filamentNames.first { resolver.flatten(presets, presets.processNames[0], it).json.optJSONArray("filament_type")?.optString(0) == "PLA" }; var plain: Tuned.Print? = null; val bad = ArrayList<String>()
        for ((name, m) in Tuned.cases) { if (System.getenv("TUNED_WITH") != null && name != "as it is") continue; if (m.arm && by != "U1") continue
            val d = File(dir, name.replace(' ', '-')); val made = File(d, "output.gcode"); val flat = resolver.flatten(presets, presets.processNames[0], List(if (by == "U1") 4 else 1) { pla }).json; val again = File(d, "again").takeIf { made.exists() } ?: d; again.mkdirs(); m.prepare(again, JSONObject(flat.toString()))
            val p = SliceProfile(File(again, "profile.json").readText()); val place = JSONObject(File(again, "place.json").readText())
            if (!made.exists()) {
                File(d, "model.3mf").let { if (it.exists()) it.renameTo(File(d, "m.3mf")) else File(d, "model.stl").renameTo(File(d, "m.stl")) }; File(d, "engine.json").writeText(p.forEngine()); File(d, "start").writeText(p.config().machineStartGcode); File(d, "end").writeText(p.config().machineEndGcode)
                File(d, "facts").writeText(p.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${p.left} ${p.front}" }); File(d, "pos").writeText(p.place(place.getJSONArray("spots").let { a -> List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } } }).joinToString(" ")); continue
            }
            val done = File(d, "finished.gcode"); assertTrue(name, p.putBack(made, done, place.getJSONArray("copies").objects().map(Copy::from), null, place.optJSONArray("tower")?.doubles()?.toDoubleArray()))
            val print = Tuned.Print(done); if (plain == null) plain = print; val out = runCatching { m.check(print, plain, flat) }; println("TUNED $name: ${out.exceptionOrNull()?.message ?: "as it should be"}, ${print.lines.groupBy { it.kind }.map { "${it.key} ${it.value.size}" }}")
            if (out.isFailure) bad += name
        }
        assertEquals(emptyList<String>(), bad)
    }
    private fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
}
