package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A model painted by hand, and where each nozzle has to print it. [hand] paints with the filaments of a U1 whose first nozzle prints the model. [where] gives the nozzle for a place on it, in the model's own coordinates, or null near an edge of the paint. */
class Dyed(val model: Mesh, val hand: (Surface.Hand, Surface) -> Unit, val turn: Turn = Turn(), val percent: Double = 100.0, val supports: ((Surface.Hand, Surface) -> Unit)? = null, val where: (Double, Double, Double) -> Int?) {
    private val stands = Turned.of(model, turn)
    fun prepare(dir: File, base: JSONObject): Cut {
        dir.mkdirs(); val m = Model("Dyed", model); val p = Paints.of(model, null, 0, null, List(4) { Slot("PLA", listOf(0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF)[it]) }, 4); val s = Surface(model); val marks = s.Hand(p.before()).also { hand(it, s) }.marks()
        val d = m.painted(Dye(marks, p.named(null, marks))); val used = d.mesh.make!!.filaments; val to = p.inks.filter { it.number in used }.associate { it.number to it.nozzle!! }; val posts = supports?.let { f -> s.Hand(null).also { f(it, s) }.marks() }
        return Slicer.prepare(dir, d, Turned.of(d.mesh, turn), Pose(turn, percent), Supports(on = posts != null, tree = false).on(listOf(posts)).into(base), "U1", emptyList(), to, 0, marks = listOf(posts))
    }
    fun check(name: String, done: File, copies: List<Copy>) {
        val c = copies.first(); var x = 0.0; var y = 0.0; var z = 0.0; var kind = ""; var tool = 0; val right = HashMap<Int, Int>(); val wrong = HashMap<Pair<Int, Int>, Int>(); val back = turn.back(); val k = percent / 100
        done.forEachLine { l ->
            if (Regex("T\\d").matches(l)) tool = l[1] - '0'; if (l.startsWith(";TYPE:")) kind = l.drop(6); if (!l.startsWith("G1 ")) return@forEachLine
            fun at(a: Char, was: Double) = Regex(" $a(-?[\\d.]+)").find(l)?.let { it.groupValues[1].toDouble() } ?: was
            val px = x; val py = y; x = at('X', x); y = at('Y', y); z = at('Z', z); if (kind != "Outer wall" || !Regex(" [XY][^;]* E\\d*\\.?\\d").containsMatchIn(l)) return@forEachLine
            // The middle of each line, back where it is on the model.
            val u = ((px + x) / 2 - c.left) / k + stands.low[0]; val v = ((py + y) / 2 - c.front) / k + stands.low[1]; val w = z / k + stands.low[2]
            val want = where(back.x(u, v, w), back.y(u, v, w), back.z(u, v, w)) ?: return@forEachLine; if (want == tool) right.merge(want, 1, Int::plus) else wrong.merge(want to tool, 1, Int::plus)
        }
        println("DYED $name right $right wrong $wrong"); for ((t, n) in right) assertTrue("$name T$t", n >= 5); assertTrue(name, right.size >= 2 && wrong.values.sum() <= maxOf(2, right.values.sum() / 50))
    }
    companion object {
        private fun box(a: List<Float>, b: List<Float>) = Mesh(Make(listOf(MarksTest.block(1, a, b)), emptyList()).drawn.xyz)
        private val left = doubleArrayOf(-1.0, 0.0, 0.0); private val back = doubleArrayOf(0.0, 1.0, 0.0); private val up = doubleArrayOf(0.0, 0.0, 1.0)
        /** The right side by bucket with nozzle 4, and a band across the front by brush with nozzle 2. */
        private val paint: (Surface.Hand, Surface) -> Unit = { h, s -> h.fill(s.hit(doubleArrayOf(50.0, 7.0, 6.0), left)!!.first, 30.0, 4)
            for (i in 16..44) { val o = doubleArrayOf(i / 2.0, -20.0, 7.5); val (n, t) = s.hit(o, back)!!; h.dab(n, doubleArrayOf(o[0], -20 + t, 7.5), back, 3.0, 0.3, 2) } }
        private val where: (Double, Double, Double) -> Int? = { x, y, z -> if (x > 29.3) (if (y in 1.0..19.0) 3 else null) else if (y < 0.7) (if (x in 9.0..21.0 && z in 5.5..9.5) 1 else if ((z < 3.5 || z > 11.5) && x in 2.0..28.0) 0 else null) else if (x < 0.7 || y > 19.3 && x < 28) 0 else null }
        val cases = mapOf("plain" to Dyed(box(listOf(0f, 0f, 0f), listOf(30f, 20f, 15f)), paint, where = where), "turned" to Dyed(box(listOf(0f, 0f, 0f), listOf(30f, 20f, 15f)), paint, Turn.about(2, 90), 150.0, where = where), "mirrored" to Dyed(box(listOf(0f, 0f, 0f), listOf(30f, 20f, 15f)), paint, Turn.stretch(-1.0, 1.0, 1.0), where = where),
            "with supports" to Dyed(Mesh(Make(Painted.TEE, emptyList()).drawn.xyz), { h, s -> h.fill(s.hit(doubleArrayOf(50.0, 7.0, 17.0), left)!!.first, 30.0, 3) }, supports = { h, s -> h.fill(s.hit(doubleArrayOf(20.0, 8.0, 5.0), up)!!.first, 30.0, Marks.BLOCKED) }, where = { x, y, _ -> if (y !in 1.0..15.0) null else if (x > 29.3) 2 else if (x < -29.3) 0 else null }))
    }
}

/** Colors painted by hand. */
class DyeTest {
    /** Runs only here, twice, as the ones in MakeTest and MarksTest: DYED is a folder, and the engine leaves an "output.gcode" in each folder in between. */
    @Test fun `the engine prints what is painted by hand`() {
        val dir = File(System.getenv("DYED") ?: return); fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
        val presets = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else File(System.getenv("PRESETS")!!, "U1.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val pla = presets.filamentNames.firstOrNull { it == "Generic PLA" } ?: presets.filamentNames.first { "PLA" in it }
        for ((name, m) in Dyed.cases) {
            val d = File(dir, name.replace(' ', '-')); val made = File(d, "output.gcode"); val again = File(d, "again").takeIf { made.exists() } ?: d; val cut = m.prepare(again, resolver.flatten(presets, presets.processNames[0], List(4) { pla }).json)
            val p = SliceProfile(File(again, "profile.json").readText()); val place = JSONObject(File(again, "place.json").readText())
            if (!made.exists()) {
                File(d, "model.3mf").renameTo(File(d, "m.3mf")); File(d, "engine.json").writeText(p.forEngine()); File(d, "start").writeText(p.config().machineStartGcode); File(d, "end").writeText(p.config().machineEndGcode)
                File(d, "facts").writeText(p.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${p.left} ${p.front}" }); File(d, "pos").writeText(p.place(place.getJSONArray("spots").let { a -> List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } } }).joinToString(" ")); continue
            }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); assertTrue(name, p.putBack(made, done, copies, null, place.optJSONArray("tower")?.doubles()?.toDoubleArray())); assertFalse(name, p.clash); assertEquals(name, cut.with.keys, p.tools); m.check(name, done, copies)
        }
    }
    private val up = doubleArrayOf(0.0, 0.0, 1.0); private val down = doubleArrayOf(0.0, 0.0, -1.0)
    private fun cube() = Make(listOf(MarksTest.block(1, listOf(0f, 0f, 0f), listOf(20f, 20f, 20f))), emptyList()).let { Mesh(it.drawn.xyz) }
    private val spools = listOf(Slot("PLA", 0x111111), Slot("PLA", 0xFF0000), null, Slot("PETG", 0x00FF00))
    /** How much of the model has each filament, in mm². */
    private fun areas(m: Mesh): Map<Int, Double> { val k = m.make!!; val d = k.drawn; val out = HashMap<Int, Double>()
        for (i in d.tone.indices) { val p = DoubleArray(9) { d.xyz.get(9 * i + it).toDouble() }; val a = DoubleArray(3) { p[3 + it] - p[it] }; val b = DoubleArray(3) { p[6 + it] - p[it] }
            val x = a[1] * b[2] - a[2] * b[1]; val y = a[2] * b[0] - a[0] * b[2]; val z = a[0] * b[1] - a[1] * b[0]; out.merge(k.filaments[d.tone[i].toInt()], Math.sqrt(x * x + y * y + z * z) / 2, Double::plus) }
        return out }

    @Test fun `marks of any filament are written and read back`() {
        for (f in 0..Dye.MOST) { val t = Twig.half(1, Twig.leaf(f), Twig.half(2, Twig.leaf((f + 1) % 33), Twig.leaf(3))); val s = t.text(); assertEquals(s, Twig.of(s, Dye.MOST)!!.text()); assertEquals(setOf(f, (f + 1) % 33, 3), Paint.filaments(s)); if (f < 16) assertEquals(s, Paint.mapped(s) { it }) }
        assertNull("supports have no third mark", Twig.of(Twig.leaf(3).text())); assertNull(Twig.of("C", Dye.MOST)); assertNull(Twig.of("FC", Dye.MOST))
    }
    @Test fun `many colors are kept and drawn`() {
        val m = cube(); val s = Surface(m); val h = s.Hand(null)
        h.fill(s.hit(doubleArrayOf(9.0, 8.0, 30.0), down)!!.first, 30.0, 3); h.fill(s.hit(doubleArrayOf(9.0, 8.0, -10.0), up)!!.first, 30.0, 32); h.dab(s.hit(doubleArrayOf(9.0, 8.0, 30.0), down)!!.first, doubleArrayOf(9.0, 8.0, 20.0), down, 4.0, 0.3, 4)
        val a = h.marks(); val b = Marks.of(a.kept, m.triangles, Dye.MOST)!!; assertEquals(a.kept, b.kept); assertTrue(b.has(3) && b.has(4) && b.has(32) && !b.has(2)); assertNull("not for supports", Marks.of(a.kept, m.triangles))
        assertEquals(setOf<Byte>(2, 3, 31), a.drawn(m)!!.tone.toSet())
        // What older versions kept for supports still fits.
        val old = s.Hand(null).also { it.fill(0, 30.0, 1); it.dab(2, doubleArrayOf(20.0, 5.0, 5.0), doubleArrayOf(-1.0, 0.0, 0.0), 3.0, 0.3, 2) }.marks(); assertEquals(old.kept, Marks.of(old.kept, m.triangles)!!.kept)
    }
    @Test fun `a plain model gets colors and goes on from them`() {
        val m = Model("Cube", cube()); val p = Paints.of(m.mesh, null, 0, null, spools, 4)
        assertEquals(listOf(1 to 0, 2 to 1, 3 to 3), p.inks.map { it.number to it.nozzle }); assertEquals(1, p.base); assertEquals("PETG", p.inks[2].words)
        val s = Surface(m.mesh); val h = s.Hand(p.before()); h.fill(s.hit(doubleArrayOf(9.0, 8.0, 30.0), down)!!.first, 30.0, 3); val marks = h.marks(); val names = p.named(null, marks); assertEquals(mapOf(1 to 0x111111, 3 to 0x00FF00), names)
        val n = m.painted(Dye(marks, names)); val a = areas(n.mesh); assertEquals(setOf(1, 3), a.keys); assertEquals(400.0, a.getValue(3), 0.01); assertEquals(2000.0, a.getValue(1), 0.01); assertSame(m.mesh.xyz, n.mesh.xyz); assertTrue(n.like(m)); assertSame(m, n.bare); assertEquals(0x00FF00, n.mesh.make!!.colour(3))
        assertEquals(marks.kept, n.mesh.dyed().kept)
        // Another time, the same spools are the same filaments, and the free one gets the number that is free.
        val again = Paints.of(n.mesh, Colouring(mapOf(1 to 0, 3 to 3)), 0, null, spools, 4); assertEquals(mapOf(1 to 0, 3 to 3, 2 to 1), again.inks.associate { it.number to it.nozzle })
        assertSame("all of it taken off", m, n.painted(Dye(Marks.blank(m.mesh.triangles), names)))
    }
    @Test fun `parts keep their own colors where nothing is painted`() {
        val red = MarksTest.block(2, listOf(0f, 0f, 20f), listOf(20f, 20f, 40f)); val flipped = Piece(Role.Solid, 2, red.xyz.copyOf().also { v -> for (i in v.indices step 3) v[i] = 20 - v[i] }, red.corners, null, doubleArrayOf(-1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 20.0, 0.0, 0.0))
        for (second in listOf(red, flipped)) {
            val make = Make(listOf(MarksTest.block(1, listOf(0f, 0f, 0f), listOf(20f, 20f, 20f)), second), listOf(0x0000FF, 0xFF0000)); val m = Mesh(make.drawn.xyz.let { d -> // with the corners of a mirrored part the other way around, as when a file is read
                Mesh.room(d.capacity()).apply { for (i in 0 until d.capacity() / 9) for (c in 0..2) { val from = if (i >= 12 && second.mirrored && c > 0) 3 - c else c; for (a in 0..2) put(d.get(9 * i + 3 * from + a)) }; rewind() } }, make)
            val p = Paints.of(m, Colouring(mapOf(1 to 3, 2 to 1)), 0, null, spools, 4); assertEquals(mapOf(1 to 3, 2 to 1, 3 to 0), p.inks.associate { it.number to it.nozzle }); assertEquals(1, p.base)
            val s = Surface(m); val h = s.Hand(p.before()); val side = doubleArrayOf(0.0, 1.0, 0.0); for (z in listOf(18.0, 20.5, 22.0)) for (x in 4..9) { val o = doubleArrayOf(x.toDouble(), -5.0, z); val (n, t) = s.hit(o, side)!!; h.dab(n, doubleArrayOf(o[0], -5 + t, z), side, 3.0, 0.2, 3) }
            val marks = h.marks(); val done = m.dyed(Dye(marks, p.named(make, marks))); val a = areas(done); assertEquals(setOf(1, 2, 3), a.keys); assertEquals(4800.0, a.values.sum(), 0.5); assertTrue("$a", a.getValue(3) in 40.0..120.0); assertEquals(0x0000FF, done.make!!.colour(1)); assertEquals(0x111111, done.make.colour(3))
            // In the same places as on the model that was painted: what is drawn while painting and afterwards.
            fun middle(d: Drawn, tone: Int): List<Double> { val l = ArrayList<DoubleArray>(); for (i in d.tone.indices) if (d.tone[i].toInt() == tone) l += DoubleArray(3) { a2 -> (0..2).sumOf { d.xyz.get(9 * i + 3 * it + a2).toDouble() } / 3 }; return (0..2).map { k -> l.maxOf { it[k] } } + (0..2).map { k -> l.minOf { it[k] } } }
            assertEquals(middle(marks.drawn(m, p::tone)!!, p.inks.indexOfFirst { it.number == 3 }).map { Math.round(it * 10) }, middle(done.make.drawn, 2).map { Math.round(it * 10) }); assertEquals(marks.kept, done.dyed().kept)
            // Rubbing out gives back the part's own color.
            assertFalse(p.tone(0, 0) >= 0); assertEquals(p.inks.indexOfFirst { it.number == 2 }, p.tone(12, 0))
        }
    }
    @Test fun `mixes and doubled nozzles`() {
        val x = Mix(listOf(0 to 1, 1 to 1)); val p = Paints.of(cube(), null, 0, x, spools, 4); assertEquals(listOf(x, null, null, null), p.inks.map { it.mix }); assertEquals(listOf(null, 0, 1, 3), p.inks.map { it.nozzle }); assertTrue(p.inks.all { it.offered })
        val make = Make(List(3) { MarksTest.block(it + 1, listOf(0f, 0f, 20f * it), listOf(20f, 20f, 20f * it + 20)) }, listOf(1, 2, 3)); val q = Paints.of(Mesh(make.drawn.xyz, make), Colouring(mapOf(1 to 0, 2 to 1, 3 to 1)), 0, null, emptyList(), 4)
        assertEquals(listOf(true, true, false, true, true), q.inks.map { it.offered }); assertEquals(listOf(0, 1, 1, 2, 3), q.inks.map { it.nozzle })
    }
    @Test fun `a large model is painted in good time`() {
        val m = MarksTest().ball(350); val s = Surface(m); val h = s.Hand(null); h.fill(9, 30.0, 2); repeat(50) { i -> val x = i * 0.5; val (n, t) = s.hit(doubleArrayOf(x, 0.0, 90.0), down)!!; h.dab(n, doubleArrayOf(x, 0.0, 90 - t), down, 4.0, 0.4, 3) }; val marks = h.marks()
        val t0 = System.nanoTime(); val d = m.dyed(Dye(marks, mapOf(1 to 1, 2 to 2, 3 to 3))); val t1 = System.nanoTime(); val p = Paints.of(d, Colouring(mapOf(1 to 0, 2 to 1, 3 to 2)), 0, null, spools, 4); val t2 = System.nanoTime(); val b = p.before(); val t3 = System.nanoTime(); b.drawn(d, p::tone); val t4 = System.nanoTime(); d.make!!.drawn
        println("BIG ${m.triangles} triangles: colored ${(t1 - t0) / 1000000} ms, page ${(t2 - t1) / 1000000}, read ${(t3 - t2) / 1000000}, drawn ${(t4 - t3) / 1000000}, model ${(System.nanoTime() - t4) / 1000000}"); assertEquals(marks.kept, b.kept); assertTrue(t4 - t0 < 20_000_000_000)
    }
    @Test fun `it is kept with the model`() {
        val m = cube(); val s = Surface(m); val marks = s.Hand(null).also { it.fill(0, 30.0, 4) }.marks(); val set = Setup(dye = marks.kept, inks = mapOf(1 to 0xFFFFFF, 4 to 0x123456)); assertFalse(set.plain)
        val back = Setup.from(JSONObject(set.toJson().toString()))!!; assertEquals(set.dye, back.dye); assertEquals(set.inks, back.inks); val d = back.dyed(m.triangles)!!; assertEquals(marks.kept, d.marks.kept); assertNull(back.dyed(m.triangles + 1))
        assertTrue(Setup(dye = Setup.CLEARED).dyed(m.triangles)!!.marks.none); assertNull(Setup().dyed(m.triangles)); assertTrue(Setup().plain)
    }
    @Test fun `a cut keeps the paint`() {
        val m = cube(); val s = Surface(m); val d = m.dyed(Dye(s.Hand(null).also { it.fill(s.hit(doubleArrayOf(9.0, 8.0, 30.0), down)!!.first, 30.0, 20) }.marks(), mapOf(20 to 5))); val (a, b) = Cutter.cut(d, null, Turned.of(d, Turn()), 0, 8.0)
        for ((h, w) in listOf(a to 8.0, b to 12.0)) { assertNotNull(h!!.make); assertEquals(w * 20, areas(h).getValue(20), 0.1); assertEquals(5, h.make!!.colour(20)) }
    }
}
