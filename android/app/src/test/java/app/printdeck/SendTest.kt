package app.printdeck

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URL
import java.security.MessageDigest

class SendTest {
    private val u1 = Cut("Fan duct", "U1", 4, mapOf(3 to "PLA"), listOf(100.0, 170.0, 100.0, 150.0, 40.0))
    private val one = Cut("Fan duct", "C1", 1, mapOf(0 to "PLA"), listOf(-30.0, 30.0, -20.0, 20.0, 40.0))
    private fun file(n: Int) = File.createTempFile("send", null).apply { deleteOnExit(); writeText("G1 X1 Y1 E1 ; a line of a print\n".repeat(n)) }
    private fun trouble(f: suspend () -> Unit) = runBlocking { runCatching { f() } }.exceptionOrNull()?.message

    @Test fun `names a file so that every printer takes it`() {
        assertEquals("3DBenchy.gcode", Parcel.name("3DBenchy", emptyList()))
        assertEquals("3DBenchy-3.gcode", Parcel.name("3DBenchy", listOf("3dbenchy.gcode", "3DBenchy-2.gcode", "parts/x.gcode")))
        assertEquals("a_b_c _1 v2_.gcode", Parcel.name("a/b\\c #1 v2?", emptyList())); assertEquals("Model.gcode", Parcel.name(" .. ", emptyList()))
        assertTrue(Parcel.name("x".repeat(300), emptyList()).length < 100); assertEquals("H_lse.gcode", Parcel.name("H\u00fclse", emptyList()))
    }

    @Test fun `keeps a file from the wrong printer`() {
        val bed = listOf(0.0, 271.0, 0.0, 335.0, 275.0); val small = listOf(-120.0, 120.0, -80.0, 80.0, 150.0)
        assertNull(Parcel.mismatch(u1, "U1", 4, bed)); assertNull(Parcel.mismatch(one, "C1", 1, small)); assertNull(Parcel.mismatch(one, "C1", 1, null))
        assertTrue(Parcel.mismatch(u1, "C1", 1, small)!!.contains("4 nozzles")); assertTrue(Parcel.mismatch(one, "U1", 4, bed)!!.contains("1 nozzle,"))
        assertTrue(Parcel.mismatch(one, "Other", 1, bed)!!.contains("another bed"))
    }

    @Test fun `asks for the filament at the nozzle it prints with`() {
        fun slot(type: String) = Slot(type, null)
        val m = Sliced(100.0, 12.0, 4.0, 10, 1.0, u1).meta("a.gcode")!!
        assertEquals(listOf(0.0, 0.0, 0.0, 12.0), m.used)
        val spools = Spools(listOf(slot("PLA"), slot("PLA"), slot("PLA"), slot("PETG")), listOf(0, 1, 2, 0))
        // An earlier print's map would send it to nozzle 1, where PLA is; this file goes to nozzle 4, where it isn't.
        assertTrue(FilamentCheck.check(m, spools.straight()) is FilamentCheck.Wrong)
        assertFalse(FilamentCheck.check(m, spools.copy(slots = spools.slots.dropLast(1) + slot("PLA")).straight()) is FilamentCheck.Wrong)
    }

    @Test fun `uploads with a checksum and uses the name it got`() = runBlocking {
        val s = MockWebServer(); s.enqueue(MockResponse().setResponseCode(201).setBody("""{"item":{"path":"short.gcode","root":"gcodes"},"print_started":false}"""))
        s.enqueue(MockResponse().setResponseCode(413)); s.enqueue(MockResponse().setResponseCode(422)); s.start()
        val c = Moonraker(Printer("1", "U1", s.hostName, s.port, apiKey = "k")) { OkHttpClient() }; val f = file(20_000); var last = 0
        assertEquals("short.gcode", c.upload(f, "a long name.gcode") { last = it }); assertEquals(100, last)
        val r = s.takeRequest(); val body = r.body.readUtf8(); assertEquals("/server/files/upload", r.path); assertEquals("k", r.getHeader("X-Api-Key"))
        assertTrue(body.contains(f.readText())); assertTrue(body.contains("filename=\"a long name.gcode\"")); assertFalse(body.contains("name=\"print\""))
        assertTrue(body.contains(MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }))
        assertTrue(trouble { c.upload(f, "a.gcode") {} }!!.contains("no room")); assertTrue(trouble { c.upload(f, "a.gcode") {} }!!.contains("damaged"))
        s.shutdown()
    }

    /** With SIM_LOCAL=1 the simulator also listens on this computer; see tailnet/sim_test.go. Runs only here, with SIM_LOCAL set for the tests too. */
    @Test fun `sends to the simulated printers`() = runBlocking {
        assumeTrue(System.getenv("SIM_LOCAL") != null)
        fun sim(q: String) = URL("http://127.0.0.1:8899/sim?$q").readText()
        val c = Moonraker(Printer("1", "U1", "127.0.0.1", 8901)) { OkHttpClient() }; val f = file(200_000)
        fun starts() = sim("p=u1").split("print/start").size
        val started = starts() // the simulator may have been used before
        sim("p=u1&state=standby&map=0,0,0,0,0,0")
        val name = Parcel.deliver(c, "U1", u1, f) {}; assertTrue(c.files().any { it.path == name && it.size == f.length() })
        assertNotEquals(name, Parcel.deliver(c, "U1", u1, f) {})
        assertEquals(started, starts()); assertNull(c.useNozzles(setOf(3))); assertEquals(3, c.poll().spools!!.map[3]); assertNull(c.useNozzles(setOf(0, 2))); assertEquals(listOf(0, 2), c.poll().spools!!.map.let { listOf(it[0], it[2]) })
        sim("p=u1&state=printing"); assertEquals("Another print is running.", c.useNozzles(setOf(2))); sim("p=u1&state=standby")
        sim("p=u1&refuse=damaged"); assertTrue(trouble { Parcel.deliver(c, "U1", u1, f) {} }!!.contains("damaged"))
        // Stopping halfway leaves nothing behind.
        val before = c.files().size; val begun = CompletableDeferred<Unit>(); val big = file(3_000_000)
        val j = launch { try { Parcel.deliver(c, "U1", u1, big) { begun.complete(Unit) } } catch (e: CancellationException) { throw e } }
        begun.await(); j.cancelAndJoin(); assertTrue(j.isCancelled); Thread.sleep(500); assertEquals(before, c.files().size)
        val ff = Moonraker(Printer("2", "C1", "127.0.0.1", 8902, apiKey = "k")) { OkHttpClient() }
        assertTrue(trouble { Parcel.deliver(ff, "C1", u1, f) {} }!!.contains("4 nozzles")); Parcel.deliver(ff, "C1", one, f) {}; assertNull(ff.useNozzles(setOf(0)))
        assertFalse(sim("p=ff").contains("SET_PRINT"))
    }

    /** MOONRAKER is the port of a real one on this computer and GCODE a file sliced here. Runs only here. */
    @Test fun `sends to Moonraker itself`() = runBlocking {
        val port = System.getenv("MOONRAKER")?.toInt(); assumeTrue(port != null)
        val c = Moonraker(Printer("1", "U1", "127.0.0.1", port!!)) { OkHttpClient() }; val f = File(System.getenv("GCODE"))
        val name = c.upload(f, Parcel.name("Benchy (v2) & more", emptyList())) {}; val m = c.metadata(name)!!
        println("SENT $name ${m.materials} ${m.used} ${m.estimated} ${m.layers}"); if (f.useLines { l -> l.take(200).any { "thumbnail begin 300x300" in it } }) assertNotNull(m.thumb); println("SENT picture ${m.thumb}"); assertEquals(3, m.used.indexOfFirst { it > 0 }); assertEquals(f.length(), c.files().first { it.path == name }.size)
    }
}
