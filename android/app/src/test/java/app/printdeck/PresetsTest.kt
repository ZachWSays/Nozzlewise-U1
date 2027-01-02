package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PresetsTest {
    private val assets = File("src/main/assets/slicing")
    private fun own(name: String) = File(assets, name).takeIf(File::exists) ?: File("src/${if (BuildConfig.U1) "u1" else "own"}/assets/slicing/$name")
    private val resolver = PresetResolver(EngineSettings(File(assets, "settings.txt").readText())) { JSONObject(own("$it.json").readText()) }
    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }.toByteArray()
    private fun read(b: ByteArray) = PresetBundle.read(ByteArrayInputStream(b))
    private fun JSONObject.first(k: String) = getJSONArray(k).getString(0)

    // Cut down from what OrcaSlicer 2.5 exports for a printer with its zero in the middle.
    private val three = """["Direct Drive Standard","Direct Drive High Flow","Direct Drive Extra High Flow"]"""
    private val middle = """{"name":"Mine","inherits":"MyKlipper 0.4 nozzle","printer_settings_id":"Mine","printable_area":["-100x-70","100x-70","100x70","-100x70"],"printable_height":"150","support_multi_bed_types":"0","default_bed_type":"",
        "machine_start_gcode":"PRINT_START\nG1 X5 Y5","machine_end_gcode":"PRINT_END","printer_extruder_variant":$three,"printer_extruder_id":["1","1","1"],"nozzle_diameter":["0.4"],"z_hop":["0.2","0.4","0.4"],"z_hop_types":["Spiral Lift","Normal Lift","Normal Lift"],
        "machine_max_speed_x":["400","200","300","300","300","300"],"bed_exclude_area":["0x0"]}"""
    private val process = """{"name":"Fast","inherits":"0.20mm Standard @MyKlipper","print_settings_id":"Fast","outer_wall_speed":["150","200","200"],"enable_overhang_speed":["nil","0","0"],"default_acceleration":["2700","nil","nil"],
        "wall_generator":"classic","print_extruder_variant":$three,"print_extruder_id":["1","1","1"],"some_new_thing":"7","seam_position":"wherever"}"""
    private val base = """{"name":"Base","inherits":"","filament_settings_id":["Base"],"filament_type":["PLA"],"nozzle_temperature":["220","225"],"filament_extruder_variant":["Direct Drive Standard","Direct Drive High Flow"],"filament_z_hop":["nil","nil"],"pressure_advance":["0.03","0.05"]}"""
    private val spool = """{"name":"Spool","inherits":"Base","filament_settings_id":["Spool"],"nozzle_temperature":["210","225"],"filament_extruder_variant":["Direct Drive Standard","Direct Drive High Flow"]}"""
    private val old = """{"name":"Old","inherits":"Generic PETG","filament_settings_id":["Old"],"nozzle_temperature":["251"]}"""
    private val bundle = read(zip("bundle_structure.json" to "{}", "printer/a.json" to middle, "process/b.json" to process, "filament/c.json" to base, "filament/d.json" to spool, "filament/e.json" to old))

    @Test fun `an export becomes one complete profile with the right nozzle's values`() {
        assertEquals(listOf("Base", "Old", "Spool"), bundle.filamentNames)
        val f = resolver.flatten(PresetBundle(JSONObject(bundle.toString())), "Fast", "Spool"); val o = f.json // as kept on the phone
        assertEquals("150", o.getString("outer_wall_speed")); assertEquals("2700", o.getString("default_acceleration")); assertEquals("classic", o.getString("wall_generator"))
        assertEquals("0.2", o.first("z_hop")); assertEquals("Spiral Lift", o.first("z_hop_types")); assertEquals(1, o.getJSONArray("z_hop").length())
        assertEquals("""["400","200"]""", o.getJSONArray("machine_max_speed_x").toString())
        assertEquals("210", o.first("nozzle_temperature")); assertEquals("0.03", o.first("pressure_advance")); assertEquals("nil", o.first("filament_z_hop"))
        assertEquals("0.2", o.getString("layer_height")); assertEquals("350", o.getString("travel_speed")) // from the built-in presets
        assertEquals("High Temp Plate", o.getString("curr_bed_type")); assertEquals(0, o.getJSONArray("bed_exclude_area").length())
        assertEquals(listOf("seam position (wherever)", "some new thing"), f.left); assertFalse(o.has("some_new_thing"))
        assertTrue("built-in value instead", !o.has("seam_position") || o.getString("seam_position") != "wherever")
    }
    @Test fun `presets that were renamed since are found, and ones that aren't there are named`() {
        assertEquals("251", resolver.flatten(bundle, "Fast", "Old").json.first("nozzle_temperature"))
        val lost = read(zip("a.json" to middle, "b.json" to process.replace("0.20mm Standard @MyKlipper", "Somebody's"), "c.json" to base))
        val e = assertThrows(PresetTrouble::class.java) { resolver.flatten(lost, "Fast", "Base") }; assertTrue(e.message!!.contains("Somebody's"))
    }
    @Test fun `a U1 export uses Snapmaker's presets and fills all four nozzles`() {
        val u1 = read(zip("a.json" to """{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)","printer_settings_id":"U1","support_multi_bed_types":"1","default_bed_type":"Textured PEI Plate"}""",
            "b.json" to """{"name":"0.20","inherits":"0.20 Standard @Snapmaker U1 (0.4 nozzle)","print_settings_id":"0.20","sparse_infill_pattern":"gyroid"}""",
            "c.json" to """{"name":"PLA","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["PLA"],"additional_cooling_fan_speed":["50"]}"""))
        val o = resolver.flatten(u1, "0.20", "PLA").json
        assertEquals("""["50","50","50","50"]""", o.getJSONArray("additional_cooling_fan_speed").toString()); assertEquals("gyroid", o.getString("sparse_infill_pattern")); assertEquals("Textured PEI Plate", o.getString("curr_bed_type"))
        for (k in listOf("filament_max_volumetric_speed", "pressure_advance", "nozzle_temperature")) assertEquals("$k: a standard hotend in all four", 1, o.getJSONArray(k).strings().toSet().size.also { assertEquals(k, 4, o.getJSONArray(k).length()) })
        assertEquals("20", o.first("filament_max_volumetric_speed")); assertEquals("0.02", o.first("pressure_advance")); assertEquals("200", o.getString("outer_wall_speed"))
        val high = read(zip("a.json" to """{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)","printer_settings_id":"U1","nozzle_volume_type":["standard","high_flow","standard","standard"]}""",
            "b.json" to """{"name":"0.20","inherits":"0.20 Standard @Snapmaker U1 (0.4 nozzle)","print_settings_id":"0.20"}""", "c.json" to """{"name":"PLA","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["PLA"]}"""))
        assertEquals("""["20","40","20","20"]""", resolver.flatten(high, "0.20", "PLA").json.getJSONArray("filament_max_volumetric_speed").toString())
        val p = SliceProfile(o.toString()); assertNull(p.trouble); assertFalse(p.moved); val c = p.config(); val e = JSONObject(p.forEngine())
        assertEquals("GENERIC_KLIPPER", c.machineTarget); assertEquals(4, c.extruderCount); assertEquals(0.4f, c.nozzleDiameter, 0f)
        assertEquals("""["0.5x1.0","270.5x1.0","270.5x271.0","0.5x271.0"]""", e.getJSONArray("printable_area").toString()) // the order the engine wants
        assertEquals(e.getString("machine_start_gcode"), c.machineStartGcode); assertTrue(c.machineStartGcode.contains("\n;===== date")); assertTrue("line breaks are real", c.machineEndGcode.contains("\nPRINT_END")); assertFalse(c.machineEndGcode.contains("\\n"))
        assertArrayEquals(floatArrayOf(125.5f, 126f), p.place(listOf(Spot(125.5, 126.0))), 0.001f); assertEquals(Bed(0.5, 1.0, 270.5, 271.0, 270.05).wide, p.bed.wide, 1e-9)
        assertTrue("Textured PEI Plate" in PresetStore.plates(o)); assertEquals(65, PresetStore.plateTemp(o, "Textured PEI Plate")); assertTrue(PresetStore.plates(resolver.flatten(bundle, "Fast", "Spool").json).isEmpty())
    }
    @Test fun `presets follow the size of the nozzle and keep what the person changed`() {
        val u1 = read(zip("a.json" to """{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)","printer_settings_id":"U1","nozzle_diameter":["0.4","0.4","0.4","0.4"],"max_layer_height":["0.32","0.32","0.32","0.32"],"retract_length_toolchange":["9","9","9","9"]}""",
            "b.json" to """{"name":"0.20","inherits":"0.20 Standard @Snapmaker U1 (0.4 nozzle)","print_settings_id":"0.20","sparse_infill_pattern":"gyroid","brim_type":"no_brim","layer_height":"0.22","outer_wall_speed":["111","111"]}""",
            "c.json" to """{"name":"PLA","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["PLA"],"nozzle_temperature":["223"],"pressure_advance":["0.05"],"enable_pressure_advance":["1"]}""",
            "d.json" to """{"name":"Tuned","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["Tuned"],"${Findings.SIZES}":{"0.4":{"pressure_advance":["0.03"]},"0.6":{"pressure_advance":["0.011"]}}}"""))
        assertEquals(0.4, resolver.size(u1)!!, 0.0)
        for ((mm, layer, top) in listOf(Triple(0.2, "0.1", "0.14"), Triple(0.6, "0.3", "0.42"), Triple(0.8, "0.4", "0.56"))) {
            val b = resolver.resize(u1, mm, "0.20") { listOf(JSONObject("""{"name":"$it"}""")) }; val t = Inside.trim(mm)
            assertEquals("U1", b.name); assertEquals(mm, b.size!!, 0.0); assertTrue("$t: ${b.processNames}", b.processNames.size >= 3 && b.start in b.processNames); assertTrue("Snapmaker U1 ($t nozzle)" in b.filamentNames)
            val o = resolver.flatten(b, b.start!!, "PLA").json
            assertEquals(List(4) { t }, o.getJSONArray("nozzle_diameter").strings()); assertEquals(layer, Inside.trim(o.getString("layer_height").toDouble())); assertEquals(top, o.first("max_layer_height")); assertEquals("9", o.first("retract_length_toolchange"))
            assertEquals("gyroid", o.getString("sparse_infill_pattern")); assertEquals("no_brim", o.getString("brim_type")); assertNotEquals("111", o.getString("outer_wall_speed")); assertEquals("223", o.first("nozzle_temperature"))
            assertNotEquals("0.05", o.first("pressure_advance")); assertTrue(o.getString("outer_wall_line_width").toDouble() > mm * 0.9); assertEquals(mm.toFloat(), SliceProfile(o.toString()).also { assertNull(it.trouble) }.config().nozzleDiameter, 0f)
            if (mm == 0.2) assertEquals("2", o.first("filament_max_volumetric_speed")); if (mm == 0.6) assertEquals("0.011", resolver.flatten(b, b.start!!, "Tuned").json.first("pressure_advance"))
            assertTrue(Inside.layers(o).size >= 4)
        }
        assertEquals("0.03", resolver.flatten(u1, "0.20", "Tuned").json.first("pressure_advance")); assertEquals("0.05", resolver.flatten(u1, "0.20", "PLA").json.first("pressure_advance"))
        // A printer without presets of its own for each size: the speeds set for it stay.
        for ((mm, layer) in listOf(0.2 to "0.12", 0.6 to "0.28", 0.8 to "0.4")) {
            val b = resolver.resize(bundle, mm, "Fast") { emptyList() }; val o = resolver.flatten(b, b.start!!, "Spool").json
            assertEquals(Inside.trim(mm), o.first("nozzle_diameter")); assertEquals("$mm ${b.processNames}", layer, Inside.trim(o.getString("layer_height").toDouble())); assertEquals("150", o.getString("outer_wall_speed")); assertEquals("-100x-70", o.first("printable_area")); assertNull(SliceProfile(o.toString()).trouble)
        }
        // And one that stands entirely on its own.
        val alone = JSONObject(resolver.flatten(bundle, "Fast", "Spool").json.toString()).put("inherits", ""); fun made(k: String, n: String) = JSONObject(alone.toString()).put("name", n).put(k, n).apply { if (k != "printer_settings_id") remove("nozzle_diameter"); if (k == "filament_settings_id") { remove("layer_height"); remove("line_width") } }
        val c = PresetBundle(JSONObject().put("machine", made("printer_settings_id", "M")).put("process", JSONArray(listOf(made("print_settings_id", "P").put("line_width", "0.42")))).put("filament", JSONArray(listOf(made("filament_settings_id", "F")))))
        resolver.flatten(resolver.resize(c, 0.6, null) { emptyList() }, "P", "F").json.let { assertEquals("0.6", it.first("nozzle_diameter")); assertEquals("0.3", it.getString("layer_height")); assertEquals("0", it.getString("line_width")) }
    }
    @Test fun `the nozzles that are really fitted decide which speeds and flows are used`() {
        fun j(l: List<String>) = org.json.JSONArray(l).toString()
        for (stated in listOf("", """"nozzle_volume_type":["high_flow","high_flow","high_flow","high_flow"]""")) {
            val u1 = read(zip("a.json" to """{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)","printer_settings_id":"U1"${if (stated.isEmpty()) "" else ",$stated"}}""",
                "b.json" to """{"name":"0.20","inherits":"0.20 Standard @Snapmaker U1 (0.4 nozzle)","print_settings_id":"0.20"}""", "c.json" to """{"name":"PLA","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["PLA"]}""", "d.json" to """{"name":"Two","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["Two"],"nozzle_temperature":["211"]}"""))
            fun got(high: Set<Int>, used: Set<Int>, vararg f: String) = resolver.flatten(u1, "0.20", f.toList().ifEmpty { listOf("PLA") }, Heads(List(4) { it in high }, used)).json
            got(setOf(1), setOf(1)).let { o -> assertEquals(j(listOf("20", "40", "20", "20")), j(o.getJSONArray("filament_max_volumetric_speed").strings())); assertEquals(listOf("0.02", "0.024", "0.02", "0.02"), o.getJSONArray("pressure_advance").strings()); assertEquals("500", o.getString("outer_wall_speed")); assertNull(SliceProfile(o.toString()).trouble) }
            assertEquals("200", got(setOf(1), setOf(0)).getString("outer_wall_speed")); assertEquals("the slower of two that print together", "200", got(setOf(1), setOf(0, 1)).getString("outer_wall_speed")); assertEquals("500", got(setOf(1, 3), setOf(1, 3)).getString("outer_wall_speed"))
            got(emptySet(), setOf(2)).let { o -> assertEquals(List(4) { "20" }, o.getJSONArray("filament_max_volumetric_speed").strings()); assertEquals("200", o.getString("outer_wall_speed")) }
            got(setOf(3), setOf(0, 3), "PLA", "PLA", "PLA", "Two").let { o -> assertEquals(listOf("20", "20", "20", "40"), o.getJSONArray("filament_max_volumetric_speed").strings()); assertEquals(listOf("220", "220", "220", "211"), o.getJSONArray("nozzle_temperature").strings()) }
        }
    }
    @Test fun `the bed is never left cold because a preset says nothing about the usual plate`() {
        val b = read(zip("a.json" to """{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)","printer_settings_id":"U1"}""", "b.json" to """{"name":"0.20","inherits":"0.20 Standard @Snapmaker U1 (0.4 nozzle)","print_settings_id":"0.20"}""",
            "c.json" to """{"name":"A","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["A"],"hot_plate_temp":["61"],"hot_plate_temp_initial_layer":["62"],"textured_plate_temp":["0"],"textured_plate_temp_initial_layer":["0"]}""", "d.json" to """{"name":"B","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["B"]}"""))
        val o = resolver.flatten(b, "0.20", listOf("A", "B", "A", "B")).json; assertEquals("Textured PEI Plate", o.getString("curr_bed_type")); assertEquals(listOf("62", "65", "62", "65"), o.getJSONArray("textured_plate_temp_initial_layer").strings()); assertEquals("61", o.getJSONArray("textured_plate_temp").getString(0))
        if (BuildConfig.U1) org.json.JSONArray(File("src/u1/assets/slicing/ready.json").readText()).let { r -> for (i in 0 until r.length()) PresetBundle(r.getJSONObject(i)).let { x -> for (f in x.filamentNames) resolver.flatten(x, x.processNames.first(), f).json.let { p -> assertTrue("${x.name} $f", PresetStore.plateTemp(p, p.getString("curr_bed_type")) >= 30); assertFalse(f, "min_vitri" in p.getString("machine_start_gcode")); assertNull(SliceProfile(p.toString()).trouble) } } }
    }
    @Test fun `what newer slicers work out for the printer's own code is filled in`() {
        val g = "{if min_vitrification_temperature <= 50}cool{endif} {(nozzle_volume_type[filament_map[1]-1] == 1 ? \\\"high_flow\\\" : \\\"standard\\\")}{nozzle_volume_type[filament_map[0]-1]}"
        val b = read(zip("a.json" to """{"name":"U1","inherits":"Snapmaker U1 (0.4 nozzle)","printer_settings_id":"U1","machine_start_gcode":"$g"}""", "b.json" to """{"name":"0.20","inherits":"0.20 Standard @Snapmaker U1 (0.4 nozzle)","print_settings_id":"0.20"}""",
            "c.json" to """{"name":"PLA","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["PLA"],"temperature_vitrification":["45"]}""", "d.json" to """{"name":"Other","inherits":"Snapmaker PLA SnapSpeed @U1","filament_settings_id":["Other"],"temperature_vitrification":["90"]}"""))
        fun got(used: Set<Int>) = resolver.flatten(b, "0.20", listOf("PLA", "Other", "Other", "Other"), Heads(listOf(false, true, false, false), used)).json.getString("machine_start_gcode")
        assertEquals("{if 45 <= 50}cool{endif} {(1 == 1 ? \"high_flow\" : \"standard\")}{0}", got(setOf(0, 1))); assertTrue(got(setOf(1, 2)).startsWith("{if 90 <= 50}")); assertTrue(resolver.flatten(b, "0.20", "PLA").json.getString("machine_start_gcode").startsWith("{if 45 "))
    }
    @Test fun `filaments that wear a nozzle are known by what they ask for or by name`() {
        val soft = JSONObject("""{"required_nozzle_HRC":["3","40"]}"""); assertFalse(Fitted.wears(soft, 0, "Generic PLA", "PLA")); assertTrue(Fitted.wears(soft, 1, "Generic PLA", "PLA"))
        for (n in listOf("PETG-CF", "PA6-GF", "PLA Glow", "Wood PLA")) assertTrue(n, Fitted.wears(JSONObject(), 0, n, "PLA")); assertTrue(Fitted.wears(JSONObject(), 0, "Mine", "PET-CF")); assertFalse(Fitted.wears(JSONObject(), 0, "PLA Silk", "PLA"))
    }
    @Test fun `a bed with its zero in the middle is moved for the engine and moved back`() {
        val o = resolver.flatten(bundle, "Fast", "Spool").json; val p = SliceProfile(o.toString()); val e = JSONObject(p.forEngine())
        assertTrue(p.moved); assertNull(p.trouble)
        assertEquals("""["0.0x0.0","200.0x0.0","200.0x140.0","0.0x140.0"]""", e.getJSONArray("printable_area").toString()); assertEquals(200f, p.config().bedSizeX, 0f)
        assertEquals(e.getString("machine_start_gcode"), p.config().machineStartGcode)
        val a = File.createTempFile("engine", null); val b = File.createTempFile("printer", null)
        a.writeText(p.config().machineStartGcode + "\nG1 X100 Y70 Z.3 F9000\nG1 X99.5 Y.25 E.5 ; X1 Y1\nG2 X110.001 Y70 I1.5 J-2 E.1\nG92 E0\nG1 Z5\nM204 S100\n;X5 Y5\nSET_X X5\n" + p.config().machineEndGcode + "\n; printable_area = 0x0,200x0,200x140,0x140\n; machine_end_gcode = ${p.config().machineEndGcode.replace("\n", "\\n")}\n")
        p.putBack(a, b)
        assertEquals("PRINT_START\nG1 X5 Y5\nG1 X0 Y0 Z.3 F9000\nG1 X-0.5 Y-69.75 E.5 ; X1 Y1\nG2 X10.001 Y0 I1.5 J-2 E.1\nG92 E0\nG1 Z5\nM204 S100\n;X5 Y5\nSET_X X5\nPRINT_END\n; printable_area = -100x-70,100x-70,100x70,-100x70\n; machine_end_gcode = PRINT_END\n", b.readText())
        a.delete(); b.delete()
        assertNotNull(SliceProfile(JSONObject(o.toString()).put("machine_start_gcode", "LINE X={first_layer_print_min[0]}").toString()).trouble)
        assertNotNull(SliceProfile(JSONObject(o.toString()).put("layer_change_gcode", "G1 X0 Y0").toString()).trouble)
        assertNotNull(SliceProfile(JSONObject(o.toString()).put("gcode_flavor", "marlin").toString()).trouble)
    }
    @Test fun `supports change only what was chosen`() {
        val o = resolver.flatten(bundle, "Fast", "Spool").json
        fun JSONObject.support() = keys().asSequence().filter { "support" in it }.associateWith { get(it).toString() }
        assertEquals("nothing chosen", o.toString(), Supports().into(o).toString()); assertEquals(Supports(false, false, false, 30, bore = "none"), Supports().with(o))
        // Counterbore holes have nothing to do with supports being on.
        Supports(bore = "sacrificiallayer").into(o).let { assertEquals("sacrificiallayer", it.getString("counterbore_hole_bridging")); assertEquals("0", it.getString("enable_support")) }
        for (tree in listOf(true, false)) assertEquals(if (tree) "tree(manual)" else "normal(manual)", Supports(on = true, tree = tree, only = true).into(o).getString("support_type"))
        val tree = Supports(on = true, tree = true, bedOnly = true, angle = 45).into(o)
        assertEquals("1", tree.getString("enable_support")); assertEquals("tree(auto)", tree.getString("support_type")); assertEquals("1", tree.getString("support_on_build_plate_only")); assertEquals("45", tree.getString("support_threshold_angle"))
        assertEquals("0", o.getString("enable_support"))
        val own = JSONObject(o.toString()).put("enable_support", "1").put("support_type", "tree(manual)").put("support_style", "tree_slim").put("support_filament", "2")
        assertEquals("0", Supports(on = false).into(own).getString("enable_support"))
        Supports().into(own).support().let { assertEquals("tree(auto)", it["support_type"]); assertEquals("tree_slim", it["support_style"]); assertEquals("0", it["support_filament"]) }
        assertEquals("default", Supports(tree = false).into(own).getString("support_style"))
        val known = EngineSettings(File(assets, "settings.txt").readText()); for (k in listOf("support_type" to "tree(auto)", "support_type" to "normal(auto)", "support_style" to "default")) assertTrue(k.second in known[k.first]!!.choices)
        assertEquals("PLA", resolver.material(bundle, "Spool")); assertEquals("PETG", resolver.material(bundle, "Old"))
    }
    @Test fun `supports can have nozzles of their own`() {
        fun p(vararg types: String) = JSONObject().put("nozzle_diameter", JSONArray(List(types.size) { "0.4" })).put("filament_type", JSONArray(types.toList())).put("support_type", "tree(auto)").put("support_top_z_distance", "0.2")
        val s = Supports(on = true, tree = true, face = 1); val o = s.into(p("PETG", "PLA", "PETG")); assertEquals("0", o.getString("support_filament")); assertEquals("2", o.getString("support_interface_filament")); assertEquals(setOf(1), Supports.named(o)); assertEquals(setOf(1), s.nozzles(o, 3))
        assertTrue(Supports.close(o, setOf(0))); assertEquals("0", o.getString("support_top_z_distance"))
        // The same family, or the model's own nozzle: the gap stays.
        for (x in listOf(s.into(p("PLA", "PLA Silk")) to setOf(0), s.into(p("PETG", "PLA")) to setOf(0, 1), s.into(p("ABS", "PLA")) to setOf(0))) { assertFalse(Supports.close(x.first, x.second)); assertEquals("0.2", x.first.getString("support_top_z_distance")) }
        assertTrue("made for supports", Supports.close(s.into(p("ABS", "PLA").put("filament_is_support", JSONArray(listOf("0", "1")))), setOf(0)))
        // What clings to neither the model nor its own supports is printed with care, and the model is left alone.
        fun full(face: String, t: Int, low: Int, high: Int, fan: Int) = p("PLA", face).put("nozzle_temperature", JSONArray(listOf("220", "$t"))).put("nozzle_temperature_range_low", JSONArray(listOf("190", "$low"))).put("nozzle_temperature_range_high", JSONArray(listOf("240", "$high"))).put("fan_min_speed", JSONArray(listOf("80", "$fan"))).put("filament_max_volumetric_speed", JSONArray(listOf("20", "12"))).put("support_interface_speed", "80").put("support_interface_top_layers", "2").put("layer_height", "0.2")
        fun JSONObject.at(k: String) = getJSONArray(k).strings()
        for ((made, want) in listOf(full("PETG", 235, 220, 250, 80) to ("245" to "40"), full("PCTG", 240, 250, 260, 25) to ("250" to "25"), full("PCTG", 255, 250, 260, 25) to ("255" to "25"), full("PETG", 248, 220, 250, 40) to ("248" to "40"))) {
            val x = s.into(made); assertTrue(Supports.close(x, setOf(0))); assertEquals(listOf("220", want.first), x.at("nozzle_temperature")); assertEquals(listOf("80", want.second), x.at("fan_min_speed")); assertEquals(listOf("20", "3"), x.at("filament_max_volumetric_speed")); assertEquals("30", x.getString("support_interface_speed")); assertEquals("2", x.getString("support_interface_top_layers"))
            val off = s.copy(gentle = false).into(made); assertTrue(Supports.close(off, setOf(0))); assertEquals(made.at("nozzle_temperature"), off.at("nozzle_temperature")); assertEquals("80", off.getString("support_interface_speed")); assertEquals("2", off.getString("support_interface_top_layers")); assertTrue(off.keys().asSequence().none { "nozzlewise" in it })
        }
        full("PETG", 235, 220, 250, 80).put("support_interface_speed", "20").put("support_interface_top_layers", "5").let { val x = s.into(it); Supports.close(x, setOf(0)); assertEquals("20", x.getString("support_interface_speed")); assertEquals("5", x.getString("support_interface_top_layers")) }
        full("PLA", 220, 190, 240, 80).put("filament_is_support", JSONArray(listOf("0", "1"))).let { val x = s.into(it.put("filament_type", JSONArray(listOf("ABS", "PLA")))); assertTrue(Supports.close(x, setOf(0))); assertEquals(listOf("220", "220"), x.at("nozzle_temperature")); assertEquals("30", x.getString("support_interface_speed")) }
        s.copy(base = 1).into(full("PETG", 235, 220, 250, 80)).let { assertTrue(Supports.close(it, setOf(0))); assertEquals(listOf("220", "235"), it.at("nozzle_temperature")) } // it stands on its own kind then
        s.into(p("PLA", "PLA Silk")).let { val was = it.toString(); assertFalse(Supports.close(it, setOf(0))); assertEquals(was, it.toString()) }
        assertEquals("one nozzle", "0", s.into(p("PETG")).getString("support_interface_filament")); assertEquals(emptySet<Int>(), Supports.named(s.copy(on = false).into(p("PETG", "PLA")))); assertEquals(emptySet<Int>(), s.nozzles(p("PETG"), 1))
    }
    @Test fun `files that aren't a printer export are refused with a reason`() {
        assertThrows(PresetTrouble::class.java) { read("not a zip".toByteArray()) }
        assertThrows(PresetTrouble::class.java) { read(zip("filament/c.json" to base)) }
        assertThrows(PresetTrouble::class.java) { read(zip("a.json" to middle)) }
        assertThrows(PresetTrouble::class.java) { read(zip("a.json" to " ".repeat(5 shl 20))) }
    }
    @Test fun `no list is left with one value per kind of hotend, whichever built-in filament is used`() {
        for (which in listOf("snapmaker" to "Snapmaker U1 (0.4 nozzle)", "orca" to "MyKlipper 0.4 nozzle")) {
            val names = JSONObject(own("${which.first}.json").readText()).getJSONObject("filament").keys().asSequence().filter { "@" in it }.toList()
            val process = if (which.first == "orca") "0.20mm Standard @MyKlipper" else "0.20 Standard @Snapmaker U1 (0.4 nozzle)"
            val b = PresetBundle(JSONObject().put("machine", JSONObject("""{"name":"P","inherits":"${which.second}"}""")).put("process", JSONArray().put(JSONObject().put("name", "Q").put("inherits", process)))
                .put("filament", JSONArray(names.map { JSONObject().put("name", "my $it").put("inherits", it) })))
            for (n in names) {
                val o = resolver.flatten(b, "Q", "my $n").json; val nozzles = o.getJSONArray("nozzle_diameter").length()
                for (k in o.keys()) (o.get(k) as? JSONArray)?.takeIf { k.startsWith("filament_") || "temp" in k || "fan" in k || k == "pressure_advance" }?.let { assertEquals("$n: $k", nozzles, it.length()) }
            }
        }
    }
    @Test fun `a filament that says little still counts for every nozzle`() {
        val b = PresetBundle(JSONObject().put("machine", JSONObject("""{"name":"P","inherits":"Snapmaker U1 (0.4 nozzle)"}""")).put("process", JSONArray().put(JSONObject("""{"name":"Q","layer_height":"0.2"}""")))
            .put("filament", JSONArray().put(JSONObject("""{"name":"Alone","filament_type":["PETG"],"nozzle_temperature":["235"],"fan_max_speed":["40"]}"""))))
        val o = resolver.flatten(b, "Q", "Alone").json
        fun all(k: String) = o.getJSONArray(k).let { a -> List(a.length()) { a.getString(it) } }
        assertEquals(List(4) { "1.75" }, all("filament_diameter")); assertEquals(List(4) { "235" }, all("nozzle_temperature")); assertEquals(List(4) { "40" }, all("fan_max_speed")) // its own values stay
    }

    /** Not a check: writes complete profiles for tools outside the app when PRESETS names a folder of exports. */
    @Test fun `write out profiles`() {
        val dir = File(System.getenv("PRESETS") ?: return)
        dir.listFiles { f -> f.name.endsWith(".orca_printer") }!!.forEach { f ->
            val b = f.inputStream().use(PresetBundle::read)
            for (p in b.processNames) for (s in b.filamentNames) {
                val r = resolver.flatten(b, p, s); val out = File(dir, "${f.nameWithoutExtension}/$p/$s").apply { mkdirs() }; val sp = SliceProfile(r.json.toString())
                File(out, "true.json").writeText(r.json.toString()); File(out, "engine.json").writeText(sp.forEngine()); File(out, "left.txt").writeText(r.left.joinToString("\n") + "\ntrouble: ${sp.trouble}\n")
                File(out, "facts").writeText(sp.config().run { "$bedSizeX $bedSizeY $maxPrintHeight $nozzleDiameter $extruderCount ${sp.left} ${sp.front}" }); File(out, "start").writeText(sp.config().machineStartGcode); File(out, "end").writeText(sp.config().machineEndGcode)
                File(out, "output.gcode").takeIf { it.exists() }?.let { g -> sp.putBack(g, File(out, "finished.gcode")) }
            }
        }
    }

    @Test fun `layer height and brim for one model`() {
        val p = JSONObject("""{"layer_height":"0.2","brim_type":"no_brim","brim_width":"5","spiral_mode":"1","nozzle_diameter":["0.4","0.4"],"min_layer_height":["0.08","0.08"],"max_layer_height":["0.32","0.28"]}""")
        val o = Inside(walls = 4, layer = 0.12, brim = "outer_only", brimWidth = 8.0).into(p); assertEquals("0.12", o.getString("layer_height")); assertEquals("outer_only", o.getString("brim_type")); assertEquals("8", o.getString("brim_width")); assertTrue("also for a vase, whose walls stay", !o.has("wall_loops"))
        assertEquals(listOf(0.08, 0.12, 0.16, 0.2, 0.24, 0.28), Inside.layers(p)); assertEquals(listOf(0.12, 0.18, 0.24, 0.3, 0.36, 0.42), Inside.layers(JSONObject("""{"nozzle_diameter":["0.6"],"max_layer_height":["0"]}""")))
        assertEquals("the engine knows them all", emptyList<String>(), Inside.brims.map { it.first } - File("src/main/assets/slicing/settings.txt").readLines().first { it.startsWith("brim_type") }.substringAfter("= ").split('|').toSet())
    }

    @Test fun `walls and infill for one model`() {
        val p = JSONObject("""{"wall_loops":"3","sparse_infill_density":"12.5%","sparse_infill_pattern":"tpmsd","spiral_mode":"0"}""")
        assertEquals("nothing chosen", p.toString(), Inside().into(p).toString()); assertEquals(Inside(3, 13, "tpmsd", 0.2, "auto_brim", 0.0, 3, 3, seam = "aligned"), Inside().with(p))
        val o = Inside(infill = 40).into(p); assertEquals("40%", o.getString("sparse_infill_density")); assertEquals("3", o.getString("wall_loops")); assertEquals("tpmsd", o.getString("sparse_infill_pattern"))
        val all = Inside(5, 0, "gyroid").into(p); assertEquals("5", all.getString("wall_loops")); assertEquals("0%", all.getString("sparse_infill_density")); assertEquals("gyroid", all.getString("sparse_infill_pattern"))
        val vase = JSONObject("""{"wall_loops":"1","sparse_infill_density":"0%","spiral_mode":"1"}"""); assertEquals("a vase stays one", vase.toString(), Inside(4, 20, "grid").into(vase).toString())
        val known = File("src/main/assets/slicing/settings.txt").readLines().first { it.startsWith("sparse_infill_pattern") }.substringAfter("= ").split('|')
        assertTrue("the engine knows them all", known.containsAll(Inside.patterns.map { it.first })); assertEquals("Tpmsd", Inside.name("tpmsd"))
    }

    @Test fun `solid layers are what is chosen, and shown as the process really prints them`() {
        val p = JSONObject("""{"layer_height":"0.2","nozzle_diameter":["0.4"],"top_shell_layers":"3","top_shell_thickness":"1.0","bottom_shell_layers":"3","bottom_shell_thickness":"0"}""")
        Inside().with(p).let { assertEquals(5, it.top); assertEquals(3, it.bottom) }; assertEquals(9, Inside(layer = 0.12).with(p).top); assertEquals(0, Inside(top = 0).with(p).top)
        val o = Inside(top = 2).into(p); assertEquals("2", o.getString("top_shell_layers")); assertEquals("0", o.getString("top_shell_thickness")); assertEquals(2, Inside().with(o).top); assertEquals("3", o.getString("bottom_shell_layers"))
        p.put("top_shell_layers", "0"); assertEquals(0, Inside().with(p).top)
        val vase = JSONObject("""{"spiral_mode":"1","top_shell_layers":"0","bottom_shell_layers":"3"}"""); Inside(top = 4, bottom = 6).into(vase).let { assertEquals("0", it.getString("top_shell_layers")); assertEquals("6", it.getString("bottom_shell_layers")) }
    }

    @Test fun `a nozzle waits over the chute, and only where that is safe`() {
        fun made(change: String, sequence: String, nozzles: Int = 4): List<String> {
            val p = SliceProfile(JSONObject(resolver.flatten(bundle, "Fast", "Spool").json.toString()).put("nozzle_diameter", JSONArray(List(nozzles) { "0.4" })).put("change_filament_gcode", change).put("print_sequence", sequence).toString())
            val a = File.createTempFile("chute", ".gcode"); val b = File.createTempFile("chute", ".gcode"); a.writeText(listOf("M109 S220 T0", "T0", ";LAYER_CHANGE", "G1 X100 Y100 E1", "M109 S220 T0", "M109 S245 T1", "M400", "T1", "M109 S245 T1", "G1 X100 Y100 E1", "M109 S245").joinToString("\n")); p.putBack(a, b); return b.readLines().filter { it.startsWith("M") || it.startsWith("T") }
        }
        val plain = listOf("M109 S220 T0", "T0", "M109 S220 T0", "M109 S245 T1", "M400", "T1", "M109 S245 T1", "M109 S245"); val u1 = "T[next_extruder]\nSM_PRINT_PREEXTRUDE_FILAMENT INDEX=[next_extruder]"
        assertEquals(plain.take(3) + "MOVE_TO_DISCARD_FILAMENT_POSITION" + plain[3] + "MOVE_TO_XY_IDLE_POSITION_EXTRUDER" + plain.drop(4), made(u1, "by layer"))
        assertEquals("finished models may be in the way", plain, made(u1, "by object")); assertEquals("not a U1", plain, made("T[next_extruder]", "by layer")); assertEquals("one nozzle", plain, made(u1, "by layer", 1))
    }
}
