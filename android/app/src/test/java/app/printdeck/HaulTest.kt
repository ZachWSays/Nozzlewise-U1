package app.printdeck

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HaulTest {
    private fun folder() = File.createTempFile("haul", null).let { it.delete(); File(it.path).apply { mkdirs(); deleteOnExit() } }
    private fun stl(w: Int, d: Int = w, h: Int = 5) = "solid a\n" + listOf("0 0 0", "$w 0 0", "0 $d 0", "$w $d 0", "0 0 $h", "$w $d $h").chunked(3).joinToString("\n") { "facet normal 0 0 1\nouter loop\n" + it.joinToString("\n") { v -> "vertex $v" } + "\nendloop\nendfacet" } + "\nendsolid"
    private fun file(text: String) = File.createTempFile("haul", null).apply { writeText(text) }
    private fun zip(vararg of: Pair<String, String>) = File.createTempFile("haul", null).apply { ZipOutputStream(outputStream()).use { z -> of.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }

    @Test fun `gathers downloads and remembers them`() {
        val dir = folder(); val h = Haul(dir)
        assertEquals(1, h.add(file(stl(10)), "lid.stl").size); val z = h.add(zip("files/arm.stl" to stl(11), "files/leg.stl" to stl(12), "README.txt" to "hi"), "Robot.zip")
        assertEquals(listOf("arm.stl", "leg.stl"), z.map { it.name }); assertEquals(listOf(1, 2, 2), h.parts.value.map { it.of })
        assertEquals("the same one again", 0, h.add(file(stl(10)), "copy.stl").size)
        assertEquals("after a restart", h.parts.value, Haul(dir).parts.value)
        h.remove(setOf(z[0].id)); assertTrue("the ZIP is still needed", h.file(z[1]).exists())
        h.remove(setOf(z[1].id)); assertFalse(h.file(z[1]).exists()); assertEquals(listOf("lid.stl"), h.parts.value.map { it.name })
        assertEquals(setOf(h.parts.value[0].file, "list.json"), dir.list()!!.toSet())
    }

    @Test fun `lists only what was left over`() {
        val h = Haul(folder()); assertEquals(listOf(1), h.add(zip("a.stl" to stl(10), "b.stl" to stl(11)), "x.zip", setOf(1)).map { it.index })
        assertEquals("a.stl", h.add(zip("a.stl" to stl(10), "b.stl" to stl(12)), "y.zip", setOf(0)).single().name)
    }

    @Test fun `says what is wrong and when it is full`() {
        val dir = folder(); val h = Haul(dir, most = 2); assertThrows(NoModel::class.java) { h.add(file("<html>"), "a.stl") }; assertTrue(h.parts.value.isEmpty())
        h.add(file(stl(10)), "a.stl"); assertTrue(assertThrows(NoModel::class.java) { h.add(zip("b.stl" to stl(11), "c.stl" to stl(12)), "b.zip") }.message!!.contains("full"))
        assertEquals(1, h.parts.value.size); assertTrue(dir.listFiles()!!.none { it.isDirectory })
    }

    private fun item(w: Int, d: Int = w, h: Int = 5) = Mesh.read(file(stl(w, d, h)))!!.let { Item(Model("m", it), null, Turned.of(it, Turn()), Pose()) }
    @Test fun `puts on what fits and leaves the rest`() {
        val bed = Bed(0.0, 0.0, 100.0, 100.0, 50.0); val big = item(60); val small = List(3) { item(20) }; val wide = item(120, 10); val tall = item(10, 10, 60)
        assertEquals(listOf(big) + small, fitting(emptyList(), listOf(wide, big, tall) + small + item(60), bed))
        assertEquals("beside what is there", small, fitting(listOf(big), listOf(item(60)) + small, bed))
        Plate.of(listOf(big) + small, bed)
        assertEquals("no more than the picture can show", Plate.MOST, fitting(emptyList(), List(40) { item(2) }, bed).size)
        val apart = Apart(30.0, 20.0, 80.0, 0.0); val two = listOf(item(20), item(20)); assertEquals(two, fitting(emptyList(), two + List(9) { item(20) }, bed, apart).take(2)); assertTrue(fitting(emptyList(), List(9) { item(20) }, bed, apart).size < 9)
    }

    @Test fun `keeps several models of one file at once`() {
        val s = Shelf(folder()); val f = file(stl(10)); val k = s.keep(f, "x.zip", listOf(0 to "a", 1 to "b"), 5)!!
        assertEquals(listOf(0, 1), k.map { it.index }); assertEquals(listOf("a", "b"), s.all().map { it.name }); assertEquals(k[1], s.keep(f, "x.zip", 1, "b", 5))
    }
}
