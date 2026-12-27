package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PowerTest {
    private fun snap(p: Phase = Phase.Idle, nozzle: Double = 25.0, target: Double = 0.0, vararg more: Heater, filter: AirFilter? = null) =
        Snapshot(phase = p, heaters = listOf(Heater("extruder", nozzle, target), Heater("heater_bed", 80.0, 0.0)) + more, filters = listOfNotNull(filter))
    private fun dragon(reason: String, connected: Boolean = true) = AirFilter("output_pin dragonbreath_filter", false, reason, connected)

    @Test fun `power stays on while printing, hot, heating or cooling the DragonBreath`() {
        assertNull(PowerOff.blocker(snap())); assertNull(PowerOff.blocker(snap(Phase.Complete, 49.0)))
        assertNotNull(PowerOff.blocker(snap(Phase.Printing))); assertNotNull(PowerOff.blocker(snap(Phase.Paused)))
        assertEquals("Nozzle is 180°. Ready below 50°.", PowerOff.blocker(snap(nozzle = 180.2)))
        assertEquals("Nozzle 3 is 90°. Ready below 50°.", PowerOff.blocker(snap(more = arrayOf(Heater("extruder2", 90.0, 0.0, true)))))
        assertNotNull(PowerOff.blocker(snap(target = 200.0))); assertNotNull(PowerOff.blocker(snap(more = arrayOf(Heater("heater_generic dragonbreath", 30.0, 45.0)))))
        assertNotNull(PowerOff.blocker(snap(filter = dragon("thermal_purge")))); assertNotNull(PowerOff.blocker(snap(filter = dragon("heater"))))
        assertNull(PowerOff.blocker(snap(filter = dragon("requested")))); assertNull(PowerOff.blocker(snap(filter = dragon("thermal_purge", connected = false))))
        assertTrue(PowerOff.known(snap())); assertFalse(PowerOff.known(snap(Phase.Down))); assertFalse(PowerOff.known(null)); assertFalse(PowerOff.known(Snapshot()))
    }

    /** A pretend printer: [halt] answers the shutdown request, and it goes quiet [quietAfter] checks later. */
    private class Pi(val nozzle: Int = 25, val state: String = "standby", val u1: Boolean = false, val quietAfter: Int = 2, val klippy: String = "ready", val halt: () -> MockResponse = { MockResponse().setBody("""{"result":"ok"}""") }) {
        var asked = false; var checks = 0; var cut = 0; val steps = ArrayList<String>(); var waited = 0L
        val s = MockWebServer()
        fun run(blind: Boolean = false): PowerOff.Result {
            s.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl!!.encodedPath) {
                    "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","extruder"${if (u1) ""","machine_state_manager","print_task_config"""" else ""}]}}""")
                    "/printer/objects/query" -> MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"$klippy"},"print_stats":{"state":"$state","filename":""},"extruder":{"temperature":$nozzle,"target":0}}}}""")
                    "/machine/shutdown" -> { asked = true; halt() }
                    "/server/info" -> if (asked && ++checks > quietAfter) MockResponse().apply { socketPolicy = SocketPolicy.DISCONNECT_AFTER_REQUEST } else MockResponse().setBody("{}")
                    else -> MockResponse().setResponseCode(404).setBody("{}")
                }
            }
            s.start()
            val m = Moonraker(Printer("1", "x", s.hostName, s.port)) { OkHttpClient.Builder().retryOnConnectionFailure(false).build() }
            return runBlocking { PowerOff.run(m, { cut++ }, blind, { steps += it }, { waited += it }) }.also { s.shutdown() }
        }
    }

    @Test fun `the Pi is shut down and quiet before the plug is cut`() {
        val p = Pi(); assertEquals(PowerOff.Result.Done, p.run())
        assertEquals(1, p.cut); assertTrue(p.asked); assertEquals(5, p.checks); assertEquals(5 * 2000L + 12000, p.waited)
        assertEquals(listOf("Checking the printer", "Shutting down the Pi", "Letting the Pi finish", "Switching off"), p.steps)
        // It may hang up instead of answering, because it is already going down.
        val hangs = Pi(halt = { MockResponse().apply { socketPolicy = SocketPolicy.DISCONNECT_AFTER_REQUEST } }); assertEquals(PowerOff.Result.Done, hangs.run()); assertEquals(1, hangs.cut)
    }

    @Test fun `the plug stays on whenever something is off`() {
        fun kept(p: Pi) = (p.run() as PowerOff.Result.Kept).why.also { assertEquals(0, p.cut) }
        assertEquals("Nozzle is 210°. Ready below 50°. Nothing was switched off.", kept(Pi(nozzle = 210)))
        assertEquals("Locked while printing. Nothing was switched off.", kept(Pi(state = "printing")))
        kept(Pi(klippy = "shutdown")).let { assertTrue(it, "temperatures" in it) }
        kept(Pi(halt = { MockResponse().setResponseCode(503).setBody("{}") })).let { assertTrue(it, "wouldn't" in it) }
        kept(Pi(quietAfter = 1000)).let { assertTrue(it, "still running" in it) }
    }

    @Test fun `a lost Govee request is tried again, and a lasting failure is reported`() {
        val s = MockWebServer(); s.start(); val c = Moonraker(Printer("1", "x", s.hostName, s.port)) { OkHttpClient() }
        var n = 0; assertEquals(PowerOff.Result.Done, runBlocking { PowerOff.run(c, { if (++n < 3) throw java.io.IOException("timeout") }, true, {}, {}) }); assertEquals(3, n)
        val r = runBlocking { PowerOff.run(c, { throw GoveeError("Govee is busy") }, true, {}, {}) } as PowerOff.Result.Kept; assertTrue("may still be on" in r.why); s.shutdown()
    }

    @Test fun `the U1 is cut directly but only after the same checks, and an insisted switch-off skips them`() {
        val u = Pi(u1 = true); assertEquals(PowerOff.Result.Done, u.run()); assertFalse(u.asked); assertEquals(1, u.cut)
        assertTrue(Pi(u1 = true, nozzle = 90).run() is PowerOff.Result.Kept)
        val b = Pi(nozzle = 200); assertEquals(PowerOff.Result.Done, b.run(blind = true)); assertFalse(b.asked); assertEquals(1, b.cut)
    }

    @Test fun `talks to Govee as documented`() = runBlocking {
        val s = MockWebServer(); s.start(); val g = Govee("k1", s.url("/").toString().trimEnd('/')); val p = Plug("H5083", "AA:BB", "U1 plug")
        s.enqueue(MockResponse().setBody("""{"code":200,"message":"success","data":[{"sku":"H5083","device":"AA:BB","deviceName":"U1 plug","type":"devices.types.socket","capabilities":[{"type":"devices.capabilities.on_off","instance":"powerSwitch"}]},
            {"sku":"H6601","device":"CC","deviceName":"Strip","type":"devices.types.light","capabilities":[{"instance":"powerSwitch"}]},{"sku":"H5083","device":"DD:EE:FF","capabilities":[{"instance":"powerSwitch"}]}]}"""))
        assertEquals(listOf(p, Plug("H5083", "DD:EE:FF", "Plug EE:FF")), g.plugs())
        s.takeRequest().let { assertEquals("GET /router/api/v1/user/devices", "${it.method} ${it.path}"); assertEquals("k1", it.getHeader("Govee-API-Key")) }
        fun state(online: Boolean, v: Int) = MockResponse().setBody("""{"code":200,"msg":"success","payload":{"capabilities":[{"instance":"online","state":{"value":$online}},{"instance":"powerSwitch","state":{"value":$v}}]}}""")
        s.enqueue(state(true, 1)); assertEquals(Power.On, g.state(p)); s.enqueue(state(true, 0)); assertEquals(Power.Off, g.state(p)); s.enqueue(state(false, 0)); assertNull(g.state(p))
        repeat(3) { s.takeRequest() }
        s.enqueue(MockResponse().setBody("""{"code":200,"msg":"success"}""")); g.set(p, Power.Off)
        s.takeRequest().let { r ->
            assertEquals("/router/api/v1/device/control", r.path); val b = JSONObject(r.body.readUtf8()).getJSONObject("payload")
            assertEquals("H5083 AA:BB", "${b["sku"]} ${b["device"]}"); assertEquals(0, b.getJSONObject("capability").getInt("value")); assertEquals("powerSwitch", b.getJSONObject("capability").getString("instance"))
        }
        s.enqueue(MockResponse().setResponseCode(401)); assertTrue("key" in runCatching { g.plugs() }.exceptionOrNull()!!.message!!)
        s.enqueue(MockResponse().setBody("""{"code":400,"msg":"device not found"}""")); assertTrue("device not found" in runCatching { g.set(p, Power.On) }.exceptionOrNull()!!.message!!); s.shutdown()
    }

    @Test fun `a plug switched off elsewhere is only news during a print`() {
        val w = PrintWatcher(); w.onReading(Snapshot(phase = Phase.Idle), 0, Job("A", "completed", "", 1.0)); assertNull(w.onPowerOff())
        w.onReading(Snapshot(phase = Phase.Printing, filename = "a_b.gcode"), 1); assertEquals("Power went off during a print", w.onPowerOff()!!.title); assertNull(w.onPowerOff())
        assertNull(w.onUnreachable(10_000_000)); assertTrue(w.onReading(Snapshot(phase = Phase.Idle), 2, Job("B", "interrupted", "a_b.gcode", 5.0)).isEmpty())
    }

    @Test fun `a saved printer keeps its plug`() {
        val p = Printer("1", "U1", "h", 80, plug = Plug("H5083", "AA", "Plug")); assertEquals(p, Printer.from(JSONObject(p.toJson().toString())))
        assertNull(Printer.from(JSONObject(p.copy(plug = null).toJson().toString())).plug)
    }
}
