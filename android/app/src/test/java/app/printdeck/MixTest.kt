package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Models to mix colours in, and what has to come out. */
class Mixture(val mixes: Map<Int, Mix>, val colours: Map<Int, Int>?, val pieces: List<Piece>, val support: Supports = Supports(on = false), val copies: Int = 1, val others: Int = 0, val wish: TowerWish = TowerWish(), val same: Boolean = true) {
    fun prepare(dir: File, base: JSONObject): Cut {
        val profile = support.into(base); val make = Make(pieces, emptyList()); val pose = Pose(copies = copies); val tints = listOf(0xE02020, 0xF0D000, 0x2040E0, 0xF0F0F0); dir.mkdirs()
        val m = Model("Test", make.drawn.xyz.let { Mesh(it, if (same && pieces.size == 1 && pieces[0].paint == null) null else make) }); val t = Turned.of(m.mesh, pose.turn)
        if (others == 0) return Slicer.prepare(dir, m, t, pose, profile, "U1", tints, colours, 3, null, wish, mixes)
        val plate = Plate.of(List(others + 1) { Item(m, null, t, pose) }, SliceProfile(profile.toString()).bed)
        return Slicer.prepare(dir, plate.model, plate.turned, Pose(), profile, "U1", tints, colours, 3, plate, wish, mixes)
    }

    /** Looks at the finished file: which nozzle printed the walls of each part on each layer. [part] says whose a place is, by its distance from the left of its copy. */
    fun check(name: String, done: File, copies: List<Copy>, cut: Cut) {
        val layers = ArrayList<HashMap<Int, HashSet<Int>>>(); var tool = 0; var kind = ""; var x = 0.0; var y = 0.0; var tower = 0; val used = HashSet<Int>(); val under = HashSet<Int>()
        fun part(px: Double, py: Double): Int { val c = copies.minBy { maxOf(it.left - px, px - it.right, it.front - py, py - it.back) }; return if (others > 0) 1 + copies.indexOf(c) else if (pieces.size > 1 && px - c.left > 20.05) 2 else 1 }
        var towered = false
        done.forEachLine { l ->
            if (l.startsWith(";LAYER_CHANGE")) { layers += HashMap(); if (towered) tower++; towered = false }; if (Regex("T\\d").matches(l)) tool = l[1] - '0'; if (l.startsWith(";TYPE:")) kind = l.drop(6)
            if (!l.startsWith("G1 ") || layers.isEmpty()) return@forEachLine
            Regex(" X(-?[\\d.]+)").find(l)?.let { x = it.groupValues[1].toDouble() }; Regex(" Y(-?[\\d.]+)").find(l)?.let { y = it.groupValues[1].toDouble() }
            if (!Regex(" [XY][^;]* E\\d*\\.?\\d").containsMatchIn(l)) return@forEachLine
            used += tool; if (kind == "Prime tower") towered = true; if (kind.startsWith("Support")) under += tool
            if (kind == "Outer wall") layers.last().getOrPut(part(x, y)) { HashSet() } += tool
        }
        if (towered) tower++
        val keys = if (colours == null) listOf(1) else colours.keys.sorted()
        for (k in keys) {
            val mix = mixes[if (colours == null) Mix.WHOLE else k]; val seen = layers.mapNotNull { it[k] }; println("MIXED $name part $k " + seen.take(16).joinToString(" ") { s -> s.sorted().joinToString("/") { "${it + 1}" } } + " of ${seen.size}, tower on $tower of ${layers.size}, supports by $under, nozzles $used")
            if (pieces[0].paint == null) assertTrue("$name: one nozzle for each layer", seen.all { it.size == 1 })
            // On a painted model every layer has the plain colour and one of the mix.
            if (pieces[0].paint != null) { if (k == 1) { val m = mixes.getValue(2).parts.map { it.first }; val own = colours!!.getValue(1); assertTrue(name, seen.count { own in it && it.size == 2 } >= seen.size - 6); for (n in m) assertEquals(name, seen.size / 2.0, seen.count { n in it }.toDouble(), 3.0) } }
            else if (mix == null) assertTrue("$name: a plain part keeps its nozzle", seen.all { it == setOf(colours!!.getValue(k)) })
            else { val all = mix.parts.sumOf { it.second }; for ((n, share) in mix.parts) assertEquals("$name nozzle ${n + 1}", seen.size * share / all.toDouble(), seen.count { n in it }.toDouble(), 2.0) }
        }
        assertEquals(name, cut.with.keys, used); if (wish.on) assertTrue("$name: tower on $tower of ${layers.size}", tower >= layers.size - 2) else assertEquals(name, 0, tower)
    }

    companion object {
        fun block(role: Role, filament: Int, a: List<Float>, b: List<Float>, paint: Array<String?>? = null): Piece {
            val v = FloatArray(24) { i -> val c = i / 3; (if (c shr (i % 3) and 1 == 1) b else a)[i % 3] }
            return Piece(role, filament, v, intArrayOf(0, 2, 3, 0, 3, 1, 0, 1, 5, 0, 5, 4, 1, 3, 7, 1, 7, 5, 3, 2, 6, 3, 6, 7, 2, 0, 4, 2, 4, 6, 4, 5, 7, 4, 7, 6), paint, Piece.HERE)
        }
        private val cube = listOf(block(Role.Solid, 1, listOf(0f, 0f, 0f), listOf(20f, 20f, 12f)))
        private val pair = cube + block(Role.Solid, 2, listOf(20f, 0f, 0f), listOf(35f, 20f, 12f))
        private fun mix(vararg p: Pair<Int, Int>) = Mix(p.toList()); private fun whole(vararg p: Pair<Int, Int>) = Mixture(mapOf(Mix.WHOLE to mix(*p)), null, cube)
        val all = mapOf(
            "half" to whole(0 to 1, 1 to 1), "more" to whole(0 to 2, 1 to 1), "most" to whole(0 to 3, 1 to 1), "less" to whole(0 to 1, 1 to 2), "least" to whole(0 to 1, 1 to 3), "far" to whole(2 to 1, 3 to 1),
            "three" to whole(0 to 1, 1 to 1, 2 to 1), "three211" to whole(0 to 2, 1 to 1, 2 to 1), "three123" to whole(0 to 1, 1 to 2, 2 to 3), "three331" to whole(1 to 3, 2 to 3, 3 to 1), "three113" to whole(0 to 1, 2 to 1, 3 to 3),
            "beside" to Mixture(mapOf(2 to mix(0 to 1, 1 to 1)), mapOf(1 to 3, 2 to 0), pair), "shared" to Mixture(mapOf(2 to mix(0 to 1, 1 to 1)), mapOf(1 to 0, 2 to 1), pair, copies = 2),
            "two" to Mixture(mapOf(1 to mix(0 to 1, 1 to 1), 2 to mix(2 to 3, 3 to 1)), mapOf(1 to 0, 2 to 1), pair),
            "painted" to Mixture(mapOf(2 to mix(1 to 1, 2 to 1)), mapOf(1 to 0, 2 to 1), listOf(block(Role.Solid, 1, listOf(0f, 0f, 0f), listOf(20f, 20f, 12f), arrayOfNulls<String>(12).also { it[4] = "8"; it[5] = "8" }))),
            "plate" to Mixture(mapOf(2 to mix(0 to 1, 1 to 1)), mapOf(1 to 3, 2 to 0), cube, others = 1),
            "support" to Mixture(mapOf(Mix.WHOLE to mix(0 to 1, 1 to 1)), null, cube + block(Role.Solid, 1, listOf(20f, 0f, 9f), listOf(40f, 20f, 12f)), Supports(on = true, tree = false)),
            "supports by 4" to Mixture(mapOf(Mix.WHOLE to mix(0 to 1, 1 to 1)), null, cube + block(Role.Solid, 1, listOf(20f, 0f, 9f), listOf(40f, 20f, 12f)), Supports(on = true, tree = false, base = 3)),
            "no tower" to whole(0 to 1, 1 to 1).let { Mixture(it.mixes, null, cube, wish = TowerWish(on = false)) })
    }
}

class MixTest {
    private fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()

    @Test fun `a mix in words and in turns`() {
        val c = { n: Int -> listOf(0xE82E1B, 0xF4BF31, 0x123456, null)[n] }
        val m = Mix(listOf(1 to 2, 0 to 4)).tidy(); assertEquals(Mix(listOf(0 to 2, 1 to 1)), m); assertEquals("Mix of 1 and 2", m.name); assertEquals("2 layers red, 1 layer gold", m.words(c))
        assertEquals("1 layer red, 1 layer from nozzle 3", Mix(listOf(0 to 1, 2 to 1)).words(c)); assertEquals("1 layer from nozzle 1, 1 layer from nozzle 2", Mix(listOf(0 to 1, 1 to 1)).words { 0xE82E1B }); assertEquals("Mix of 1, 2 and 4", Mix(listOf(0 to 1, 1 to 1, 3 to 1)).name); assertEquals(listOf(0, 1, 2), Mix(listOf(0 to 1, 1 to 1, 2 to 1)).order)
        for (x in listOf(listOf(3, 1), listOf(1, 2), listOf(3, 2, 1))) Mix(x.mapIndexed { i, n -> i to n }).order.let { o -> x.forEachIndexed { i, n -> assertEquals(n, o.count { it == i }) } }
        assertTrue(m.fits(4)); assertFalse(m.fits(1)); assertFalse(Mix(listOf(0 to 1)).fits(4)); assertFalse(Mix(listOf(0 to 1, 0 to 1)).fits(4))
        assertEquals("1,2,1,1,33,0,g12,w67/33,m0,z0,xa0,xb0,d0,o0,t0,f0,i0,u1001;1,2,1,1,33,0,g123,w34/33/33,m0,z0,xa0,xb0,d0,o0,t0,f0,i0,u1002", Mix.into(JSONObject(), listOf(m, Mix(listOf(0 to 1, 1 to 1, 2 to 1)))).getString("mixed_filament_definitions"))
        assertFalse(Mix.into(JSONObject(), emptyList()).has("mixed_filament_definitions"))
    }
    @Test fun `the look of a mix is guessed`() {
        assertEquals(0xE02020, Blend.of(listOf(0xE02020 to 1))); val orange = Blend.of(listOf(0xE02020 to 1, 0xF0D000 to 1)); assertTrue(Tint.hex(orange), (orange shr 16) > 0xC0 && (orange shr 8 and 255) in 0x50..0xB0 && (orange and 255) < 0x50)
        assertTrue(Blend.apart(Blend.of(listOf(0xE02020 to 3, 0xF0D000 to 1)), 0xE02020) < Blend.apart(orange, 0xE02020)); assertEquals(0.0, Blend.apart(0x336699, 0x336699), 1e-9)
        for (a in listOf(0, 0xFFFFFF, 0x00FFFF)) for (b in listOf(0, 0xFFFFFF, 0xFF00FF)) assertTrue(Blend.of(listOf(a to 1, b to 1)) in 0..0xFFFFFF)
    }
    @Test fun `a mix is suggested only when it helps`() {
        val spools = mapOf(0 to 0x7A4FD6, 1 to 0xF2B632, 2 to 0xD8392B, 3 to 0xF5F5F5); val pla = { _: Int -> "PLA" }
        assertEquals(setOf(1, 2), Mix.closest(0xE07030, spools, pla)!!.nozzles); assertNull("red is there", Mix.closest(0xDA3A2A, spools, pla)); assertNull("nothing near", Mix.closest(0x00A030, mapOf(0 to 0xD8392B, 1 to 0xF5F5F5), pla)); assertNull(Mix.closest(0xE07030, emptyMap(), pla))
        assertNull("not these two", Mix.closest(0xE07030, mapOf(1 to 0xF2B632, 2 to 0xD8392B)) { if (it == 1) "PLA" else "PETG" })
    }
    @Test fun `without a mix nothing about mixing is in the profile, and unlike filaments are refused`() {
        val room = File.createTempFile("mix", "").apply { delete(); mkdirs() }; val b = PresetBundle(JSONObject("""{"machine":{"name":"U1"},"process":[{"name":"P"}],"filament":[{"name":"F"}]}""")); assertEquals("P", b.processNames[0])
        fun base(types: String) = JSONObject("""{"printable_area":["0x0","270x0","270x270","0x270"],"printable_height":"270","nozzle_diameter":["0.4","0.4","0.4","0.4"],"gcode_flavor":"klipper","layer_height":"0.2","filament_type":$types}""")
        val same = base("""["PLA","PLA","PLA","PLA"]"""); val m = Mixture.all.getValue("half")
        assertEquals(setOf(0, 1), m.prepare(room, JSONObject(same.toString())).with.keys); assertTrue(JSONObject(File(room, "profile.json").readText()).has("mixed_filament_definitions")); assertEquals("[0,1]", JSONObject(File(room, "place.json").readText()).getJSONArray("nozzles").toString())
        Mixture(emptyMap(), null, m.pieces).prepare(room, JSONObject(same.toString())); assertFalse(JSONObject(File(room, "profile.json").readText()).has("mixed_filament_definitions"))
        assertEquals(setOf(0, 1, 3), Mixture.all.getValue("supports by 4").prepare(room, JSONObject(same.toString())).with.keys); assertEquals(setOf(0, 1, 3), Mixture.all.getValue("beside").prepare(room, JSONObject(same.toString())).with.keys)
        assertEquals(Mix.UNLIKE, runCatching { m.prepare(room, base("""["PLA","PETG","PLA","PLA"]""")) }.exceptionOrNull()?.message); room.deleteRecursively()
    }
    @Test fun `the picture that is drawn has the colour of the mix, and the shelf forgets it`() { val c = Colouring(mapOf(1 to 0, 2 to 1), mixes = mapOf(2 to Mix(listOf(1 to 1, 2 to 1)))); assertEquals(setOf(0, 1, 2), c.model); assertEquals(setOf(1, 2), Colouring(one = true, mixes = mapOf(Mix.WHOLE to Mix(listOf(1 to 1, 2 to 1)))).model); assertEquals(setOf(0, 1), c.copy(mixes = emptyMap()).model) }

    /** Runs only here, twice, as the one in MakeTest: MIXED is a folder, and the engine leaves an "output.gcode" in each folder in between. PRESETS as there, or the U1 edition's own. */
    @Test fun `the engine takes turns as asked`() {
        val dir = File(System.getenv("MIXED") ?: return); val presets = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else File(System.getenv("PRESETS")!!, "U1.orca_printer").inputStream().use(PresetBundle::read)
        val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }; val pla = presets.filamentNames.firstOrNull { it == "Generic PLA" } ?: presets.filamentNames.first { resolver.flatten(presets, presets.processNames[0], it).json.optJSONArray("filament_type")?.optString(0) == "PLA" }; println("MIXED with $pla, ${presets.processNames[0]}")
        for ((name, m) in Mixture.all) {
            val d = File(dir, name.replace(' ', '-')); val made = File(d, "output.gcode"); val profile = resolver.flatten(presets, presets.processNames[0], List(4) { pla }).json; val again = File(d, "again").takeIf { made.exists() } ?: d; val cut = m.prepare(again, profile)
            val p = SliceProfile(File(again, "profile.json").readText()); val place = JSONObject(File(again, "place.json").readText())
            if (!made.exists()) {
                File(d, "model.3mf").renameTo(File(d, "m.3mf")); File(d, "engine.json").writeText(p.forEngine()); File(d, "start").writeText(p.config().machineStartGcode); File(d, "end").writeText(p.config().machineEndGcode)
                File(d, "facts").writeText(p.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${p.left} ${p.front}" }); File(d, "pos").writeText(p.place(place.getJSONArray("spots").let { a -> List(a.length()) { a.getJSONArray(it).let { s -> Spot(s.getDouble(0), s.getDouble(1)) } } }).joinToString(" ")); continue
            }
            val copies = place.getJSONArray("copies").objects().map(Copy::from); val done = File(d, "finished.gcode"); val inside = p.putBack(made, done, copies, null, place.optJSONArray("tower")?.doubles()?.toDoubleArray())
            println("MIXED $name grams ${p.grams} tower ${"%.2f".format(p.block)} m"); assertTrue(name, inside); assertFalse("$name touches", p.clash); assertEquals(name, cut.with.keys, p.tools); assertTrue(p.grams.size == 4); m.check(name, done, copies, cut)
        }
    }
}
