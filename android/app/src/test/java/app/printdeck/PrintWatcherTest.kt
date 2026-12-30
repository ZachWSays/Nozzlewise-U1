package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PrintWatcherTest {
    private val min = 60_000L
    private fun snap(p: Phase, file: String = "a_b.gcode", pos: Long = 1, layer: Int = 1, heat: Heater? = null, faults: List<Fault> = emptyList(), out: List<String> = emptyList(), msg: String = "") =
        Snapshot(phase = p, filename = file, filePosition = pos, layer = layer, heaters = listOfNotNull(heat), faults = faults, filamentOut = out, message = msg, totalSeconds = 3720.0)
    private fun kinds(e: List<Event>) = e.map { it.kind }

    @Test fun `start, third layer and finish are each reported once`() {
        val w = PrintWatcher()
        assertTrue(w.onReading(snap(Phase.Idle, ""), 0).isEmpty())
        assertEquals(listOf(Kind.Started), kinds(w.onReading(snap(Phase.Printing), 1)))
        assertTrue(w.onReading(snap(Phase.Printing, pos = 2), 2).isEmpty())
        assertTrue(w.onReading(snap(Phase.Printing, pos = 3, layer = 9), 1_000).isEmpty()) // a brief lift between moves
        assertTrue(w.onReading(snap(Phase.Printing, pos = 4, layer = 3), 9_000).isEmpty())
        assertTrue(w.onReading(snap(Phase.Printing, pos = 5, layer = 4), 20_000).isEmpty())
        assertEquals(listOf(Kind.ThirdLayer), kinds(w.onReading(snap(Phase.Printing, pos = 6, layer = 4), 30_000)))
        assertTrue(w.onReading(snap(Phase.Printing, pos = 7, layer = 5), 40_000).isEmpty())
        val e = w.onReading(snap(Phase.Complete), 5)
        assertEquals(listOf(Kind.Finished), kinds(e)); assertEquals("a b, took 1 h 2 min", e[0].text)
        assertTrue(w.onReading(snap(Phase.Complete), 6).isEmpty())
    }

    /** Seen on a real U1: "third layer done" and "5 of 5" while it tuned the flow of the first of four nozzles. */
    @Test fun `tuning the flow is no layer`() {
        val meta = Meta("a.gcode", 480.0, 5, 0, 100_000, 0.2, 0.2, 1.0)
        fun at(z: Double, pos: Int, layer: String, total: String = "5", action: String = "0") = Snapshot.parse(JSONObject("""{"webhooks":{"state":"ready"},"print_stats":{"state":"printing","filename":"a.gcode","print_duration":90,"total_duration":300,"info":{"total_layer":$total,"current_layer":$layer}},
            "virtual_sdcard":{"file_position":$pos},"gcode_move":{"gcode_position":[1,2,$z,0]},"machine_state_manager":{"main_state":1,"action_code":$action}}"""), meta)
        val w = PrintWatcher(); w.onReading(snap(Phase.Idle, ""), 0); var now = 0L; val all = ArrayList<Kind>()
        fun see(s: Snapshot) { repeat(3) { now += 20_000; all += kinds(w.onReading(s, now)) } }
        for (n in 0..3) at(40.0, 4_000 + n, "0", action = "${320 + n}").let { assertEquals(0, it.layer); see(it) }
        // Between two nozzles, and from a file that says nothing about layers.
        at(40.0, 4_010, "0").let { assertEquals(0, it.layer); see(it) }
        at(40.0, 4_020, "null", "null", "321").let { assertEquals(0, it.layer); see(it) }; at(40.0, 4_020, "null", "null").let { assertEquals(0, it.layer); see(it) }
        assertEquals(0, at(0.8, 4_020, "null", "null", "\"EXTRUDER1_FLOW_CALIBRATING\"").layer)
        assertEquals(listOf(Kind.Started), all)
        // The real layers still count, and so does the height where a file has no number, or only ever 0.
        see(at(0.2, 9_000, "1")); see(at(0.6, 50_000, "3")); assertEquals(listOf(Kind.Started), all); see(at(0.8, 70_000, "4")); assertEquals(listOf(Kind.Started, Kind.ThirdLayer), all)
        assertEquals(3, at(0.6, 50_000, "null", "null").layer); assertEquals(3, at(0.6, 50_000, "0").layer); assertEquals(1, at(0.2, 4_500, "null", "null").layer); assertEquals(2, at(0.4, 30_000, "null", "null", "133").layer)
    }

    @Test fun `opening the app mid-print is silent`() {
        val w = PrintWatcher()
        assertTrue(w.onReading(snap(Phase.Printing, layer = 1), 0).isEmpty())
        assertTrue(w.onReading(snap(Phase.Complete), 0).single().kind == Kind.Finished)
    }

    @Test fun `a finish that happened while the app was closed is still reported`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        val again = PrintWatcher.restore(JSONObject(w.save().toString()))
        assertEquals(listOf(Kind.Finished), kinds(again.onReading(snap(Phase.Complete), 99)))
        assertTrue(PrintWatcher.restore(null).onReading(snap(Phase.Complete), 0).isEmpty())
    }

    @Test fun `back to back prints and resume`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        assertEquals(listOf(Kind.Paused), kinds(w.onReading(snap(Phase.Paused), 1)))
        assertTrue(w.onReading(snap(Phase.Printing), 2).isEmpty())
        assertEquals(listOf(Kind.Started), kinds(w.onReading(snap(Phase.Printing, "next.gcode"), 3)))
    }

    @Test fun `own pause is quiet, every cancel is reported, and a runout pause is a problem`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        w.expectChange(0); assertTrue(w.onReading(snap(Phase.Paused), 1).isEmpty()); assertEquals(listOf(Kind.Cancelled), kinds(w.onReading(snap(Phase.Cancelled), 2)))
        w.onReading(snap(Phase.Printing), 5 * min)
        assertEquals("Paused: filament ran out", w.onReading(snap(Phase.Paused, out = listOf("Runout")), 5 * min + 1).single().title)
    }

    @Test fun `a macro that clears the job at once still counts as a cancel or a finish`() {
        fun end(at: Double, restored: Boolean = false): Event {
            var w = PrintWatcher(); w.onReading(snap(Phase.Printing).copy(progress = at), 0)
            if (restored) w = PrintWatcher.restore(JSONObject(w.save().toString()))
            return w.onReading(snap(Phase.Idle, ""), 1).single().also { assertTrue(w.onReading(snap(Phase.Idle, ""), 2).isEmpty()) }
        }
        assertEquals(Event(Kind.Cancelled, "Print cancelled", "a b at 12%"), end(0.12)); assertEquals(Kind.Finished, end(0.997).kind)
        assertEquals("Print ended", end(0.5, restored = true).title)
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        assertEquals("Print stopped: Klipper restarted", w.onReading(snap(Phase.Starting), 1).single().title); assertTrue(w.onReading(snap(Phase.Idle, ""), 2).isEmpty())
    }

    @Test fun `history fills in prints that nobody saw`() {
        val w = PrintWatcher(); fun idle(j: Job?, t: Long) = w.onReading(snap(Phase.Idle, ""), t, j)
        fun j(id: String, st: String) = Job(id, st, "x/clip_v2.gcode", 1800.0)
        assertTrue(idle(j("A", "completed"), 0).isEmpty()) // old news when the app first looks
        assertTrue(idle(j("B", "in_progress"), 1).isEmpty())
        assertEquals(Event(Kind.Finished, "Print finished", "clip v2, took 30 min"), idle(j("B", "completed"), 2).single()); assertTrue(idle(j("B", "completed"), 3).isEmpty())
        assertEquals(Kind.Cancelled, idle(j("C", "cancelled"), 4).single().kind); assertEquals("Print stopped early", idle(j("D", "interrupted"), 5).single().title)
        // Survives the app being closed.
        val again = PrintWatcher.restore(JSONObject(w.save().toString()))
        assertTrue(again.onReading(snap(Phase.Idle, ""), 6, j("D", "interrupted")).isEmpty()); assertEquals(Kind.Problem, again.onReading(snap(Phase.Idle, ""), 7, j("E", "error")).single().kind)
    }

    @Test fun `a print that was seen is not reported twice through history`() {
        for (end in listOf(Phase.Complete, Phase.Cancelled, Phase.Failed, Phase.Idle)) {
            val w = PrintWatcher(); w.onReading(snap(Phase.Idle, ""), 0, Job("A", "completed", "", 0.0)); w.onReading(snap(Phase.Printing), 1)
            assertEquals("$end", 1, w.onReading(snap(end), 2, Job("B", "in_progress", "a_b.gcode", 0.0)).size) // history lags a moment
            val st = mapOf(Phase.Complete to "completed", Phase.Failed to "error")[end] ?: "cancelled"
            for (t in 3..5L) assertTrue("$end", w.onReading(snap(end), t, Job("B", st, "a_b.gcode", 9.0)).isEmpty())
            assertEquals("$end", Kind.Finished, w.onReading(snap(end), 6, Job("C", "completed", "c.gcode", 9.0)).single().kind)
        }
        // KlipperScreen's cancel clears the job; history already has the answer.
        val w = PrintWatcher(); w.onReading(snap(Phase.Idle, ""), 0, Job("A", "completed", "", 0.0)); w.onReading(snap(Phase.Printing).copy(progress = 0.1), 1)
        assertEquals("Print cancelled", w.onReading(snap(Phase.Idle, ""), 2, Job("B", "cancelled", "a_b.gcode", 5.0)).single().title)
        assertTrue(w.onReading(snap(Phase.Idle, ""), 3, Job("B", "cancelled", "a_b.gcode", 5.0)).isEmpty())
    }

    @Test fun `the same file started again between two checks counts as a new print`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing).copy(totalSeconds = 900.0), 0)
        assertEquals(listOf(Kind.Started), kinds(w.onReading(snap(Phase.Printing).copy(totalSeconds = 5.0), 1)))
    }

    @Test fun `switching an idle printer's board off is not an alarm, but a runout right after your own pause is`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Idle), 0); assertTrue(w.onReading(snap(Phase.Down, msg = "mcu lost"), 1).isEmpty())
        val p = PrintWatcher(); p.onReading(snap(Phase.Printing), 0); p.expectChange(0)
        assertEquals(Kind.Problem, p.onReading(snap(Phase.Paused, out = listOf("Runout")), 1).single().kind)
    }

    @Test fun `U1 faults alert once, and old faults are not news`() {
        val w = PrintWatcher(); val old = Fault("1-0-0", "Old")
        assertTrue(w.onReading(snap(Phase.Printing, faults = listOf(old)), 0).isEmpty())
        val e = w.onReading(snap(Phase.Paused, faults = listOf(old, Fault("532-0-2", "Spaghetti"))), 1).single()
        assertEquals(Kind.Problem, e.kind); assertEquals("Spaghetti", e.text)
        assertTrue(w.onReading(snap(Phase.Paused, faults = listOf(old, Fault("532-0-2", "Spaghetti"))), 2).isEmpty())
    }

    @Test fun `klipper shutdown and failure`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        assertEquals("MCU 'mcu' shutdown: Timer too close", w.onReading(snap(Phase.Down, msg = "MCU 'mcu' shutdown: Timer too close\nOnce..."), 1).single().text)
        assertTrue(w.onReading(snap(Phase.Down), 2).isEmpty())
    }

    @Test fun `heater drift needs a minute, and heating up is fine`() {
        val w = PrintWatcher(); fun at(t: Double, target: Double, now: Long, p: Long) = w.onReading(snap(Phase.Printing, pos = p, heat = Heater("extruder", t, target)), now)
        assertTrue(at(25.0, 220.0, 0, 1).isEmpty()); assertTrue(at(100.0, 220.0, 5 * min, 2).isEmpty())
        at(219.0, 220.0, 6 * min, 3)
        assertTrue(at(195.0, 220.0, 7 * min, 4).isEmpty())
        val e = at(180.0, 220.0, 8 * min + 1, 5).single()
        assertEquals("Nozzle temperature is off", e.title); assertTrue(at(170.0, 220.0, 9 * min, 6).isEmpty())
        // A tool parked at a lower standby temperature is a new target, not a fault.
        val u1 = PrintWatcher(); u1.onReading(snap(Phase.Printing, heat = Heater("extruder1", 220.0, 220.0)), 0)
        for (i in 1..9L) assertTrue(u1.onReading(snap(Phase.Printing, pos = i, heat = Heater("extruder1", 210.0 - i, 150.0)), i * min).isEmpty())
    }

    @Test fun `stall after ten still minutes but not while heating`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        assertTrue(w.onReading(snap(Phase.Printing), 9 * min).isEmpty())
        assertEquals("The print looks stuck", w.onReading(snap(Phase.Printing), 11 * min).single().title)
        assertTrue(w.onReading(snap(Phase.Printing), 30 * min).isEmpty())
        val h = PrintWatcher(); for (i in 0..40L) assertTrue(h.onReading(snap(Phase.Printing, heat = Heater("heater_bed", 30.0 + i, 100.0)), i * min).isEmpty())
        // A chamber that never gets warm enough must not hide a stuck print.
        val c = PrintWatcher(); val cold = Heater("heater_generic dragonbreath", 40.0, 60.0); c.onReading(snap(Phase.Printing, heat = cold), 0); c.onReading(snap(Phase.Printing, heat = cold), 1)
        assertEquals("The print looks stuck", c.onReading(snap(Phase.Printing, heat = cold), 11 * min).single().title)
    }

    @Test fun `lost contact only while printing and only when the phone is online`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Idle), 0)
        assertNull(w.onUnreachable(0)); assertNull(w.onUnreachable(60 * min))
        w.onReading(snap(Phase.Printing), 0)
        assertNull(w.onUnreachable(min)); w.phoneOffline(); assertNull(w.onUnreachable(10 * min))
        assertEquals(Kind.Problem, w.onUnreachable(13 * min)!!.kind); assertNull(w.onUnreachable(20 * min))
    }

    @Test fun `camera needs three risky frames in a row and then rests`() {
        val w = PrintWatcher(); w.onReading(snap(Phase.Printing), 0)
        val r = listOf(.9f, .9f, .2f, .9f, .9f).map { w.onCameraRisk(it, .75f, 0) }
        assertTrue(r.all { it == null }); assertTrue(w.onCameraRisk(.9f, .75f, 0)!!.fromCamera)
        repeat(5) { assertNull(w.onCameraRisk(.9f, .75f, min)) }
        repeat(2) { assertNull(w.onCameraRisk(.9f, .75f, 16 * min)) }; assertNotNull(w.onCameraRisk(.9f, .75f, 16 * min))
        w.ignoreCamera(16 * min); repeat(9) { assertNull(w.onCameraRisk(.9f, .75f, 60 * min)) }
    }
}
