package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ShelfTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun file(name: String, size: Int, fill: Int) = File(tmp.root, name).apply { writeBytes(ByteArray(size) { fill.toByte() }) }

    @Test fun `a model comes back as it was set up`() {
        val s = Shelf(File(tmp.root, "models")); val f = file("a.stl", 100, 1)
        val setup = Setup(Pose(Turn.about(0, 90).then(Turn.about(2, 15)), 62.5, 3, 4.0, -7.5), true, Inside(4, 0, "gyroid", 0.28, "outer_only", 8.0, 0, 7), true, 0, 2, TowerWish(false, null, 1, 30.5, 200.0))
        val k = s.keep(f, "a.stl", 0, "a.stl", 1)!!; assertNull(k.setup); s.set(k.id, setup.toJson())
        val again = s.keep(f, "renamed.stl", 0, "renamed.stl", 2)!!; val b = Setup.from(again.setup!!)!!
        assertArrayEquals(setup.pose.turn.m, b.pose.turn.m, 0.0); assertEquals(setup.copy(pose = setup.pose.copy(turn = b.pose.turn)), b); assertFalse(b.plain); assertTrue(Setup().plain)
        assertEquals("the same model is there once", listOf("renamed.stl"), s.all().map { it.name })
        s.set(k.id, null); assertNull(s.all().single().setup); assertNull("damaged", Setup.from(JSONObject("{\"turn\":[1,2]}")))
    }

    @Test fun `the oldest make room and no file is left behind`() {
        val dir = File(tmp.root, "models"); val s = Shelf(dir, 3, 1000); fun left() = dir.list()!!.filter { it != "list.json" }.size
        for (i in 1..5) s.keep(file("$i", 100, i), "$i", 0, "$i", i.toLong()); assertEquals(listOf("5", "4", "3"), s.all().map { it.name }); assertEquals(3, left())
        s.keep(file("big", 450, 9), "big", 0, "big", 6); s.keep(file("big2", 460, 8), "big2", 0, "big2", 7); assertEquals(listOf("big2", "big"), s.all().map { it.name }); assertEquals(2, left())
        assertNull("too big to keep", s.keep(file("huge", 600, 7), "huge", 0, "huge", 8)); assertEquals(2, s.all().size)
        val two = file("two.3mf", 100, 5); s.keep(two, "two.3mf", 0, "lid", 9); val box = s.keep(two, "two.3mf", 1, "box", 10)!!; assertEquals(listOf("box", "lid"), s.all().take(2).map { it.name })
        s.remove(box.id); assertTrue("the lid still needs the file", s.file(s.all().first()).exists()); File(dir, "list.json").writeText("nonsense"); assertEquals(emptyList<Kept>(), s.all())
    }

    @Test fun `a backup holds everything but the keys`() {
        val p = Printer("u", "U1", "100.1.2.3", 7125, apiKey = "MOONKEY", plug = Plug("H5", "AA:BB", "Plug"), loaded = "PETG")
        val bundle = JSONObject("""{"machine":{"name":"M","printer_settings_id":"M","printhost_apikey":"HOSTKEY","printhost_password":"HOSTPASS","print_host":"1.2.3.4","nozzle_diameter":["0.4"]},"process":[{"name":"P"}],"filament":[{"name":"F"}]}""")
        val text = Backup.make("1.23", 5, listOf(p), JSONObject().put("watch", false).put("goveeKey", "GOVEE"), Look(corner = 3), mapOf("printer" to "M", "supports tree" to true, "supports angle" to 40), listOf(bundle)).toString()
        for (secret in listOf("MOONKEY", "GOVEE", "HOSTKEY", "HOSTPASS", "1.2.3.4")) assertFalse(secret, secret in text)
        val b = Backup.read(text); assertEquals(p.copy(apiKey = ""), b.printers.single()); assertEquals(3, b.look.corner); assertFalse(b.settings.getBoolean("watch"))
        assertEquals(mapOf("printer" to "M", "supports tree" to true, "supports angle" to 40), b.slicing); assertEquals("M", b.presets.single().name); assertEquals(listOf("P"), b.presets.single().processNames)
        for (bad in listOf("", "{}", "[1]", text.dropLast(9), """{"app":"PrintDeck","backup":2}""")) try { Backup.read(bad); fail(bad) } catch (e: Backup.Trouble) { }
    }

    @Test fun `prints from the history`() {
        fun job(s: String) = PastPrint.from(JSONObject(s))
        val done = job("""{"job_id":"1","filename":"a.gcode","status":"completed","exists":true,"start_time":9.5,"print_duration":60,"filament_used":1000,"metadata":{"filament_total":1000,"filament_weight_total":3}}""")
        assertTrue(done.good); assertEquals(3.0, done.grams!!, 1e-9)
        val half = job("""{"job_id":"2","filename":"a.gcode","status":"cancelled","exists":false,"print_duration":30,"filament_used":500,"metadata":{"filament_total":1000,"filament_weight_total":3}}""")
        assertEquals(1.5, half.grams!!, 1e-9); assertEquals("Cancelled", half.words); assertNull(half.meta)
        assertNull(job("""{"job_id":"3","filename":"b.gcode","status":"klippy_shutdown","metadata":null,"filament_used":null}""").grams)
    }

    @Test fun `maintenance comes due once, by the printer's hours`() {
        val rails = Care("Rails", 300, 100.0); val belts = Care("Belts", 50, 380.0)
        assertEquals(20.0, rails.left(380.0), 1e-9); assertEquals(emptyList<Care>(), Care.check(listOf(rails, belts), 380.0).second)
        val (now, due) = Care.check(listOf(rails, belts), 401.0); assertEquals(listOf("Rails"), due.map { it.name }); assertEquals(emptyList<Care>(), Care.check(now, 420.0).second)
        assertEquals(belts, now[1]); assertEquals(3.0, Care.check(now, 3.0).first[0].since, 1e-9) // its history was cleared
        val p = Printer("u", "U1", "h", 7125, care = now); assertEquals(p, Printer.from(p.toJson())); assertEquals(emptyList<Care>(), Printer.from(p.toJson().apply { remove("care") }).care)
    }
}
