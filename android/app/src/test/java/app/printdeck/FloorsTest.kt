package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class FloorsTest {
    private fun profile(vararg types: String) = JSONObject().put("nozzle_diameter", JSONArray(types.map { "0.4" })).put("filament_type", JSONArray(types.toList())).put("filament_density", JSONArray(types.map { "1.24" })).put("support_line_width", "0.42").put("support_object_xy_distance", "0.35").put("retraction_length", JSONArray(types.map { "0.8" }))

    /** A line that is printed, as any program would read it from the file. */
    class Line(val z: Double, val tool: Int, val kind: String, val x0: Double, val y0: Double, val x: Double, val y: Double, val e: Double, val floor: Boolean) { val long get() = hypot(x - x0, y - y0) }
    companion object {
        fun read(l: Iterable<String>): List<Line> {
            var x = 0.0; var y = 0.0; var z = 0.0; var tool = 0; var kind = ""; var floor = false; val out = ArrayList<Line>()
            for (s in l) {
                if (s.startsWith(";TYPE:")) { kind = s.substring(6); floor = false } else if (s == Floors.NOTE) floor = true else if (Regex("^T\\d").containsMatchIn(s)) { tool = s.substring(1).takeWhile { it.isDigit() }.toInt(); floor = false }
                if (floor && s.startsWith("G1 F")) floor = false
                if (!Regex("^G[01] ").containsMatchIn(s)) continue
                val v = Regex("([XYZE])(-?[\\d.]+)").findAll(s.substringBefore(';')).associate { it.groupValues[1] to it.groupValues[2].toDouble() }
                v["Z"]?.let { z = it }; val a = v["X"] ?: x; val b = v["Y"] ?: y; if ((v["E"] ?: 0.0) > 0 && (a != x || b != y)) out += Line(z, tool, kind, x, y, a, b, v["E"]!!, floor); x = a; y = b
            }
            return out
        }
        /** The mm² of [top] that have nothing within reach below, where the reach is half a line and a bit. */
        fun bare(top: List<Line>, under: List<Line>): Double {
            val cell = 0.2; fun cells(l: List<Line>, r: Double) = HashSet<Long>().apply { for (b in l) { val n = (b.long / 0.1).toInt() + 1; for (i in 0..n) { val px = b.x0 + (b.x - b.x0) * i / n; val py = b.y0 + (b.y - b.y0) * i / n; val k = (r / cell).toInt() + 1; val cx = Math.floor(px / cell).toInt(); val cy = Math.floor(py / cell).toInt()
                for (dx in -k..k) for (dy in -k..k) if (hypot((cx + dx + 0.5) * cell - px, (cy + dy + 0.5) * cell - py) <= r) add((cx + dx + 5000L) * 100000 + (cy + dy + 5000L)) } } }
            return (cells(top, 0.2) - cells(under, 0.45)).size * cell * cell
        }
    }

    private fun box(kind: String, x: Double, y: Double, w: Double, h: Double) = listOf(";TYPE:$kind", ";WIDTH:0.5", ";HEIGHT:0.2", "G1 X$x Y$y F9000", "G1 F3000", "G1 X${x + w} Y$y E1", "G1 X${x + w} Y${y + h} E1", "G1 X$x Y${y + h} E1", "G1 X$x Y$y E1")
    private fun full(kind: String, x: Double, y: Double, w: Double, h: Double) = listOf(";TYPE:$kind", "G1 X$x Y$y F9000") + (0..(h / 0.5).toInt()).flatMap { i -> listOf("G1 X${if (i % 2 == 0) x + w else x} Y${y + i * 0.5} E1", "G1 Y${y + i * 0.5 + 0.5} E0.01") }
    private fun layer(z: Double, vararg l: List<String>) = listOf(";LAYER_CHANGE", ";Z:$z", ";HEIGHT:0.2", "G1 Z$z F1200") + l.toList().flatten()
    private fun run(p: JSONObject, l: List<String>) = Floors.of(p)!!.let { f -> f to f.lines(l.asSequence()).toList() }

    @Test fun `only where filaments come apart`() {
        assertNull(Floors.of(profile("PLA", "PLA"))); assertNull(Floors.of(profile("PLA"))); assertNotNull(Floors.of(profile("PLA", "PETG")))
        // Both loaded, but only one printed: nothing changes.
        val l = (1..6).flatMap { layer(it / 5.0, box("Prime tower", 10.0, 10.0, 30.0, 20.0)) }; assertEquals(l, run(profile("PLA", "PETG"), l).second)
    }

    @Test fun `a hollow tower is filled under the other filament`() {
        val l = listOf("M83", "T0") + (1..4).flatMap { layer(it / 5.0, box("Prime tower", 10.0, 10.0, 30.0, 20.0)) } + layer(1.0, box("Prime tower", 10.0, 10.0, 30.0, 20.0), listOf("T1"), full("Prime tower", 12.0, 12.0, 26.0, 8.0))
        val (f, out) = run(profile("PLA", "PETG"), l); val all = read(out); val floor = all.filter { it.floor }
        assertEquals(listOf(0.6, 0.8), floor.map { it.z }.distinct().sorted()); assertTrue(floor.all { it.tool == 0 && it.kind == "Prime tower" })
        assertTrue(bare(all.filter { it.tool == 1 }, all.filter { it.z == 0.8 }) < 1); assertTrue(bare(all.filter { it.tool == 1 }, all.filter { it.z == 0.8 && !it.floor }) > 100)
        // Every line reaches something that holds it, and stays inside the tower. As much filament as fits.
        assertTrue(floor.all { minOf(it.x, it.x0) > 10.2 && maxOf(it.x, it.x0) < 39.8 && minOf(it.y, it.y0) > 10.2 && maxOf(it.y, it.y0) < 29.8 })
        for (b in floor.filter { it.z == 0.6 }) assertTrue(minOf(b.x0, b.x) < 10.6 && maxOf(b.x0, b.x) > 39.4)
        for (z in listOf(0.6, 0.8)) for (b in floor.filter { it.z == z }) assertEquals(b.long * 0.2 * (0.42 - 0.2 * (1 - Math.PI / 4)), b.e * Math.PI * 1.75 * 1.75 / 4, 0.01)
        assertEquals(floor.sumOf { it.e }, f.fed, 0.05); assertEquals(f.fed, f.each[0], 1e-9); assertTrue(f.grams(0) > 0 && f.grams(1) == 0.0 && f.seconds > 5)
        // What the slicer wrote is all still there, in order, and goes on from the same places.
        var i = 0; for (s in out) if (i < l.size && s == l[i]) i++; assertEquals(l.size, i)
        val own = all.filter { !it.floor }; val was = read(l); assertEquals(was.size, own.size); was.zip(own).forEach { (a, b) -> assertTrue(hypot(a.x0 - b.x0, a.y0 - b.y0) < 0.002 && a.z == b.z) }
        // Everything pulled back is given again.
        assertEquals(0.0, out.filter { Regex("^G1 E-?[\\d.]+ F").containsMatchIn(it) }.sumOf { it.substring(4).substringBefore(' ').toDouble() }, 1e-9)
    }

    @Test fun `supports get one too, clear of the model`() {
        val dots = (0..5).flatMap { i -> box("Support", 20.0 + i * 5, 18.0, 1.0, 1.0) + box("Support", 20.0 + i * 5, 25.0, 1.0, 1.0) }; val wall = box("Outer wall", 20.0, 27.0, 30.0, 10.0)
        val l = listOf("M83", "T0") + (1..4).flatMap { layer(it / 5.0, dots, wall) } + layer(1.0, wall, dots, listOf("T1"), full("Support interface", 20.0, 18.0, 26.0, 8.0))
        val all = read(run(profile("PLA", "PETG"), l).second); val floor = all.filter { it.floor }; assertEquals(listOf(0.6, 0.8), floor.map { it.z }.distinct().sorted())
        assertTrue(floor.all { it.kind == "Support" }); assertTrue(floor.maxOf { maxOf(it.y, it.y0) } < 27 - 0.7); assertTrue(bare(all.filter { it.tool == 1 }, all.filter { it.z == 0.8 }) < 6)
        // Where the model is right below, nothing goes on it.
        val over = listOf("M83", "T0") + (1..3).flatMap { layer(it / 5.0, dots, full("Top surface", 30.0, 17.0, 6.0, 9.0)) } + layer(0.8, dots) + layer(1.0, dots, listOf("T1"), full("Support interface", 20.0, 18.0, 26.0, 8.0))
        assertTrue(read(run(profile("PLA", "PETG"), over).second).filter { it.floor }.none { (it.x + it.x0) / 2 in 30.2..35.8 && it.long < 5 })
    }

    @Test fun `a solid one stays as it is`() {
        val l = listOf("M83", "T0") + (1..4).flatMap { layer(it / 5.0, full("Support transition", 20.0, 18.0, 26.0, 8.0)) } + layer(1.0, listOf("T1"), full("Support interface", 20.0, 18.0, 26.0, 8.0))
        assertEquals(l, run(profile("PLA", "PETG"), l).second)
    }

    @Test fun `nothing is filled twice`() {
        // Each nozzle has its half of the tower, and they change places twice.
        fun half(low: Boolean, tool: Int) = listOf("T$tool") + full("Prime tower", 11.0, if (low) 11.0 else 21.0, 28.0, 8.0)
        fun wall(tool: Int) = listOf("T$tool") + box("Prime tower", 10.0, 10.0, 30.0, 20.0)
        val l = listOf("M83") + (1..3).flatMap { layer(it / 5.0, wall(0)) } + layer(0.8, wall(0), half(true, 1)) + layer(1.0, wall(1), half(false, 0)) + layer(1.2, wall(0), half(true, 1)) + layer(1.4, wall(1), half(false, 0))
        val all = read(run(profile("PLA", "PETG"), l).second); assertTrue(all.any { it.floor })
        for ((z, on) in all.groupBy { it.z }) { val much = on.filter { it.floor }.sumOf { it.long } * (0.42 - 0.2 * (1 - Math.PI / 4)); val room = 29.5 * 19.5 - on.filter { !it.floor && it.y0 in 10.5..29.5 && it.y in 10.5..29.5 }.sumOf { it.long } * 0.42; assertTrue("$z: $much of $room", much < room + 5) }
    }

    /** FLOORS=<files> puts floors into finished files, and says how much was in the air before and after. The new ones get "+floors" behind their names. */
    @Test fun `real files`() {
        for (n in (System.getenv("FLOORS") ?: return).split(':')) {
            val g = File(n); val p = JSONObject(); val lists = setOf("nozzle_diameter", "filament_type", "filament_is_support", "filament_soluble", "filament_retraction_length", "retraction_length", "filament_flow_ratio", "filament_diameter", "filament_density", "filament_max_volumetric_speed")
            val l = g.readLines(Charsets.ISO_8859_1); for (s in l) Regex("^; ([a-z_]+) = (.*)$").find(s)?.let { val (k, v) = it.destructured; if (k in lists) p.put(k, JSONArray(v.split(';', ','))) else p.put(k, v) }
            val t = System.nanoTime(); val f = Floors.of(p); if (f == null) { println("FLOORS ${g.name}: none needed"); continue }; val out = f.lines(l.asSequence()).toList(); val took = (System.nanoTime() - t) / 1e9; File("$n+floors").writeText(out.joinToString("\n"))
            println("FLOORS ${g.name}: %.2f g %.0f s more, took %.1f s".format(f.each.indices.sumOf { f.grams(it) }, f.seconds, took)); report(out)
        }
    }
    private fun report(l: List<String>) { for (s in summary(read(l))) println("FLOORS   $s") }
    private fun summary(all: List<Line>): List<String> {
        val by = all.groupBy { Math.round(it.z * 1000) }.toSortedMap().values.toList(); val said = ArrayList<String>()
        for ((what, on) in listOf("Prime tower" to listOf("Prime tower"), "Support interface" to listOf("Support", "Support transition", "Support interface", "Outer wall", "Inner wall", "Top surface", "Bottom surface", "Sparse infill", "Internal solid infill"))) for (i in 1 until by.size) for ((tool, top) in by[i].filter { it.kind == what }.groupBy { it.tool }) {
            val under = by[i - 1].filter { it.kind in on }; val before = bare(top, under.filter { !it.floor }); if (before < 3) continue
            val floor = by[i - 1].filter { it.floor && it.kind.startsWith(what.take(5)) }; if (floor.isEmpty() && said.size > 40) continue; said += "$what, nozzle ${tool + 1} at %.2f: %.0f mm2 in the air, now %.0f, with %.1f mm of filament".format(top[0].z, before, bare(top, under), floor.sumOf { it.e })
        }
        return said.take(60)
    }
}
