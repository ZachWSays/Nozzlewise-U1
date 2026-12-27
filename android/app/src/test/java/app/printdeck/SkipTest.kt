package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SkipTest {
    private fun read(exclude: String?) = Snapshot.parse(JSONObject("""{"print_stats":{"state":"printing","filename":"a.gcode"}${exclude?.let { ""","exclude_object":$it""" } ?: ""}}"""), null)
    private fun square(name: String, x: Int) = """{"name":"$name","center":[$x,0],"polygon":[[${x - 10},-10],[${x + 10},-10],[${x + 10},10],[${x - 10},10]]}"""
    private val two = "${square("BRACKET.STL_ID_0_COPY_0", -20)},${square("BRACKET.STL_ID_0_COPY_1", 20)}"

    @Test fun `reads the objects Klipper lists`() {
        val n = read("""{"objects":[$two],"excluded_objects":["BRACKET.STL_ID_0_COPY_1"],"current_object":"BRACKET.STL_ID_0_COPY_0"}""")
        assertEquals(listOf("Bracket", "Bracket"), n.parts.map { it.label }); assertEquals(4, n.parts[0].outline.size)
        assertEquals("BRACKET.STL_ID_0_COPY_0", n.printingPart); assertEquals(listOf("BRACKET.STL_ID_0_COPY_1"), n.skipped)
        assertEquals("", read("""{"objects":[],"excluded_objects":[],"current_object":null}""").printingPart)
        assertEquals("Fan duct left", Part("fan_duct_left").label)
    }

    @Test fun `says why nothing can be skipped`() {
        assertTrue(read(null).noSkipping!!.contains("printer.cfg"))
        assertTrue(read("""{"objects":[],"excluded_objects":[]}""").noSkipping!!.contains("Exclude objects"))
        assertTrue(read("""{"objects":[${square("A", 0)}],"excluded_objects":[]}""").noSkipping!!.contains("only one object"))
        assertNull(read("""{"objects":[$two],"excluded_objects":[]}""").noSkipping)
        assertTrue("the last one is a cancel", read("""{"objects":[$two],"excluded_objects":["BRACKET.STL_ID_0_COPY_1"]}""").noSkipping!!.contains("still printing"))
    }

    @Test fun `finds the object under a tap`() {
        val p = read("""{"objects":[$two,{"name":"DOT","center":[0,50]},{"name":"NOWHERE"}],"excluded_objects":[]}""").parts
        assertEquals(p[0], Part.at(p, -20.0, 0.0, 5.0)); assertEquals(p[1], Part.at(p, 29.0, 9.0, 5.0))
        assertEquals("near is near enough", p[1], Part.at(p, 32.0, 10.0, 5.0)); assertNull(Part.at(p, 90.0, 0.0, 5.0))
        assertEquals("DOT", Part.at(p, 0.0, 50.0, 5.0)!!.name); assertTrue(p[3].outline.isEmpty())
    }

    @Test fun `tells Klipper which one`() = runBlocking {
        val s = MockWebServer(); s.enqueue(MockResponse().setBody("""{"result":"ok"}""")); s.start()
        Moonraker(Printer("1", "x", s.hostName, s.port)) { OkHttpClient() }.skip("BRACKET.STL_ID_0_COPY_1")
        assertEquals("EXCLUDE_OBJECT NAME=BRACKET.STL_ID_0_COPY_1", JSONObject(s.takeRequest().body.readUtf8()).getString("script")); s.shutdown()
    }
}
