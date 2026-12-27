package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PrinterUpdatesTest {
    private val answer = """{"busy":false,"version_info":{
        "system":{"name":"system","configured_type":"system","package_count":3,"package_list":["a","b","c"]},
        "moonraker":{"version":"v0.9.3-1","remote_version":"v0.9.3-1","is_valid":true,"is_dirty":false,"corrupt":false,"commits_behind":[],"commits_behind_count":0},
        "klipper":{"version":"v0.12.0-1","remote_version":"v0.13.0-5","is_valid":true,"is_dirty":true,"corrupt":false,"commits_behind":[{}],"commits_behind_count":214},
        "same_name":{"version":"v1","remote_version":"v1","is_valid":true,"commits_behind":[{}]},
        "fluidd":{"name":"fluidd","version":"v1.30.0","remote_version":"v1.31.2","warnings":[]},
        "mainsail":{"name":"mainsail","version":"v2.0","remote_version":"?","warnings":[]},
        "ahead":{"version":"v2-3","remote_version":"v2","is_valid":true,"commits_behind_count":0},
        "gone":{"version":"","remote_version":"?"}}}"""

    @Test fun `each kind of part is read as the printer means it`() {
        val u = PrinterUpdates.from(JSONObject(answer)); val p = u.parts.associateBy { it.name.lowercase() }
        assertEquals(4, u.waiting); assertEquals(7, u.parts.size); assertTrue(u.parts.take(4).all { it.next != null })
        assertEquals("3 to update", p["system packages"]!!.next); assertNull(p["moonraker"]!!.next); assertNull(p["moonraker"]!!.trouble)
        assertEquals("v0.13.0-5", p["klipper"]!!.next); assertEquals("Changed by hand", p["klipper"]!!.trouble); assertEquals("1 newer change", p[pretty("same_name").lowercase()]!!.next)
        assertEquals("v1.31.2", p["fluidd"]!!.next); assertNull(p["mainsail"]!!.next); assertEquals("Couldn't be checked", p["mainsail"]!!.trouble); assertNull(p["ahead"]!!.next)
        assertEquals(emptyList<Updatable>(), PrinterUpdates.from(JSONObject("{}")).parts)
    }

    @Test fun `looking only reads, and a printer without an updater says so`() {
        val s = MockWebServer(); s.start(); val m = Moonraker(Printer("1", "x", s.hostName, s.port)) { OkHttpClient() }
        s.enqueue(MockResponse().setBody("""{"result":$answer}""")); s.enqueue(MockResponse().setBody("""{"result":$answer}"""))
        assertEquals(4, runBlocking { m.updates() }!!.waiting); assertEquals("GET /machine/update/status", s.takeRequest().run { "$method $path" })
        assertEquals(4, runBlocking { m.updates(again = true) }!!.waiting); assertEquals("POST /machine/update/refresh", s.takeRequest().run { "$method $path" })
        s.enqueue(MockResponse().setResponseCode(404).setBody("{}")); assertNull(runBlocking { m.updates() })
        s.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"Server is busy, cannot perform refresh"}}""")); assertThrows(ApiError::class.java) { runBlocking { m.updates(again = true) } }
        s.shutdown()
    }
}
