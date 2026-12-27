package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import javax.net.SocketFactory

class LanTest {
    private fun about(type: String = "Snapmaker U1", serial: String = "A1", name: String = "") = """{"result":{"system_info":{"cpu_info":{},"product_info":{"machine_type":"$type","serial_number":"$serial","device_name":"$name","nozzle_diameter":[0.4,0.4,0.4,0.4]}}}}"""
    private fun near(a: String, prefix: Int) = Lan.neighbours(InetAddress.getByName(a).address, prefix)
    private class Fake(val asked: ArrayList<String> = ArrayList(), val say: (String) -> MockResponse) : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { synchronized(asked) { asked += request.path!! }; return say(request.path!!) } }

    @Test fun `every other address of a home network is looked at, and no more of a big one than is near`() {
        val home = near("192.168.1.42", 24); assertEquals(253, home.size); assertEquals("192.168.1.1", home.first()); assertEquals("192.168.1.254", home.last()); assertFalse("192.168.1.42" in home)
        assertEquals(listOf("10.0.0.5"), near("10.0.0.6", 30)); val big = near("172.16.5.9", 16); assertEquals(1021, big.size); assertTrue("172.16.4.1" in big && "172.16.7.254" in big && "172.16.8.1" !in big); assertTrue("200.10.0.1" in near("200.10.0.77", 24))
    }
    @Test fun `only a U1 is taken for one`() {
        assertEquals(FoundU1("", 7125, "Snapmaker U1", "A1"), Lan.read(about())); assertEquals("Shed", Lan.read(about(name = "Shed"))!!.name); assertEquals("Snapmaker U1", Lan.read(about(name = "lava"))!!.name)
        assertNull(Lan.read(about(type = "Something"))); assertNull(Lan.read("""{"result":{"system_info":{}}}""")); assertNull(Lan.read("<html>"))
    }
    @Test fun `a search finds the printer, and says why something else isn't it`() = runBlocking {
        val u1 = MockWebServer().apply { dispatcher = Fake { MockResponse().setBody(about()) }; start() }; val c = OkHttpClient()
        assertEquals(listOf(FoundU1("127.0.0.1", u1.port, "Snapmaker U1", "A1")), Lan.scan(c, listOf("127.0.0.1", "127.0.0.2"), SocketFactory.getDefault(), u1.port).distinctBy { it.serial })
        u1.dispatcher = Fake { MockResponse().setResponseCode(404) }; assertTrue(Lan.scan(c, listOf("127.0.0.1"), SocketFactory.getDefault(), u1.port).isEmpty())
        assertThrows(NotU1::class.java) { runBlocking { Lan.ask(c, "127.0.0.1", u1.port) } }; u1.dispatcher = Fake { MockResponse().setResponseCode(401) }; assertThrows(Unauthorized::class.java) { runBlocking { Lan.ask(c, "127.0.0.1", u1.port) } }
        u1.shutdown()
    }
    @Test fun `another printer at the same address is never told anything`() {
        val asked = ArrayList<String>(); var serial = "B2"; val s = MockWebServer().apply { dispatcher = Fake(asked) { if (it == "/machine/system_info") MockResponse().setBody(about(serial = serial)) else MockResponse().setBody("ok") }; start() }
        fun go(p: Printer) = OkHttpClient.Builder().addInterceptor(Lan.sure(p)).build().let { c -> { c.newCall(Request.Builder().url("${p.base}/printer/gcode/script").build()).execute().use { it.body!!.string() } } }
        val p = Printer("1", "U1", s.hostName, s.port, serial = "A1"); val say = go(p)
        repeat(2) { assertThrows(IOException::class.java) { say() } }; assertFalse("/printer/gcode/script" in asked); serial = "A1"; assertEquals("ok", say()); val n = asked.size; assertEquals("ok", say()); assertEquals("asked who it is only once", n + 1, asked.size)
        serial = ""; assertEquals("ok", go(p)()); asked.clear(); assertEquals("ok", go(p.copy(serial = ""))()); assertEquals(1, asked.size); s.shutdown()
    }
}
