package app.printdeck

import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveVideoTest {
    private fun bytes(n: String) = javaClass.getResourceAsStream("/$n")!!.readBytes()
    private fun split(b: ByteArray, chunk: Int): List<ByteArray> {
        val out = ArrayList<ByteArray>(); val p = AnnexB { out += it }
        b.toList().chunked(chunk).forEach { p.feed(it.toByteArray(), it.size) }
        return out
    }

    @Test fun `splits video into whole pictures however the network cuts it`() {
        // The last picture is only released once the next one starts, so one fewer than the file holds.
        for (chunk in listOf(1, 7, 1000, 1 shl 20)) {
            val hd = split(bytes("hd.h264"), chunk); val small = split(bytes("small.h264"), chunk)
            assertEquals(5, hd.size); assertEquals(4, small.size)
            assertTrue(bytes("hd.h264").toList().subList(0, hd.sumOf { it.size }) == hd.flatMap { it.toList() })
        }
        assertEquals(1920 to 1080, AnnexB.size(AnnexB.unit(split(bytes("hd.h264"), 999)[0], 7)!!))
        assertEquals(640 to 360, AnnexB.size(AnnexB.unit(split(bytes("small.h264"), 999)[0], 7)!!))
        assertNull(AnnexB.unit(split(bytes("hd.h264"), 999)[1], 7))
    }

    @Test fun `reads MJPEG with and without lengths`() {
        val a = byteArrayOf(-1, -40, 13, 10, 45, 45, 1, -1, -39); val b = byteArrayOf(-1, -40, 2, -1, -39)
        val withLength = Buffer().apply { for (j in listOf(a, b)) { writeUtf8("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${j.size}\r\n\r\n"); write(j); writeUtf8("\r\n") } }
        MjpegReader(withLength).let { assertArrayEquals(a, it.next()); assertArrayEquals(b, it.next()) }
        val without = Buffer().apply { for (j in listOf(a, b)) { writeUtf8("--x\r\nContent-Type: image/jpeg\r\n\r\n"); write(j); writeUtf8("\r\n") }; writeUtf8("--x") }
        MjpegReader(without).let { assertArrayEquals(a, it.next()); assertArrayEquals(b, it.next()) }
    }

    @Test fun `the Creator Pro's light uses Klipper's own steps`() {
        assertEquals(listOf(0.0, 0.25, 0.5, 1.0), listOf(0.0, 1 / 3.0, 2 / 3.0, 1.0).map(Light::toCoarse))
        assertEquals(listOf(0.0, 1 / 3.0, 2 / 3.0, 1.0, 1.0), listOf(0.0, 0.25, 0.5, 0.75, 1.0).map(Light::fromCoarse))
    }

    @Test fun `the DragonBreath switch follows the real blower, not the request`() {
        fun f(value: Int, reason: String, fault: Boolean = false) = Snapshot.parse(JSONObject("""{"webhooks":{"state":"ready"},"output_pin dragonbreath_filter":{"value":$value},"output_pin caselight":{"value":1},
            "dragonbreath":{"connected":true,"fan_percent":100,"fan_reason":"$reason","fault":$fault,"fault_reason":"comms_lost"},"heater_generic dragonbreath":{"temperature":31,"target":45}}"""), null)
        f(1, "requested").filters.single().let { assertTrue(it.running); assertFalse(it.busy) }
        f(1, "off").filters.single().let { assertFalse("refused by the device", it.running); assertFalse(it.busy) }
        f(0, "heater").filters.single().let { assertTrue(it.running); assertTrue(it.busy) }
        assertTrue(f(0, "thermal_purge").filters.single().busy)
        assertEquals("Chamber", f(0, "off").heaters.single().label); assertTrue(f(0, "off").faults.isEmpty())
        assertEquals("DragonBreath switched its heater off: comms lost", f(0, "fault", true).faults.single().message)
        // Any other filter pin is a plain switch.
        assertEquals(AirFilter("output_pin Filter", true), Snapshot.parse(JSONObject("""{"output_pin Filter":{"value":1.0}}"""), null).filters.single())
    }

    @Test fun `reads the top cover only when it is plugged in`() {
        fun parse(plugged: Boolean) = Snapshot.parse(JSONObject("""{"webhooks":{"state":"ready"},"purifier":{"power_detected":$plugged,"mode":3,"exhaust_fan":{"speed":0,"delay":120},"inner_fan":{"speed":0.6,"delay":180}},
            "temperature_sensor cavity":{"temperature":34.4},"pca9533 led_strip":{"color_data":[[1.0,0.5,0.0,0.0]]}}"""), null)
        assertNull(parse(false).cover)
        val s = parse(true)
        assertEquals(TopCover(0.0, 0.6, 3, 120, 180), s.cover); assertTrue(s.cover!!.holdsHeat); assertEquals(34.4, s.chamber!!, 1e-6)
        assertEquals(Light("pca9533 led_strip", listOf(1.0, 0.5, 0.0, 0.0)), s.lights.single()); assertTrue(s.lights[0].coarse)
        // hue, saturation and brightness there and back, and never dark on a coarse light
        for (h in 0..355 step 5) for (sat in 1..10) for (b in 1..10) { val v = Light.nearest(h.toFloat(), sat / 10f, b / 10f, false); val back = Light.hsb(v, 0f); val again = Light.nearest(back[0], back[1], back[2], false); v.zip(again).forEach { (x, y) -> assertEquals(x, y, 1e-4) } }
        assertEquals(listOf(1.0, 0.0, 0.0), Light.nearest(0f, 1f, 1f, true)); assertEquals(listOf(0.0, 1.0, 0.0), Light.nearest(120f, 1f, 1f, true)); assertEquals(listOf(1.0, 1.0, 1.0), Light.nearest(200f, 0f, 1f, true))
        for (h in 0..359) for (sat in 0..10) for (b in 1..3) assertTrue(Light.nearest(h.toFloat(), sat / 10f, b / 3f, true).max() > 0.3)
        val all = (0..359).flatMap { h -> (0..100).flatMap { sat -> (1..3).map { b -> Light.nearest(h.toFloat(), sat / 100f, b / 3f, true) } } }.toSet(); assertEquals(63, all.size)
    }
}
