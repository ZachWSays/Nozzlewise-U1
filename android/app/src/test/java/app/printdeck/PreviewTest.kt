package app.printdeck

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.InflaterInputStream

class PreviewTest {
    /** A flat box, 40 by 20 by 5. */
    private fun box(): Mesh {
        val c = List(8) { i -> floatArrayOf(if (i and 1 == 0) 0f else 40f, if (i and 2 == 0) 0f else 20f, if (i and 4 == 0) 0f else 5f) }
        val faces = listOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5)
        return Mesh(Mesh.room(faces.size * 3).apply { faces.forEach { put(c[it]) }; rewind() })
    }
    private class Picture(val width: Int, val height: Int, private val rgba: ByteArray) { fun getRGB(x: Int, y: Int) = (y * (width * 4 + 1) + 1 + x * 4).let { i -> ByteBuffer.wrap(rgba).getInt(i) }.let { (it ushr 8) or (it shl 24) } }
    private fun read(png: ByteArray): Picture { val b = ByteBuffer.wrap(png); return Picture(b.getInt(16), b.getInt(20), InflaterInputStream(png.inputStream(41, png.size - 41)).readBytes()) }
    private fun pictures(block: String) = Regex("; thumbnail begin (\\d+)x(\\d+) (\\d+)\\n(.*?); thumbnail end", RegexOption.DOT_MATCHES_ALL).findAll(block).map { m ->
        val text = m.groupValues[4].lines().joinToString("") { it.removePrefix("; ") }; assertEquals(m.groupValues[3].toInt(), text.length)
        read(Base64.getDecoder().decode(text)).also { assertEquals(m.groupValues[1].toInt(), it.width); assertEquals(m.groupValues[2].toInt(), it.height) }
    }.toList()

    @Test fun `draws a print and writes it as Orca does`() {
        val m = box(); val t = Turned.of(m, Turn.about(0, 0)); val p = Preview.of(m.xyz, t, 1.0, listOf(Spot(10.0, 10.0)), null, listOf(0xFF0000))
        val b = p.block(Preview.sizes("48x48/PNG, 300x300/PNG")); assertTrue(b.lines().all { it.isEmpty() || it.startsWith(";") && it.length <= 80 })
        val (small, big) = pictures(b).also { assertEquals(2, it.size) }
        assertEquals(48, small.width); assertEquals(0, big.getRGB(2, 2) ushr 24); val mid = big.getRGB(150, 150); assertEquals(255, mid ushr 24); assertTrue(mid shr 16 and 255 > 100 && mid and 255 < 30)
        // It fills the picture from side to side.
        val seen = (0 until 300).filter { x -> (0 until 300).any { y -> big.getRGB(x, y) ushr 24 > 100 } }; assertTrue("${seen.first()}..${seen.last()}", seen.first() in 5..20 && seen.last() in 280..295)
        assertEquals(listOf(48 to 48, 300 to 300), Preview.sizes("")); assertEquals(listOf(160 to 80), Preview.sizes("160x80/QOI"))
        assertEquals(160, pictures(p.block(listOf(160 to 80))).single().width)
    }

    /** Runs only here: PREVIEW names a folder with model.stl, which gets pictures to look at. */
    @Test fun `pictures of a real model`() {
        val dir = File(System.getenv("PREVIEW") ?: return); val m = Mesh.read(File(dir, "model.stl"))!!; val t = Turned.of(m, Turn.about(0, 0))
        for ((n, c) in listOf("gold" to 0xF2C14E, "purple" to 0x8E24AA, "black" to 0)) {
            val began = System.nanoTime(); val p = Preview.of(m.xyz, t, 1.0, if (n == "black") listOf(Spot(0.0, 0.0), Spot(70.0, 0.0), Spot(0.0, 41.0)) else listOf(Spot(0.0, 0.0)), null, listOf(c)); val b = p.block(Preview.sizes(""))
            println("PREVIEW $n ${m.triangles} ${(System.nanoTime() - began) / 1_000_000} ms, ${b.length} characters")
            File(dir, "$n.png").writeBytes(Preview.png(p.scaled(300, 300), 300, 300)); File(dir, "$n-48.png").writeBytes(Preview.png(p.scaled(48, 48), 48, 48)); File(dir, "$n.txt").writeText(b)
        }
    }
}
