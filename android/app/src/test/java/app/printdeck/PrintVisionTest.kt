package app.printdeck

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PrintVisionTest {
    @Test fun `wide frames are covered edge to edge`() {
        assertEquals(listOf(Triple(0, 0, 1080), Triple(840, 0, 1080), Triple(420, 0, 1080)), PrintVision.squares(1920, 1080))
        assertEquals(listOf(Triple(40, 0, 400)), PrintVision.squares(480, 400))
    }

    @Test fun `a flat frame keeps its colour through preprocessing`() {
        val t = PrintVision.prepare(IntArray(640 * 480) { 0x808080 }, 640, 80, 0, 480)
        assertEquals((128 / 255f - 0.485f) / 0.229f, t[0], 1e-4f); assertEquals((128 / 255f - 0.406f) / 0.225f, t.last(), 1e-4f)
    }

    /** Needs PRINT_PHOTOS, a PrintGuard docs/assets/review.png showing one failed and one good print. */
    @Test fun `tells spaghetti from a good print`() {
        val f = File(System.getenv("PRINT_PHOTOS") ?: ""); assumeTrue(f.exists())
        // Android's unit-test classpath hides javax.imageio from the compiler, though the JVM running the test has it.
        val im = Class.forName("javax.imageio.ImageIO").getMethod("read", File::class.java).invoke(null, f)!!
        val i = Int::class.java; val rgb = im.javaClass.getMethod("getRGB", i, i, i, i, IntArray::class.java, i, i)
        val v = PrintVision(File("src/main/assets/print_watch.onnx").readBytes())
        fun risk(x: Int, y: Int, s: Int) = v.risk(IntArray(s * s).also { rgb.invoke(im, x, y, s, s, it, 0, s) }, s, s)
        val bad = risk(926, 552, 470); val good = risk(1703, 526, 200)
        println("VISION bad=$bad good=$good"); assertTrue("bad $bad", bad > 0.75f); assertTrue("good $good", good < 0.5f)
    }
}
