package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RollTest {
    // As Spoolman 0.27.1 gives them, shortened.
    private val silk = """{"id":4,"filament":{"id":4,"name":"Rainbow","vendor":{"id":1,"name":"Polymaker"},"material":"PLA","multi_color_hexes":"FF0000,00FF00,0000FF","extra":{"variant":"\"Silk\""}},"remaining_weight":1000.0,"location":"Shelf A","archived":false,"extra":{}}"""
    private val bare = """{"id":8,"filament":{"id":8,"density":1.2,"diameter":1.75,"extra":{}},"used_weight":0.0,"archived":false}"""
    private val beige = """{"id":1,"last_used":"2026-12-01T10:00:00Z","filament":{"name":"Army Beige","vendor":{"name":"Polymaker"},"material":"PLA","color_hex":"C9B79Cff","extra":{"variant":"\"Matte\""}},"remaining_weight":80.4,"archived":false}"""
    private val gone = """{"id":9,"last_used":"2026-12-20T10:00:00Z","filament":{"name":"Black","vendor":null,"material":"ASA","color_hex":"#1A1A1A"},"remaining_weight":0,"archived":false}"""
    private fun roll(s: String) = Roll.from(JSONObject(s))!!

    @Test fun `reads what Spoolman says`() {
        roll(silk).let { assertEquals("Polymaker Silk PLA", it.title); assertEquals(0xFF0000, it.color); assertEquals("1000 g", it.grams); assertEquals("Shelf A", it.place) }
        roll(bare).let { assertEquals("Spool 8", it.title); assertNull(it.color); assertNull(it.grams) }
        roll(beige).let { assertEquals(0xC9B79C, it.color); assertEquals("80 g", it.grams) }; assertEquals("ASA", roll(gone).title); assertEquals(0x1A1A1A, roll(gone).color)
        assertNull(Roll.from(JSONObject("{}")))
        val old = silk.replace("\"archived\":false", "\"archived\":true").replace("\"id\":4,\"fil", "\"id\":5,\"fil")
        val all = Roll.list(JSONArray("[$gone,$silk,$old,$bare,$beige]")); assertEquals(listOf(1, 8, 4, 9), all.map { it.id }) // last used first, empty last
        assertEquals(listOf(4), Roll.search(all, "poly SILK").map { it.id }); assertEquals(listOf(4), Roll.search(all, "shelf").map { it.id }); assertEquals(listOf(8), Roll.search(all, "#8").map { it.id })
        assertEquals(all, Roll.search(all, " ")); assertTrue(Roll.search(all, "nylon").isEmpty())
    }

    @Test fun `says when a spool may run out, and nothing where it can't tell`() {
        fun s(vararg ids: Int, map: List<Int> = List(4) { it }) = Spools(ids.map { Slot("PLA", 0, spool = it) }, map)
        val rolls = listOf(silk, bare, beige).map(::roll).associateBy { it.id }; val one = Meta("a", filamentG = 100.0, materials = listOf("PLA"))
        assertEquals("Nozzle 1 needs about 100 g, and Spoolman says its spool has 80 g left.", Roll.short(one, s(1, 4), rolls)); assertNull(Roll.short(one, s(4, 1), rolls))
        assertNull(Roll.short(one, s(8), rolls)); assertNull(Roll.short(one, s(0), rolls)); assertNull(Roll.short(one, s(1), emptyMap())); assertNull(Roll.short(null, s(1), rolls)); assertNull(Roll.short(one, null, rolls))
        assertNull(Roll.short(one.copy(filamentG = 0.0), s(1), rolls)); assertNull(Roll.short(one, Spools(listOf(Slot("PLA", 0, false, spool = 1)), listOf(0)), rolls))
        // Millimetres or grams for each: only the shares count. Two colours can come from the same nozzle.
        val three = Meta("b", filamentG = 200.0, materials = listOf("PLA", "PLA", "PLA"), used = listOf(1000.0, 0.0, 3000.0))
        assertEquals(mapOf(0 to 50.0, 2 to 150.0), Roll.needs(three, listOf(0, 1, 2))); assertEquals(mapOf(1 to 200.0), Roll.needs(three, listOf(1, 0, 1)))
        assertEquals("Nozzle 2 needs about 200 g, and Spoolman says its spool has 80 g left.", Roll.short(three, s(4, 1, map = listOf(1, 0, 1)), rolls)); assertNull(Roll.short(three, s(1, 4, 4), rolls))
    }

    /** A U1 with the paxx12 firmware, which takes the spool over a moment after the macro has run. */
    private class U1(val macro: Boolean = true) : Dispatcher() {
        var state = "standby"; var sent = ArrayList<String>(); var rolls = mutableListOf(0, 0, 0, 0); var late = 0; var due: Pair<Int, Int>? = null; var deaf = false; var old = false; var down = false
        val known = HashMap<Int, String>()
        override fun dispatch(r: RecordedRequest): MockResponse = when (r.requestUrl!!.encodedPath) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","machine_state_manager","print_task_config"${if (macro) ",\"gcode_macro SET_SPOOL_ID\"" else ""}]}}""")
            "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); sent += g; if (!deaf) Regex("CHANNEL=(\\d) SPOOL_ID=(\\d+)").find(g)!!.let { late = 2; due = it.groupValues[1].toInt() to it.groupValues[2].toInt() }; MockResponse().setBody("""{"result":"ok"}""") }
            "/server/spoolman/proxy" -> { val q = JSONObject(r.body.readUtf8()); assertEquals("GET", q.getString("request_method")); val id = q.getString("path").substringAfter("/v1/spool").removePrefix("/")
                val a = if (id.isEmpty()) known.values.joinToString(",", "[", "]") else known[id.toInt()]
                if (down) MockResponse().setBody("""{"result":{"response":null,"error":{"status_code":503,"message":"Spoolman server not available"}}}""")
                else if (old) if (a == null) MockResponse().setResponseCode(404).setBody("""{"error":{"code":404,"message":"No spool"}}""") else MockResponse().setBody("""{"result":$a}""")
                else MockResponse().setBody(if (a == null) """{"result":{"response":null,"error":{"status_code":404,"message":"No spool with ID $id found."}}}""" else """{"result":{"response":$a,"response_headers":{},"error":null}}""") }
            else -> { due?.let { (n, id) -> if (late-- <= 0) { rolls[n] = id; due = null } }
                MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"print_task_config":{"filament_type":["PLA","PLA","NONE","PETG"],"filament_exist":[true,true,false,true],"filament_official":${JSONArray(rolls.map { it > 0 })},"filament_spool_id":${JSONArray(rolls)}}}}}""") }
        }
    }

    @Test fun `puts a spool at a nozzle and takes it off`() = runBlocking {
        val u = U1(); u.known[1] = beige; u.known[4] = silk; val s = MockWebServer(); s.dispatcher = u; s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }; m.poll()
        for (old in listOf(false, true)) { u.old = old; assertEquals(listOf(1, 4), m.rolls().map { it.id }); assertEquals("80 g", m.roll(1)!!.grams); assertNull(m.roll(7)) }; u.old = false
        assertNull(m.setRoll(1, 4)); assertEquals("SET_SPOOL_ID CHANNEL=1 SPOOL_ID=4", u.sent.single()); assertEquals(4, m.poll().spools!!.slots[1].spool)
        assertTrue(m.setSpool(1, Reel("PLA"), null)!!.contains("Spoolman")); assertEquals(1, u.sent.size)
        assertNull(m.setRoll(1, 0)); assertEquals("SET_SPOOL_ID CHANNEL=1 SPOOL_ID=0", u.sent.last()); assertEquals(0, m.poll().spools!!.slots[1].spool)
        val n = u.sent.size
        assertTrue(m.setRoll(2, 4)!!.contains("Nothing")); assertTrue(m.setRoll(0, 7)!!.contains("doesn't have")); u.state = "printing"; assertTrue(m.setRoll(0, 4)!!.contains("printing")); u.state = "standby"
        u.down = true; assertTrue(runCatching { m.setRoll(0, 4) }.exceptionOrNull()!!.message!!.contains("can't reach Spoolman")); assertTrue(runCatching { m.rolls() }.isFailure); assertEquals(n, u.sent.size)
        s.shutdown()
    }

    @Test fun `is left out where the printer has no Spoolman`() = runBlocking {
        val u = U1(macro = false); val s = MockWebServer(); s.dispatcher = u; s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }; m.poll()
        assertTrue(m.setRoll(0, 4)!!.contains("isn't set up")); assertTrue(u.sent.isEmpty()); s.shutdown()
        assertFalse(PrinterState(Printer("1", "U1", "a", 1), isU1 = true).spoolman); assertTrue(PrinterState(Printer("1", "U1", "a", 1), isU1 = true, macros = listOf(Roll.MACRO)).spoolman)
    }
}
