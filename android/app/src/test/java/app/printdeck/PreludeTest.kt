package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PreludeTest {
    @Test fun `remembers the ticks`() {
        assertEquals(Prelude(level = true, flow = false, film = false), Prelude.read(null)); assertEquals(Prelude(), Prelude.read("junk!"))
        for (i in 0..7) Prelude(i and 1 > 0, i and 2 > 0, i and 4 > 0).let { assertEquals(it, Prelude.read(it.saved)) }
    }

    @Test fun `knows which nozzles a file uses`() {
        val s = Spools(listOf(Slot("PLA", 0), Slot("PETG", 0), Slot("", null), Slot("PLA", 0)), listOf(3, 1, 2, 0))
        assertEquals(setOf(3, 1), Prelude.nozzles(Meta("a", used = listOf(4.0, 2.0, 0.0, 0.0)), s)); assertNull(Prelude.nozzles(Meta("a"), s)); assertNull(Prelude.nozzles(null, s))
        assertNull(Prelude.noFlow(setOf(0, 1), s)); assertTrue(Prelude.noFlow(setOf(0, 2), s)!!.contains("nozzle 3")); assertNotNull(Prelude.noFlow(null, s)); assertNotNull(Prelude.noFlow(setOf(0), null))
        assertNull(Prelude.from(JSONObject("""{"filament_type":["PLA"]}""")))
    }

    @Test fun `sets the printer up and reads it back`() = runBlocking {
        val s = MockWebServer(); val sent = ArrayList<String>(); var state = "standby"; var deaf = false
        val on = mutableListOf(false, false, true); var calib = "[true,false,true,true]"; var used = "[false,false,false,false]"
        s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse = when (r.requestUrl!!.encodedPath) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","machine_state_manager","print_task_config"]}}""")
            "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); sent += g
                if (!deaf) { listOf("BED_LEVEL", "FLOW_CALIBRATE", "TIME_LAPSE_CAMERA").forEachIndexed { i, k -> Regex("$k=(\\d)").find(g)?.let { on[i] = it.groupValues[1] == "1" } }
                    if ("FLOW_CALIBRATE_EXTRUDERS" in g) calib = "[true,true,true,true]"; Regex(" EXTRUDERS=([\\d,]+)").find(g)?.let { m -> val l = m.groupValues[1].split(","); used = (0..3).map { "$it" in l }.toString() } }
                MockResponse().setBody("""{"result":"ok"}""") }
            else -> MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"print_task_config":{"filament_type":["PLA","PLA","PLA","PLA"],"auto_bed_leveling":${on[0]},"flow_calibrate":${on[1]},"time_lapse_camera":${on[2]},"flow_calib_extruders":$calib,"extruders_used":$used}}}}""")
        } }; s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }
        // What was left on from before is switched off as well.
        assertNull(m.prepare(Prelude(), setOf(0))); assertEquals("SET_PRINT_PREFERENCES BED_LEVEL=1 FLOW_CALIBRATE=0 TIME_LAPSE_CAMERA=0", sent.single()); assertEquals(listOf(true, false, false), on)
        assertNull(m.prepare(Prelude(false, true, true), setOf(1, 0))); assertEquals("SET_PRINT_USED_EXTRUDERS EXTRUDERS=0,1\nSET_PRINT_PREFERENCES BED_LEVEL=0 FLOW_CALIBRATE=1 TIME_LAPSE_CAMERA=1 FLOW_CALIBRATE_EXTRUDERS=0,1,2,3", sent.last())
        assertNull(m.prepare(Prelude(false, true, true), setOf(2))); assertFalse("FLOW_CALIBRATE_EXTRUDERS" in sent.last())
        deaf = true; assertTrue(m.prepare(Prelude(), null)!!.contains("didn't take")); val n = sent.size
        state = "printing"; assertTrue(m.prepare(Prelude(), null)!!.contains("Another print")); assertEquals("nothing is sent during a print", n, sent.size); s.shutdown()
    }
}
