package app.printdeck

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A U1 that keeps to the rules of Snapmaker's firmware: what may come when, and what has to be ended. */
class PretendU1 : Dispatcher() {
    @Volatile var main = 0; @Volatile var bed = 0.0; @Volatile var target = 0; @Volatile var mesh = "idle"; @Volatile var offsets = "idle"; @Volatile var screws = "adjust_idle"
    @Volatile var corner = 0; @Volatile var off = 0.0; @Volatile var mounted = 0; @Volatile var plate = true; @Volatile var abort = false; @Volatile var next = false
    @Volatile var state = "standby"; @Volatile var motor = "idle"; @Volatile var fails: String? = null; @Volatile var drops: String? = null; @Volatile var slow = 0L; @Volatile var level = false; @Volatile var exits = true
    val sent = java.util.Collections.synchronizedList(ArrayList<String>()); val said = java.util.Collections.synchronizedList(ArrayList<Triple<String, String, Double>>()); private var clock = 1.0
    private val queue = Any() // one command after another, as Klipper does it
    @Synchronized private fun note(t: String, type: String = "response") { clock += 1; said += Triple(t, type, clock) }
    private fun ok(r: Any = "ok") = MockResponse().setBody(JSONObject().put("result", r).toString())
    private class Refused(m: String) : Exception(m)
    private fun coded(m: String): Nothing = throw Refused("""{"coded": "0003-0530-0000-0011", "oneshot": 1, "msg":"$m"}""")

    override fun dispatch(r: RecordedRequest): MockResponse = when (val p = r.requestUrl!!.encodedPath) {
        "/printer/objects/list" -> ok(JSONObject().put("objects", JSONArray(listOf("webhooks", "print_stats", "heater_bed", "extruder", "extruder1", "extruder2", "extruder3", "machine_state_manager", "print_task_config", "bed_mesh", "stepper_resonance_calibrate", "auto_screws_tilt_adjust", "extruder_offset_calibration"))))
        "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); note(g, "command"); synchronized(queue) { val drop = drops != null && drops!! in g
            try { g.split('\n').forEach { sent += it; run(it) }; if (drop) MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) else ok() }
            catch (e: Refused) { note("!! ${e.message}"); if (drop) MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) else MockResponse().setResponseCode(400).setBody(JSONObject().put("error", JSONObject().put("code", 400).put("message", e.message)).toString()) } } }
        "/printer/bed_mesh/abort_probe_mesh", "/printer/extruder_offset_calibration/probe_abort", "/printer/auto_screws_tilt_adjust/abort_screws_adjust" -> { sent += p; abort = true; ok(JSONObject().put("state", "success")) }
        "/printer/auto_screws_tilt_adjust/next_point_adjust" -> if (screws == "adjust_wait_manual") { next = true; ok(JSONObject().put("state", "success")) } else ok(JSONObject().put("state", "error").put("message", "not waiting"))
        "/server/gcode_store" -> ok(JSONObject().put("gcode_store", synchronized(said) { JSONArray(said.takeLast(r.requestUrl!!.queryParameter("count")!!.toInt()).map { JSONObject().put("message", it.first).put("type", it.second).put("time", it.third) }) }))
        "/printer/objects/query" -> ok(JSONObject().put("status", status(r.body.readUtf8())))
        else -> MockResponse().setResponseCode(404).setBody("""{"error":{"code":404,"message":"Not Found"}}""")
    }
    private fun status(asked: String): JSONObject { val o = JSONObject("""{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"heater_bed":{"temperature":$bed,"target":$target},"extruder":{"temperature":25,"target":0},"machine_state_manager":{"main_state":$main},
        "print_task_config":{"filament_type":["PLA","PETG","NONE","NONE"],"filament_sub_type":["","","",""],"filament_vendor":["Generic","Generic","NONE","NONE"],"filament_color_rgba":["000000FF","FFFFFFFF","FFFFFFFF","F7F617FF"],"filament_exist":[true,true,false,true],"filament_official":[false,false,false,false]},
        "bed_mesh":{"progress":{"current_point":12,"total_points":169,"probe_state":"$mesh","preheat_remaining_time":40}},"stepper_resonance_calibrate":{"state":"$motor"},"extruder_offset_calibration":{"calibration_step":"$offsets"},
        "auto_screws_tilt_adjust":{"probe_step":"$screws","current_point":$corner,"need_adjusted_z":$off,"adjust_tolerance":0.025}}""")
        o.getJSONObject("extruder").put("real_extruder_stats", JSONArray(if (mounted < 0) listOf("extruder", 1) else listOf(if (mounted == 0) "extruder" else "extruder$mounted", 0)))
        if ("progress" !in asked) o.remove("bed_mesh"); return o }

    private fun during(s: Int) { if (main != s) coded("wrong state") }
    private fun enter(s: Int) { if (main != 0) coded("the printer is busy"); main = s; abort = false; next = false }
    private fun busy() { Thread.sleep(slow) }
    /** Waits as a long command does; true when it was stopped. */
    private fun long(): Boolean { val until = System.currentTimeMillis() + slow; while (System.currentTimeMillis() < until) { if (abort) return true; Thread.sleep(5) }; return abort }
    private fun run(g: String) {
        fails?.let { if (it in g) coded("something went wrong") }; val n = Regex("TOOL_ID=T(\\d)").find(g)?.groupValues?.get(1)?.toInt() ?: 0; val x = if (n == 0) "extruder" else "extruder$n"
        when (g.substringBefore(' ')) {
            "M140" -> { target = g.substringAfter('S').toInt(); bed = target.toDouble() }
            "BED_MESH_CALIBRATE" -> { if (target <= 0) coded("cold bed"); enter(3); mesh = "probing"; mesh = if (long()) "aborted" else "completed"; main = 0 }
            "SHAPER_CALIBRATE" -> { enter(5); busy(); main = 0 }
            "STEPPER_RESONANCE_FACTORY_CALIBRATE" -> { enter(14); busy(); motor = "completed"; main = 0 }
            "T0", "T1", "T2", "T3" -> { if (!g.endsWith(" A0")) coded("A0"); mounted = g[1] - '0' }
            "FLOW_CALIBRATE" -> { enter(4); busy(); note(if (mounted == 1) "flow k is out of range, use default value:0.04" else "Got pressure advance: 0.023456"); main = 0 }
            "PARK_EXTRUDER", "PARK_EXTRUDER1" -> { if (g != "PARK_EXTRUDER" + (if (mounted == 0) "" else "$mounted")) coded("another one is mounted"); mounted = -1 }
            "ENTER_HOMING_ORIGIN_CALIBRATION" -> { if (mounted != -1) coded("not parked"); enter(13) }
            "G28" -> if ("FORCE" in g) during(13)
            "EXIT_HOMING_ORIGIN_CALIBRATION" -> if (main == 13) main = 0
            "EXTRUDER_OFFSET_ACTION_PRESTART" -> { enter(2); offsets = "ready" }
            "EXTRUDER_OFFSET_ACTION_HEAT", "EXTRUDER_OFFSET_ACTION_AUTO_CLEAN", "EXTRUDER_OFFSET_ACTION_MANUAL_CLEAN", "EXTRUDER_OFFSET_ACTION_WAIT_COOL" -> { during(2); offsets = "${x}_nozzle_clean" }
            "EXTRUDER_OFFSET_ACTION_DETECT_PLATE" -> { during(2); if (plate) coded("The plate has not been removed") }
            "EXTRUDER_OFFSET_ACTION_PROBE_CALIBRATE" -> { during(2); offsets = "${x}_calibrating"; offsets = if (long()) "${x}_calibration_incomplete" else if (n == 3) "calibration_completed" else "${x}_calibration_done" }
            "EXTRUDER_OFFSET_ACTION_EXIT" -> { if (!exits) coded("it hangs"); during(2); target = 0; main = 0; offsets = "idle" }
            "AUTO_SCREWS_TILT_ADJUST_ENTRY" -> { enter(8); screws = "adjust_start" }
            "AUTO_SCREWS_TILT_ADJUST_HOMING", "AUTO_SCREWS_TILT_ADJUST_RESET_TO_INITIAL" -> during(8)
            "AUTO_SCREWS_TILT_ADJUST_DETECT_PLATE" -> { during(8); if (!plate) coded("Put the plate on") }
            "AUTO_SCREWS_TILT_ADJUST_PROBE_REFERENCE_POINTS" -> { during(8); screws = if (level) "adjust_complete" else "adjust_refpoint_done" }
            "AUTO_SCREWS_TILT_ADJUST_MANUAL_TUNING" -> { during(8); for (c in listOf(2, 3, 4, 1)) { corner = c; off = 0.31; screws = "adjust_wait_manual"; while (!next) { if (abort) { screws = "adjust_aborted"; return }; Thread.sleep(5) }; screws = "adjust_next_point_adjust"; next = false }; screws = "adjust_complete" }
            "AUTO_SCREWS_TILT_ADJUST_EXIT" -> { during(8); main = 0; screws = "adjust_idle" }
            "M400" -> {}
            else -> coded("Unknown command: $g")
        }
    }
}

class CalibrationTest {
    private val u1 = PretendU1(); private val server = MockWebServer().apply { dispatcher = u1; start() }
    private fun client() = Moonraker(Printer("1", "U1", server.hostName, server.port)) { OkHttpClient() }
    private fun run(c: Calibration, nozzles: List<Int> = emptyList(), patience: Long = 60_000, help: suspend (Calibrator) -> Unit = {}): Calibrator.End = runBlocking {
        withTimeout(40_000) { val k = Calibrator(client(), c, 60, nozzles, 20, patience); val end = async { k.run() }; val hand = async { help(k) }; end.await().also { hand.cancel(); assertEquals(it, k.at.value.end) } } }
    private suspend fun Calibrator.until(f: (Calibrator.At) -> Boolean) = at.first(f)

    @Test fun `each one that runs by itself`() {
        run(Calibration.Level).let { assertTrue(it.text, it.good) }; assertEquals(listOf("M140 S60", "G28", "BED_MESH_CALIBRATE", "M140 S0"), u1.sent); u1.sent.clear()
        assertTrue(run(Calibration.Shake).good); assertTrue(run(Calibration.Motor).good); assertEquals(listOf("SHAPER_CALIBRATE", "STEPPER_RESONANCE_FACTORY_CALIBRATE"), u1.sent); u1.sent.clear()
        val f = run(Calibration.Flow, listOf(0, 1)); assertFalse(f.good); assertEquals("Nozzle 1: 0.0235\nNozzle 2: the result made no sense, so the printer uses its usual value for this filament.", f.text)
        assertEquals(listOf("T0 A0", "FLOW_CALIBRATE", "T1 A0", "FLOW_CALIBRATE"), u1.sent); u1.sent.clear()
        assertTrue(run(Calibration.Home).good); assertEquals(listOf("PARK_EXTRUDER1", "ENTER_HOMING_ORIGIN_CALIBRATION", "G28 X Y FORCE_CALIBRATION 1", "EXIT_HOMING_ORIGIN_CALIBRATION"), u1.sent); assertEquals(0, u1.main)
    }

    @Test fun `toolhead offsets wait for the person and end properly`() {
        var wiped = 0; val e = run(Calibration.Offsets) { k -> repeat(4) { i -> k.until { it.ask == Calibrator.Ask.Wipe(i) }; assertTrue(u1.sent.last().startsWith("EXTRUDER_OFFSET_ACTION_MANUAL_CLEAN")); wiped++; k.next() }
            k.until { it.ask == Calibrator.Ask.PlateOff(false) }; k.next(); k.until { it.ask == Calibrator.Ask.PlateOff(true) }; u1.plate = false; k.next() }
        assertTrue(e.text, e.good); assertEquals(4, wiped); assertEquals("EXTRUDER_OFFSET_ACTION_EXIT", u1.sent.last()); assertEquals(0, u1.main); assertEquals(4, u1.sent.count { "PROBE_CALIBRATE" in it })
    }

    @Test fun `manual leveling corner by corner, and when there is nothing to turn`() {
        val seen = ArrayList<Int>()
        val e = run(Calibration.Screws) { k -> val m = client(); k.until { it.ask == Calibrator.Ask.Turn }
            while (seen.size < 4) { val t = m.poll().tuning!!; if (t.screws == "adjust_wait_manual" && t.corner !in seen) { assertEquals("Turn clockwise", Calibrator.turn(t)); seen += t.corner; assertNull(k.next()) }; delay(10) } }
        assertTrue(e.text, e.good); assertEquals(listOf(2, 3, 4, 1), seen); assertEquals(0, u1.main); u1.level = true
        run(Calibration.Screws).let { assertTrue(it.good); assertTrue(it.text.contains("already")) }; assertEquals(1, u1.sent.count { "MANUAL_TUNING" in it }); assertEquals(0, u1.main)
    }

    @Test fun `Stop ends each one where the printer can, and leaves it at rest`() {
        u1.slow = 5_000; val t = System.currentTimeMillis()
        run(Calibration.Level) { k -> while (u1.mesh != "probing") delay(5); k.stop() }.let { assertTrue(it.text, it.stopped) }; assertEquals("M140 S0", u1.sent.last()); assertEquals(0, u1.target)
        run(Calibration.Offsets) { k -> k.until { it.ask is Calibrator.Ask.Wipe }; k.stop() }.let { assertTrue(it.stopped) }; assertEquals("EXTRUDER_OFFSET_ACTION_EXIT", u1.sent.last()); assertEquals(0, u1.main)
        u1.plate = false; run(Calibration.Offsets) { k -> repeat(4) { i -> k.until { it.ask == Calibrator.Ask.Wipe(i) }; k.next() }; k.until { it.ask is Calibrator.Ask.PlateOff }; k.next(); while (!u1.offsets.endsWith("_calibrating")) delay(5); k.stop() }.let { assertTrue(it.text, it.stopped) }; assertEquals(0, u1.main); u1.plate = true
        run(Calibration.Screws) { k -> while (u1.screws != "adjust_wait_manual") delay(5); k.stop() }.let { assertTrue(it.text, it.stopped) }; assertEquals("AUTO_SCREWS_TILT_ADJUST_EXIT", u1.sent.last()); assertEquals(0, u1.main)
        assertTrue(System.currentTimeMillis() - t < 20_000); u1.slow = 300
        run(Calibration.Flow, listOf(0, 1)) { k -> while (u1.main != 4) delay(5); k.stop() }.let { assertTrue(it.stopped); assertEquals("Nozzle 1: 0.0235\nStopped before nozzle 2.", it.text) }
    }

    @Test fun `what goes wrong is said, and everything is still ended`() {
        u1.fails = "AUTO_CLEAN"; run(Calibration.Offsets).let { assertFalse(it.good); assertFalse(it.stopped); assertEquals("Something went wrong", it.text) }; assertEquals("EXTRUDER_OFFSET_ACTION_EXIT", u1.sent.last()); assertEquals(0, u1.main)
        u1.fails = "FORCE"; run(Calibration.Home).let { assertEquals("Something went wrong", it.text) }; assertEquals(0, u1.main); u1.fails = "PRESTART"
        run(Calibration.Offsets).let { assertEquals("Something went wrong", it.text) }; u1.fails = null // it never began, so failing to end it is no trouble
        run(Calibration.Offsets, patience = 100).let { assertTrue(it.text.contains("half an hour")) }; assertEquals(0, u1.main)
        u1.exits = false; run(Calibration.Offsets) { k -> k.until { it.ask is Calibrator.Ask.Wipe }; k.stop() }.let { assertFalse(it.stopped); assertTrue(it.text.contains("still be hot")) }; u1.main = 0; u1.exits = true
        u1.plate = false; run(Calibration.Screws).let { assertEquals("Put the plate on", it.text) }; assertEquals(0, u1.main); u1.mounted = 7; run(Calibration.Home).let { assertFalse(it.good) }
    }

    @Test fun `a lost connection never sends anything twice`() {
        u1.drops = "SHAPER"; assertTrue(run(Calibration.Shake).good); assertEquals(1, u1.sent.count { it == "SHAPER_CALIBRATE" })
        u1.drops = "FLOW"; assertEquals("Nozzle 1: 0.0235", run(Calibration.Flow, listOf(0)).text); assertEquals(1, u1.sent.count { it == "FLOW_CALIBRATE" })
        u1.fails = "SHAPER"; u1.drops = "SHAPER"; assertEquals("Something went wrong", run(Calibration.Shake).text)
    }

    @Test fun `nothing starts at the wrong moment`() {
        for (s in listOf("printing", "paused")) { u1.state = s; Calibration.entries.forEach { assertTrue(run(it, listOf(0)).text.contains("print is over")) } }; u1.state = "standby"
        u1.main = 6; assertTrue(run(Calibration.Level).text.contains("something else")); u1.main = 0
        assertTrue(run(Calibration.Flow, listOf(2)).text.contains("nozzle 3")); assertTrue(run(Calibration.Flow, listOf(3)).text.contains("Set the filament")); assertTrue(run(Calibration.Flow).text.contains("Choose")); assertTrue(u1.sent.isEmpty())
    }

    @Test fun `one that was left standing can be ended`() = runBlocking {
        val m = client(); u1.main = 2; assertEquals(Calibration.Offsets, m.poll().tuning!!.running); assertTrue(m.poll().tuning!!.ends); m.endCalibration(); assertEquals(0, u1.main)
        u1.main = 13; m.endCalibration(); assertEquals(0, u1.main); u1.main = 8; m.endCalibration(); assertEquals(0, u1.main); u1.main = 5; assertFalse(m.poll().tuning!!.ends)
        u1.sent.clear(); m.endCalibration(); assertTrue(u1.sent.isEmpty())
    }

    /** Against the simulator in tailnet/, when it runs on this computer. */
    @Test fun `all of them on the simulated U1`() { org.junit.Assume.assumeTrue(System.getenv("SIM_LOCAL") != null)
        val m = Moonraker(Printer("1", "U1", "127.0.0.1", 8901)) { OkHttpClient() }
        runBlocking { for (c in Calibration.entries) { val k = Calibrator(m, c, 60, listOf(0, 1), 200); val end = async { k.run() }
            val hand = async { while (true) { val a = k.at.value.ask; if (a == Calibrator.Ask.Turn) { val t = m.poll().tuning!!; if (t.screws == "adjust_wait_manual" && Math.abs(t.off!!) <= t.near) k.next() } else if (a != null) k.next(); delay(300) } }
            end.await().let { println("$c: ${it.text}"); assertTrue("$c ${it.text}", it.good) }; hand.cancel(); assertEquals(0, m.poll().tuning!!.main) } }
    }

    @Test fun `reads the state as a number or a word, and only from a U1`() {
        fun t(v: String) = Tuning.from(JSONObject("""{"machine_state_manager":{"main_state":$v}}"""))
        assertEquals(Calibration.Level, t("3")!!.running); assertEquals(Calibration.Motor, t("\"MachineMainState.STEPPER_RESONANCE_CALIBRATE\"")!!.running); assertNull(t("\"IDLE\"")!!.running); assertNull(t("1")!!.running); assertNull(Tuning.from(JSONObject()))
        assertEquals("The plate has not been removed", Moonraker.readable("""{"coded": "0003-0530-0000-0011", "oneshot": 1, "msg":"The plate has not been removed"}"""))
        assertEquals("The plate has not been removed", Moonraker.readable("""{'error': 'CommandError', 'message': '{"coded": "0003-0530-0000-0011", "msg":"The plate has not been removed"}'}"""))
        assertEquals("Turn counterclockwise", Calibrator.turn(Tuning(off = -0.2))); assertEquals("Level enough", Calibrator.turn(Tuning(off = 0.02)))
    }
}
