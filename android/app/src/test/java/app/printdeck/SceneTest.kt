package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SceneTest {
    private val bed = Bed(-100.0, -70.0, 100.0, 70.0, 150.0)
    private fun see(m: FloatArray, x: Double, y: Double, z: Double): Triple<Double, Double, Double> {
        val c = DoubleArray(4) { m[it] * x + m[4 + it] * y + m[8 + it] * z + m[12 + it] }; return Triple(c[0] / c[3], c[1] / c[3], c[2] / c[3])
    }

    @Test fun `a touch meets the bed where it is drawn`() {
        val wide = 900; val high = 1400
        for (e in listOf(Eye(0.0, 40.0, 300.0, 0.0, 0.0, 20.0), Eye(-130.0, 70.0, 500.0, 30.0, -20.0, 0.0), Eye(65.0, 12.0, 250.0, 5.0, 5.0, 5.0))) {
            val m = e.matrix(wide.toDouble() / high)
            for ((x, y) in listOf(0.0 to 0.0, 30.0 to -20.0, -25.0 to 25.0)) {
                val (u, v, d) = see(m, x, y, 0.0); assertTrue(d > -1 && d < 1)
                val (bx, by) = e.onBed((u + 1) / 2 * wide, (1 - v) / 2 * high, wide, high)!!
                assertEquals(x, bx, 0.01); assertEquals(y, by, 0.01)
            }
        }
        val front = Eye(0.0, 40.0, 300.0, 0.0, 0.0, 0.0).matrix(1.0)
        assertTrue("right is right", see(front, 10.0, 0.0, 0.0).first > 0); assertTrue("the front is nearest, and low", see(front, 0.0, -50.0, 0.0).let { it.second < 0 && it.third < see(front, 0.0, 50.0, 0.0).third }); assertTrue(see(front, 0.0, 0.0, 10.0).second > 0)
    }

    @Test fun `two fingers carry the picture with them`() {
        val e = Eye(20.0, 35.0, 300.0, 0.0, 0.0, 0.0); val (u, v) = see(e.pinch(1.0, 100.0, 60.0, 1000).matrix(1.0), 0.0, 0.0, 0.0)
        assertEquals(100.0, u * 500, 0.5); assertEquals(-60.0, v * 500, 0.5); assertEquals(150.0, e.pinch(2.0, 0.0, 0.0, 1000).far, 1e-9)
    }

    @Test fun `what is between two fingers stays there while they slide and zoom`() {
        val wide = 1000; val high = 800; val e = Eye(-25.0, 50.0, 300.0, 5.0, 8.0, 0.0)
        for (zoom in listOf(1.0, 1.05, 0.95)) for ((dx, dy) in listOf(0.0 to 0.0, 12.0 to -9.0, -15.0 to 6.0)) {
            val now = e.slide(zoom, dx, dy, 620.0, 300.0, wide, high); assertEquals(e.yaw, now.yaw, 0.0); assertEquals(e.pitch, now.pitch, 0.0)
            val (x, y) = e.onBed(620.0 - dx, 300.0 - dy, wide, high)!!; val (u, v) = see(now.matrix(wide.toDouble() / high), x, y, 0.0)
            assertEquals(620.0, (u + 1) / 2 * wide, 1.5); assertEquals(300.0, (1 - v) / 2 * high, 1.5)
        }
    }

    @Test fun `everything in the ball is in view`() {
        for (a in listOf(0.5, 1.0, 2.0)) { val m = Eye.seeing(10.0, 5.0, 20.0, 50.0, a).matrix(a)
            for (p in listOf(Triple(60.0, 5.0, 20.0), Triple(-40.0, 5.0, 20.0), Triple(10.0, 5.0, 70.0), Triple(10.0, 5.0, -30.0), Triple(10.0, -45.0, 20.0))) see(m, p.first, p.second, p.third).let { assertTrue(Math.abs(it.first) <= 1.001 && Math.abs(it.second) <= 1.001) } }
    }

    @Test fun `a copy is drawn where it will be printed, and its faces can be tapped`() {
        val m = Mesh(Mesh.room(9).apply { put(floatArrayOf(5f, 5f, 5f, 15f, 5f, 5f, 5f, 25f, 5f)); rewind() })
        val t = Turned.of(m, Turn.about(0, 90)); val at = Spot(3.0, -4.0); val k = t.matrix(200.0, at)
        val x = List(3) { v -> List(3) { r -> (0..2).sumOf { c -> (k[4 * c + r] * m.xyz.get(3 * v + c)).toDouble() } + k[12 + r] } }
        assertEquals(3.0, x.minOf { it[0] }, 1e-4); assertEquals(23.0, x.maxOf { it[0] }, 1e-4); assertEquals(-4.0, x.minOf { it[1] }, 1e-4); assertEquals(0.0, x.minOf { it[2] }, 1e-4); assertEquals(40.0, x.maxOf { it[2] }, 1e-4)
        for (way in listOf(1.0, -1.0)) assertArrayEquals("towards the eye", doubleArrayOf(0.0, -way, 0.0), m.face(t, 200.0, listOf(Spot(100.0, 100.0), at), doubleArrayOf(5.0, -4 - 50 * way, 3.0), doubleArrayOf(0.0, way, 0.0)), 1e-6)
    }

    @Test fun `black filament still shows its shape`() { assertEquals(0x383838, Shaders.lit(0)); assertEquals(0x9020A0, Shaders.lit(0x9020A0)); assertEquals(0x181838, Shaders.lit(0x000020)) }

    @Test fun `sizes typed in either way`() {
        assertEquals(50.0, app.printdeck.ui.Size.percent("30", 60.0)!!, 1e-9); assertEquals(12.5, app.printdeck.ui.Size.percent("12,5", null)!!, 1e-9)
        for (bad in listOf("", "0", "-3", "abc", "1e99")) assertNull(app.printdeck.ui.Size.percent(bad, 60.0)); assertEquals("33.33", app.printdeck.ui.Size.show(100 / 3.0)); assertEquals("100", app.printdeck.ui.Size.show(100.0))
    }

    /** Runs only here: writes what the phone would give its graphics chip to the folder in SCENES, to be drawn by a browser with the same shaders. */
    @Test fun `write out pictures`() {
        val out = File(System.getenv("SCENES") ?: return).apply { mkdirs() }; val bench = File(System.getenv("BENCH")!!.split(':').last())
        val p = SliceProfile(File(bench, "true.json").readText()); val mesh = Mesh.read(File(bench, "model.stl"))!!
        fun save(name: String, bytes: Int, fill: ByteBuffer.() -> Unit) = File(out, name).writeBytes(ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array())
        save("mesh", mesh.xyz.capacity() * 4) { asFloatBuffer().put(mesh.xyz.duplicate()) }
        val path = Toolpath.read(File(bench, "finished.gcode"))!!
        save("path", path.total * Toolpath.EACH) { path.chunks.forEachIndexed { i, c -> put(c.duplicate().apply { limit(minOf(Toolpath.CHUNK, path.total - i * Toolpath.CHUNK) * Toolpath.EACH) }) } }
        val pose = Pose(Turn.about(0, 90).then(Turn.about(2, 15)), 40.0, 3, 22.0, -11.0); val t = Turned.of(mesh, pose.turn); val at = Placed.of(t, pose, p.bed)
        fun a(f: FloatArray) = JSONArray(f.map { it.toDouble() })
        fun scene(e: Eye, copies: List<FloatArray>, layer: Int) = JSONObject().put("eye", a(e.matrix(0.9))).put("back", JSONArray(e.back.toList())).put("below", e.pitch <= 0).put("copies", JSONArray(copies.map(::a)))
            .put("shown", if (layer < 0) 0 else path.starts[layer + 1]).put("top", if (layer < 0) 0.0 else path.heights[layer] - 0.02).put("dim", if (layer == path.layers - 1) 1.0 else 0.55)
        val one = Turned.of(mesh, Turn()); val alone = Placed.of(one, Pose(), p.bed); val spots = at.spots.map { t.matrix(40.0, it) }
        val near = Eye.seeing(at.spots[0].x + 12, at.spots[0].y + 10, 5.0, 22.0, 0.9, 30.0, 40.0)
        File(out, "scenes.json").writeText(JSONObject().put("model", Shaders.MODEL).put("facet", Shaders.FACET).put("flat", Shaders.FLAT).put("line", Shaders.LINE).put("plain", Shaders.PLAIN)
            .put("bar", a(Shaders.BAR)).put("plate", a(Shaders.sheet(p.bed) + Shaders.grid(p.bed))).put("kinds", a(Toolpath.kinds.flatMap { Shaders.rgb(it.second).toList() }.toFloatArray()))
            .put("scenes", JSONArray(listOf(scene(Eye.seeing(0.0, 0.0, 15.0, 125.0, 0.9), listOf(one.matrix(100.0, alone.spots[0])), -1), scene(Eye.seeing(0.0, 0.0, 0.0, 125.0, 0.9), spots, -1), scene(Eye.seeing(0.0, 0.0, 0.0, 125.0, 0.9), emptyList(), path.layers - 1),
                scene(near, emptyList(), path.layers - 1), scene(near, emptyList(), path.layers / 2), scene(Eye.seeing(at.spots[0].x + 12, at.spots[0].y + 10, 5.0, 40.0, 0.9, 30.0, -35.0), spots, -1)))).toString())
    }

    /** The same for a painted model (BALL) and its print by nozzle (PAINTED, a finished G-code file). */
    @Test fun `write out colors`() {
        val out = File(System.getenv("SCENES") ?: return).apply { mkdirs() }; val ball = File(System.getenv("BALL") ?: return); val path = Toolpath.read(File(System.getenv("PAINTED")!!))!!
        fun save(name: String, bytes: Int, fill: ByteBuffer.() -> Unit) = File(out, name).writeBytes(ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array())
        val mesh = Arrivals.look(ball, ball.name, out).single().read(); val d = mesh.make!!.drawn; val bed = Bed(0.0, 0.0, 270.0, 270.0, 270.0); val t = Turned.of(mesh, Turn()); val at = Placed.of(t, Pose(), bed)
        save("mesh", d.xyz.capacity() * 4) { asFloatBuffer().put(d.xyz.duplicate()) }; save("tone", d.tone.size * 3) { for (v in d.tone) repeat(3) { put(v) } }
        save("path", path.total * Toolpath.EACH) { path.chunks.forEachIndexed { i, c -> put(c.duplicate().apply { limit(minOf(Toolpath.CHUNK, path.total - i * Toolpath.CHUNK) * Toolpath.EACH) }) } }
        fun a(f: FloatArray) = JSONArray(f.map { it.toDouble() })
        val e = Eye.seeing(135.0, 135.0, 20.0, 45.0, 0.9)
        fun rgb(vararg c: Int) = a(c.flatMap { Shaders.rgb(it).toList() }.toFloatArray())
        fun scene(copies: List<FloatArray>, layer: Int, by: Int) = JSONObject().put("eye", a(e.matrix(0.9))).put("back", JSONArray(e.back.toList())).put("below", false).put("copies", JSONArray(copies.map(::a))).put("by", by)
            .put("shown", if (layer < 0) 0 else path.starts[layer + 1]).put("top", if (layer < 0) 0.0 else path.heights[layer] - 0.02).put("dim", if (layer == path.layers - 1) 1.0 else 0.55)
        File(out, "scenes.json").writeText(JSONObject().put("model", Shaders.MODEL).put("facet", Shaders.FACET).put("flat", Shaders.FLAT).put("line", Shaders.LINE).put("plain", Shaders.PLAIN)
            .put("bar", a(Shaders.BAR)).put("plate", a(Shaders.sheet(bed) + Shaders.grid(bed))).put("kinds", a(Toolpath.kinds.flatMap { Shaders.rgb(it.second).toList() }.toFloatArray())).put("tints", rgb(Shaders.lit(0), 0xD02020, 0x2040C0)).put("spools", rgb(0x101010, Shaders.lit(0), 0xD02020, 0x2040C0))
            .put("scenes", JSONArray(listOf(scene(listOf(t.matrix(100.0, at.spots[0])), -1, 0), scene(emptyList(), path.layers - 1, 1), scene(emptyList(), path.layers / 2, 1), scene(emptyList(), path.layers / 2, 0)))).toString())
    }
}
