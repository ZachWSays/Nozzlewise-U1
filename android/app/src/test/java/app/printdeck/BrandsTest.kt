package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.io.File

class BrandsTest {
    private fun asset(n: String) = listOf("main", if (BuildConfig.U1) "u1" else "own").map { File("src/$it/assets/slicing/$n") }.first { it.exists() }.readText()
    private val resolver = PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }
    private fun JSONArray.all() = List(length()) { getJSONObject(it) }
    private fun mine(size: String = "0.4", more: Boolean = true): PresetBundle {
        val printer = "Snapmaker U1 ($size nozzle)"; val process = JSONObject(asset("snapmaker.json")).getJSONObject("process").keys().asSequence().first { it.endsWith("@Snapmaker U1 ($size nozzle)") }
        return PresetBundle(JSONObject("""{"machine":{"name":"U1","inherits":"$printer"},"process":[{"name":"Q","inherits":"$process"}],"filament":[{"name":"PLA AUX","inherits":"Snapmaker PLA SnapSpeed @U1","nozzle_temperature":["213"]},
            {"name":"PLA Silk","inherits":"Generic PLA Silk"},{"name":"Generic TPU","inherits":"Generic TPU @U1 0.4 nozzle","nozzle_temperature":["231"]}]}"""), if (more) JSONObject(asset("more.json")).getJSONObject("lists").getJSONArray(printer).all() else emptyList())
    }
    private fun JSONObject.at(k: String, n: Int = 0) = getJSONArray(k).getString(n)

    @Test fun `every extra filament makes a whole profile, for each nozzle size`() {
        assumeFalse(BuildConfig.U1)
        for (size in listOf("0.4", "0.2", "0.6", "0.8")) { val b = mine(size); assertTrue(b.filamentNames.size > 20)
            for (f in b.filamentNames) { val r = resolver.flatten(b, "Q", f); val o = r.json; val at = "$size $f"
                assertEquals(at, 4, o.getJSONArray("nozzle_temperature").length()); assertTrue(at, o.at("nozzle_temperature").toInt() in 190..340); assertTrue(at, PresetStore.plateTemp(o, o.getString("curr_bed_type")) >= 30)
                assertTrue(at, o.at("filament_max_volumetric_speed").toDouble() > 0); assertTrue(at, resolver.material(b, f).isNotEmpty()); assertNull(at, SliceProfile(o.toString()).trouble); assertEquals(at, emptyList<String>(), r.left)
                assertEquals(at, f, o.at("filament_settings_id")) } }
    }
    @Test fun `the U1 edition has the popular brands, within what the printer can do, for each nozzle size`() {
        org.junit.Assume.assumeTrue(BuildConfig.U1); val all = JSONArray(asset("ready.json")).all().map(::PresetBundle); assertEquals(4, all.size)
        for (b in all) { val process = b.processNames[0]; assertTrue(b.filamentNames.size > 90); assertEquals(b.filamentNames.size, b.filamentNames.toSet().size)
            for (f in b.filamentNames) { val r = resolver.flatten(b, process, f); val o = r.json; val at = "${b.name} $f"
                assertTrue(at, o.at("nozzle_temperature").toInt() in 190..300); assertTrue(at, o.at("nozzle_temperature_initial_layer").toInt() in 190..300); assertTrue(at, PresetStore.plateTemp(o, o.getString("curr_bed_type")) in 30..100)
                assertTrue(at, o.at("filament_max_volumetric_speed").toDouble() in 0.4..32.0); assertTrue(at, resolver.material(b, f).isNotEmpty()); assertNull(at, SliceProfile(o.toString()).trouble); assertEquals(at, f, o.at("filament_settings_id")) } }
        for (n in listOf("Generic PCTG", "Elegoo PLA", "Overture PLA", "SUNLU PETG", "eSUN PLA+", "Bambu PLA Basic", "HATCHBOX PLA", "Prusament PETG", "Creality Hyper PLA", "Anycubic PLA")) for (b in all) assertTrue("${b.name} $n", n in b.filamentNames)
        // OrcaSlicer's own values; two presets of the same name once made the first of these 278 degrees and a "PET"
        val b = all[0]; fun got(f: String) = resolver.flatten(b, b.processNames[0], f).json
        assertEquals("255", got("Generic PETG").at("nozzle_temperature")); assertEquals("PETG", resolver.material(b, "Generic PETG")); assertEquals("PCTG", resolver.material(b, "Generic PCTG")); assertEquals("255", got("Generic PCTG").at("nozzle_temperature"))
        assertEquals("PETG-CF", resolver.material(b, "Elegoo PETG-CF")); assertEquals(got("Generic PETG").at("pressure_advance"), got("SUNLU PETG").at("pressure_advance"))
    }
    @Test fun `a spool gets its brand's preset, or else the generic one`() {
        val b = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else mine(); val all = b.filamentNames.associateWith { resolver.material(b, it) }.filterKeys { it !in b.custom || BuildConfig.U1 }
        fun pick(type: String, vendor: String = "") = SpoolMatch.pick(Slot(type, null, vendor = vendor), all, null, "")
        for (m in listOf("PETG", "PCTG", "PC", "PLA")) { assertEquals("Generic $m", pick(m)); assertEquals("Generic $m", pick(m, "Generic")) }
        assertEquals("SUNLU PLA+", pick("PLA", "SUNLU")); assertEquals("eSUN PETG", pick("PETG", "eSUN")); assertEquals("Elegoo PLA", pick("PLA", "ELEGOO"))
    }
    @Test fun `the owner's own filaments stay exactly as they were, and are saved alone`() {
        assumeFalse(BuildConfig.U1); val b = mine(); val plain = mine(more = false)
        for (f in plain.filamentNames) assertEquals(f, resolver.flatten(plain, "Q", f).json.toString(), resolver.flatten(b, "Q", f).json.toString())
        assertEquals("231", resolver.flatten(b, "Q", "Generic TPU").json.at("nozzle_temperature")); assertEquals(1, b.filamentNames.count { it == "Generic TPU" })
        assertEquals(plain.toString(), b.toString()); assertEquals(plain.filamentNames, b.filamentNames.take(3)); assertEquals(plain.filamentNames.toSet(), b.custom)
        val mixed = resolver.flatten(b, "Q", listOf("PLA AUX", "Snapmaker TPU 95A", "Generic PETG", "PLA Silk")).json; assertEquals("213", mixed.at("nozzle_temperature")); assertEquals(resolver.flatten(b, "Q", "Snapmaker TPU 95A").json.at("nozzle_temperature"), mixed.at("nozzle_temperature", 1))
    }
    @Test fun `Elegoo and Overture have their own plastic and the U1's printer settings`() {
        assumeFalse(BuildConfig.U1); val b = mine(); fun got(f: String) = resolver.flatten(b, "Q", f).json
        val names = b.filamentNames
        assertTrue(names.count { it.startsWith("Elegoo ") } >= 20); assertTrue(names.count { it.startsWith("Overture ") } >= 10)
        val e = got("Elegoo PLA Silk"); val g = got("Generic PLA Silk"); assertEquals("230", e.at("nozzle_temperature")); assertEquals("1.32", e.at("filament_density"))
        for (k in listOf("pressure_advance", "enable_pressure_advance", "textured_plate_temp", "slow_down_layer_time", "filament_max_volumetric_speed", "filament_start_gcode")) assertEquals(k, g.at(k), e.at(k))
        assertEquals("PLA-CF", resolver.material(b, "Elegoo PLA-CF")); assertEquals("3.2", got("Overture TPU").at("filament_max_volumetric_speed")); assertEquals("20", got("Elegoo PLA").at("filament_max_volumetric_speed"))
    }
    @Test fun `the printer is told the nearest plastic it knows`() {
        fun got(n: String, m: String) = Filaments.reel(n, m).let { "${it.type}|${it.kind}" }
        assertEquals("PLA|", got("Elegoo Rapid PLA+", "PLA")); assertEquals("PLA|Silk", got("PLA Silk", "PLA")); assertEquals("PLA|Support", got("Snapmaker Breakaway Support For PLA", "PLA")); assertEquals("PETG|HF", got("Elegoo Rapid PETG", "PETG")); assertEquals("PETG|", got("PETG", "PETG"))
        assertEquals("TPU|95A HF", got("Generic TPU 95A HF", "TPU")); assertEquals("TPU|90A", got("Snapmaker TPU 90A", "TPU")); assertEquals("TPU|95A", got("Overture TPU", "TPU")); assertEquals("PA-CF|", got("Fiberon PA6-CF20", "PA6-CF")); assertEquals("PETG-CF|", got("Generic PETG-GF", "PETG-GF")); assertEquals("PCTG|", got("CHCKX PCTG Purple", "PCTG"))
        val b = if (BuildConfig.U1) PresetBundle(JSONArray(asset("ready.json")).getJSONObject(0)) else mine()
        val odd = b.filamentNames.filter { f -> val r = Filaments.reel(f, resolver.material(b, f)); r !in Filaments.all && FilamentCheck.family(resolver.material(b, f)) !in setOf("PET", "PP", "PPA") }; println("ODD $odd"); assertTrue("$odd", odd.size < 4)
        for (f in b.filamentNames) { val m = resolver.material(b, f); if ("GF" !in m) assertTrue("$f $m", SpoolMatch.suits(Slot(Filaments.reel(f, m).type, null), m)) }
    }
    @Test fun `filaments are sorted by brand and material, with the owner's own first`() {
        val names = listOf("Snapmaker PLA AUX mine", "PETG", "Generic PLA", "Generic TPU", "Snapmaker Breakaway Support For PLA", "PolyLite PLA", "Fiberon PA6-CF20", "Acme PLA", "Generic ABS")
        val b = Brands.of(names, mapOf("Generic PLA" to "PLA", "Snapmaker Breakaway Support For PLA" to "PLA", "Fiberon PA6-CF20" to "PA6-CF"), setOf("Snapmaker PLA AUX mine", "PETG"))
        assertEquals(listOf("Custom", "Generic", "Snapmaker", "Polymaker", "Acme"), b.map { it.name }); assertEquals(2, b[0].count); assertEquals(names.toSet(), b.flatMap { x -> x.kinds.flatMap { it.filaments } }.toSet())
        assertEquals(listOf("PLA", "ABS and ASA", "Flexible"), b[1].kinds.map { it.name }); assertEquals("Supports", b[2].kinds.single().name); assertEquals(listOf("PLA", "Nylon and other strong ones"), b[3].kinds.map { it.name })
        assertEquals("Nylon and other strong ones", Brands.kind("Fiberon PPS-GF20", "ABS")); assertEquals("PLA", Brands.kind("Panchroma PLA Matte", "PLA")); assertEquals("Nylon and other strong ones", Brands.kind("Snapmaker Nylon", "PA"))
        assertEquals(listOf("PolyLite PLA"), Brands.search(b, "polymaker pla")); assertEquals(emptyList<String>(), Brands.search(b, "wood"))
        assertEquals("a printer without extras has one group", 1, Brands.of(listOf("A", "B"), emptyMap(), setOf("A", "B")).size)
    }
    @Test fun `an own filament goes before one that comes with the app`() {
        val all = mapOf("My PLA" to "PLA", "Snapmaker PLA Matte" to "PLA", "Generic TPU" to "TPU"); val mine = setOf("My PLA")
        fun pick(type: String, before: String? = null, kind: String = "") = SpoolMatch.pick(Slot(type, null, kind = kind), all, before, "My PLA", mine)
        assertEquals("My PLA", pick("PLA", kind = "Matte")); assertEquals("Snapmaker PLA Matte", pick("PLA", "Snapmaker PLA Matte")); assertEquals("Generic TPU", pick("TPU")); assertEquals("My PLA", pick("PLA", "Generic TPU")); assertNull(pick("ABS"))
    }
}
