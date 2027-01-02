package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** A model with shapes over it, and what has to come out of the slicer. [shapes] are for the model as it stands, in mm, and so are the [Line]s. */
class Molded(val model: Mesh, val turn: Turn = Turn(), val percent: Double = 100.0, val supports: Supports = Supports(on = false), val beside: Boolean = false, val shapes: (Molded) -> List<Mod>, val right: (List<Line>) -> String?) {
    class Line(val kind: String, val tool: Int, val x: Double, val y: Double, val z: Double, val long: Double, val speed: Double)
    val stands = Turned.of(model, turn)
    fun shape(f: Form, r: Role, size: List<Double>, middle: List<Double>, e: Extra = Extra()) = Mod(f, r, List(12) { 0.0 }, e).put(DoubleArray(12) { i -> if (i > 8) middle[i - 9] else if (i % 4 == 0) size[i / 3] else 0.0 }, stands, percent)
    fun prepare(dir: File, base: JSONObject): Cut { dir.mkdirs(); val mods = shapes(this)
        if (beside) { val full = supports.on(listOf(null), mods).into(Inside(walls = 2, infill = 15, pattern = "grid").into(base)); val a = Item(Model("Molded", model), null, stands, Pose(turn, percent, 2), null, mods); val b = Item(Model("Plain", model), null, stands, Pose(turn, percent))
            val p = Plate.of(listOf(a, b), SliceProfile(full.toString()).bed); return Slicer.prepare(dir, p.model, p.turned, Pose(), full, "U1", emptyList(), null, 0, p, mods = listOf(mods, emptyList())) }
        return Slicer.prepare(dir, Model("Molded", model), stands, Pose(turn, percent), supports.on(listOf(null), mods).into(Inside(walls = 2, infill = 15, pattern = "grid").into(base)), "U1", emptyList(), null, 0, mods = listOf(mods)) }
    fun check(name: String, done: File, copies: List<Copy>) {
        if (beside) { assertEquals(3, copies.size); val each = copies.map { c -> right(lines(done, c)) }; println("MOLDED $name: ${copies.zip(each).map { (c, e) -> "${c.thing} ${e ?: "changed"}" }}"); assertTrue("$name $each", copies.zip(each).all { (c, e) -> (c.thing == "thing0") == (e == null) }); return }
        val all = lines(done, copies.first(), false); val wrong = right(all); println("MOLDED $name: ${wrong ?: "right"}, ${all.size} pieces of line, tools ${all.map { it.tool }.toSet()}"); assertNull("$name: $wrong", wrong)
    }
    /** The lines as seen from copy [c]; [only] leaves out the other copies. */
    private fun lines(done: File, c: Copy, only: Boolean = true): List<Line> {
        var x = 0.0; var y = 0.0; var z = 0.0; var f = 0.0; var kind = ""; var tool = 0; val all = ArrayList<Line>()
        done.forEachLine { l ->
            if (Regex("T\\d").matches(l)) tool = l[1] - '0'; if (l.startsWith(";TYPE:")) kind = l.drop(6); if (!l.startsWith("G1 ")) return@forEachLine
            fun at(a: Char, was: Double) = Regex(" $a(-?[\\d.]+)").find(l)?.let { it.groupValues[1].toDouble() } ?: was
            val px = x; val py = y; x = at('X', x); y = at('Y', y); z = at('Z', z); f = at('F', f); if (!Regex(" [XY][^;]* E\\d*\\.?\\d").containsMatchIn(l)) return@forEachLine
            val long = hypot(x - px, y - py); val n = (long / 0.5).toInt().coerceAtLeast(1); repeat(n) { i -> val k = (i + 0.5) / n; all += Line(kind, tool, px + (x - px) * k - c.left, py + (y - py) * k - c.front, z, long / n, f / 60) }
        }
        return if (only) all.filter { it.x in -0.5..c.right - c.left + 0.5 && it.y in -0.5..c.back - c.front + 0.5 } else all
    }
    companion object {
        private fun block(x: Float, y: Float, z: Float) = Mesh(Make(listOf(MarksTest.block(1, listOf(0f, 0f, 0f), listOf(x, y, z))), emptyList()).drawn.xyz)
        private fun List<Line>.long(f: (Line) -> Boolean) = filter(f).sumOf { it.long }
        /** Six walls, half the speed and a lot of infill to the right of [x], where the model is [wide]. */
        private fun strong(x: Double, high: ClosedFloatingPointRange<Double>): (List<Line>) -> String? = { all -> val l = all.filter { it.z in high }
            val walls = l.long { it.kind == "Inner wall" && it.x > x + 4 } / l.long { it.kind == "Inner wall" && it.x < x - 4 }; val fill = l.long { it.kind == "Sparse infill" && it.x > x + 4 } / l.long { it.kind == "Sparse infill" && it.x < x - 4 }
            fun speed(f: (Line) -> Boolean) = l.filter { it.kind == "Outer wall" && f(it) }.map { it.speed }.sorted().let { it[it.size / 2] }
            val slow = speed { it.x > x + 4 } / speed { it.x < x - 4 }
            if (walls < 2.5) "walls $walls" else if (fill < 1.5) "infill $fill" else if (slow !in 0.45..0.65 /* the left side can be held back by the filament's flow */) "speed $slow" else null }
        private val more = Extra(infill = 60, walls = 6, speed = 50)
        private val tee get() = Mesh(Make(Painted.TEE, emptyList()).drawn.xyz)
        private fun propped(l: List<Line>, left: Boolean) = l.long { it.kind.startsWith("Support") && it.z > 1 && (if (left) it.x < 20 else it.x > 40) }
        val cases = mapOf(
            "stronger" to Molded(block(50f, 40f, 16f), shapes = { m -> listOf(m.shape(Form.Box, Role.Zone, listOf(40.0, 60.0, 40.0), listOf(45.0, 20.0, 8.0), more)) }, right = strong(25.0, 3.0..13.0)),
            "on a plate" to Molded(block(50f, 40f, 16f), beside = true, shapes = { m -> listOf(m.shape(Form.Box, Role.Zone, listOf(40.0, 60.0, 40.0), listOf(45.0, 20.0, 8.0), more)) }, right = strong(25.0, 3.0..13.0)),
            "turned and larger" to Molded(block(20f, 8f, 25f), Turn.about(1, 90), 200.0, shapes = { m -> listOf(m.shape(Form.Box, Role.Zone, listOf(40.0, 60.0, 90.0), listOf(45.0, 8.0, 8.0), more)) }, right = { l -> val w = l.filter { it.z in 4.0..30.0 && it.kind == "Inner wall" }; val a = w.long { it.x > 30 } / w.long { it.x < 20 }; if (a < 2) "walls $a" else null }),
            "part of the height" to Molded(block(40f, 40f, 20f), shapes = { m -> listOf(m.shape(Form.Box, Role.Zone, listOf(60.0, 60.0, 6.0), listOf(20.0, 20.0, 10.0), Extra(walls = 8))) }, right = { l -> val a = l.long { it.kind == "Inner wall" && it.z in 8.0..12.0 } / 4; val b = l.long { it.kind == "Inner wall" && (it.z in 3.0..5.0) } / 2; if (a < 4 * b) "$a and $b" else null }),
            "a round hole" to Molded(block(40f, 40f, 12f), shapes = { m -> listOf(m.shape(Form.Cylinder, Role.Cut, listOf(16.0, 16.0, 30.0), listOf(20.0, 20.0, 6.0))) }, right = { l -> val r = l.filter { it.kind != "Skirt" && it.kind != "Brim" && it.kind.isNotEmpty() }.minOf { hypot(it.x - 20, it.y - 20) }; if (r !in 7.9..8.5) "nearest to the middle $r" else null }),
            "another nozzle" to Molded(block(40f, 40f, 10f), shapes = { m -> listOf(m.shape(Form.Box, Role.Zone, listOf(20.0, 60.0, 40.0), listOf(35.0, 20.0, 5.0), Extra(nozzle = 2))) }, right = { l -> val w = l.filter { it.kind == "Outer wall" && it.y in -1.0..41.0 && it.x in -1.0..41.0 }; val a = w.filter { it.x > 27 }.map { it.tool }.toSet(); val b = w.filter { it.x < 23 }.map { it.tool }.toSet(); if (a != setOf(2) || b != setOf(0)) "$a and $b" else null }),
            "no supports here" to Molded(tee, supports = Supports(on = true, tree = false), shapes = { m -> listOf(m.shape(Form.Box, Role.Block, listOf(30.0, 40.0, 60.0), listOf(8.0, 8.0, 10.0))) }, right = { l -> val a = propped(l, true); val b = propped(l, false); if (a > 1 || b < 50) "left $a, right $b" else null }),
            "supports only here" to Molded(tee, supports = Supports(on = true, tree = false, only = true), shapes = { m -> listOf(m.shape(Form.Box, Role.Hold, listOf(30.0, 40.0, 60.0), listOf(8.0, 8.0, 10.0))) }, right = { l -> val a = propped(l, true); val b = propped(l, false); if (b > 1 || a < 50) "left $a, right $b" else null }))
    }
}

class ModTest {
    @Test fun `every shape is closed and fills its box`() {
        for (f in Form.entries.filter { it != Form.File }) { val b = f.body!!; val t = b.drawn; var volume = 0.0; val edges = HashMap<Pair<Int, Int>, Int>()
            for (i in 0 until b.corners.size / 3) { val p = DoubleArray(9) { t[9 * i + it].toDouble() }; volume += (p[0] * (p[4] * p[8] - p[5] * p[7]) - p[1] * (p[3] * p[8] - p[5] * p[6]) + p[2] * (p[3] * p[7] - p[4] * p[6])) / 6; for (k in 0..2) edges.merge(b.corners[3 * i + k] to b.corners[3 * i + (k + 1) % 3], 1, Int::plus) }
            assertTrue(f.label, edges.all { (e, n) -> n == 1 && edges[e.second to e.first] == 1 })
            assertEquals(f.label, when (f) { Form.Box -> 1.0; Form.Cylinder -> Math.PI / 4; Form.Ball -> Math.PI / 6; else -> Math.PI / 12 }, volume, 0.01)
            for (a in 0..2) { assertEquals(-0.5f, t.filterIndexed { i, _ -> i % 3 == a }.min(), 0.001f); assertEquals(0.5f, t.filterIndexed { i, _ -> i % 3 == a }.max(), 0.001f) } }
    }
    @Test fun `a shape stays where it is when the model is turned and resized`() {
        val m = Molded.cases.getValue("turned and larger"); val s = doubleArrayOf(40.0, 0.0, 0.0, 0.0, 60.0, 0.0, 0.0, 0.0, 90.0, 45.0, 8.0, 8.0); val mod = Mod(Form.Box, Role.Zone, List(12) { 0.0 }).put(s, m.stands, 200.0)
        assertArrayEquals(s, mod.stands(m.stands, 200.0), 1e-9); assertArrayEquals(doubleArrayOf(40.0, 60.0, 90.0), Mod.size(s), 1e-9)
        val flat = mod.stands(Turned.of(m.model, Turn()), 100.0); assertArrayEquals("half the size again, the other way up", doubleArrayOf(20.0, 30.0, 45.0), Mod.size(flat), 1e-9)
        assertEquals(50.0 - 45, Mod.hit(s, doubleArrayOf(45.0, 8.0, 58.0), doubleArrayOf(0.0, 0.0, -1.0))!!, 1e-9); assertNull(Mod.hit(s, doubleArrayOf(70.0, 8.0, 58.0), doubleArrayOf(0.0, 0.0, -1.0)))
    }
    @Test fun `shapes are kept with the model`() {
        val own = Mod.of(Role.Block, floatArrayOf(0f, 0f, 0f, 10f, 0f, 0f, 0f, 20f, 0f, 0f, 0f, 30f), intArrayOf(0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3), doubleArrayOf(0.0, 1.0, 0.0, -1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 5.0, 6.0, 7.0), emptyMap(), 3)!!
        val all = listOf(Mod(Form.Ball, Role.Zone, List(12) { it * 0.5 }, Extra(60, 5, 2, 50, mapOf("sparse_infill_pattern" to "gyroid"))), own, Mod(Form.Cone, Role.Cut, List(12) { 1.0 }))
        val set = Setup(mods = JSONArray(all.map(Mod::toJson)).toString()); assertFalse(set.plain); val back = Setup.from(JSONObject(set.toJson().toString()))!!; assertEquals(all, Mod.from(JSONArray(back.mods), listOf(own))); assertEquals("without its file", 2, Mod.from(JSONArray(back.mods)).size); assertNull(Setup.from(Setup().toJson())!!.mods)
        assertTrue(Mod(Form.Box, Role.Zone, List(12) { 0.0 }).idle); assertFalse(Mod(Form.Box, Role.Cut, List(12) { 0.0 }).idle)
    }
    @Test fun `speeds go by the preset`() {
        val p = JSONObject("""{"outer_wall_speed":["200","100"],"inner_wall_speed":"300","sparse_infill_speed":"0","gap_infill_speed":"50%"}""")
        assertEquals(mapOf("wall_loops" to "4", "outer_wall_speed" to "100", "inner_wall_speed" to "150"), Extra(walls = 4, speed = 50).settings(p)); assertTrue(Extra(speed = 100).none)
        val said = Extra.of(mapOf("sparse_infill_density" to "40%", "wall_loops" to "3", "outer_wall_speed" to "500", "sparse_infill_pattern" to "honeycomb", "top_shell_layers" to "9", "name" to "Box")); assertEquals(Extra(40, 3, own = mapOf("sparse_infill_pattern" to "honeycomb", "top_shell_layers" to "9")), said)
    }
    @Test fun `shapes in a file are read and written`() {
        val dir = java.nio.file.Files.createTempDirectory("mods").toFile(); val m = Molded.cases.getValue("stronger"); val cube = m.model
        val mods = listOf(m.shape(Form.Box, Role.Zone, listOf(10.0, 20.0, 30.0), listOf(45.0, 20.0, 8.0), Extra(infill = 60, walls = 6)), m.shape(Form.Ball, Role.Block, listOf(8.0, 8.0, 8.0), listOf(0.0, 0.0, 0.0)), m.shape(Form.Box, Role.Hold, listOf(5.0, 5.0, 5.0), listOf(1.0, 2.0, 3.0)), Mod(Form.Box, Role.Zone, List(12) { 0.0 }))
        val pieces = listOf(Piece(Role.Solid, 1, FloatArray(cube.xyz.capacity()) { cube.xyz.get(it) }, IntArray(cube.triangles * 3) { it }, null, Piece.HERE)); val f = File(dir, "a.3mf")
        Make(pieces, emptyList()).write(f, m.stands, 100.0, mapOf(1 to 2), null, mods.mapNotNull { it.piece(JSONObject(), 4) })
        val read = Arrivals.look(f, "a.3mf", dir).first().read(); assertNull("still one color", read.make); assertEquals(cube.triangles, read.triangles); assertEquals(listOf(Role.Zone, Role.Block, Role.Hold), read.mods.map { it.role }); assertEquals(Extra(60, 6), read.mods[0].extra)
        for ((a, b) in mods.zip(read.mods)) { assertEquals(Form.File, b.form); assertArrayEquals(a.stands(m.stands, 100.0), b.stands(Turned.of(read, Turn()), 100.0), 0.001) }
        val (low, high) = Cutter.cut(read, null, Turned.of(read, Turn()), 0, 20.0); assertNotNull(low); assertNotNull(high)
        dir.deleteRecursively()
    }
    @Test fun `their nozzles count`() {
        val z = Mod(Form.Box, Role.Zone, List(12) { 0.0 }, Extra(nozzle = 3)); assertEquals(setOf(3), Mod.nozzles(listOf(z, z.copy(role = Role.Cut, extra = Extra(nozzle = 1))), 4)); assertTrue(Mod.nozzles(listOf(z), 1).isEmpty()); assertNull(z.piece(JSONObject(), 1)!!.tool); assertTrue(abs(z.piece(JSONObject(), 4)!!.tool!! - 3) == 0)
    }

    /** Runs only here, twice, as the ones in MakeTest and DyeTest: MOLDED is a folder, and the engine leaves an "output.gcode" in each folder in between. */
    @Test fun `the engine does what the shapes say`() {
        val dir = File(System.getenv("MOLDED") ?: return); fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
        val presets = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else File(System.getenv("PRESETS")!!, "U1.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val pla = presets.filamentNames.firstOrNull { it == "Generic PLA" } ?: presets.filamentNames.first { "PLA" in it }
        for ((name, m) in Molded.cases) {
            val d = File(dir, name.replace(' ', '-')); val made = File(d, "output.gcode"); val again = File(d, "again").takeIf { made.exists() } ?: d; val cut = m.prepare(again, resolver.flatten(presets, presets.processNames[0], List(4) { pla }).json)
            val p = SliceProfile(File(again, "profile.json").readText()); val place = JSONObject(File(again, "place.json").readText())
            if (!made.exists()) {
                File(d, "model.3mf").renameTo(File(d, "m.3mf")); File(d, "engine.json").writeText(p.forEngine()); File(d, "start").writeText(p.config().machineStartGcode); File(d, "end").writeText(p.config().machineEndGcode)
                File(d, "facts").writeText(p.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${p.left} ${p.front}" }); File(d, "pos").writeText(p.place(place.getJSONArray("spots").let { a -> List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } } }).joinToString(" ")); continue
            }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); assertTrue(name, p.putBack(made, done, copies, null, place.optJSONArray("tower")?.doubles()?.toDoubleArray())); assertFalse(name, p.clash); assertEquals(name, cut.with.keys, p.tools); m.check(name, done, copies)
        }
    }
}
