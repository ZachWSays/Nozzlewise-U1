package app.printdeck

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PrintClockTest {
    /**
     * A print whose bytes say little about its time: the first [slow] percent of the time take few bytes, the rest many.
     * [swaps] are the percents at which the nozzle changes.
     */
    private fun file(minutes: Int, swaps: List<Int> = emptyList(), pad: Int = 40, slow: Int = 50) = buildString {
        append("; HEADER\nM73 P0 R$minutes\nT3\nT3\nSM_PRINT_FLOW_CALIBRATE INDEX=3\n;LAYER_CHANGE\nT3\n"); var tool = 3; var left = minutes
        for (p in 0 until 100) {
            if (p > 0) append("M73 P$p R$left\n")
            if (p in swaps) { tool = if (tool == 3) 2 else 3; append("; toolchange #1\nT$tool\n"); if (tool == 2) append("SM_PRINT_PREEXTRUDE_FILAMENT INDEX=2\n") }
            val lines = if (p < slow) pad else pad * 5; val parts = (minutes / 100).coerceAtLeast(1)
            for (k in 1..parts) {
                repeat(lines / parts) { append("G1 X10.123 Y20.456 E.0123\n") }
                val now = Math.round(minutes * (100 - p - k.toDouble() / parts) / 100).toInt(); if (now != left) { left = now; append("M73 P$p R$left\n") }
            }
        }
        append("M73 P100 R0\n; total filament change = ${swaps.size}\n"); repeat(300) { append("; some_setting = 1\n") }
    }
    private fun at(f: String, percent: Int) = f.indexOf("M73 P$percent ").toLong() + 12
    private fun marks(f: String, minutes: Int) = PrintClock.Reader().apply { read(f.byteInputStream(), 0, true) }.marks(minutes * 60.0)!!
    private fun snap(f: String, at: Long, printed: Double, speed: Double = 1.0) = Snapshot(phase = Phase.Printing, filename = "a.gcode", progress = at.toDouble() / f.length, filePosition = at, printSeconds = printed, speed = speed)

    @Test fun `the time goes by the slicer and not by the bytes`() {
        val f = file(60); val c = PrintClock(marks(f, 60), 3600.0); val x = snap(f, at(f, 50), 1800.0 + 400)
        assertTrue(x.progress < 0.2)
        val y = c.on(x); assertEquals(0.5, y.progress, 0.01); assertEquals(1800.0, y.remaining!!, 60.0); assertEquals(x.progress, y.fileProgress, 1e-9)
    }

    @Test fun `purging before the first layer doesn't count`() {
        val f = file(60); val c = PrintClock(marks(f, 60), 3600.0); val start = f.indexOf("SM_PRINT_FLOW").toLong()
        for (t in 0..300 step 10) { val y = c.on(snap(f, start, t.toDouble())); assertEquals(0.0, y.progress, 0.01); assertEquals(3600.0, y.remaining!!, 1.0) }
        val y = c.on(snap(f, at(f, 10), 660.0)); assertEquals(3240.0, y.remaining!!, 40.0)
    }

    @Test fun `it learns how slow the printer really is`() {
        val f = file(60); val c = PrintClock(marks(f, 60), 3600.0); var y: Snapshot? = null; var before = 0.0
        for (p in 1..50) { y = c.on(snap(f, at(f, p), 300 + p * 36 * 1.3)); assertTrue(y.progress >= before); before = y.progress }
        assertEquals(1800 * 1.3, y!!.remaining!!, 80.0)
    }

    @Test fun `changes still to come are counted, and learned from those before`() {
        val f = file(20, listOf(83, 89)); val m = marks(f, 20); assertEquals(2.0, m.allSwaps, 0.0); assertEquals(1, m.primeAt.size)
        val late = PrintClock(m, 1200.0).on(snap(f, at(f, 80), 1100.0)); assertEquals(240 + 2 * 8 + 20.0, late.remaining!!, 6.0)
        val many = (4..96 step 2).toList(); val g = file(60, many); val c = PrintClock(marks(g, 60), 3600.0); var y: Snapshot? = null; var t = 0.0
        for (p in 1..50) { t += 36 + (if (p - 1 in many) 40 else 0) + if (p == 5) 20 else 0; y = c.on(snap(g, at(g, p), t)) }
        val real = 1800 + many.count { it >= 50 } * 40.0; assertTrue("${y!!.remaining} for $real", abs(y.remaining!! - real) < real * 0.12)
    }

    @Test fun `printing the file again starts over`() {
        val f = file(60); val c = PrintClock(marks(f, 60), 3600.0)
        assertEquals(0.9, c.on(snap(f, at(f, 90), 3300.0)).progress, 0.01); assertEquals(0.02, c.on(snap(f, at(f, 2), 80.0)).progress, 0.01)
        assertTrue(c.on(snap(f, f.length.toLong(), 3700.0)).progress < 1.0)
        val done = Snapshot(phase = Phase.Complete, progress = 1.0); assertSame(done, c.on(done))
    }

    @Test fun `a faster speed shortens what is left`() {
        val f = file(60); assertEquals(900.0, PrintClock(marks(f, 60), 3600.0).on(snap(f, at(f, 50), 1800.0, 2.0)).remaining!!, 30.0)
    }

    @Test fun `a file without time is left alone`() {
        val r = PrintClock.Reader(); r.read("T0\n;LAYER_CHANGE\nG1 X1 E1\n".repeat(500).byteInputStream(), 0, true); assertNull(r.marks(3600.0))
    }

    @Test fun `a large file is read in pieces, and a printer that can't do that is asked no more than that`() = runBlocking {
        val f = file(600, listOf(20, 40, 60, 80), pad = 3300); assertTrue(f.length > PrintClock.WHOLE); var asked = 0L; var pieces = true; var reads = 0; var at = 0L
        val s = MockWebServer(); s.dispatcher = object : Dispatcher() { override fun dispatch(q: RecordedRequest): MockResponse { val u = q.path!!; return when {
            "objects/list" in u -> MockResponse().setBody("""{"result":{"objects":["print_stats","virtual_sdcard","gcode_move","toolhead","webhooks"]}}""")
            "objects/query" in u -> MockResponse().setBody("""{"result":{"status":{"webhooks":{"state":"ready"},"print_stats":{"state":"printing","filename":"a.gcode","print_duration":18000},"virtual_sdcard":{"file_position":$at,"progress":0.1}}}}""")
            "metadata" in u -> MockResponse().setBody("""{"result":{"estimated_time":36000,"size":${f.length},"modified":1,"gcode_start_byte":10,"gcode_end_byte":${f.length - 9}}}""")
            else -> { reads++; val g = q.getHeader("Range")?.takeIf { pieces }?.removePrefix("bytes=")?.split('-')?.map { it.toInt() }
                if (g == null) MockResponse().setBody("whole") else { asked += g[1] - g[0] + 1; MockResponse().setResponseCode(206).setBody(f.substring(g[0], g[1] + 1)) } }
        } } }; s.start()
        val http = OkHttpClient(); val c = Moonraker(Printer("a", "A", s.hostName, s.port)) { http }
        at = at(f, 50); val x = c.poll(); assertTrue(c.wantsClock(x)); c.readClock(false); assertFalse(c.wantsClock(x)); assertTrue("$asked", asked < 5_000_000)
        val y = c.poll(); assertEquals(0.5, y.progress, 0.03); assertEquals(18000.0, y.remaining!!, 1000.0); assertTrue(y.fileProgress < 0.25)
        pieces = false; reads = 0; val d = Moonraker(Printer("a", "A", s.hostName, s.port)) { http }; val z = d.poll(); d.readClock(false); assertEquals(1, reads)
        assertFalse(d.wantsClock(z)); assertEquals(z.progress, d.poll().progress, 1e-9); s.shutdown()
    }

    @Test fun `the end of a print is told by the file`() {
        val w = PrintWatcher(); val p = Snapshot(phase = Phase.Printing, filename = "a.gcode", progress = 0.93, through = 0.995)
        w.onReading(p, 0); assertEquals(Kind.Finished, w.onReading(Snapshot(phase = Phase.Idle), 10_000).last().kind)
    }
}
