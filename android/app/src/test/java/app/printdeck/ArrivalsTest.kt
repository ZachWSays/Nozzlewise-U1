package app.printdeck

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArrivalsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ns = "xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\" xmlns:p=\"http://schemas.microsoft.com/3dmanufacturing/production/2015/06\""
    /** A corner of a cube with sides of 10: four faces, volume 1000 / 6. */
    private fun shape(extra: String = "") = "<mesh><vertices><vertex x=\"0\" y=\"0\" z=\"0\"/><vertex x=\"10\" y=\"0\" z=\"0\"/><vertex x=\"0\" y=\"10\" z=\"0\"/><vertex x=\"0\" y=\"0\" z=\"10\"/></vertices><triangles><triangle v1=\"0\" v2=\"2\" v3=\"1\" $extra/><triangle v1=\"0\" v2=\"1\" v3=\"3\"/><triangle v1=\"0\" v2=\"3\" v3=\"2\"/><triangle v1=\"1\" v2=\"2\" v3=\"3\"/></triangles></mesh>"
    private fun model(resources: String, build: String, unit: String = "millimeter") = "<?xml version=\"1.0\"?><model unit=\"$unit\" $ns><resources>$resources</resources><build>$build</build></model>"
    private fun zip(vararg files: Pair<String, Any>) = tmp.newFile().also { f -> ZipOutputStream(f.outputStream()).use { z -> files.forEach { (n, d) -> z.putNextEntry(ZipEntry(n)); z.write(d as? ByteArray ?: (d as String).toByteArray()); z.closeEntry() } } }
    private fun look(f: File, name: String = "Thing.3mf") = Arrivals.look(f, name, tmp.newFolder())
    private fun stl(): ByteArray = ByteBuffer.allocate(134).order(ByteOrder.LITTLE_ENDIAN).apply { putInt(80, 1); position(96); listOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach { putFloat(it) } }.array()
    private fun Mesh.box() = (0..2).map { a -> (a until xyz.capacity() step 3).map { xyz.get(it) }.let { it.min() to it.max() } }
    private fun Mesh.volume(): Double { var v = 0.0; for (t in 0 until triangles) { val p = DoubleArray(9) { xyz.get(9 * t + it).toDouble() }; v += p[0] * (p[4] * p[8] - p[5] * p[7]) - p[1] * (p[3] * p[8] - p[5] * p[6]) + p[2] * (p[3] * p[7] - p[4] * p[6]) }; return v / 6 }
    private fun refused(f: File, name: String = "Thing.3mf") = try { look(f, name).forEach { it.read() }; null } catch (e: NoModel) { e.message }

    @Test fun `a plain 3mf opens at its size and place`() {
        val o = look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\" transform=\"2 0 0 0 1 0 0 0 1 5 6 7\"/>"))).single()
        assertEquals("Thing", o.name); assertNull(o.note)
        val m = o.read(); assertEquals(listOf(5f to 25f, 6f to 16f, 7f to 17f), m.box()); assertEquals(2000.0 / 6, m.volume(), 1e-3)
    }
    @Test fun `turns go the way the format says`() = // x becomes y
        assertEquals(listOf(-10f to 0f, 0f to 10f, 0f to 10f), look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\" transform=\"0 1 0 -1 0 0 0 0 1 0 0 0\"/>"))).single().read().box())
    @Test fun `a mirrored model keeps its outside outside`() =
        assertEquals(1000.0 / 6, look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\" transform=\"-1 0 0 0 1 0 0 0 1 0 0 0\"/>"))).single().read().volume(), 1e-3)
    @Test fun `inches are inches`() =
        assertEquals(listOf(25.4f to 279.4f, 0f to 254f, 0f to 254f), look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\" transform=\"1 0 0 0 1 0 0 0 1 1 0 0\"/>", "inch"))).single().read().box())

    private fun bambu(settings: String) = zip(
        "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Target=\"/3D/3dmodel.model\" Id=\"a\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\"/></Relationships>",
        "3D/3dmodel.model" to model("<object id=\"3\"><components><component p:path=\"/3D/Objects/a.model\" objectid=\"1\" transform=\"1 0 0 0 1 0 0 0 1 0 0 0\"/><component p:path=\"/3D/Objects/a.model\" objectid=\"2\" transform=\"1 0 0 0 1 0 0 0 1 100 0 0\"/></components></object><object id=\"4\">${shape()}</object>",
            "<item objectid=\"3\" transform=\"1 0 0 0 1 0 0 0 1 0 0 0\" printable=\"0\"/><item objectid=\"3\" transform=\"1 0 0 0 1 0 0 0 1 0 50 0\"/><item objectid=\"4\" transform=\"1 0 0 0 1 0 0 0 1 0 0 0\"/>"),
        "3D/Objects/a.model" to model("<object id=\"1\">${shape()}</object><object id=\"2\">${shape()}</object>", ""),
        "Metadata/project_settings.config" to "{\"machine_start_gcode\":\"M999 bambu\"}", "Metadata/model_settings.config" to settings)

    @Test fun `plates, names and parts of a Bambu file`() {
        val o = look(bambu("<config><object id=\"3\"><metadata key=\"name\" value=\"Frame\"/><metadata key=\"extruder\" value=\"1\"/><part id=\"1\" subtype=\"normal_part\"/><part id=\"2\" subtype=\"modifier_part\"><metadata key=\"extruder\" value=\"3\"/></part></object><object id=\"4\"><metadata key=\"name\" value=\"Lid\"/></object>" +
            "<plate><metadata key=\"plater_name\" value=\"\"/><model_instance><metadata key=\"object_id\" value=\"3\"/><metadata key=\"instance_id\" value=\"1\"/></model_instance></plate><plate><metadata key=\"plater_name\" value=\"Lids\"/><model_instance><metadata key=\"object_id\" value=\"4\"/><metadata key=\"instance_id\" value=\"0\"/></model_instance></plate></config>"))
        assertEquals(listOf("Thing, Plate 1" to "Frame", "Thing, Lids" to "Lid"), o.map { it.name to it.about })
        assertEquals(listOf(0f to 10f, 50f to 60f, 0f to 10f), o[0].read().box()) // the modifier isn't printed, nor the first copy
        assertTrue(o.all { it.note == null })
    }
    @Test fun `several models on one plate can be had one by one`() {
        val o = look(bambu("<config><object id=\"3\"><metadata key=\"name\" value=\"Frame\"/></object><object id=\"4\"><metadata key=\"name\" value=\"Lid\"/></object></config>"))
        assertEquals(listOf("Thing", "Frame", "Lid"), o.map { it.name }); assertEquals(12, o[0].read().triangles); assertEquals(4, o[2].read().triangles)
    }
    @Test fun `colours and cut-outs come along`() {
        fun make(s: String) = look(bambu("<config><object id=\"3\">$s</object></config>"))[1].also { assertNull(it.note) }.read().make
        val two = make("<metadata key=\"extruder\" value=\"1\"/><part id=\"1\" subtype=\"normal_part\"><metadata key=\"extruder\" value=\"2\"/></part><part id=\"2\" subtype=\"normal_part\"/>")!!
        assertEquals(listOf(1, 2), two.filaments); assertFalse(two.cuts); assertEquals(listOf(1, 0), listOf(0, 4).map { two.drawn.tone[it].toInt() })
        assertNull(make("<metadata key=\"extruder\" value=\"1\"/><part id=\"1\" subtype=\"normal_part\"><metadata key=\"extruder\" value=\"2\"/></part><part id=\"2\" subtype=\"normal_part\"><metadata key=\"extruder\" value=\"2\"/></part>"))
        val cut = make("<part id=\"1\" subtype=\"normal_part\"/><part id=\"2\" subtype=\"negative_part\"/>")!!; assertTrue(cut.cuts); assertEquals(listOf(1), cut.filaments); assertEquals(4, cut.drawn.tone.size)
        assertEquals(listOf(1, 3), make("<part id=\"1\" subtype=\"normal_part\"/><part id=\"2\" subtype=\"modifier_part\"><metadata key=\"extruder\" value=\"3\"/></part>")!!.filaments)
        val painted = look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape("paint_color=\"8\"")}</object>", "<item objectid=\"1\"/>"), "Metadata/project_settings.config" to "{\"filament_colour\":[\"#FF0000\",\"#00FF00FF\"]}")).single().read().make!!
        assertEquals(listOf(1, 2), painted.filaments); assertEquals(listOf(0xFF0000, 0x00FF00, null), (1..3).map(painted::colour)); assertEquals(1, painted.drawn.tone[0].toInt())
    }
    @Test fun `painted supports come along, on the triangles they are on`() {
        fun read(attribute: String, items: String) = look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object><object id=\"2\">${shape(attribute)}</object>", items)))[0].read()
        for (a in listOf("paint_supports=\"4\"", "xmlns:slic3rpe=\"http://schemas.slic3r.org/3mf/2017/06\" slic3rpe:custom_supports=\"4\"")) {
            val m = read(a, "<item objectid=\"1\"/><item objectid=\"2\" transform=\"1 0 0 0 1 0 0 0 1 30 0 0\"/><item objectid=\"1\" transform=\"1 0 0 0 1 0 0 0 1 60 0 0\"/>"); val w = m.painted!!.whole
            assertEquals(12, w.size); assertTrue(w.any { it.toInt() == Marks.WANTED }); assertTrue(w.indices.all { it / 4 == 1 || w[it].toInt() == 0 }); assertTrue(m.painted!!.wanted && !m.painted!!.blocked)
        }
        for (a in listOf("", "paint_supports=\"\"", "paint_supports=\"0\"", "paint_supports=\"zz\"", "paint_color=\"8\"", "paint_seam=\"4\"")) assertNull(a, read(a, "<item objectid=\"2\"/>").painted)
    }
    @Test fun `a colour change at some height is told`() = assertTrue("changes colour" in look(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\"/>"),
        "Metadata/custom_gcode_per_layer.xml" to "<custom_gcodes_per_layer><plate><plate_info id=\"1\"/><layer top_z=\"2\" type=\"2\" extruder=\"2\"/></plate></custom_gcodes_per_layer>")).single().note!!)
    @Test fun `a zip offers its models and nothing else`() {
        val inner = zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\"/>")).readBytes()
        val o = look(zip("a/one.stl" to stl(), "../../two.STL" to stl(), "__MACOSX/a/._one.stl" to "x", "readme.txt" to "hi", "three.3mf" to inner), "Kit.zip")
        assertEquals(listOf("one.stl", "two.STL", "three"), o.map { it.name }); assertEquals(listOf(1, 1, 4), o.map { it.read().triangles })
    }
    @Test fun `what can't be used is explained`() {
        fun text(s: String) = tmp.newFile().apply { writeText(s) }
        assertTrue("sign in" in refused(text("<!DOCTYPE html><html>"), "x.stl")!!); assertTrue("STEP" in refused(text("ISO-10303-21;"), "x")!!)
        assertTrue("OBJ" in refused(text("v 1 2 3"), "x.obj")!!); assertTrue("already sliced" in refused(text("; HEADER_BLOCK_START"), "x")!!)
        assertTrue("no STL" in refused(zip("a.txt" to "a"), "x.zip")!!)
        val whole = zip("3D/3dmodel.model" to model("<object id=\"1\">${shape()}</object>", "<item objectid=\"1\"/>")).readBytes(); assertTrue("damaged" in refused(tmp.newFile().apply { writeBytes(whole.copyOf(whole.size / 2)) })!!)
        assertTrue("damaged" in refused(zip("3D/3dmodel.model" to model("<object id=\"1\">${shape().replace("v1=\"1\"", "v1=\"9\"")}</object>", "<item objectid=\"1\"/>")))!!)
        assertTrue("damaged" in refused(zip("3D/3dmodel.model" to "<!DOCTYPE m [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>" + model("<object id=\"1\">&e;${shape()}</object>", "<item objectid=\"1\"/>").substringAfter("?>")))!!)
        assertTrue("can't follow" in refused(zip("3D/3dmodel.model" to model("<object id=\"1\"><components><component objectid=\"1\"/></components></object>", "<item objectid=\"1\"/>")))!!)
    }
    @Test fun `links to slicers carry the file`() {
        assertEquals("https://a.b/c.3mf?x=1", Links.slicer("orcaslicer://open?file=https%3A%2F%2Fa.b%2Fc.3mf%3Fx%3D1")); assertEquals("https://a.b/c.3mf?x=1", Links.slicer("bambustudioopen://https%3A%2F%2Fa.b%2Fc.3mf%3Fx%3D1"))
        assertEquals("https://a.b/c.3mf", Links.slicer("bambustudio://open?file=https://a.b/c.3mf")); assertNull(Links.slicer("https://a.b/?file=https://c.d")); assertNull(Links.slicer("orcaslicer://open?file=file:///data/x")); assertNull(Links.slicer("market://details?id=x"))
        assertEquals("https://three-drop.com/m/1", Links.first("Look at this: https://three-drop.com/m/1.")); assertNull(Links.first("nothing"))
    }
    /** Real files, when their folder is named: writes what was read as STL, to hold against another program's reading. */
    @Test fun `real files`() {
        val dir = System.getenv("MODELS")?.let(::File) ?: return
        dir.listFiles { f -> f.name.endsWith(".3mf") }!!.forEach { f ->
            val t = System.nanoTime(); val all = look(f, f.name)
            all.forEach { o -> val m = o.read(); println("REAL ${f.name} | ${o.name} | ${o.about} | ${o.note} | ${m.triangles} | ${"%.2f".format(m.volume())} | ${m.box()} | ${(System.nanoTime() - t) / 1000000} ms") }
        }
    }
}
