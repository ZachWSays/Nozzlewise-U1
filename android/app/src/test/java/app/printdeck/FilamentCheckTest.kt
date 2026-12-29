package app.printdeck

import app.printdeck.FilamentCheck.Match
import app.printdeck.FilamentCheck.Unsure
import app.printdeck.FilamentCheck.Wrong
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FilamentCheckTest {
    private fun file(types: String, weight: String = "[12.5]") = Meta.from(JSONObject("""{"filament_type":"$types","filament_weight":$weight}"""), "a.gcode")
    private fun u1(types: String, exist: String = "[true,true,true,true]", map: String = "[0,1,2,3,0,0]", sub: String = """["Basic","NONE","NONE","NONE"]""") =
        Spools.from(JSONObject("""{"filament_type":$types,"filament_sub_type":$sub,"filament_color_rgba":["FF8800FF","FFFFFFFF","00FF00FF","FFFFFFFF"],"filament_exist":$exist,"extruder_map_table":$map}"""))!!

    /** The slicer goes by what was loaded last while the printer is off; the check before a print doesn't. */
    @Test fun `what was loaded is kept for slicing`() {
        val s = Spools(listOf(Slot("PLA", 0xFF8800, kind = "Matte", vendor = "Generic"), Slot("PETG-CF", 0, tagged = true, spool = 7), Slot("", null, present = false), Slot("", null)), listOf(0, 1, 2, 3))
        assertEquals(s, Spools.from(JSONObject(s.toJson().toString())))
        val off = PrinterState(Printer("u", "U1", "h", 1), Link.Offline, kept = s); assertEquals(s, off.seen); assertNull(off.spools())
        val now = s.copy(slots = s.slots.reversed()); assertEquals(now, off.copy(snap = Snapshot(spools = now), isU1 = true).seen)
        assertNull(PrinterState(Printer("u", "U1", "h", 1)).seen)
    }

    @Test fun `a PLA file is stopped when PCTG is loaded`() {
        val r = FilamentCheck.check(file("PLA"), u1("""["PCTG","PETG","PLA","NONE"]"""))
        assertEquals(Wrong("This file needs PLA in nozzle 1, but PCTG is loaded there. There is PLA in nozzle 3."), r)
        assertTrue(FilamentCheck.check(file("PETG"), u1("""["PCTG","NONE","NONE","NONE"]""")) is Wrong)
        assertTrue(FilamentCheck.check(file("PCTG"), u1("""["PCTG","NONE","NONE","NONE"]""")) is Match)
    }
    @Test fun `only filaments the file really uses count, at the nozzle they go to`() {
        val two = file("PLA;PETG;PLA", "[0, 0, 8.1]")
        assertTrue(FilamentCheck.check(two, u1("""["PCTG","PCTG","PLA","NONE"]""")) is Match)
        assertTrue(FilamentCheck.check(two, u1("""["PCTG","PCTG","PLA","NONE"]""", map = "[0,1,1,3]")) is Wrong)
        val both = file("PLA;PETG", "[3, 4]")
        assertTrue(FilamentCheck.check(both, u1("""["PLA","PETG","NONE","NONE"]""")) is Match)
        assertTrue(FilamentCheck.check(both, u1("""["PETG","PLA","NONE","NONE"]""")).text.lines().size == 2)
    }
    @Test fun `an empty slot is wrong, an unnamed one is only unsure`() {
        assertTrue(FilamentCheck.check(file("PLA"), u1("""["PLA","NONE","NONE","NONE"]""", exist = "[false,true,true,true]")) is Wrong)
        assertTrue(FilamentCheck.check(file("PLA"), u1("""["NONE","PLA","NONE","NONE"]""")) is Unsure)
        assertTrue(FilamentCheck.check(file("PLA"), null) is Unsure); assertTrue(FilamentCheck.check(null, null) is Unsure)
        assertTrue(FilamentCheck.check(file(""), u1("""["PLA","NONE","NONE","NONE"]""")) is Unsure)
        assertTrue(FilamentCheck.check(file("PLA;PETG", "null"), u1("""["PLA","PLA","NONE","NONE"]""")) is Unsure) // two materials, no word on which is used
    }
    @Test fun `variants of one material are the same, look-alike names are not`() {
        for (n in listOf("PLA", "PLA+", "PLA-CF", "Generic PLA", "pla silk", "PLA_Matte")) assertEquals("PLA", FilamentCheck.family(n))
        assertEquals("PCTG", FilamentCheck.family("PCTG")); assertEquals("PC", FilamentCheck.family("PC-ABS")); assertEquals("PETG", FilamentCheck.family("PETG HF")); assertEquals("PET", FilamentCheck.family("PET-CF"))
        assertEquals("PA", FilamentCheck.family("PA6-CF")); assertEquals("PA", FilamentCheck.family("PAHT-CF")); assertEquals("TPU", FilamentCheck.family("TPU 95A"))
    }
    @Test fun `reads spools and colours`() {
        val s = u1("""["PLA","NONE","PETG","NONE"]""", sub = """["CF","NONE","HF","NONE"]""")
        assertEquals(Slot("PLA-CF", 0xFF8800), s.slots[0]); assertEquals(Slot("", null), s.slots[1]); assertEquals("PETG", s.slots[2].type); assertNull(Spools.from(JSONObject("{}")))
        assertEquals(listOf("PLA", "PETG"), file("\\\"PLA\\\";\\\"PETG\\\"", "[1,2]").materials)
    }
    @Test fun `a printer without spool records uses what the person entered`() {
        val one = Snapshot(heaters = listOf(Heater("extruder", 20.0, 0.0), Heater("heater_bed", 20.0, 0.0)))
        val p = Printer("1", "Creator Pro", "h", 7125, loaded = "PCTG"); assertEquals(p, Printer.from(JSONObject(p.toJson().toString())))
        assertEquals(Wrong("This file needs PLA, but PCTG is loaded."), FilamentCheck.check(file("PLA"), PrinterState(p, snap = one).spools()))
        assertTrue(FilamentCheck.check(file("PLA;PCTG", "[0,4]"), PrinterState(p, snap = one).spools()) is Match)
        assertNull(PrinterState(p.copy(loaded = ""), snap = one).spools())
        val blue = p.copy(loadedColour = 0x1E88E5); assertEquals(blue, Printer.from(JSONObject(blue.toJson().toString()))); assertEquals(Slot("PCTG", 0x1E88E5), PrinterState(blue).spools()!!.slots.single()) // also while it is off
        assertEquals(0, Printer.from(JSONObject(p.copy(loadedColour = 0).toJson().toString())).loadedColour); assertNull(PrinterState(p.copy(loaded = "", loadedColour = 0)).spools())
        assertEquals("Silk PLA", SpoolMatch.pick(Slot("Silk PLA", 0x1E88E5), mapOf("Generic PLA" to "PLA", "Silk PLA" to "PLA", "PETG" to "PETG"), null, "Generic PLA"))
        val own = u1("""["PLA","NONE","NONE","NONE"]""") // the printer's own record always wins
        assertEquals(own, PrinterState(p, snap = one.copy(spools = own)).spools())
    }

    @Test fun `a loaded spool finds its preset`() {
        val mine = mapOf("PLA AUX" to "PLA", "PLA NO AUX" to "PLA", "PLA Silk" to "PLA", "PETG" to "PETG", "OVERTURE ASA" to "ASA", "Carbon" to "PETG-CF")
        fun pick(type: String, kind: String = "", before: String? = null, now: String = "PETG") = SpoolMatch.pick(Slot(type, null, kind = kind), mine, before, now)
        assertEquals("PLA Silk", pick("PLA", "Silk")); assertEquals("PLA NO AUX", pick("PLA", "Silk", before = "PLA NO AUX")); assertEquals("PLA NO AUX", pick("PLA", "Matte", now = "PLA NO AUX"))
        assertEquals("PETG", pick("PETG", now = "PLA AUX")); assertEquals("Carbon", pick("PETG-CF", "CF")); assertEquals("a preset that is gone", "OVERTURE ASA", pick("ASA", before = "Old"))
        assertNull(pick("PCTG")); assertNull(pick("")); assertNull("fibre needs its own", pick("PLA-CF", "CF"))
        val s = Spools.from(JSONObject("""{"filament_type":["PLA","PETG"],"filament_sub_type":["Matte","CF"],"filament_vendor":["Snapmaker","NONE"]}"""))!!.slots
        assertEquals(listOf("PLA Matte", "PETG-CF"), s.map { it.words }); assertEquals("Snapmaker", s[0].vendor); assertEquals("", s[1].vendor)
    }

    @Test fun `a loaded spool's colour picks between presets`() {
        val mine = mapOf("3D-Fuel PCTG Pro @Snapmaker U1 (0.4 nozzle)" to "PCTG", "CHCKX PCTG Purple" to "PCTG", "Geeetech PETG Purple (3DFP 4tOzLLBlh)" to "PETG", "PETG" to "PETG", "PLA Silk" to "PLA", "PLA Red" to "PLA")
        fun pick(type: String, rgb: Int?, kind: String = "", now: String = "PLA Silk") = SpoolMatch.pick(Slot(type, rgb, kind = kind), mine, null, now)
        assertEquals("CHCKX PCTG Purple", pick("PCTG", 0x8E24AA)); assertEquals("3D-Fuel PCTG Pro @Snapmaker U1 (0.4 nozzle)", pick("PCTG", 0x000000, now = "CHCKX PCTG Purple"))
        assertEquals("Geeetech PETG Purple (3DFP 4tOzLLBlh)", pick("PETG", 0x8E24AA, now = "PETG")); assertEquals("PETG", pick("PETG", 0xFFFFFF)); assertEquals("PETG", pick("PETG", null, now = "PETG"))
        assertEquals("the variety matters more", "PLA Silk", pick("PLA", 0xE72F1D, "Silk")); assertEquals("PLA Red", pick("PLA", 0xE72F1D))
        for ((name, rgb) in listOf("Black" to 0x080808, "White" to 0xFFFFFF, "Grey" to 0x8C8C8C, "Silver" to 0xC0C0C0, "Red" to 0xE72F1D, "Orange" to 0xFF7F00, "Brown" to 0x7B4A2B, "Yellow" to 0xFFD400, "Green" to 0x2FA84F, "Teal" to 0x009688, "Blue" to 0x2850E0, "Navy" to 0x10205A, "Purple" to 0x6A1B9A, "Pink" to 0xF48FB1))
            assertEquals(name, 1, SpoolMatch.colour("PLA $name", rgb))
        assertEquals(-1, SpoolMatch.colour("PLA Purple", 0x2FA84F)); assertEquals(-1, SpoolMatch.colour("PLA Black", 0xFFFFFF)); assertEquals(0, SpoolMatch.colour("OVERTURE ASA", 0))
    }
}
