package app.printdeck

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class LiveTest {
    private fun read(s: String) = File.createTempFile("live", ".gcode").let { f -> try { f.writeText(s); Toolpath.read(f)!! } finally { f.delete() } }
    /** A square tube, one wall inside the other, with a corner of infill. */
    private fun tube(layers: Int) = buildString {
        append("G90\nM83\nG1 X5 Y5 E9\n")
        for (l in 0 until layers) {
            append(";LAYER_CHANGE\nG1 Z%.1f F600\n;HEIGHT:0.2\n".format(java.util.Locale.US, 0.2 * (l + 1)))
            append("G1 X20.4 Y20.4 F9000\n;TYPE:Inner wall\nG1 X39.6 E1\nG1 Y39.6 E1\nG1 X20.4 E1\nG1 Y20.4 E1\nG1 X20 Y20\n;TYPE:Outer wall\nG1 X40 E1\nG1 Y40 E1\nG1 X20 E1\nG1 Y20 E1\n")
        }
    }

    @Test fun `every line knows where in the file it ends`() {
        val s = ";é\r\nG90\r\nM83\n;LAYER_CHANGE\nG1 Z.2\nEXCLUDE_OBJECT_START NAME=Left_1\nG1 X10 E1\nEXCLUDE_OBJECT_END NAME=Left_1\nT2 ; next\nG1 X20 E1\nG1 X30 E1"
        val p = read(s); val b = s.toByteArray(); fun after(what: String) = String(b, Charsets.ISO_8859_1).indexOf(what) + what.length + 1
        assertEquals(listOf(after("G1 X10 E1"), after("G1 X20 E1"), b.size), p.ends.toList())
        assertEquals(listOf("Left_1"), p.objects); assertEquals(listOf(0, 2, 2), List(3, p::tool)); assertEquals(p.kinds(0), p.kinds(1))
        assertEquals(0, p.readBy(after("G1 Z.2").toLong())); assertEquals(1, p.readBy(after("G1 X10 E1").toLong())); assertEquals(3, p.readBy(9999))
    }
    private fun Toolpath.kinds(i: Int) = line(i)[7]

    @Test fun `long lines and many of them read the same as ever`() {
        val s = buildString { append("M83\n;LAYER_CHANGE\nG1 Z.2\n"); for (i in 1..9000) append("G1 X$i E1 ;${"x".repeat(i % 97)}\n"); append(";" + "y".repeat(200_000) + "\nG1 X1 E1\n") }
        val p = read(s); assertEquals(9001, p.total); assertEquals(s.length, p.ends.last()); for (i in 0 until 9000) assertEquals(i + 1f, p.end(i, 2))
    }

    @Test fun `the shell leaves out what is hidden`() {
        val p = read(tube(5)); val s = p.shell(); assertEquals(40, p.total); assertEquals(20, s.total); assertEquals(5, s.layers); assertEquals(setOf(0f), List(20) { s.line(it)[7] }.toSet())
        assertEquals(listOf(0, 4, 8, 12, 16, 20), s.starts.toList()); assertEquals(3, p.layerOf(24)); assertEquals(2, p.layerOf(23)); assertEquals(20f, p.around[0]); assertEquals(40f, p.around[3])
    }

    /** A printer that runs along the lines at one speed, reads [ahead] seconds further, and is asked every [every] seconds. What is drawn has to be where it was a moment before. */
    private fun run(p: Toolpath, speed: Double, ahead: Double, every: Double, zoff: Double = 0.0, wobble: Double = 0.0): Pair<Double, Int> {
        class At(val t: Double, val line: Int, val x0: Double, val y0: Double, val x1: Double, val y1: Double)
        val plan = ArrayList<At>(); var t = 0.0; var x = 0.0; var y = 0.0
        for (i in 0 until p.total) for ((a, b) in listOf(p.end(i, 0) to p.end(i, 1), p.end(i, 2) to p.end(i, 3))) { plan += At(t, i, x, y, a.toDouble(), b.toDouble()); t += hypot(a - x, b - y) / speed; x = a.toDouble(); y = b.toDouble() }
        fun where(at: Double): Triple<Double, Double, Int> { val k = plan.indexOfLast { it.t <= at }.coerceAtLeast(0); val s = plan[k]; val long = hypot(s.x1 - s.x0, s.y1 - s.y0); val u = if (long > 0) ((at - s.t) * speed / long).coerceIn(0.0, 1.0) else 1.0; return Triple(s.x0 + (s.x1 - s.x0) * u, s.y0 + (s.y1 - s.y0) * u, s.line) }
        val f = Follow(p); var worst = 0.0; var off = 0; var far = 0; var back = 0; var next = 0.0; var now = 0.0; val end = t; var last = 0
        while (now < end) {
            if (now >= next) { val (hx, hy, l) = where(now); val read = where(now + ahead).third; f.heard(Motion(5000 + now, hx + wobble, hy - wobble, p.top(l) + zoff, speed, p.ends[read].toLong(), 0), 100 + now + 0.03); next += every }
            if (now > 4) { val d = f.at(100 + now + 0.03)!!; val (wx, wy, l) = where(now - Follow.LAG); worst = maxOf(worst, hypot(d.x - wx, d.y - wy)); if (minOf(abs(d.line - l) % 8, 8 - abs(d.line - l) % 8) > 1) off++; if (abs(d.line - l) > 9) far++; if (d.line < last) back++; last = d.line }
            now += 0.02
        }
        assertEquals("more than a layer away", 0, far); assertTrue("went back $back times", back <= if (zoff == 0.0) 0 else 1) // a bed that is off by a layer can make it think it is one ahead, until it finds out
        return worst to off
    }

    @Test fun `the nozzle is drawn where it was`() {
        val p = read(tube(60))
        for ((speed, ahead, every) in listOf(Triple(60.0, 1.0, 0.25), Triple(200.0, 2.0, 0.3), Triple(300.0, 0.5, 0.45))) {
            val (worst, off) = run(p, speed, ahead, every); assertTrue("$speed mm/s: $worst mm off", worst < 1.5); assertEquals("$speed mm/s", 0, off)
        }
    }
    @Test fun `it doesn't mind a bed that isn't flat or a nozzle that sits a little aside`() { val (worst, off) = run(read(tube(60)), 150.0, 1.5, 0.3, zoff = 0.25, wobble = 0.15); assertTrue("$worst mm", worst < 2.5); assertEquals(0, off) }

    @Test fun `a change of toolhead goes through the air and comes back`() {
        val p = read(tube(3)); val f = Follow(p); fun say(t: Double, x: Double, y: Double, line: Int, tool: Int) = f.heard(Motion(t, x, y, .2, 100.0, p.ends[line].toLong(), tool), t)
        say(0.0, 30.0, 20.4, 5, 0); say(0.3, 39.6, 30.0, 5, 0); say(0.6, 150.0, 250.0, 5, 1); say(0.9, 100.0, 270.0, 5, 1); say(1.2, 25.0, 39.6, 6, 1)
        val air = f.at(0.75 + Follow.LAG)!!; assertFalse(air.hot); assertEquals(1, air.head); assertEquals(125.0, air.x, 1.0); assertEquals(1, air.line)
        assertTrue(f.at(0.15 + Follow.LAG)!!.hot); assertEquals(2, f.at(9.0)!!.line); assertFalse(f.at(9.0)!!.hot)
        // Printed once more from the start.
        say(1.5, 30.0, 20.4, 0, 0); assertEquals(0, f.at(9.0)!!.line)
    }

    @Test fun `asks for what moves and gets the file whole`() = MockWebServer().use { w ->
        w.enqueue(MockResponse().setBody("""{"result":{"eventtime":12.5,"status":{"motion_report":{"live_position":[10.5,20.5,0.45,3],"live_velocity":120},"virtual_sdcard":{"file_position":777},"toolhead":{"extruder":"extruder2","position":[1,2,3,4]},"gcode_move":{"homing_origin":[0.5,0.5,0.05,0]}}}}"""))
        w.enqueue(MockResponse().setBody("""{"result":{"eventtime":13,"status":{"toolhead":{"position":[1,2,3,4]}}}}""")); w.enqueue(MockResponse().setBody("G1 X1\n")); w.enqueue(MockResponse().setResponseCode(404))
        val m = Moonraker(Printer("a", "A", w.hostName, w.port)) { okhttp3.OkHttpClient() }; val f = File.createTempFile("got", null)
        runBlocking {
            val a = m.motion()!!; assertEquals(listOf(12.5, 10.0, 20.0, 0.4, 120.0), listOf(a.at, a.x, a.y, a.z, a.speed).map { Math.round(it * 1e6) / 1e6 }); assertEquals(777L, a.byte); assertEquals(2, a.tool); assertTrue("live_position" in w.takeRequest().body.readUtf8())
            assertEquals(1.0, m.motion()!!.x, 0.0); w.takeRequest()
            var far = 0f; m.fetch("some dir/a b.gcode", f) { far = it }; assertEquals("G1 X1\n", f.readText()); assertEquals(1f, far); assertEquals("/server/files/gcodes/some%20dir/a%20b.gcode", w.takeRequest().path)
            assertTrue(runCatching { m.fetch("x", f) {} }.exceptionOrNull() is ApiError)
        }; f.delete(); Unit
    }
}
