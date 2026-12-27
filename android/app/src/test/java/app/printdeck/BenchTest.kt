package app.printdeck

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class BenchTest {
    private fun file(text: String) = File.createTempFile("bench", null).apply { deleteOnExit(); writeText(text) }
    /** A block of 10 x 20 x 30 with a corner at 5, 5, 5. */
    private fun block(): Mesh {
        val c = List(8) { i -> floatArrayOf(if (i and 1 == 0) 5f else 15f, if (i and 2 == 0) 5f else 25f, if (i and 4 == 0) 5f else 35f) }
        val faces = listOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5)
        return Mesh(Mesh.room(faces.size * 3).apply { faces.forEach { put(c[it]) }; rewind() })
    }
    private val bed = Bed(-100.0, -70.0, 100.0, 70.0, 150.0)

    @Test fun `reads what it writes and leaves other files alone`() {
        val m = block(); val f = File.createTempFile("bench", null)
        m.write(f, Turned.of(m, Turn.about(0, 90)), 200.0)
        val back = Turned.of(Mesh.read(f)!!, Turn())
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0), back.low, 1e-6); assertArrayEquals(doubleArrayOf(20.0, 60.0, 40.0), back.high, 1e-4)
        assertEquals(1, Mesh.read(file("solid a\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid"))!!.triangles)
        assertNull(Mesh.read(file("PK not a model"))); assertNull(Mesh.read(file("solid a\nfacet\nvertex 0 0 nonsense")))
        assertArrayEquals("outward", floatArrayOf(0f, 0f, -1f), facing(FloatArray(9) { m.xyz.get(it) }), 1e-6f)
    }

    @Test fun `turns`() {
        val t = Turn.about(2, 90).then(Turn.about(0, 90)) // x goes to y, then y goes to z
        assertEquals(1.0, t.z(1.0, 0.0, 0.0), 0.0); assertTrue(Turn.about(1, 90).then(Turn.about(1, 270)).none)
        for ((x, y, z) in listOf(Triple(1.0, 0.0, 0.0), Triple(0.3, -0.5, 0.8), Triple(0.0, 0.0, 1.0), Triple(0.0, 0.0, -1.0), Triple(-2.0, 1.0, -0.1))) {
            val d = Turn.down(x, y, z); val l = Math.sqrt(x * x + y * y + z * z)
            assertEquals(-l, d.z(x, y, z), 1e-9); assertEquals(0.0, d.x(x, y, z), 1e-9); assertEquals(0.0, d.y(x, y, z), 1e-9)
            val m = d.m; assertEquals("still a turn, not a mirror", 1.0, m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]), 1e-9)
        }
    }

    @Test fun `places copies and says when they don't fit`() {
        val t = Turned.of(block(), Turn()); assertEquals(4, t.outline.size)
        assertEquals(listOf(Spot(-5.0, -10.0)), Placed.of(t, Pose(), bed).spots)
        val edge = Placed.of(t, Pose(x = 500.0, y = -500.0), bed); assertEquals(listOf(Spot(90.0, -70.0)), edge.spots); assertEquals(95.0, edge.x, 1e-9)
        val six = Placed.of(t, Pose(copies = 6), bed); assertNull(six.trouble)
        val c = Copy.all("My part (1).stl", t, Pose(copies = 6), six); assertEquals("My_part_1.stl_id_0_copy_5", c[5].name)
        for (a in c) { assertTrue(a.left >= -100 && a.right <= 100 && a.front >= -70 && a.back <= 70); for (b in c) if (a !== b) assertTrue(a.right + 9.9 < b.left || b.right + 9.9 < a.left || a.back + 9.9 < b.front || b.back + 9.9 < a.front) }
        assertTrue(Placed.of(t, Pose(percent = 600.0), bed).trouble!!.contains("tall")); assertTrue(Placed.of(Turned.of(block(), Turn.about(0, 90)), Pose(percent = 500.0), bed).trouble!!.contains("too big"))
        assertEquals("Only 50 of these fit on the bed.", Placed.of(t, Pose(copies = 99), bed).trouble)
        assertTrue(Placed.of(t, Pose(percent = 4.0), bed).trouble!!.contains("inches"))
    }

    @Test fun `finds the face under a finger`() {
        val m = block()
        val (i, far) = m.hit(doubleArrayOf(12.0, 11.0, 100.0), doubleArrayOf(0.0, 0.0, -1.0))!!
        assertEquals(65.0, far, 1e-6); assertArrayEquals(floatArrayOf(0f, 0f, 1f), facing(FloatArray(9) { m.xyz.get(9 * i + it) }), 1e-6f)
        assertNull(m.hit(doubleArrayOf(50.0, 11.0, 100.0), doubleArrayOf(0.0, 0.0, -1.0)))
    }

    private fun square(name: String, x: Double) = Copy(name, listOf(x to 0.0, x + 10 to 0.0, x + 10 to 10.0, x to 10.0))
    @Test fun `labels each copy by where it prints`() {
        val out = ArrayList<String>()
        val l = Labels(listOf(square("a", 0.0), square("b", 20.0))) { out += it }
        """; EXECUTABLE_BLOCK_START
G1 E-1
; printing object m id:0 copy 0
M204 S500
G1 X21 Y1 F900
G1 X29 Y9 E1
; stop printing object m id:0 copy 0
; printing object m id:0 copy 0
G1 E-.5
;WIPE_START
G1 X28 Y8 E-.5
;WIPE_END
G1 X1 Y1 Z.4
G1 X9 Y9 E1
;TYPE:Brim
G1 X29 Y9 E1
G1 X40 Y9 E1
; stop printing object m id:0 copy 0
M106 S255
G1 E-1
; filament end gcode""".lines().forEach(l::line)
        assertEquals("""; EXECUTABLE_BLOCK_START
EXCLUDE_OBJECT_DEFINE NAME=a CENTER=5,5 POLYGON=[[0,0],[10,0],[10,10],[0,10],[0,0]]
EXCLUDE_OBJECT_DEFINE NAME=b CENTER=25,5 POLYGON=[[20,0],[30,0],[30,10],[20,10],[20,0]]
G1 E-1
; printing object m id:0 copy 0
M204 S500
EXCLUDE_OBJECT_START NAME=b
G1 X21 Y1 F900
G1 X29 Y9 E1
; stop printing object m id:0 copy 0
; printing object m id:0 copy 0
G1 E-.5
;WIPE_START
G1 X28 Y8 E-.5
;WIPE_END
EXCLUDE_OBJECT_END NAME=b
EXCLUDE_OBJECT_START NAME=a
G1 X1 Y1 Z.4
G1 X9 Y9 E1
;TYPE:Brim
G1 X29 Y9 E1
G1 X40 Y9 E1
; stop printing object m id:0 copy 0
M106 S255
G1 E-1
EXCLUDE_OBJECT_END NAME=a
; filament end gcode""", out.joinToString("\n"))
    }

    @Test fun `reads the layers of a print`() {
        val p = Toolpath.read(file("G90\nM83\n;LAYER_CHANGE\nG1 Z.2\n;TYPE:Outer wall\n;WIDTH:0.5\nG1 X10 Y0 F900\nG1 X20 E.5\nG1 X20 Y-10 E1 ; Y99\n;LAYER_CHANGE\nG1 Z.4\nG1 X0 Y0\n;TYPE:Skirt\nG3 X-10 Y10 I-10 J0 E1\nG1 X-9 E-.2\n;LAYER_CHANGE\n"))!!
        assertEquals(2, p.layers); assertArrayEquals(floatArrayOf(0.2f, 0.4f), p.heights, 1e-6f); assertEquals(2, p.starts[1]); assertEquals(p.total, p.starts[2])
        assertEquals(listOf(10f, 0f, 20f, 0f), p.line(0).take(4)); listOf(0.2f, 0.5f, 0.2f, 0f).zip(p.line(0).drop(4)).forEach { (a, b) -> assertEquals(a, b, 1e-4f) }; assertEquals(listOf(-10f, 10f), p.line(p.total - 1).subList(2, 4))
        assertEquals(setOf(0, Toolpath.kinds.indexOfFirst { it.first == "Skirt" }), p.used)
    }

    /** Runs only here: LABELS lists desktop files. Their labels are taken out, put back by [Labels], and must be the same. */
    @Test fun `labels match the desktop's`() {
        for (path in System.getenv("LABELS")?.split(':') ?: return) {
            val all = File(path).readLines(); val define = Regex("EXCLUDE_OBJECT_DEFINE NAME=(\\S+) CENTER=\\S+ POLYGON=\\[(.*)]")
            val copies = all.mapNotNull { define.matchEntire(it) }.map { m -> Copy(m.groupValues[1], Regex("\\[([-\\d.]+),([-\\d.]+)]").findAll(m.groupValues[2]).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList().dropLast(1)) }
            val out = ArrayList<String>(); val l = Labels(copies) { out += it }
            all.filterNot { it.startsWith("EXCLUDE_OBJECT") }.forEach(l::line); l.finish()
            // Between labels, only lines that move or extrude matter.
            val counts = Regex("^(EXCLUDE_OBJECT_(START|END)|G[0-3] [^;]*[XYZE])"); fun List<String>.marks() = filter { counts.containsMatchIn(it) }
            val a = all.marks(); val b = out.marks(); val bad = a.indices.filter { a[it] != b.getOrNull(it) }
            println("LABELS $path: ${copies.size} objects, ${a.count { it.startsWith("EXCLUDE") }} labels, ${b.count { it.startsWith("EXCLUDE") }} of ours, ${bad.size} lines differ"); bad.take(6).forEach { println("  $it desktop: ${a[it]} | ours: ${b.getOrNull(it)}") }
            assertTrue(bad.isEmpty()); assertEquals(copies.size, out.count { it.startsWith("EXCLUDE_OBJECT_DEFINE") })
        }
    }

    /**
     * Runs only here, twice: BENCH lists folders with a "true.json" profile and a "model.stl". The first run writes what the engine
     * needs; once the engine has left an "output.gcode", the second finishes it and checks that each copy printed inside its own outline.
     */
    @Test fun `copies land where they were put`() {
        for (path in System.getenv("BENCH")?.split(':') ?: return) {
            val dir = File(path); val p = SliceProfile(File(dir, "true.json").readText()); assertNull(p.trouble)
            val mesh = Mesh.read(File(dir, "model.stl"))!!; val pose = Pose(Turn.about(0, 90).then(Turn.about(2, 15)), 40.0, 3, 22.0, -11.0)
            val t = Turned.of(mesh, pose.turn); val at = Placed.of(t, pose, p.bed); assertNull(at.trouble); val copies = Copy.all("model.stl", t, pose, at)
            val c = p.config(); val made = File(dir, "output.gcode")
            if (!made.exists()) {
                mesh.write(File(dir, "m.stl"), t, pose.percent); File(dir, "engine.json").writeText(p.forEngine()); File(dir, "start").writeText(c.machineStartGcode); File(dir, "end").writeText(c.machineEndGcode)
                File(dir, "facts").writeText("${c.bedSizeX} ${c.bedSizeY} ${c.maxPrintHeight} ${c.nozzleDiameter} ${c.extruderCount} ${p.left} ${p.front}"); File(dir, "pos").writeText(p.place(at.spots).joinToString(" "))
                continue
            }
            val done = File(dir, "finished.gcode"); p.putBack(made, done, copies, File(dir, "picture.txt").takeIf { it.exists() }?.readText())
            // Folders sliced for another nozzle end in its number: U1-n4.
            if (p.nozzleCount > 1) assertEquals(setOf((Regex("-n(\\d)$").find(dir.name)?.groupValues?.get(1)?.toInt() ?: 1) - 1), p.tools)
            val x = Regex(" X(-?[\\d.]+)"); val y = Regex(" Y(-?[\\d.]+)"); var now: Copy? = null; var px = 0.0; var py = 0.0; val moves = HashMap<String, Int>(); var kind = ""
            val seen = HashMap<String, DoubleArray>()
            done.forEachLine { l ->
                if (l.startsWith(";TYPE:")) kind = l.drop(6)
                if (l.startsWith("EXCLUDE_OBJECT_START")) { assertNull(now); now = copies.single { l.endsWith("NAME=" + it.name) } }
                if (l.startsWith("EXCLUDE_OBJECT_END")) { assertTrue(l.endsWith("NAME=" + now!!.name)); now = null }
                if (l.startsWith("G1 ") || l.startsWith("G2 ") || l.startsWith("G3 ")) {
                    x.find(l)?.let { px = it.groupValues[1].toDouble() }; val m = y.find(l)?.let { py = it.groupValues[1].toDouble() } != null
                    if (m && Regex(" E\\d*\\.?\\d").containsMatchIn(l)) now?.let { c2 ->
                        moves.merge(c2.name, 1, Int::plus); if (kind.startsWith("Support")) assertTrue("${c2.name} has the support at $px, $py", copies.minBy { hypot((it.left + it.right) / 2 - px, (it.front + it.back) / 2 - py) } === c2 || c2.left - 3 < px && px < c2.right + 3 && c2.front - 3 < py && py < c2.back + 3)
                        if (kind !in listOf("Skirt", "Brim") && !kind.startsWith("Support")) seen.getOrPut(c2.name) { doubleArrayOf(1e9, -1e9, 1e9, -1e9) }.let { b -> b[0] = minOf(b[0], px); b[1] = maxOf(b[1], px); b[2] = minOf(b[2], py); b[3] = maxOf(b[3], py) } }
                }
            }
            println("LABELS $path ${at.words} at ${at.spots}: $moves; layers ${Toolpath.read(done)!!.layers}, lines ${Toolpath.read(done)!!.total}")
            assertNull(now); assertEquals(3, moves.size)
            for (q in copies) { val b = seen.getValue(q.name); println("LABELS   ${q.name}: outline %.1f..%.1f, %.1f..%.1f printed %.1f..%.1f, %.1f..%.1f".format(q.left, q.right, q.front, q.back, b[0], b[1], b[2], b[3]))
                assertTrue(b[0] > q.left - 0.1 && b[1] < q.right + 0.1 && b[2] > q.front - 0.1 && b[3] < q.back + 0.1 && b[1] - b[0] > (q.right - q.left) - 2) }
        }
    }
}
