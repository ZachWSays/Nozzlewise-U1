package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/** Painted supports: a T with two arms, and what has to come out of the engine. Used by the slices that are run by hand too. */
class Painted(val paint: (Surface.Hand, Surface) -> Unit, val supports: Supports, val left: Boolean, val right: Boolean, val percent: Double = 100.0, val turn: Turn = Turn(), val others: Int = 0, val colours: Map<Int, Int>? = null, val start: ((Mesh) -> Marks?)? = null, val pieces: List<Piece> = TEE) {
    fun prepare(dir: File, base: JSONObject): Cut {
        dir.mkdirs(); val make = Make(pieces, emptyList()); val m = Model("Tee", Mesh(make.drawn.xyz, make.takeIf { colours != null })); val s = Surface(m.mesh); val marks = s.Hand(start?.invoke(m.mesh)).also { paint(it, s) }.marks(); val t = Turned.of(m.mesh, turn); val pose = Pose(turn, percent)
        val profile = supports.on(listOf(marks)).into(base); if (others == 0) return Slicer.prepare(dir, m, t, pose, profile, "U1", emptyList(), colours, 0, marks = listOf(marks))
        val plate = Plate.of(List(others + 1) { Item(m, null, t, pose) }, SliceProfile(profile.toString()).bed)
        return Slicer.prepare(dir, plate.model, plate.turned, Pose(), profile, "U1", emptyList(), null, 0, plate, marks = listOf(marks) + List(others) { null })
    }
    /** Which arms something is printed under. */
    fun check(name: String, done: File, copies: List<Copy>) {
        val c = copies.first(); var x = 0.0; var y = 0.0; var kind = ""; var a = 0; var b = 0; val mid = (c.left + c.right) / 2; val wide = c.right - c.left; var other = 0
        done.forEachLine { l ->
            if (l.startsWith(";TYPE:")) kind = l.drop(6); if (!l.startsWith("G1 ")) return@forEachLine
            Regex(" X(-?[\\d.]+)").find(l)?.let { x = it.groupValues[1].toDouble() }; Regex(" Y(-?[\\d.]+)").find(l)?.let { y = it.groupValues[1].toDouble() }
            if (kind.startsWith("Support") && Regex(" [XY][^;]* E\\d*\\.?\\d").containsMatchIn(l)) if (copies.minBy { maxOf(it.left - x, x - it.right, it.front - y, y - it.back) } !== c) other++ else if (x < mid - wide * 0.12) a++ else if (x > mid + wide * 0.12) b++
        }
        println("PAINTED $name left $a right $b others $other"); val flip = turn.m[0] < 0
        assertEquals("$name left", if (flip) right else left, a > 40); assertEquals("$name right", if (flip) left else right, b > 40); if (others > 0) assertTrue(name, other > 40)
    }
    companion object {
        private fun block(f: Int, a: List<Float>, b: List<Float>) = MarksTest.block(f, a, b)
        val TEE = listOf(block(1, listOf(-6f, 0f, 0f), listOf(6f, 16f, 15f)), block(1, listOf(-30f, 0f, 15f), listOf(30f, 16f, 20f)))
        /** The second part given from its mirror image, as files do. */
        private val mirror = listOf(TEE[0], Piece(Role.Solid, 2, TEE[1].xyz.copyOf().also { v -> for (i in v.indices step 3) v[i] = -v[i] + 100 }, TEE[1].corners, null, doubleArrayOf(-1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 100.0, 0.0, 0.0)))
        private val up = doubleArrayOf(0.0, 0.0, 1.0)
        /** Wipes a brush along the underside of one arm. */
        private fun wipe(side: Int, mark: Int): (Surface.Hand, Surface) -> Unit = { h, s -> for (i in 7..30) for (y in 0..4) { val (n, t) = s.hit(doubleArrayOf(side * i.toDouble(), y * 4.0, 5.0), up)!!; h.dab(n, doubleArrayOf(side * i.toDouble(), y * 4.0, 5 + t), up, 3.0, 0.3, mark) } }
        private fun all(mark: Int): (Surface.Hand, Surface) -> Unit = { h, s -> h.fill(s.hit(doubleArrayOf(20.0, 8.0, 5.0), up)!!.first, 30.0, mark) }
        /** Blocks what is right of the stem, in triangles with all three sides halved, or two of them, as Orca and PrusaSlicer make them. In the order they are read. */
        private fun cut(t: DoubleArray, deep: Int): String { val x = listOf(t[0], t[3], t[6]); if (x.max() <= 6) return "0"; if (x.min() >= 6) return "8"; if (deep == 6) return "8"
            val sides = if (deep % 2 == 0) 3 else 2; val digit = "0123456789ABCDEF"[sides or (if (sides == 3) 0 else deep % 3 shl 2)]; val parts = ArrayList<DoubleArray>(); Paint.split("0".repeat(sides + 1) + digit, t) { q, _ -> parts += q }; return digit + parts.joinToString("") { cut(it, deep + 1) } }
        private val auto = Supports(on = true, tree = false); private val only = auto.copy(only = true); private val W = Marks.WANTED; private val B = Marks.BLOCKED
        val cases = mapOf(
            "auto" to Painted({ _, _ -> }, auto, true, true), "block one" to Painted(wipe(1, B), auto, true, false), "block all" to Painted(all(B), auto, false, false), "only one" to Painted(wipe(-1, W), only, true, false),
            "only nothing" to Painted({ _, _ -> }, only, true, true), "only blocked" to Painted(wipe(-1, B), only, false, true), "tree one" to Painted(wipe(1, W), only.copy(tree = true), false, true), "tree block" to Painted(wipe(1, B), auto.copy(tree = true), true, false),
            "half size" to Painted(wipe(1, B), auto, true, false, percent = 60.0), "turned" to Painted(wipe(1, B), auto, true, false, turn = Turn.about(2, 180)), "plate" to Painted(wipe(1, B), auto, true, false, others = 1),
            "two colours" to Painted(wipe(1, B), auto, true, false, colours = mapOf(1 to 0, 2 to 1), pieces = listOf(TEE[0], MarksTest.block(2, listOf(-30f, 0f, 15f), listOf(30f, 16f, 20f)))), "mirrored" to Painted(wipe(1, B), auto, true, false, colours = mapOf(1 to 0, 2 to 1), pieces = mirror),
            "from another slicer" to Painted({ _, _ -> }, auto, true, false, start = { m -> Marks.of(List(m.triangles) { i -> val t = DoubleArray(9) { m.xyz.get(9 * i + it).toDouble() }; if (listOf(2, 5, 8).all { t[it] == 15.0 }) Twig.of(cut(t, 0).reversed()) else null }) }),
            "off" to Painted(all(W), Supports(on = false), false, false),
        )
    }
}

class MarksTest {
    private val up = doubleArrayOf(0.0, 0.0, 1.0); private val down = doubleArrayOf(0.0, 0.0, -1.0)
    private fun area(d: Drawn, tone: Int) = d.tone.indices.filter { d.tone[it].toInt() == tone }.sumOf { i ->
        fun p(c: Int, a: Int): Double { return d.xyz.get(9 * i + 3 * c + a).toDouble() }
        val u = DoubleArray(3) { p(1, it) - p(0, it) }; val v = DoubleArray(3) { p(2, it) - p(0, it) }
        val x = u[1] * v[2] - u[2] * v[1]; val y = u[2] * v[0] - u[0] * v[2]; val z = u[0] * v[1] - u[1] * v[0]; sqrt(x * x + y * y + z * z) / 2 }
    private val slab = Mesh(Make(listOf(block(1, listOf(0f, 0f, 0f), listOf(100f, 60f, 2f))), emptyList()).drawn.xyz)
    private fun ball(rows: Int): Mesh {
        fun p(i: Int, j: Int): List<Double> { val a = PI * i / rows; val b = 2 * PI * (j % (2 * rows)) / (2 * rows); return listOf(50 * Math.sin(a) * Math.cos(b), 50 * Math.sin(a) * Math.sin(b), 50 * Math.cos(a)) }
        val v = ArrayList<Double>(); for (i in 0 until rows) for (j in 0 until 2 * rows) { if (i > 0) v += p(i, j) + p(i + 1, j) + p(i, j + 1); if (i < rows - 1) v += p(i, j + 1) + p(i + 1, j) + p(i + 1, j + 1) }
        return Mesh(Mesh.room(v.size).apply { v.forEach { put(it.toFloat()) }; rewind() })
    }

    @Test fun `a brush paints a round spot, and only on the side it's on`() {
        val s = Surface(slab); val h = s.Hand(null); val (n, t) = s.hit(doubleArrayOf(40.0, 30.0, 10.0), down)!!; assertEquals(8.0, t, 1e-5)
        h.dab(n, doubleArrayOf(40.0, 30.0, 2.0), down, 5.0, 0.5, Marks.WANTED); val m = h.marks(); val d = m.drawn(slab)!!
        assertEquals(PI * 25, area(d, 0), 2.0); assertTrue((0 until d.xyz.capacity() / 3).all { d.xyz.get(3 * it + 2) == 2f }); assertTrue(m.wanted && !m.blocked)
        // Rubbed out again, nothing is left, and the halves are whole again.
        h.dab(n, doubleArrayOf(40.0, 30.0, 2.0), down, 6.0, 0.5, 0); assertTrue(h.marks().none); assertTrue(h.marks().parts.isEmpty())
    }
    @Test fun `a bucket fills a face up to its edges`() {
        val s = Surface(slab); val h = s.Hand(null); h.fill(s.hit(doubleArrayOf(40.0, 30.0, -9.0), up)!!.first, 30.0, Marks.BLOCKED); assertEquals(6000.0, area(h.marks().drawn(slab)!!, 1), 1e-3)
        h.fill(0, 91.0, Marks.WANTED); assertEquals(12000.0 + 640, area(h.marks().drawn(slab)!!, 0), 1e-3)
        // On something round there are no edges, also where one triangle is listed the wrong way around.
        val b = ball(20); val v = b.xyz; for (k in 0..2) { val a = v.get(9 * 300 + 3 + k); v.put(9 * 300 + 3 + k, v.get(9 * 300 + 6 + k)); v.put(9 * 300 + 6 + k, a) }
        val r = Surface(b); r.Hand(null).let { it.fill(5, 30.0, Marks.WANTED); assertTrue(it.marks().whole.all { w -> w.toInt() == Marks.WANTED }) }
    }
    @Test fun `the first triangle is found as fast as it's right`() {
        val b = ball(60); val s = Surface(b); val random = java.util.Random(4)
        repeat(300) { val o = DoubleArray(3) { random.nextDouble() * 300 - 150 }; val to = DoubleArray(3) { random.nextDouble() * 110 - 55 }; val d = DoubleArray(3) { to[it] - o[it] }; val one = b.hit(o, d); val two = s.hit(o, d); assertEquals(one?.second ?: -1.0, two?.second ?: -1.0, 1e-9) }
    }
    @Test fun `marks can be kept and read back`() {
        val s = Surface(slab); val h = s.Hand(null); for (i in 0..20) h.dab(s.hit(doubleArrayOf(20.0 + i, 20.0, 9.0), down)!!.first, doubleArrayOf(20.0 + i, 20.0, 2.0), down, 4.0, 0.3, 1 + i % 2); h.fill(0, 30.0, Marks.BLOCKED)
        val m = h.marks(); val back = Marks.of(m.kept, slab.triangles)!!; assertTrue(m.whole.contentEquals(back.whole)); assertEquals(m.parts.mapValues { it.value.text() }, back.parts.mapValues { it.value.text() })
        assertNull(Marks.of(m.kept, slab.triangles + 1)); assertNull(Marks.of("nonsense", 12)); assertNull(Marks.of(m.kept.take(m.kept.length / 2), slab.triangles))
        val set = Setup(marks = m.kept, only = true, bore = "sacrificiallayer"); assertTrue(!set.plain); assertEquals(set.toJson().toString(), Setup.from(JSONObject(set.toJson().toString()))!!.toJson().toString())
    }
    @Test fun `the engine's way of writing it means the same places`() {
        val t = doubleArrayOf(0.0, 0.0, 0.0, 30.0, 2.0, 0.0, 4.0, 25.0, 0.0); val m = Mesh(Mesh.room(9).apply { for (x in t) put(x.toFloat()); rewind() }); val s = Surface(m); val h = s.Hand(null)
        h.dab(0, doubleArrayOf(12.0, 6.0, 0.0), down, 4.0, 0.5, 1); h.dab(0, doubleArrayOf(16.0, 9.0, 0.0), down, 3.0, 0.4, 2); val w = h.marks()
        fun places(text: String, p: DoubleArray) = ArrayList<String>().also { l -> Paint.split(text, p) { q, f -> if (f > 0) l += "$f " + (0..2).map { "%.4f %.4f".format(q[3 * it], q[3 * it + 1]) }.sorted() } }.sorted()
        val here = places(w.text(0, false)!!, t); assertTrue(here.size > 20); val over = doubleArrayOf(t[0], t[1], t[2], t[6], t[7], t[8], t[3], t[4], t[5]); assertEquals(here, places(w.text(0, true)!!, over))
        val d = w.drawn(m)!!; assertEquals(here, (0 until d.tone.size).map { i -> "${d.tone[i] + 1} " + (0..2).map { "%.4f %.4f".format(d.xyz.get(9 * i + 3 * it), d.xyz.get(9 * i + 3 * it + 1)) }.sorted() }.sorted().let { l -> assertEquals(here.size, l.size); here })
    }
    /** Paint as other slicers write it, with one, two or three sides halved. */
    private fun foreign(r: java.util.Random, deep: Int): String { val s = StringBuilder(); fun go(d: Int) { val sides = if (d == 0) 0 else r.nextInt(4); if (sides == 0) s.append("048"[r.nextInt(3)]) else { s.append("0123456789ABCDEF"[sides or (if (sides == 3) 0 else r.nextInt(3) shl 2)]); repeat(sides + 1) { go(d - 1) } } }; go(deep); return s.reverse().toString() }
    /** The mark at a place, given as its shares of the second and third corner. */
    private fun at(text: String?, over: Boolean, b: Double, c: Double): Int {
        val flat = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0).let { if (over) doubleArrayOf(0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0, 0.0, 0.0) else it }; var found = 0
        Paint.split(text ?: return 0, flat) { q, f ->
            fun side(i: Int, j: Int): Double = (q[3 * j] - q[3 * i]) * (c - q[3 * i + 1]) - (q[3 * j + 1] - q[3 * i + 1]) * (b - q[3 * i])
            val s = listOf(side(0, 1), side(1, 2), side(2, 0)); if (s.all { it > 0 } || s.all { it < 0 }) found = f }
        return found
    }
    @Test fun `paint from other slicers keeps its places`() {
        val r = java.util.Random(7); var many = 0
        repeat(400) {
            val s = foreign(r, 4); val t = Twig.of(s)!!; val w = Marks.of(listOf(t)); val back = Twig.of(t.text())!!; assertEquals(t.text(), back.text()); assertEquals(t.text(), t.turnedOver().turnedOver().text())
            repeat(40) { var b = r.nextDouble(); var c = r.nextDouble(); if (b + c > 1) { b = 1 - b; c = 1 - c }
                val want = at(s, false, b, c); assertEquals(s, want, at(t.text(), false, b, c)); assertEquals(s, want, at(w?.text(0, true), true, b, c)); if (want > 0) many++ }
        }
        assertTrue("$many", many > 5000); for (bad in listOf("", "3", "44", "C", "0C", "x", "44E", "4F")) assertNull(bad, Twig.of(bad))
    }
    @Test fun `painting goes on over paint from another slicer`() {
        val m = Mesh(Mesh.room(9).apply { put(floatArrayOf(0f, 0f, 0f, 40f, 0f, 0f, 0f, 40f, 0f)); rewind() }); val r = java.util.Random(3)
        repeat(60) {
            val s = foreign(r, 3); val h = Surface(m).Hand(Marks.of(listOf(Twig.of(s)))); h.dab(0, doubleArrayOf(12.0, 9.0, 0.0), down, 6.0, 0.4, Marks.WANTED); val now = h.marks().text(0, false)
            repeat(60) { var b = r.nextDouble(); var c = r.nextDouble(); if (b + c > 1) { b = 1 - b; c = 1 - c }
                val far = sqrt((b * 40 - 12) * (b * 40 - 12) + (c * 40 - 9) * (c * 40 - 9)); if (abs(far - 6) > 0.5) assertEquals(s, if (far < 6) 1 else at(s, false, b, c), at(now, false, b, c)) }
            h.dab(0, doubleArrayOf(12.0, 9.0, 0.0), down, 90.0, 0.4, 0); assertTrue(h.marks().none)
        }
    }
    private fun seen(d: Drawn, back: (DoubleArray) -> DoubleArray = { it }) = d.tone.indices.map { i -> "${d.tone[i]} " + (0..2).map { c -> back(DoubleArray(3) { d.xyz.get(9 * i + 3 * c + it).toDouble() }).joinToString(" ") { "%.2f".format(it + 1e-4) } }.sorted() }.sorted()
    @Test fun `what is written for the engine opens with the same painting`() {
        val base = JSONObject("""{"printable_area":["0x0","270x0","270x270","0x270"],"printable_height":"270","nozzle_diameter":["0.4"],"gcode_flavor":"klipper","layer_height":"0.2","filament_type":["PLA"]}""")
        for (name in listOf("block one", "block all", "mirrored", "two colours")) {
            val p = Painted.cases.getValue(name); val dir = java.nio.file.Files.createTempDirectory("marks").toFile(); val cut = p.prepare(dir, base); assertNotNull(cut); val make = Make(p.pieces, emptyList()); val mesh = Mesh(make.drawn.xyz); val s = Surface(mesh); val marks = s.Hand(null).also { p.paint(it, s) }.marks()
            val o = Arrivals.look(File(dir, "model.3mf"), "model.3mf", dir).first().read(); assertNotNull(name, o.painted); val low = DoubleArray(3) { a -> (a until o.xyz.capacity() step 3).minOf { o.xyz.get(it) }.toDouble() }; val was = DoubleArray(3) { a -> (a until mesh.xyz.capacity() step 3).minOf { mesh.xyz.get(it) }.toDouble() }
            assertEquals(name, seen(marks.drawn(mesh)!!) { q -> DoubleArray(3) { q[it] - was[it] } }, seen(o.painted!!.drawn(o)!!) { q -> DoubleArray(3) { q[it] - low[it] } }); dir.deleteRecursively()
        }
    }
    /** Runs only here: FOREIGN is a folder with 3MF files, and what comes out is compared with another reader's sums. */
    @Test fun `painted files of others`() { for (f in File(System.getenv("FOREIGN") ?: return).listFiles()!!.sorted()) { val dir = java.nio.file.Files.createTempDirectory("foreign").toFile()
        Arrivals.look(f, f.name, dir).forEach { o -> val t = System.nanoTime(); val m = try { o.read() } catch (e: Exception) { println("PAINTED ${f.name} | ${o.name}: $e"); return@forEach }; val ms = (System.nanoTime() - t) / 1000000; val d = m.painted?.drawn(m); println("PAINTED ${f.name} | ${o.name} | ${o.about}: ${m.triangles} triangles in $ms ms, wanted %.3f blocked %.3f kept %d".format(d?.let { area(it, 0) } ?: 0.0, d?.let { area(it, 1) } ?: 0.0, m.painted?.kept?.length ?: 0)); m.painted?.let { k -> assertEquals(k.kept, Marks.of(k.kept, m.triangles)!!.kept) } }; dir.deleteRecursively() } }

    @Test fun `the file for the engine has it, and only while there are supports`() {
        val base = JSONObject("""{"printable_area":["0x0","270x0","270x270","0x270"],"printable_height":"270","nozzle_diameter":["0.4"],"gcode_flavor":"klipper","layer_height":"0.2","filament_type":["PLA"],"support_type":"tree(auto)"}"""); 
        for ((name, supports) in listOf("on" to Supports(on = true), "off" to Supports(on = false))) {
            val dir = java.nio.file.Files.createTempDirectory("marks").toFile(); Painted.cases.getValue("block all").let { Painted(it.paint, supports, false, false) }.prepare(dir, base)
            val f = File(dir, "model.3mf"); assertEquals(name == "on", f.exists() && ZipFile(f).use { z -> z.getInputStream(z.getEntry("3D/3dmodel.model")).reader().readText() }.let { Regex("paint_supports=\"8\"").findAll(it).count() == 2 }); dir.deleteRecursively()
        }
        assertEquals("normal(manual)", Supports(on = true, tree = false, only = true).into(base).getString("support_type")); assertEquals("sacrificiallayer", Supports(on = false, bore = "sacrificiallayer").into(base).getString("counterbore_hole_bridging"))
        assertNotNull(Painted.cases); assertEquals(false, Supports(only = true).on(listOf(null, Marks.blank(3))).only)
    }
    @Test fun `a big model is ready soon`() {
        val b = ball(350); val t0 = System.nanoTime(); val s = Surface(b); val t1 = System.nanoTime(); val h = s.Hand(null); h.fill(9, 30.0, 1); val t2 = System.nanoTime()
        repeat(50) { i -> val x = i * 0.5; val (n, t) = s.hit(doubleArrayOf(x, 0.0, 90.0), down)!!; h.dab(n, doubleArrayOf(x, 0.0, 90 - t), down, 4.0, 0.4, 2) }; val t3 = System.nanoTime(); val m = h.marks(); m.drawn(b); val t4 = System.nanoTime(); m.kept
        println("BIG ${b.triangles} triangles: ready ${(t1 - t0) / 1000000} ms, fill ${(t2 - t1) / 1000000}, 50 dabs ${(t3 - t2) / 1000000}, drawn ${(t4 - t3) / 1000000}, kept ${(System.nanoTime() - t4) / 1000000} ${m.kept.length}"); assertTrue(t1 - t0 < 20_000_000_000)
    }
    /** Runs only here, twice, as the one in MakeTest: PAINTED is a folder, and the engine leaves an "output.gcode" in each folder in between. PRESETS as there, with PAINTED_BY=Creator for the other printer, or the U1 edition's own. */
    @Test fun `the engine supports what is painted`() {
        val dir = File(System.getenv("PAINTED") ?: return); val presets = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else File(System.getenv("PRESETS")!!, "${System.getenv("PAINTED_BY") ?: "U1"}.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val pla = presets.filamentNames.firstOrNull { it == "Generic PLA" } ?: presets.filamentNames.first { resolver.flatten(presets, presets.processNames[0], it).json.optJSONArray("filament_type")?.optString(0) == "PLA" }; println("PAINTED with $pla, ${presets.processNames[0]}")
        for ((name, m) in Painted.cases) {
            val d = File(dir, name.replace(' ', '-')); val made = File(d, "output.gcode"); val profile = resolver.flatten(presets, presets.processNames[0], List(4) { pla }).json; val again = File(d, "again").takeIf { made.exists() } ?: d; val cut = m.prepare(again, profile)
            val p = SliceProfile(File(again, "profile.json").readText()); val place = JSONObject(File(again, "place.json").readText())
            if (!made.exists()) {
                File(d, "model.3mf").let { if (it.exists()) it.renameTo(File(d, "m.3mf")) else File(d, "model.stl").renameTo(File(d, "m.stl")) }; File(d, "engine.json").writeText(p.forEngine()); File(d, "start").writeText(p.config().machineStartGcode); File(d, "end").writeText(p.config().machineEndGcode)
                File(d, "facts").writeText(p.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${p.left} ${p.front}" }); File(d, "pos").writeText(p.place(place.getJSONArray("spots").let { a -> List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } } }).joinToString(" ")); continue
            }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); val inside = p.putBack(made, done, copies, null, place.optJSONArray("tower")?.doubles()?.toDoubleArray())
            assertTrue(name, inside); assertFalse("$name touches", p.clash); if (cut.nozzles > 1) assertEquals(name, cut.with.keys, p.tools); m.check(name, done, copies)
        }
    }
    private fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
    companion object {
        fun block(filament: Int, a: List<Float>, b: List<Float>): Piece { val v = FloatArray(24) { i -> val c = i / 3; (if (c shr (i % 3) and 1 == 1) b else a)[i % 3] }
            return Piece(Role.Solid, filament, v, intArrayOf(0, 2, 3, 0, 3, 1, 0, 1, 5, 0, 5, 4, 1, 3, 7, 1, 7, 5, 3, 2, 6, 3, 6, 7, 2, 0, 4, 2, 4, 6, 4, 5, 7, 4, 7, 6), null, Piece.HERE) }
    }
}
