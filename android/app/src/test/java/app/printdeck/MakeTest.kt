package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MakeTest {
    private val same = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)
    private fun block(role: Role, filament: Int, a: List<Float>, b: List<Float>, at: DoubleArray = same, paint: Array<String?>? = null) = Piece(role, filament,
        FloatArray(24) { i -> (if (i / 3 shr i % 3 and 1 == 0) a else b)[i % 3] }, intArrayOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5), paint, at)
    private fun mesh(m: Make) = m.pieces.filter { it.role == Role.Solid }.let { s -> Mesh(Mesh.room(s.sumOf { it.corners.size } * 3).apply { for (p in s) for (c in p.corners) p.point(c).toList().forEach { put(it.toFloat()) }; rewind() }, m) }

    @Test fun `paint is read and given other filaments`() {
        assertEquals(setOf(1), Paint.filaments("4")); assertEquals(setOf(3), Paint.filaments("0C")); assertEquals(setOf(20), Paint.filaments("2FC")); assertEquals(emptySet<Int>(), Paint.filaments("3")); assertEquals(emptySet<Int>(), Paint.filaments("x"))
        // Three sides halved: the four children follow the parent, read from the end.
        val s = "0C8403"; assertEquals(setOf(0, 1, 2, 3), Paint.filaments(s)); assertEquals("40C803", Paint.mapped(s) { listOf(0, 2, 3, 1)[it] }); assertEquals(s, Paint.mapped(s) { it }); assertEquals("1C", Paint.mapped("2FC") { 4 })
        val seen = ArrayList<Pair<List<Double>, Int>>(); Paint.split(s, doubleArrayOf(0.0, 0.0, 0.0, 4.0, 0.0, 0.0, 0.0, 4.0, 0.0)) { t, f -> seen += t.toList() to f }
        assertEquals(listOf(0, 1, 2, 3), seen.map { it.second }); assertEquals("the middle one comes first", listOf(2.0, 0.0, 0.0, 2.0, 2.0, 0.0, 0.0, 2.0, 0.0), seen[0].first); assertEquals("the first corner comes last", listOf(0.0, 0.0, 0.0), seen[3].first.take(3))
        fun area(t: List<Double>) = Math.abs((t[3] - t[0]) * (t[7] - t[1]) - (t[6] - t[0]) * (t[4] - t[1])) / 2
        for (p in listOf("0C8403", "8401", "8405", "8409", "48402", "48406", "4840A")) { var all = 0.0; Paint.split(p, doubleArrayOf(0.0, 0.0, 0.0, 4.0, 0.0, 0.0, 0.0, 4.0, 0.0)) { t, _ -> all += area(t.toList()) }; assertEquals(p, 8.0, all, 1e-9) }
    }

    @Test fun `each colour gets the nozzle that looks like it`() {
        fun s(c: Int?, there: Boolean = true) = Slot("PLA", c, there)
        val u1 = listOf(s(0x101010), s(0xF0F0F0), s(0xD02020), s(0x2040C0))
        assertEquals(listOf(2, 0), ColourMatch.nozzles(listOf(0xFF0000, 0), u1, 4)); assertEquals(listOf(3, 1, 2), ColourMatch.nozzles(listOf(0x0000FF, 0xFFFFFF, null), u1, 4).let { listOf(it[0], it[1], 2) })
        assertEquals("two reds still get a nozzle each", 2, ColourMatch.nozzles(listOf(0xFF0000, 0xE00000), u1, 4).toSet().size); assertEquals("five share", listOf(2, 2, 0, 1, 3), ColourMatch.nozzles(listOf(0xFF0000, 0xE00000, 0, 0xFFFFFF, 0x0000FF), u1, 4))
        assertEquals(listOf(1), ColourMatch.nozzles(listOf(0), listOf(s(0, false), s(0xFFFFFF)), 4)); assertEquals(listOf(0, 1), ColourMatch.nozzles(listOf(1, 2), emptyList(), 4))
    }

    @Test fun `the tower stays off the model and on the bed`() {
        val bed = Bed(0.0, 0.0, 270.0, 270.0, 270.0); val p = JSONObject("""{"prime_tower_width":"30","nozzle_diameter":["0.4","0.4","0.4","0.4"],"layer_height":"0.2","initial_layer_print_height":"0.25","prime_volume":"45","wipe_tower_extra_spacing":"120%","wipe_tower_cone_angle":"15","prime_tower_brim_width":"5","brim_type":"auto_brim","brim_width":"5"}""")
        for (side in listOf(10f, 60f, 150f, 190f)) for (x in listOf(-200.0, 0.0, 200.0)) for (y in listOf(-200.0, 0.0, 200.0)) for (n in 2..4) {
            val t = Turned.of(mesh(Make(listOf(block(Role.Solid, 1, listOf(0f, 0f, 0f), listOf(side, side, side))), emptyList())), Turn()); val at = Placed.of(t, Pose(x = x, y = y), bed); val r = Tower.of(p, at, bed, n, true)!!.takeIf { it.trouble == null }?.room ?: run { assertTrue("$side $x $y $n", side == 190f || side == 150f && x == 0.0 && y == 0.0); continue }; val s = at.spots[0]
            assertTrue(r[0] >= 0 && r[1] >= 10 && r[2] <= 270 && r[3] <= 270); assertTrue(r[2] < s.x - 5 || r[0] > s.x + side + 5 || r[3] < s.y - 5 || r[1] > s.y + side + 5)
        }
        val t = Turned.of(mesh(Make(listOf(block(Role.Solid, 1, listOf(0f, 0f, 0f), listOf(250f, 250f, 5f))), emptyList())), Turn()); assertEquals(Tower.NO_ROOM, Tower.of(p, Placed.of(t, Pose(), bed), bed, 2, false)!!.trouble)
        assertNull("a bed smaller than the tower", Tower.of(p, Placed.of(t, Pose(), bed), Bed(0.0, 0.0, 40.0, 40.0, 100.0), 2, false))
    }
    @Test fun `the tower goes where the owner puts it`() {
        val bed = Bed(0.0, 0.0, 270.0, 270.0, 270.0); fun p() = JSONObject("""{"prime_tower_width":"30","nozzle_diameter":["0.4","0.4"],"layer_height":"0.2","initial_layer_print_height":"0.25","prime_volume":"45","wipe_tower_extra_spacing":"120%","prime_tower_brim_width":"5","brim_type":"no_brim","brim_width":"5"}""")
        val t = Turned.of(mesh(Make(listOf(block(Role.Solid, 1, listOf(0f, 0f, 0f), listOf(40f, 40f, 20f))), emptyList())), Turn()); val at = Placed.of(t, Pose(copies = 2), bed); val copies = Copy.all("m", t, Pose(), at)
        fun of(w: TowerWish, p: JSONObject = p()) = Tower.of(p, at, bed, 2, false, w, copies)!!
        of(TowerWish(x = 60.0, y = 200.0)).let { assertNull(it.trouble); assertEquals(60.0, (it.room[0] + it.room[2]) / 2, 1e-9); assertEquals(200.0, (it.room[1] + it.room[3]) / 2, 1e-9) }
        assertEquals(Tower.CLOSE, of(TowerWish(x = 135.0, y = 135.0)).trouble)
        of(TowerWish(x = -50.0, y = 900.0)).let { assertNull(it.trouble); assertEquals(2.0, it.room[0], 1e-9); assertEquals(268.0, it.room[3], 1e-9) }
        // Its kind, and the nozzle for its outside.
        for ((k, a) in listOf("rectangle" to "0", "cone" to "15", "rib" to "0")) of(TowerWish(kind = k, wall = 1)).into(p(), 2, floatArrayOf(1f, 2f)).let { assertEquals(k, it.getString("wipe_tower_wall_type")); assertEquals(a, it.getString("wipe_tower_cone_angle")); assertEquals("2", it.getString("wipe_tower_filament")); assertEquals("1", it.getString("enable_prime_tower")) }
        val plain = p().put("wipe_tower_wall_type", "rectangle").put("wipe_tower_cone_angle", "15"); of(TowerWish(), plain).into(plain, 2, floatArrayOf(1f, 2f)); assertEquals("nothing chosen", "15", plain.getString("wipe_tower_cone_angle")); assertEquals("0", plain.getString("wipe_tower_filament"))
        // What some filaments push out before their nozzle is put away needs room as well.
        val before = Tower.size(p(), 2, 20.0).deep; assertTrue(Tower.size(p().put("filament_multitool_ramming", org.json.JSONArray(listOf("0", "1"))).put("filament_multitool_ramming_volume", org.json.JSONArray(listOf("10", "5"))), 2, 20.0).deep > before + 1)
    }
    @Test fun `only a tower that really meets the model is refused`() {
        val p = SliceProfile(JSONObject("""{"printable_area":["0x0","270x0","270x270","0x270"],"printable_height":"270","nozzle_diameter":["0.4","0.4"]}""").toString()); val a = File.createTempFile("tower", ".gcode"); val b = File.createTempFile("back", ".gcode")
        fun clash(model: Double) = a.writeText(";TYPE:Outer wall\nG1 X$model Y100 E1\n;TYPE:Prime tower\nG1 X50 Y90 E1\nG1 X80 Y130 E1\n;TYPE:Outer wall\nG1 X$model Y101 E1\n").let { p.putBack(a, b, tower = doubleArrayOf(49.0, 89.0, 81.0, 110.0)); p.clash }
        assertFalse("larger than expected, but free", clash(84.0)); assertTrue(clash(79.0)); assertTrue(clash(80.2)); assertFalse(clash(48.0)); a.delete(); b.delete()
    }

    private fun prepared(m: Make, pose: Pose, colours: Map<Int, Int>?, profile: JSONObject, dir: File, name: String = "Test"): Cut { val mesh = mesh(m); dir.mkdirs(); return Slicer.prepare(dir, Model(name, mesh), Turned.of(mesh, pose.turn), pose, profile, "U1", listOf(0x101010, 0xF0F0F0, 0xD02020, 0x2040C0), colours, 0) }

    /**
     * Runs only here, twice: MADE is a folder for the models below, and PRESETS has the owner's exports (WHICH=Creator for the other printer, BALL=<painted 3MF> for one more model). The first run writes what the engine needs.
     * Once it has left an "output.gcode" in each folder, the second finishes them as the app does and checks where every colour went.
     */
    @Test fun `the engine prints each colour where it belongs`() {
        val dir = File(System.getenv("MADE") ?: return); val which = System.getenv("WHICH") ?: "U1"; val count = if (which == "U1") 4 else 1; fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
        // READY=<number> takes one of the U1 edition's own printers instead, and HIGH=1,3 has high flow nozzles there.
        val ready = System.getenv("READY")?.let { PresetBundle(org.json.JSONArray(asset("ready.json")).getJSONObject(it.toInt())) }; val high = System.getenv("HIGH")?.let { h -> h.split(',').mapNotNull { it.toIntOrNull() } }
        val presets = ready ?: File(System.getenv("PRESETS")!!, "$which.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val names = if (ready != null) presets.filamentNames.filter { it == "Generic PLA" }.ifEmpty { presets.filamentNames.filter { "PLA" in it }.take(1) } else presets.filamentNames; println("MADE presets $names")
        val mirror = doubleArrayOf(-1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 20.0, 0.0, 0.0); fun p(x: Float, y: Float, z: Float) = listOf(x, y, z)
        // The right half of the upper side of a block, and with a mirrored block the same place.
        val paint = arrayOfNulls<String>(12).also { it[10] = "8"; it[11] = "8" }
        val fine = arrayOfNulls<String>(12).also { it[2] = "8008088"; it[3] = "08" }
        val base = block(Role.Solid, 1, p(0f, 0f, 0f), p(20f, 20f, 10f)); val top = block(Role.Solid, 2, p(0f, 0f, 10f), p(20f, 20f, 15f)); val hole = block(Role.Cut, 1, p(5f, 5f, -1f), p(10f, 10f, 16f))
        class Case(val pieces: List<Piece>, val to: Map<Int, Int>?, val pose: Pose = Pose(), val support: Boolean = false)
        val cases = mapOf(
            "layers" to Case(listOf(base, top, hole), mapOf(1 to 0, 2 to 2)),
            "beside" to Case(listOf(base, block(Role.Solid, 2, p(20f, 0f, 0f), p(30f, 20f, 10f))), mapOf(1 to 1, 2 to 2), Pose(copies = 3, x = 30.0)),
            "painted" to Case(listOf(block(Role.Solid, 1, p(0f, 0f, 0f), p(20f, 20f, 10f), paint = paint)), mapOf(1 to 3, 2 to 1), Pose(Turn.about(2, 90))),
            "mirrored" to Case(listOf(block(Role.Solid, 1, p(0f, 0f, 0f), p(20f, 20f, 10f), mirror, paint), block(Role.Cut, 1, p(5f, 5f, 5f), p(10f, 8f, 16f), mirror)), mapOf(1 to 0, 2 to 3)),
            "zone" to Case(listOf(base, block(Role.Zone, 2, p(-1f, -1f, 4f), p(21f, 10f, 7f))), mapOf(1 to 2, 2 to 0)),
            "four" to Case(listOf(base, block(Role.Solid, 2, p(20f, 0f, 0f), p(30f, 20f, 10f)), block(Role.Solid, 3, p(30f, 0f, 0f), p(40f, 20f, 10f)), block(Role.Solid, 4, p(40f, 0f, 0f), p(50f, 20f, 10f))), mapOf(1 to 3, 2 to 2, 3 to 1, 4 to 0)),
            "tall" to Case(listOf(block(Role.Solid, 1, p(0f, 0f, 0f), p(8f, 8f, 150f)), block(Role.Solid, 2, p(8f, 0f, 0f), p(16f, 8f, 150f))), mapOf(1 to 0, 2 to 1)),
            "support" to Case(listOf(base, block(Role.Solid, 2, p(20f, 0f, 8f), p(45f, 20f, 12f))), mapOf(1 to 0, 2 to 3), support = true),
            "hole" to Case(listOf(base, hole), null), "fine" to Case(listOf(block(Role.Solid, 1, p(0f, 0f, 0f), p(20f, 20f, 10f), paint = fine)), mapOf(1 to 0, 2 to 1)))
        val file = System.getenv("BALL")?.let(::File)
        val real = file?.let { f -> mapOf("ball" to Case(Arrivals.look(f, f.name, dir).first().read().make!!.pieces, mapOf(1 to 1, 2 to 2, 3 to 3))) }.orEmpty()
        for ((name, c) in cases.filterKeys { File(dir, it).exists() || File(dir, "all").exists() } + real) {
            val d = File(dir, name); val f = List(count) { names[it % names.size] }; val made = File(d, "output.gcode")
            val heads = high?.let { h -> Heads(List(count) { it in h }, c.to?.values?.toSet() ?: setOf(0)) }
            val profile = Supports(on = c.support, tree = false).into(resolver.flatten(presets, presets.processNames.first(), f, heads).json); assertEquals(count, profile.getJSONArray("nozzle_temperature").length())
            for (k in profile.keys()) (profile.get(k) as? JSONArray)?.takeIf { k.startsWith("filament_") || "temp" in k || "fan" in k || k == "pressure_advance" }?.let { assertEquals(k, count, it.length()) }
            f.forEachIndexed { n, one -> resolver.flatten(presets, presets.processNames.first(), one, heads).json.let { o -> for (k in listOf("nozzle_temperature", "filament_type", "pressure_advance", "filament_max_volumetric_speed", "filament_flow_ratio", "filament_start_gcode")) if (o.has(k)) assertEquals("$k $n", o.getJSONArray(k).get(n), profile.getJSONArray(k).get(n)) } }
            val cut = prepared(Make(c.pieces, emptyList()), c.pose, c.to, profile, File(d, "again").takeIf { made.exists() } ?: d); val sp = SliceProfile(profile.toString())
            if (!made.exists()) {
                File(d, "model.3mf").renameTo(File(d, "m.3mf")); File(d, "engine.json").writeText(sp.forEngine()); File(d, "start").writeText(sp.config().machineStartGcode); File(d, "end").writeText(sp.config().machineEndGcode)
                File(d, "facts").writeText(sp.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${sp.left} ${sp.front}" })
                File(d, "pos").writeText(JSONObject(File(d, "place.json").readText()).getJSONArray("spots").let { a -> sp.place(List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } }) }.joinToString(" ")); continue
            }
            val place = JSONObject(File(d, "again/place.json").readText()); val copies = place.getJSONArray("copies").objects().map(Copy::from); val tower = place.optJSONArray("tower")?.doubles()?.toDoubleArray(); val done = File(d, "finished.gcode"); println("MADE speeds ${profile.getString("outer_wall_speed")} flow ${profile.getJSONArray("filament_max_volumetric_speed")} walls ${profile.getJSONArray("nozzle_diameter")}")
            val inside = sp.putBack(made, done, copies, File(d, "again/picture.txt").readText(), tower)
            // Every place on the model that is printed, by nozzle, measured from the corner of its copy.
            val where = HashMap<Int, DoubleArray>(); val block = doubleArrayOf(1e9, 1e9, -1e9, -1e9); var tool = 0; var kind = ""; var x = 0.0; var y = 0.0; var z = 0.0; val wide = copies[0].right - copies[0].left; val cells = HashMap<Int, HashSet<Triple<Int, Int, Int>>>()
            done.forEachLine { l ->
                if (Regex("T\\d").matches(l)) tool = l[1] - '0'; if (l.startsWith(";TYPE:")) kind = l.drop(6)
                if (!l.startsWith("G1 ")) return@forEachLine
                Regex(" X(-?[\\d.]+)").find(l)?.let { x = it.groupValues[1].toDouble() }; Regex(" Y(-?[\\d.]+)").find(l)?.let { y = it.groupValues[1].toDouble() }; Regex(" Z(-?[\\d.]+)").find(l)?.let { z = it.groupValues[1].toDouble() }
                if (!Regex(" [XY][^;]* E\\d*\\.?\\d").containsMatchIn(l)) return@forEachLine
                if (kind == "Prime tower") { block[0] = minOf(block[0], x); block[1] = minOf(block[1], y); block[2] = maxOf(block[2], x); block[3] = maxOf(block[3], y) }
                if (kind != "Outer wall") return@forEachLine
                val k = copies.minBy { maxOf(it.left - x, x - it.right, it.front - y, y - it.back) }; val v = doubleArrayOf(x - k.left, y - k.front, z)
                where.getOrPut(tool) { DoubleArray(6) { if (it < 3) 1e9 else -1e9 } }.let { b -> for (a in 0..2) { b[a] = minOf(b[a], v[a]); b[3 + a] = maxOf(b[3 + a], v[a]) } }
            }
            println("MADE $name: inside $inside clash ${sp.clash} tools ${sp.tools} grams ${sp.grams} with ${cut.with}; " + where.entries.sortedBy { it.key }.joinToString { (t, b) -> "T$t " + (0..2).joinToString(" x ") { "%.1f..%.1f".format(b[it], b[3 + it]) } } +
                (if (tower != null) "; tower " + block.joinToString { "%.1f".format(it) } + " in " + tower.joinToString { "%.1f".format(it) } else "") + "; define ${done.useLines { s -> s.count { "OBJECT_DEFINE" in it } }}, layers ${Toolpath.read(done)!!.let { "${it.layers} ${it.tools}" }}")
            assertTrue(name, inside); assertFalse(name, sp.clash); if (count > 1) assertEquals(name, cut.with.keys, sp.tools) else assertEquals(name, emptySet<Int>(), sp.tools)
        }
    }
}
