package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GaugeTest {
    private fun read(s: String) = File.createTempFile("gauge", ".gcode").let { f -> try { f.writeText(s); Toolpath.read(f, true)!! } finally { f.delete() } }
    private val text = """G90
M83
M204 S1000
M106 S127.5
;LAYER_CHANGE
;TYPE:Outer wall
;WIDTH:0.42
;HEIGHT:0.2
G1 Z.2 F600
G1 X0 Y0 F6000
G1 X60 Y0 E1 F3000
M104 S230 T0
M107
SET_PRESSURE_ADVANCE ADVANCE=0.035
G1 X60 Y60 E2
;LAYER_CHANGE
G1 Z.4
M106 P2 S255
;HEIGHT:0.1
G1 X0 Y60 E1 F1200
; estimated printing time (normal mode) = 1m 0s
; nozzle_temperature_initial_layer = 215,200
"""
    @Test fun `each line knows how it is printed`() {
        val p = read(text); val g = p.gauge!!; fun all(r: Ramp) = List(p.total) { g.of(p, it, p.layerOf(it), r) }
        assertEquals(listOf(50.0, 50.0, 20.0), all(Ramp.Speed)); assertEquals(listOf(215.0, 230.0, 230.0), all(Ramp.Heat)); assertEquals(listOf(50.0, 0.0, 0.0), all(Ramp.Fan)); assertEquals(listOf(0.0, 0.035, 0.035), all(Ramp.Advance)); assertEquals(listOf(0.2, 0.2, 0.1), all(Ramp.High))
        assertEquals(2.405 / 60 * 50, all(Ramp.Flow)[0], 0.01); assertEquals(2 * all(Ramp.Flow)[0], all(Ramp.Flow)[1], 0.01); assertTrue(all(Ramp.Pull).all { it == 1000.0 })
        // The time is shared out over the layers, as long as the slicer says it takes.
        val t = all(Ramp.Time); assertTrue("$t", t[0] == t[1] && t[0] + t[2] <= 60.01 && t[2] > 5); assertNull(Toolpath.read(File.createTempFile("gauge", ".gcode").apply { writeText(text); deleteOnExit() })!!.gauge)
    }
    @Test fun `the scale goes from the lowest to the highest and names few values one by one`() {
        val p = read(text); val s = Shades.of(p, Ramp.Speed)!!; assertEquals(20.0 to 50.0, s.low to s.high); assertEquals(listOf(50.0, 20.0), s.few); assertEquals(listOf(-1, -1, 0), List(3) { s.chunks[0].get(it).toInt() })
        assertEquals(50.0, s.lows[0], 0.0); assertEquals(20.0, s.highs[1], 0.0); assertNull(Shades.of(p, Ramp.Kinds)); assertEquals(Ramp.all.first(), Ramp.at(0.0)); assertEquals(Ramp.all.last(), Ramp.at(1.0)); assertEquals(Ramp.COLORS, Ramp.all.size)
        assertEquals("1m 5s", Ramp.Time.words(65.0)); assertEquals("0.20", Ramp.High.words(0.2))
    }
    @Test fun `a new filament starts like the one its name says`() {
        val l = listOf("Generic PLA @System", "Generic PETG @System", "Elegoo PLA @U1", "Elegoo Rapid PETG @U1", "Elegoo PETG-CF @U1", "Overture PETG @U1")
        assertEquals("Elegoo Rapid PETG @U1", Brands.closest("Elegoo Rapid PETG Black", l)); assertEquals("Generic PETG @System", Brands.closest("Geeetech petg", l)); assertEquals("Elegoo PETG-CF @U1", Brands.closest("Elegoo PETG-CF", l)); assertNull(Brands.closest("Something nice", l))
    }
    @Test fun `calibrations are ticked off for the size they were done with`() {
        val o = JSONObject("""{"nozzlewise_sizes":{"0.4":{"pressure_advance":["0.03"]}}}"""); Findings.add(o, Trial.Heat, "0.4"); Findings.add(o, Trial.Flow, "0.6"); Findings.add(o, Trial.Flow, "0.6")
        assertEquals(setOf(Trial.Heat, Trial.Advance), Findings.done(o, "0.4")); assertEquals(setOf(Trial.Heat, Trial.Flow), Findings.done(o, "0.6")); assertEquals(2, o.getJSONArray(Findings.DONE).length())
    }
    @Test fun `a filament reads the same on every device, and a hidden box stays hidden`() {
        assertEquals(Shared.plain(JSONObject("""{"b":["1","x\"y"],"a":{"d":2,"c":"3"}}""")), Shared.plain(JSONObject("""{"a":{"c":"3","d":2},"b":["1","x\"y"]}""")))
        val off = Arrange.slice(4, null).map { if (it.id == "trials") it.copy(off = true) else it }; val w = Arrange.words(null, off); assertEquals("trials|off", w.last()); assertTrue(Arrange.slice(4, w).last().off); assertEquals(w, Arrange.words(w, Arrange.slice(1, w)))
    }
}
