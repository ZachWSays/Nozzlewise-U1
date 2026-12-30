package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class PlateTest {
    private val bed = Bed(0.0, 0.0, 220.0, 220.0, 200.0)
    private fun asset(name: String) = listOf("main", "own", "u1").map { File("src/$it/assets/slicing/$name") }.first { it.exists() }.readText()
    /** Boxes as x, y, z from and to. */
    private fun boxes(vararg b: List<Double>): Mesh {
        val f = ArrayList<Float>()
        for (v in b) { fun p(i: Int) = listOf(v[if (i and 1 == 0) 0 else 3], v[if (i and 2 == 0) 1 else 4], v[if (i and 4 == 0) 2 else 5])
            for (t in listOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5)) p(t).forEach { f += it.toFloat() } }
        return Mesh(Mesh.room(f.size).apply { f.forEach(::put); rewind() })
    }
    private fun item(name: String, m: Mesh, p: Pose = Pose()) = Item(Model(name, m), null, Turned.of(m, p.turn), p)
    private fun holed(): Mesh { val m = boxes(listOf(0.0, 0.0, 0.0, 30.0, 30.0, 6.0)); val h = boxes(listOf(10.0, 10.0, -1.0, 20.0, 20.0, 7.0)); fun arr(x: Mesh) = FloatArray(x.xyz.capacity()) { x.xyz.get(it) }
        return Mesh(m.xyz, Make(listOf(Piece(Role.Solid, 1, arr(m), IntArray(36) { it }, null, Piece.HERE), Piece(Role.Cut, 1, arr(h), IntArray(36) { it }, null, Piece.HERE)), emptyList())) }
    private val ell = boxes(listOf(0.0, 0.0, 0.0, 80.0, 50.0, 1.0), listOf(70.0, 40.0, 0.0, 80.0, 50.0, 12.0), listOf(50.0, 40.0, 10.0, 75.0, 50.0, 12.0))
    private fun items() = listOf(item("Big L.stl", ell), item("Holed.3mf", holed(), Pose(copies = 2)), item("big l.stl", boxes(listOf(-4.0, 3.0, 5.0, 8.0, 15.0, 25.0)), Pose(Turn.about(0, 90).then(Turn.about(2, 30)), 50.0, 3)))

    @Test fun `nothing overlaps and all of it is on the bed`() {
        val r = java.util.Random(4)
        for (round in 1..200) {
            val sizes = List(1 + r.nextInt(6)) { Triple(5 + r.nextDouble() * 90, 5 + r.nextDouble() * 90, 1 + r.nextInt(4)) }; val spots = Plate.arrange(sizes, bed) ?: continue
            val all = sizes.flatMapIndexed { i, s -> assertEquals(s.third, spots[i].size); spots[i].map { doubleArrayOf(it.x, it.y, it.x + s.first, it.y + s.second) } }
            assertTrue(all.all { it[0] >= 0 && it[1] >= 0 && it[2] <= 220 + 1e-6 && it[3] <= 220 + 1e-6 }); assertEquals(0.0, all.minOf { it[0] }, 1e-9); assertEquals(0.0, all.minOf { it[1] }, 1e-9)
            for (a in all.indices) for (b in 0 until a) { val p = all[a]; val q = all[b]; assertTrue(p[2] + 9.99 <= q[0] || q[2] + 9.99 <= p[0] || p[3] + 9.99 <= q[1] || q[3] + 9.99 <= p[1]) }
        }
        assertNull(Plate.arrange(listOf(Triple(150.0, 150.0, 2)), bed)); assertNull(Plate.arrange(listOf(Triple(10.0, 230.0, 1)), bed))
        try { Plate.of(listOf(item("a", ell, Pose(percent = 200.0)), item("b", ell, Pose(percent = 200.0, copies = 2))), bed); fail() } catch (e: Plate.Companion.Full) { }
    }

    @Test fun `the drawing, the names and the file agree`() {
        val p = Plate.of(items(), bed); val at = Placed.of(p.turned, Pose(x = 5.0, y = -3.0), bed); assertNull(at.trouble); assertEquals("Big L and 2 more", p.title)
        val copies = p.copies(at.spots.single()); assertEquals(6, copies.size); assertEquals(6, copies.map { it.name.uppercase() }.toSet().size)
        assertEquals(36 + 2 * 12 + 3 * 12, p.mesh.triangles); assertEquals(listOf(0, 0, 1, 1, 2, 2), listOf(0, 35, 36, 59, 60, 95).map(p::owner))
        // Every triangle is inside the outline of the copy it belongs to.
        val tris = listOf(36, 12, 12, 12, 12, 12); var n = 0
        copies.forEachIndexed { i, c -> repeat(tris[i] * 3) { val x = p.mesh.xyz.get(3 * n) + at.spots[0].x; val y = p.mesh.xyz.get(3 * n + 1) + at.spots[0].y; assertTrue(x > c.left - 1e-3 && x < c.right + 1e-3 && y > c.front - 1e-3 && y < c.back + 1e-3); n++ } }
        val f = File.createTempFile("plate", ".3mf"); p.write(f, listOf(2, 2, 2)); val text = ZipFile(f).use { z -> z.getInputStream(z.getEntry("Metadata/model_settings.config")).reader().readText() + z.getInputStream(z.getEntry("3D/3dmodel.model")).reader().readText() }; f.delete()
        assertEquals(6, Regex("<item ").findAll(text).count()); assertEquals(setOf("3"), Regex("\"extruder\" value=\"(\\d)\"").findAll(text).map { it.groupValues[1] }.toSet()); assertEquals(1, Regex("negative_part").findAll(text).count())
        assertEquals(copies.first { it.thing == "thing1" }.name, Copy.from(copies.first { it.thing == "thing1" }.toJson()).name); assertEquals("thing1", Copy.from(copies[1].toJson()).thing)
    }

    /** Runs only here, twice, with the engine in between: PLATE is a folder, PRESETS has the exports. */
    @Test fun `the engine prints each model where it belongs`() {
        val dir = File(System.getenv("PLATE") ?: return); val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }
        for (case in listOf("U1-3", "U1-0-support", "Creator-0", "U1-1-moved", "Creator-0-moved")) {
            val (which, tool) = case.split('-'); val b = File(System.getenv("PRESETS")!!, "$which.orca_printer").inputStream().use(PresetBundle::read); val count = if (which == "U1") 4 else 1
            val profile = Supports(on = "support" in case, tree = false).into(resolver.flatten(b, b.processNames.first(), List(count) { b.filamentNames[0] }).json); val d = File(dir, case).apply { mkdirs() }; val made = File(d, "output.gcode"); val again = File(d, "again").apply { mkdirs() }
            val sp0 = SliceProfile(profile.toString()); val hand = listOf(listOf(Spot(-50.0, 40.0)), listOf(Spot(60.0, 60.0), Spot(60.0, -60.0)), listOf(Spot(-60.0, -60.0), Spot(0.0, -60.0), Spot(0.0, 0.0))).map { l -> l.map { if (which == "U1") it else Spot(it.x, it.y * 0.6) } }
            val p = Plate.of(if ("moved" in case) items().mapIndexed { i, x -> x.copy(pose = x.pose.copy(by = hand[i])) } else items(), sp0.bed)
            val to = if (made.exists()) again else d
            val cut = Slicer.prepare(to, p.model, p.turned, Pose(x = 8.0, y = -6.0), profile, which, listOf(1, 2, 3, 4), null, tool.toInt(), p); val sp = SliceProfile(profile.toString()); assertEquals("Big L and 2 more", cut.title)
            val place = JSONObject(File(to, "place.json").readText())
            if ("moved" in case) place.getJSONArray("copies").objects().map(Copy::from).zip(hand.flatten()).forEach { (c, h) -> assertEquals(case, h.x, (c.left + c.right) / 2 - (sp0.bed.left + sp0.bed.right) / 2, 0.01); assertEquals(case, h.y, (c.front + c.back) / 2 - (sp0.bed.front + sp0.bed.back) / 2, 0.01) }
            if (!made.exists()) {
                File(d, "model.3mf").renameTo(File(d, "m.3mf")); File(d, "engine.json").writeText(sp.forEngine()); File(d, "start").writeText(sp.config().machineStartGcode); File(d, "end").writeText(sp.config().machineEndGcode)
                File(d, "facts").writeText(sp.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${sp.left} ${sp.front}" })
                File(d, "pos").writeText(place.getJSONArray("spots").let { a -> sp.place(List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } }) }.joinToString(" ")); continue
            }
            val size = place.getJSONArray("size").doubles(); val read = Regex("size ([\\d.]+) ([\\d.]+) ([\\d.]+)").find(File(d, "log").readText(Charsets.ISO_8859_1))!!.groupValues.drop(1).map { it.toDouble() }
            size.zip(read).forEach { (x, y) -> assertEquals(case, x, y, 0.05) }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); assertTrue(case, sp.putBack(made, done, copies, File(again, "picture.txt").readText())); if (count > 1) assertEquals(case, setOf(tool.toInt()), sp.tools)
            var now: Copy? = null; var x = 0.0; var y = 0.0; var z = 0.0; var kind = ""; val seen = HashMap<String, DoubleArray>(); var bad = 0; var stray = 0; var inHole = 0; val num = Regex("([XYZ])(-?[\\d.]+)")
            done.forEachLine { l ->
                if (l.startsWith("EXCLUDE_OBJECT_START")) now = copies.first { it.name == l.substringAfter("NAME=") } else if (l.startsWith("EXCLUDE_OBJECT_END")) now = null
                if (l.startsWith(";TYPE:")) kind = l.substring(6)
                if (Regex("^G[0-3] ").containsMatchIn(l)) {
                    num.findAll(l.substringBefore(';')).forEach { m -> m.groupValues[2].toDouble().let { v -> when (m.groupValues[1]) { "X" -> x = v; "Y" -> y = v; else -> z = v } } }
                    if (Regex(" [XY].* E\\d*\\.?\\d").containsMatchIn(l) && kind !in listOf("Custom", "Skirt", "Brim", "")) { val c = now
                        if (c == null) stray++ else { val room = if ("upport" in kind) 6.0 else 0.1; if (x < c.left - room || x > c.right + room || y < c.front - room || y > c.back + room) bad++
                            if (c.thing == "thing1" && "upport" !in kind && x > c.left + 10.5 && x < c.left + 19.5 && y > c.front + 10.5 && y < c.front + 19.5) inHole++
                            seen.getOrPut(c.name) { doubleArrayOf(0.0, 0.0) }.let { it[0] = maxOf(it[0], z); it[1] += 1.0 } } }
                }
            }
            println("PLATE $case bad $bad stray $stray inHole $inHole ${seen.map { (k, v) -> "$k to %.2f mm, ${v[1].toInt()} moves".format(v[0]) }}")
            assertEquals(6, seen.size); assertEquals(0, bad + stray + inHole); File(d, "picture.png").delete()
            for (c in copies) assertEquals(c.name, mapOf("thing0" to 12.0, "thing1" to 6.0, "thing2" to 6.0)[c.thing]!!, seen.getValue(c.name)[0], 0.65)
        }
    }

    private val apart = JSONObject("""{"nozzle_diameter":["0.4","0.4"],"extruder_clearance_radius":"72.5","extruder_clearance_height_to_rod":"27.5","extruder_clearance_height_to_lid":"140",
        "change_filament_gcode":"{if print_sequence == \"by object\"}G1 Z{max_layer_z + 2}{endif}","machine_end_gcode":"{if print_sequence == \"by object\"}G1 Z{max_layer_z + 2}{endif}","brim_type":"no_brim","brim_width":"5"}""")
    private fun box(w: Double, h: Double) = boxes(listOf(0.0, 0.0, 0.0, w, w, h))

    @Test fun `one after another needs room, a printer that can, and the tallest last`() {
        val a = Apart.of(apart)!!; assertEquals(74.5, a.gap, 1e-9); assertEquals(85.5, Apart.of(JSONObject(apart.toString()).put("brim_type", "outer_only").put("enable_support", "1"))!!.gap, 1e-9)
        assertNull(Apart.of(JSONObject(apart.toString()).put("machine_end_gcode", "G28"))); assertNull(Apart.of(JSONObject(apart.toString()).put("nozzle_diameter", org.json.JSONArray(listOf("0.4")))))
        val big = Bed(0.0, 0.0, 270.0, 270.0, 270.0)
        fun why(vararg l: Item) = try { Plate.of(l.toList(), big, a); "" } catch (e: Plate.Companion.Full) { e.message!! }
        val side = Plate.of(listOf(item("a", box(20.0, 60.0)), item("b", box(20.0, 10.0)), item("c", box(20.0, 20.0))), big, a)
        assertTrue(side.spots.flatten().map { it.y }.toSet().size < 3) // side by side, as only the last one is tall
        assertEquals(listOf(1, 2, 0), side.order(listOf(0, 0, 0))); assertEquals(listOf(2, 1, 0), side.order(listOf(3, 3, 1))); assertEquals(0, side.order(listOf(1, 0, 1)).last())
        val behind = Plate.of(listOf(item("a", box(20.0, 60.0), Pose(copies = 2)), item("b", box(20.0, 10.0))), big, a).spots.flatten(); assertEquals(3, behind.map { it.y }.toSet().size)
        assertTrue("can't stand side by side" in why(item("a", box(60.0, 60.0), Pose(copies = 3)), item("b", box(20.0, 10.0)))); assertTrue("Print them layer by layer" in why(item("a", box(20.0, 9.0), Pose(copies = 9)), item("b", box(20.0, 9.0))))
        assertTrue("only the last one" in why(item("a", box(20.0, 150.0)), item("b", box(20.0, 150.0))))
        // What each model is printed with, and in what order, is in the file.
        val f = File.createTempFile("plate", ".3mf"); side.write(f, listOf(3, 0, 2)); val text = ZipFile(f).use { z -> z.getInputStream(z.getEntry("Metadata/model_settings.config")).reader().readText() }; f.delete()
        assertEquals(listOf("thing1", "thing2", "thing0"), Regex("value=\"(thing\\d)\"").findAll(text).map { it.groupValues[1] }.toList()); assertEquals(listOf("1", "3", "4"), Regex("\"extruder\" value=\"(\\d)\"").findAll(text).map { it.groupValues[1] }.toList().distinct())
        assertEquals(listOf(1, 2, 3), side.mesh.make!!.filaments); assertEquals(side.mesh.triangles, side.mesh.make!!.drawn.tone.size)
    }

    @Test fun `a head that would hit a finished model is found`() {
        fun c(n: String, x: Double, y: Double) = Copy(n, listOf(x to y, x + 20 to y, x + 20 to y + 20, x to y + 20))
        fun run(b: Copy, h: Int, vararg l: String) = Sweep(listOf(c("a", 0.0, 0.0), b), 72.5, 27.5).apply { line("G90"); line("G1 X5 Y5 Z.2"); line("G1 X10 Y5 E.5"); line("G1 Z$h"); line("G1 X5 Y5 E.5"); l.forEach(::line) }
        val far = c("b", 100.0, 0.0); val on = arrayOf("G1 X110 Y5", "G1 Z.2", "G1 X115 Y5 E.5")
        run(far, 10, "G1 Z12", "T1", *on).let { assertTrue(it.whole && !it.hit) }
        assertTrue(run(far, 10, *on, "G1 X10 Y5").hit); assertTrue(run(far, 10, "G1 Z9", *on).hit); assertTrue(run(far, 10, "G1 Z5", "T1").hit)
        assertTrue(run(far, 40, "G1 Z42", *on).hit); assertFalse(run(c("b", 0.0, 100.0), 40, "G1 Z42", "G1 X5 Y110", "G1 Z.2", "G1 X9 Y110 E.5").hit) // under the rail, and behind
        assertTrue(run(c("b", 60.0, 0.0), 10, "G1 Z12", "G1 X65 Y5", "G1 Z.2", "G1 X70 Y5 E.5").hit); assertTrue(run(far, 10, "G1 Z12", *on, "G1 Z12", "G1 X5 Y5 E.5").hit)
        assertFalse(run(far, 10).whole)
    }

    /** Runs only here, like the one above. */
    @Test fun `the engine prints them one after another`() {
        val dir = File(System.getenv("PLATE") ?: return); val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }
        val b = File(System.getenv("PRESETS")!!, "U1.orca_printer").inputStream().use(PresetBundle::read)
        val cases = mapOf("apart-3" to listOf(Triple(20.0, 45.0, 2), Triple(30.0, 6.0, 0), Triple(16.0, 9.0, 2)), "apart-tall" to listOf(Triple(20.0, 40.0, 1), Triple(24.0, 35.0, 3)), "apart-layers" to listOf(Triple(20.0, 6.0, 1), Triple(24.0, 6.0, 3)), "apart-support" to listOf(Triple(0.0, 0.0, 0), Triple(20.0, 8.0, 3)), "apart-moved" to listOf(Triple(20.0, 45.0, 2), Triple(30.0, 6.0, 0), Triple(16.0, 9.0, 2)))
        val hand = listOf(Spot(-80.0, 60.0), Spot(70.0, -50.0), Spot(80.0, 80.0))
        for ((case, l) in cases) {
            val layers = case == "apart-layers"; val profile = Supports(on = "support" in case, tree = false).into(resolver.flatten(b, b.processNames.first(), List(4) { b.filamentNames[0] }).json); val d = File(dir, case).apply { mkdirs() }; val made = File(d, "output.gcode")
            val a = Apart.of(profile)!!; val p = Plate.of(l.mapIndexed { i, (w, h, _) -> item("Part $i.stl", if (w == 0.0) ell else box(w, h), if (case == "apart-moved") Pose(by = listOf(hand[i])) else Pose()) }, SliceProfile(profile.toString()).bed, if (layers) null else a); val to = if (made.exists()) File(d, "again").apply { mkdirs() } else d
            val cut = Slicer.prepare(to, p.model, p.turned, Pose(x = if (layers) -30.0 else 0.0), profile, "U1", listOf(1, 2, 3, 4), l.withIndex().associate { (i, v) -> i + 1 to v.third }, 0, p); val sp = SliceProfile(profile.toString()); assertEquals(l.map { it.third }.toSet(), cut.with.keys)
            val place = JSONObject(File(to, "place.json").readText()); assertEquals(layers, place.has("tower")); assertEquals(!layers, place.has("apart"))
            if (!made.exists()) {
                File(d, "model.3mf").renameTo(File(d, "m.3mf")); File(d, "engine.json").writeText(sp.forEngine()); File(d, "start").writeText(sp.config().machineStartGcode); File(d, "end").writeText(sp.config().machineEndGcode)
                File(d, "facts").writeText(sp.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${sp.left} ${sp.front}" })
                File(d, "pos").writeText(place.getJSONArray("spots").let { x -> sp.place(List(x.length()) { x.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } }) }.joinToString(" ")); continue
            }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); val sweep = if (layers) null else Sweep(copies, a.radius, a.rod)
            val inside = sp.putBack(made, done, copies, null, place.optJSONArray("tower")?.doubles()?.toDoubleArray(), sweep); val order = ArrayList<String>(); val tools = ArrayList<Int>(); val with = HashMap<String, MutableSet<Int>>()
            done.forEachLine { x -> if (Regex("T\\d").matches(x)) tools += x[1] - '0'; if (x.startsWith("EXCLUDE_OBJECT_START")) x.substringAfter("NAME=").let { n -> if (order.lastOrNull() != n) order += n; with.getOrPut(n) { HashSet() } += tools.last() } }
            println("PLATE $case inside $inside clash ${sp.clash} hit ${sweep?.hit} whole ${sweep?.whole} tools ${tools.size} ${tools.take(6)} order ${order.take(6)} with $with grams ${sp.grams}")
            assertTrue(case, inside && !sp.clash); assertEquals(case, l.map { it.third }.toSet(), sp.tools); copies.forEachIndexed { i, c -> assertEquals(case, setOf(l[i].third), with[c.name]?.toSet()) }
            if (!layers) { assertEquals(case, copies.size, order.size); assertEquals(case, l.map { it.third }.toSet().size, tools.zipWithNext().count { (x, y) -> x != y } + 1); assertNull(case, Hanging.of(Toolpath.read(done)!!)) }
        }
    }
}
