package app.printdeck

import app.printdeck.Route.How.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RouteTest {
    private val red = Slot("PLA", 0xE82E1B); private val black = Slot("PETG", 0); private val none = Slot("", null, false)
    private val slots = listOf(Slot("PLA", 0x6A3FC4), Slot("PLA", 0xEFB02E), red, none); private val even = (0..3).associateWith { Fitted(0.4, false) }
    private val file = Meta("a", filamentG = 31.0, materials = listOf("PLA", "PLA", "PLA", "PLA"), used = listOf(17.0, 14.0, 0.0, 0.0), colours = listOf(0x6A3FC4, 0xEFB02E, 0xFFFFFF, 0xFFFFFF), sizes = List(4) { 0.4 })
    private fun check(to: Map<Int, Int?>, s: List<Slot> = slots, f: Map<Int, Fitted> = even, m: Meta = file) = Route.check(Route.needs(m), to, s, f)

    @Test fun `lists what the file really prints with`() {
        val n = Route.needs(file); assertEquals(listOf(Need(0, "PLA", 0x6A3FC4, 17.0, 0.4), Need(1, "PLA", 0xEFB02E, 14.0, 0.4)), n); assertEquals(mapOf(0 to 0, 1 to 1), Route.sliced(n, 4))
        assertEquals(listOf(3), Route.needs(file.copy(used = listOf(0.0, 0.0, 0.0, 9.0))).map { it.n })
        // All white is what a slicer writes that was told no colors.
        assertTrue(Route.needs(file.copy(colours = List(4) { 0xFFFFFF })).all { it.colour == null })
        assertTrue(Route.needs(null).isEmpty()); assertTrue(Route.needs(Meta("a")).isEmpty()); assertTrue(Route.needs(Meta("a", materials = listOf("PLA", "PETG"))).isEmpty()); assertEquals("PLA", Route.needs(Meta("a", materials = listOf("PLA"))).single().type)
        val six = Route.needs(file.copy(used = listOf(1.0, 0.0, 0.0, 0.0, 0.0, 2.0))); assertEquals(mapOf(0 to 0, 5 to null), Route.sliced(six, 4)); assertEquals("PLA", six.first().type); assertEquals(0.4, six.last().size!!, 0.0)
    }

    @Test fun `reads colors and sizes from the printer's words`() {
        val m = Meta.from(JSONObject("""{"filament_type":"PLA;PETG","filament_weight":[1.5,2],"filament_weight_total":3.5,"filament_colour":"#FF0000;#00ff00FF;;#12","nozzle_diameter_list":[0.4,0.6],"nozzle_diameter":0.4}"""), "x")
        assertEquals(listOf(0xFF0000, 0x00FF00, null, null), m.colours); assertEquals(listOf(0.4, 0.6), m.sizes); assertEquals(listOf(0.6), Meta.from(JSONObject("""{"nozzle_diameter":0.6}"""), "x").sizes)
        Meta.from(JSONObject("{}"), "x").let { assertTrue(it.colours.isEmpty() && it.sizes.isEmpty()) }
    }

    @Test fun `stops, asks or says`() {
        assertTrue(check(mapOf(0 to 0, 1 to 1)).isEmpty()); assertTrue(check(mapOf(0 to 1, 1 to 2)).isEmpty())
        check(mapOf(0 to 0, 1 to 3)).single().let { assertEquals(Block, it.how); assertEquals("Nothing is loaded in nozzle 4", it.title); assertEquals(setOf(1), it.at) }
        check(mapOf(0 to 0, 1 to 2), f = even + (2 to Fitted(0.6, false))).single().let { assertEquals(Block, it.how); assertEquals("Nozzle 3 is 0.6 mm", it.title); assertTrue("sliced for 0.4 mm" in it.text) }
        check(mapOf(0 to 0, 1 to 2), slots.toMutableList().also { it[2] = black }).single().let { assertEquals(Ask, it.how); assertEquals("Sliced for PLA, but nozzle 3 has PETG", it.title) }
        check(mapOf(0 to 2, 1 to 2)).single().let { assertEquals(Say, it.how); assertEquals("These two will be one color", it.title); assertEquals("Both print from nozzle 3, in red. 31 g of that spool is needed.", it.text) }
        check(mapOf(0 to 0, 1 to null)).single().let { assertEquals(Block, it.how); assertTrue("filament 2" in it.title) }
        // The worst comes first, and what isn't known is said.
        assertEquals(listOf(Block, Ask), check(mapOf(0 to 3, 1 to 2), slots.toMutableList().also { it[2] = black }).map { it.how })
        assertEquals(listOf("Check the spool in nozzle 1", "Check the nozzle size"), check(mapOf(0 to 0, 1 to 1), slots.toMutableList().also { it[0] = Slot("", null) }, emptyMap()).map { it.title })
        check(mapOf(0 to 0, 1 to 1), m = file.copy(sizes = emptyList())).single().let { assertEquals(Say, it.how); assertTrue("This file doesn't say" in it.text) }
        assertEquals(Say, check(mapOf(0 to 0, 1 to 1), m = file.copy(materials = emptyList())).first().how)
        // Varieties of one material don't matter, as in the check of the spools.
        assertTrue(check(mapOf(0 to 0, 1 to 1), slots.toMutableList().also { it[0] = Slot("PLA-CF", 0) }).isEmpty())
    }

    @Test fun `sends the map, reads it back and takes it away again`() = runBlocking {
        val s = MockWebServer(); val sent = ArrayList<String>(); val map = MutableList(32) { if (it < 4) it else 0 }; map[3] = 1; var used = "[true,true,true,true]"; var deaf = false; var state = "standby"
        s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse = when (r.requestUrl!!.encodedPath) {
            "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":["print_stats","webhooks","machine_state_manager","print_task_config"]}}""")
            "/printer/gcode/script" -> { val g = JSONObject(r.body.readUtf8()).getString("script"); sent += g
                if (!deaf) { Regex("CONFIG_EXTRUDER=(\\d+) MAP_EXTRUDER=(\\d)").findAll(g).forEach { map[it.groupValues[1].toInt()] = it.groupValues[2].toInt() }; Regex(" EXTRUDERS=([\\d,]+)").find(g)?.let { m -> val l = m.groupValues[1].split(","); used = (0..3).map { "$it" in l }.toString() } }
                MockResponse().setBody("""{"result":"ok"}""") }
            else -> MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"$state"},"print_task_config":{"filament_type":["PLA","PLA","PLA","PLA"],"auto_bed_leveling":false,"flow_calibrate":false,"time_lapse_camera":false,"extruders_used":$used,"extruder_map_table":$map}}}}""")
        } }; s.start(); val m = Moonraker(Printer("1", "U1", s.hostName, s.port)) { OkHttpClient() }
        m.poll()
        // Filament 4 isn't in the file, and what an earlier one left for it goes.
        assertNull(m.useNozzles(mapOf(0 to 2, 1 to 2, 5 to 1))); assertEquals("SET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=0 MAP_EXTRUDER=2\nSET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=1 MAP_EXTRUDER=2\nSET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=3 MAP_EXTRUDER=3\nSET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=5 MAP_EXTRUDER=1\nSET_PRINT_USED_EXTRUDERS EXTRUDERS=1,2", sent.single())
        assertEquals("[false, true, true, false]", used); m.straighten(mapOf(0 to 2, 1 to 2, 5 to 1)); assertEquals(List(32) { if (it < 4) it else 0 }, map)
        // The flow is tuned at the nozzles that print.
        assertEquals("SET_PRINT_USED_EXTRUDERS EXTRUDERS=1,2\nSET_PRINT_PREFERENCES BED_LEVEL=0 FLOW_CALIBRATE=1 TIME_LAPSE_CAMERA=0", Prelude(false, true, false).script(Route(mapOf(0 to 2, 1 to 2, 5 to 1), emptyMap()).nozzles, false))
        deaf = true; assertEquals("The printer didn't accept nozzle 1.", m.useNozzles(mapOf(0 to 0, 1 to 1))); assertNotNull(m.useNozzles(mapOf(0 to 1, 1 to 2)))
        val n = sent.size; state = "printing"; assertEquals("Another print is running.", m.useNozzles(mapOf(0 to 0))); m.straighten(mapOf(0 to 0)); assertEquals("nothing is sent during a print", n, sent.size); s.shutdown()
    }

    @Test fun `writes the real colors in the file`() {
        val a = File.createTempFile("aaa", null); val b = File.createTempFile("bbb", null); a.writeText("; filament_colour = #FFFFFF;#FFFFFF;#FFFFFF;#FFFFFF\n; default_filament_colour = ;;;\nG1 X1 Y1\n")
        val p = SliceProfile("""{"printable_area":["0x0","200x0","200x200","0x200"],"printable_height":"200","nozzle_diameter":["0.4","0.4","0.4","0.4"]}"""); p.colours = listOf(0xFF0000, null, 0x0000FF); p.putBack(a, b)
        assertEquals(listOf("; filament_colour = #FF0000;#FFFFFF;#0000FF;#FFFFFF", "; default_filament_colour = ;;;", "G1 X1 Y1"), b.readLines()); a.delete(); b.delete()
    }
}
