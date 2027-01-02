package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ArrangeTest {
    private fun l(vararg s: String) = s.map { Section(it.removeSuffix("|half"), it, half = it.endsWith("|half")) }
    private fun List<Section>.ids() = map { it.id }

    @Test fun `boxes keep the owner's order and size`() {
        val all = l("a", "b", "c", "d"); assertEquals(all, Arrange.order(all, null))
        assertEquals(listOf("d", "c", "b", "a"), Arrange.order(all, listOf("d", "c", "b", "a")).ids()); assertEquals(all.ids(), Arrange.order(all, listOf("gone", "a", "a", "b", "c", "d")).ids())
        assertEquals("a new box follows the one it normally follows", listOf("d", "a", "b", "c"), Arrange.order(all, listOf("d", "a", "c")).ids()); assertEquals(listOf("a", "c", "b", "d"), Arrange.order(all, listOf("c", "b", "d")).ids())
        val sized = Arrange.order(l("a|half", "b|half", "c"), listOf("b", "c|half")); assertEquals(listOf("a", "b", "c"), sized.ids()); assertEquals("a new one keeps its own size", listOf(true, false, true), sized.map { it.half })
        assertFalse("too wide to halve", Arrange.order(listOf(Section("heads", "", fits = false)), listOf("heads|half")).single().half)
    }

    @Test fun `what isn't there keeps its place and size`() {
        assertEquals(listOf("c", "cover|half", "a|half"), Arrange.words(listOf("a", "cover|half", "c"), listOf(Section("c", ""), Section("a", "", half = true))))
        assertEquals(listOf("b", "a"), Arrange.words(null, l("b", "a")))
        assertEquals("one more than before", listOf("c", "b", "a"), Arrange.words(listOf("a", "b"), l("c", "b", "a")))
        assertEquals(listOf("b", "a"), Arrange.merge(listOf("a", "b"), listOf("gone", "b", "a")))
    }

    @Test fun `halves share a row`() {
        fun p(s: String) = Arrange.pack(s.map { it == 'h' }).joinToString(" ") { "${it.row}${it.col}" }
        assertEquals("00 10 11 20", p("fhhf")); assertEquals("00 10 20", p("hfh")); assertEquals("00 01 10 11 20", p("hhhhh")); assertEquals("", p(""))
    }

    @Test fun `the layout is stored with the printer and goes into a backup`() {
        val p = Printer("a", "U1", "h", 7125, layout = mapOf(Arrange.PRINT to listOf("heads", "camera|half"))); assertEquals(p, Printer.from(JSONObject(p.toJson().toString())))
        val old = JSONObject(p.toJson().toString()).apply { remove("layout") }; assertEquals(emptyMap<String, List<String>>(), Printer.from(old).layout)
        val b = Backup.read(Backup.make("2.1.0", 1, listOf(p), JSONObject(), Look(), emptyMap<String, Any>(), emptyList()).toString()); assertEquals(p.layout, b.printers.single().layout)
    }

    @Test fun `only what a printer has is offered`() {
        val one = PrinterState(Printer("c", "Creator", "h", 1), Link.Online, Snapshot(heaters = listOf(Heater("extruder", 20.0, 0.0), Heater("heater_bed", 20.0, 0.0))))
        assertEquals("without a camera there is still the print in 3D", listOf("camera", "job", "buttons", "heat extruder", "heat heater_bed", "filament", "tune", "watching"), Arrange.parts(Arrange.PRINT, one).ids()); assertEquals(listOf(true, true), Arrange.parts(Arrange.PRINT, one).filter { it.id.startsWith("heat") }.map { it.half })
        val four = one.copy(isU1 = true, snap = Snapshot(heaters = listOf("extruder", "extruder1", "extruder2", "extruder3", "heater_bed").map { Heater(it, 20.0, 0.0, true) }, lights = listOf(Light("led cavity", listOf(0.0, 0.0, 0.0, 0.0))), filters = listOf(AirFilter("output_pin filter", false))))
        assertEquals(listOf("camera", "job", "buttons", "heads", "heat heater_bed", "filament", "filter output_pin filter", "light led cavity", "tune", "watching"), Arrange.parts(Arrange.PRINT, four).ids()); assertFalse("a bed alone takes the row", Arrange.parts(Arrange.PRINT, four)[4].half)
        assertEquals(listOf("heads", "heat heater_bed", "move"), Arrange.parts(Arrange.CONTROL, four).ids())
    }

    @Test fun `the slice tab keeps its order on every printer`() {
        val usual = Arrange.slice(4, null).map { it.id }; assertEquals(listOf("bed", "place", "order", "supports", "tower", "basic", "finer", "trials"), usual); assertTrue(Arrange.slice(4, null).none { it.fits })
        assertEquals(listOf("bed", "place", "supports", "basic", "finer", "trials"), Arrange.slice(1, null).map { it.id })
        // Put in order for one nozzle, the boxes that only several nozzles have keep a place.
        val mine = Arrange.words(null, Arrange.move(Arrange.slice(1, null), 2, 0)); assertEquals(listOf("supports", "bed", "place", "basic", "finer", "trials"), mine); assertEquals(usual.toSet(), Arrange.slice(4, mine).map { it.id }.toSet()); assertEquals("supports", Arrange.slice(4, mine).first().id)
        val four = Arrange.words(null, Arrange.move(Arrange.slice(4, null), 4, 0)); assertEquals("tower", four.first()); assertEquals(four, Arrange.words(four, Arrange.slice(1, four)))
    }
}
