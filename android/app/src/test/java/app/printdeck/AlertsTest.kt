package app.printdeck

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class AlertsTest {
    private fun snap(p: Phase, state: String = "wait_insert", error: String = Feeder.OK, faults: List<Fault> = emptyList()) = Snapshot(phase = p, faults = faults, feeders = mapOf(1 to Feeder(state, error)))
    private fun kinds(e: List<Event>) = e.map { it.kind }

    @Test fun `an unload is said once and the window goes when the filament is out`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Idle, "load_finish"), 0)
        assertTrue(w.onReading(snap(Phase.Idle, "unload_heating"), 1_000).isEmpty())
        val e = w.onReading(snap(Phase.Idle, "unload_finish"), 2_000).single(); assertEquals(Kind.Hands, e.kind); assertTrue("feeder 2" in e.text)
        assertTrue(w.onReading(snap(Phase.Idle, "unload_finish"), 3_000).isEmpty())
        val a = Alert.of("p", e)!!; assertFalse(a.over(snap(Phase.Idle, "unload_finish"))); assertTrue(a.over(snap(Phase.Idle, "wait_insert"))); assertFalse(a.over(Snapshot(phase = Phase.Down)))
    }

    @Test fun `what the printer does by itself after a print is not asked about`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing, "load_finish"), 0)
        assertTrue(w.onReading(snap(Phase.Printing, "unload_finish"), 1).isEmpty())
        assertEquals(listOf(Kind.Finished), kinds(w.onReading(snap(Phase.Complete, "unload_finish"), 2))); assertTrue(w.onReading(snap(Phase.Complete, "unload_finish"), 3).isEmpty())
    }

    @Test fun `a feeder that fails is one window, whichever way it is told first`() {
        val f = listOf(Fault("feed", "Feeder 2 failed")); val w = PrintWatcher(); w.onReading(snap(Phase.Idle), 0)
        val e = w.onReading(snap(Phase.Idle, "load_fail", "no_filament"), 100_000).single(); assertEquals(Until.Retry, e.until); assertTrue("Loading nozzle 2" in e.title)
        assertTrue(w.onReading(snap(Phase.Idle, "load_fail", "no_filament", faults = f), 104_000).isEmpty())
        val v = PrintWatcher(); v.onReading(snap(Phase.Idle), 0); assertEquals(1, v.onReading(snap(Phase.Idle, faults = f), 100_000).size); assertTrue(v.onReading(snap(Phase.Idle, "load_fail", "no_filament", faults = f), 104_000).isEmpty())
        val a = Alert.of("p", e)!!; assertFalse(a.over(snap(Phase.Idle, "load_fail", "no_filament"))); assertTrue(a.over(snap(Phase.Idle, "load_feeding")))
    }

    @Test fun `windows go away when they no longer hold`() {
        fun a(u: Until, what: String = "") = Alert("p", "t", "x", u, what)
        assertTrue(a(Until.Resumed).over(snap(Phase.Printing))); assertFalse(a(Until.Resumed).over(snap(Phase.Paused)))
        assertTrue(a(Until.NewPrint).over(snap(Phase.Printing))); assertFalse(a(Until.NewPrint).over(snap(Phase.Idle)))
        assertTrue(a(Until.Over).over(snap(Phase.Complete))); assertFalse(a(Until.Over).over(snap(Phase.Paused)))
        assertFalse(a(Until.Fixed, "k").over(snap(Phase.Down))); assertFalse(a(Until.Fixed, "k").over(snap(Phase.Idle, faults = listOf(Fault("k", "m"))))); assertTrue(a(Until.Fixed, "k").over(snap(Phase.Idle)))
        assertFalse(a(Until.Tap).over(snap(Phase.Printing)))
    }

    @Test fun `everyday news stays out of the middle`() {
        for (k in Kind.entries) assertEquals(k.name, k in setOf(Kind.Problem, Kind.Paused, Kind.Hands), Alert.of("p", Event(k, "t", "x")) != null)
    }

    @Test fun `they are kept, and the same one stands there once`() = runBlocking {
        var kept: String? = null; val all = Alerts(null) { kept = it }; val a = Alert("p", "Paused", "x", Until.Resumed); var heard = false
        val j = launch { heard = all.hears(0, 2_000) { it.title == "Paused" } }; yield(); all.raise(a); all.raise(a.copy(text = "y")); all.raise(Alert("p", "Q", "", Until.Prompt, "5.0", choices = listOf(Choice("Yes", "GO")))); j.join(); assertTrue(heard)
        assertFalse(all.hears(all.count, 10) { true })
        assertEquals(2, all.open.value.size); val again = Alerts(kept) {}; assertEquals(all.open.value, again.open.value)
        assertEquals("y", again.drop { it.over(Snapshot(phase = Phase.Printing)) }.single().text); assertEquals("GO", again.open.value.single().choices.single().gcode); assertTrue(Alerts("nonsense") {}.open.value.isEmpty())
    }

    @Test fun `reads a macro's question from the console`() {
        fun l(t: Int, s: String) = ConsoleLine("// action:prompt_$s", false, t.toDouble())
        val q = listOf(l(1, "begin Swap filament"), l(1, "text Ready?"), l(2, "button Go|RESUME|primary"), l(2, "footer_button CANCEL"), l(3, "show"))
        val p = Prompt.read(q)!!; assertEquals("Swap filament", p.title); assertEquals("Ready?", p.text); assertEquals(listOf(Choice("Go", "RESUME"), Choice("CANCEL", "CANCEL")), p.choices)
        assertNull(Prompt.read(q.dropLast(1))); assertNull(Prompt.read(q + l(4, "end")))
        val later = listOf(ConsoleLine("ok", false, 9.0)); assertEquals("it has only scrolled out of sight", p, Prompt.read(later, p)); assertNull(Prompt.read(later + l(10, "end"), p)); assertNull(Prompt.read(emptyList(), p))
    }
}
