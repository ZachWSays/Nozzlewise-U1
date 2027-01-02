package app.printdeck

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Slices for real when SLICE names a folder for the results, MODELS one with models, and OrcaSlicer is there (or -Pnozzlewise.orca). */
class SliceTest {
    private fun asset(n: String, of: String = "u1") = if (n == "spool.json") File("../../nozzlewise-linux/src/main/slicing/spool.json").readText() else listOf("main", of, "u1").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
    private val resolver = PresetResolver(EngineSettings(File("../../nozzlewise-linux/src/main/slicing/settings.txt").readText())) { JSONObject(asset("$it.json")) }
    private val ownResolver = PresetResolver(EngineSettings(File("../../nozzlewise-linux/src/main/slicing/settings.txt").readText())) { JSONObject(asset("$it.json", "own")) }
    /** With the very code of Snapmaker's own Orca, as the owner's presets have. */
    private val own by lazy { PresetBundle(JSONObject("""{"machine":{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)"},"process":[{"name":"P","inherits":"0.20mm Standard @Snapmaker U1 (0.4 nozzle)"}],"filament":[{"name":"PLA","inherits":"Generic PLA @U1 0.4 nozzle"},{"name":"ASA","inherits":"Generic ASA @U1 0.4 nozzle"}]}""")) }
    /** Other brands' filaments, as the owner's own U1 gets them. Only in the owner's edition. */
    private val brands by lazy { val l = JSONObject(asset("more.json", "own")).getJSONObject("lists").getJSONArray("Snapmaker U1 (0.4 nozzle)"); PresetBundle(JSONObject("""{"machine":{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)"},"process":[{"name":"P","inherits":"0.20mm Standard @Snapmaker U1 (0.4 nozzle)"}],"filament":[]}"""), List(l.length()) { l.getJSONObject(it) }) }
    private val u1 by lazy { PresetBundle(org.json.JSONArray(asset("ready.json")).getJSONObject(0)) }
    /** A printer like the Creator Pro: one nozzle and a bed with its zero in the middle. */
    private val creator by lazy { PresetBundle(JSONObject("""{"machine":{"name":"Creator","inherits":"MyKlipper 0.4 nozzle","printable_area":["-115x-115","115x-115","115x115","-115x115"],"printable_height":"250","exclude_object":"1","machine_start_gcode":"START_PRINT BED=[bed_temperature_initial_layer_single] TOOL=[nozzle_temperature_initial_layer]\nG92 E0"},
        "process":[{"name":"Fine","inherits":"0.20mm Standard @MyKlipper"}],"filament":[{"name":"Mine","inherits":"My Generic PLA"}]}""")) }

    @Test fun `times are read`() { assertEquals(93784.0, SliceService.time(" 1d 2h 3m 4s; total"), 0.0) }

    private class Out(val said: SliceService.Said, val dir: File)
    private fun slice(name: String, items: List<Pair<File, Pose>>, b: PresetBundle, process: String, filaments: List<String>, colours: Map<Int, Int>?, picked: Int = 0, change: JSONObject.() -> Unit = {}): Out {
        val dir = File(System.getenv("SLICE"), name).apply { deleteRecursively(); mkdirs() }; val flat = (if (b === own || b === brands) ownResolver else resolver).flatten(b, process, filaments).json.apply(change); val f = SliceProfile(flat.toString()); assertEquals(null, f.trouble)
        val all = items.map { (file, pose) -> val room = File(dir, "room").apply { mkdirs() }; val o = Arrivals.look(file, file.name, room)[0]; val m = Model(o.name, o.read()); Item(m, null, Turned.of(m.mesh, pose.turn), pose) }
        val plate = if (all.size > 1) Plate.of(all, f.bed) else null; val i = all[0]
        if (plate != null) Slicer.prepare(dir, plate.model, plate.turned, Pose(), flat, "", emptyList(), colours, picked, plate) else Slicer.prepare(dir, i.model, i.turned, i.pose, flat, "", emptyList(), colours, picked)
        var last: SliceService.Said? = null; var steps = 0; SliceService(dir).run { if (it is SliceService.Said.At) steps++; last = it }
        println("SLICED $name: " + when (val s = last) { is SliceService.Said.Done -> "%.0f s, %.2f g, %.3f m, %d layers, tools %s, grams %s, took %.1f s, %d steps".format(s.seconds, s.grams, s.metres, s.layers, s.tools, s.each, s.took, steps); is SliceService.Said.Failed -> "FAILED ${s.why}"; else -> "nothing" })
        return Out(last!!, dir)
    }
    @Test fun `presets that leave settings out don't spoil the others`() {
        org.junit.Assume.assumeTrue("only in the owner's edition", File("src/own/assets/slicing/snapmaker.json").exists())
        // "Spool" says nothing at all. OrcaSlicer drops the whole profile over a "nil" in one of these.
        val b = PresetBundle(JSONObject("""{"machine":{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)"},"process":[{"name":"P","inherits":"0.20mm Standard @Snapmaker U1 (0.4 nozzle)"}],"filament":[{"name":"PLA","inherits":"Generic PLA @U1 0.4 nozzle"},{"name":"Spool","filament_type":["PETG"]}]}"""))
        val o = ownResolver.flatten(b, "P", listOf("PLA", "Spool", "PLA", "PLA")).json
        for (k in listOf("filament_adhesiveness_category", "filament_tower_ironing_area")) o.optJSONArray(k)?.let { a -> assertTrue("$k $a", (0 until a.length()).none { a.optString(it).let { v -> v == "nil" || v.isEmpty() } }) }
    }
    @Test fun `the ready presets lose nothing`() {
        val all = org.json.JSONArray(asset("ready.json")); for (i in 0 until all.length()) PresetBundle(all.getJSONObject(i)).let { b -> for (p in b.processNames) resolver.flatten(b, p, b.filamentNames.first()).let { assertEquals("${b.name} $p", emptyList<String>(), it.left); assertEquals("disabled", it.json.optString("enable_arc_fitting", "disabled")) } }
    }
    @Test fun `OrcaSlicer slices what the app prepares`() {
        System.getenv("SLICE") ?: return; val models = File(System.getenv("MODELS")); val benchy = File(models, "3DBenchy.stl"); val cube = File(models, "OrcaCube_v2.stl")
        val process = u1.processNames.first { "0.20 Standard" in it }; val pla = u1.filamentNames.first { it == "Generic PLA" }; val petg = u1.filamentNames.first { it == "Generic PETG" }
        fun ok(o: Out) { assertTrue((o.said as? SliceService.Said.Failed)?.why, o.said is SliceService.Said.Done) }
        val only = System.getenv("ONLY")
        fun case(n: String, f: () -> Unit) { if (only == null || only in n) f() }
        case("u1") { ok(slice("u1", listOf(benchy to Pose()), u1, process, listOf(pla), null)) }
        // The fan at the top cover follows the filament that is used, not what else is loaded.
        fun fan(o: Out) = File(o.dir, "finished.gcode").useLines { l -> l.first { it.startsWith("SET_PURIFIER_MODE") } }
        case("snapmaker") { val o = slice("snapmaker", listOf(cube to Pose()), own, "P", listOf("PLA", "ASA"), null); ok(o); assertTrue("MODE=1 DESIRE_TEMP=42" in fan(o)); val a = slice("snapmaker asa", listOf(cube to Pose()), own, "P", listOf("PLA", "ASA"), null, picked = 1); ok(a); assertTrue("MODE=3" in fan(a)) }
        case("creator") { ok(slice("creator", listOf(benchy to Pose(copies = 2, x = 30.0, y = -20.0)), creator, "Fine", listOf("Mine"), null)) }
        // Each prints at its own temperature.
        case("brands") {
            for (n in listOf("SUNLU PLA+", "eSUN PLA+", "Bambu PETG HF", "Bambu ASA", "Prusament PETG", "3D-Fuel Pro PCTG", "Generic PCTG", "Bambu TPU 95A")) {
                val heat = ownResolver.flatten(brands, "P", listOf(n)).json.getJSONArray("nozzle_temperature").getString(0); val o = slice("brands $n", listOf(cube to Pose()), brands, "P", listOf(n), null); ok(o)
                val said = File(o.dir, "finished.gcode").useLines { l -> l.count { Regex("^M10[49] .*S$heat\\b").containsMatchIn(it) } }; println("SLICED brands $n: $heat, set $said times"); assertTrue("$n $heat", said > 0)
            }
        }
        case("nozzle3") { ok(slice("nozzle3", listOf(cube to Pose()), u1, process, listOf(pla), null, picked = 2)) }
        case("colors") { ok(slice("colors", listOf(cube to Pose(), benchy to Pose()), u1, process, listOf(pla, petg, pla, pla), mapOf(1 to 0, 2 to 1))) }
        // Supports in PLA with PETG on top, also standing on the model: what the floors in between do there.
        case("floors") { for (tree in listOf(false, true)) for (two in listOf(false, true)) if (System.getenv("MIX") == null || "$tree $two" in System.getenv("MIX")) ok(slice("floors $tree $two", if (two) listOf(benchy to Pose(), cube to Pose()) else listOf(benchy to Pose(copies = 2)), u1, process, listOf(pla, petg, pla, petg), if (two) mapOf(1 to 0, 2 to 3) else null) {
            val o = Supports(on = true, tree = tree, face = 1).into(this); for (k in o.keys()) put(k, o.get(k)) }) }
        case("moved") {
            ok(slice("moved plate", listOf(cube to Pose(by = listOf(Spot(-80.0, 70.0))), benchy to Pose(copies = 2, by = listOf(Spot(60.0, -70.0), Spot(-40.0, -90.0)))), u1, process, listOf(pla, petg, pla, pla), mapOf(1 to 0, 2 to 1)))
            ok(slice("moved copies", listOf(cube to Pose(copies = 3, by = listOf(Spot(-80.0, 70.0), Spot(80.0, 0.0), Spot(-20.0, -60.0)))), creator, "Fine", listOf("Mine"), null))
        }
        case("painted") { ok(slice("painted", listOf(File(models, "OrcaSliced.3mf") to Pose()), u1, process, listOf(pla), mapOf(1 to 0, 2 to 1, 3 to 2, 4 to 3))) }
        case("tuned") { var plain: Tuned.Print? = null; val bad = ArrayList<String>(); val who = if (System.getenv("PAINTED_BY") == "Creator") resolver.flatten(creator, "Fine", listOf("Mine")).json else resolver.flatten(u1, process, listOf(pla)).json
            for ((n, m) in Tuned.cases) if (!(m.arm && System.getenv("PAINTED_BY") == "Creator")) if (n == Tuned.PLAIN || System.getenv("MIX") == null || n in System.getenv("MIX").split(',')) {
                val dir = File(System.getenv("SLICE"), "tuned $n").apply { deleteRecursively(); mkdirs() }; m.prepare(dir, JSONObject(who.toString())); var last: SliceService.Said? = null; SliceService(dir).run { last = it }; (last as? SliceService.Said.Failed)?.let { println("SLICED tuned $n: ${it.why}"); bad += n; return@let }
                if (last !is SliceService.Said.Done) continue; val p = Tuned.Print(File(dir, "finished.gcode")); if (plain == null) plain = p; val out = runCatching { m.check(p, plain!!, who) }; println("SLICED tuned $n: ${out.exceptionOrNull()?.message ?: "as it should be"}, ${p.lines.groupBy { it.kind }.map { "${it.key} ${it.value.size}" }}"); if (out.isFailure) bad += n
            }
            assertEquals(emptyList<String>(), bad) }
        case("mixes") { for ((n, m) in Mixture.all) if (System.getenv("MIX") == null || n in System.getenv("MIX").split(',')) {
            val dir = File(System.getenv("SLICE"), "mix $n").apply { deleteRecursively(); mkdirs() }; val cut = m.prepare(dir, resolver.flatten(u1, process, listOf(pla)).json); var last: SliceService.Said? = null; SliceService(dir).run { last = it }
            assertTrue("$n ${(last as? SliceService.Said.Failed)?.why}", last is SliceService.Said.Done); println("SLICED mix $n: " + (last as SliceService.Said.Done).run { "%.0f s, %.2f g, tower %.2f m of %.2f, tools %s, grams %s".format(seconds, grams, block, metres, tools, each) }); m.check(n, File(dir, "finished.gcode"), JSONObject(File(dir, "place.json").readText()).getJSONArray("copies").objects().map(Copy::from), cut)
        } }
        case("dyed") { for ((n, m) in Dyed.cases) {
            val dir = File(System.getenv("SLICE"), "dyed $n").apply { deleteRecursively(); mkdirs() }; m.prepare(dir, resolver.flatten(u1, process, listOf(pla)).json); var last: SliceService.Said? = null; SliceService(dir).run { last = it }
            assertTrue("$n ${(last as? SliceService.Said.Failed)?.why}", last is SliceService.Said.Done); m.check(n, File(dir, "finished.gcode"), JSONObject(File(dir, "place.json").readText()).getJSONArray("copies").objects().map(Copy::from))
        } }
        case("molded") { for ((n, m) in Molded.cases) {
            val dir = File(System.getenv("SLICE"), "molded $n").apply { deleteRecursively(); mkdirs() }; m.prepare(dir, resolver.flatten(u1, process, listOf(pla)).json); var last: SliceService.Said? = null; SliceService(dir).run { last = it }
            assertTrue("$n ${(last as? SliceService.Said.Failed)?.why}", last is SliceService.Said.Done); m.check(n, File(dir, "finished.gcode"), JSONObject(File(dir, "place.json").readText()).getJSONArray("copies").objects().map(Copy::from))
        } }
        case("trials") { val flat = if (System.getenv("PAINTED_BY") == "Creator") Tried.sized(resolver, creator, "Fine", listOf("Mine")) else Tried.sized(resolver, u1, process, listOf(pla)); for (k in Trial.entries) if (System.getenv("MIX") == null || k.name in System.getenv("MIX").split(',')) {
            val dir = File(System.getenv("SLICE"), "trial $k").apply { deleteRecursively(); mkdirs() }; val t = Tryout.of(k, flat, false, Tried.habits); Tried.prepare(dir, t, flat); var last: SliceService.Said? = null; SliceService(dir).run { last = it }
            assertTrue("$k ${(last as? SliceService.Said.Failed)?.why}", last is SliceService.Said.Done); Tried.check(k.name, t, flat, File(dir, "finished.gcode"), JSONObject(File(dir, "place.json").readText()).getJSONArray("copies").objects().map(Copy::from))
        } }
        case("marks") { for ((n, m) in Painted.cases) if (System.getenv("MIX") == null || n in System.getenv("MIX").split(',')) {
            val dir = File(System.getenv("SLICE"), "marks $n").apply { deleteRecursively(); mkdirs() }; m.prepare(dir, (if (System.getenv("PAINTED_BY") == "Creator") resolver.flatten(creator, "Fine", listOf("Mine")) else resolver.flatten(u1, process, listOf(pla))).json); var last: SliceService.Said? = null; SliceService(dir).run { last = it }
            assertTrue("$n ${(last as? SliceService.Said.Failed)?.why}", last is SliceService.Said.Done); m.check(n, File(dir, "finished.gcode"), JSONObject(File(dir, "place.json").readText()).getJSONArray("copies").objects().map(Copy::from))
        } }
    }
}
