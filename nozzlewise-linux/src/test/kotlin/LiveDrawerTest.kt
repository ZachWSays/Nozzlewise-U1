package app.printdeck

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LiveDrawerTest {
    @Test fun `the running print is drawn`() {
        val f = File.createTempFile("live", ".gcode"); val g = StringBuilder("M83\n;HEIGHT:0.2\n;WIDTH:0.45\n")
        for (l in 1..40) { g.append(";LAYER_CHANGE\nG1 Z${"%.1f".format(java.util.Locale.ROOT, l * 0.2)} F600\nT${l % 2}\n;TYPE:Outer wall\nG1 X100 Y100 F9000\n"); for ((x, y) in listOf(150 to 100, 150 to 150, 100 to 150, 100 to 100)) g.append("G1 X$x Y$y E2 F3000\n") }
        f.writeText(g.toString()); val p = Toolpath.read(f)!!; f.delete()
        fun colours(line: Int): Set<Int> {
            val s = LiveScene(Eye(-14.0, 25.0, 300.0, 125.0, 125.0, 20.0), Bed(0.0, 0.0, 270.0, 270.0, 270.0), p, p.shell(), line, 0.5f, Now(line, 0.5f, 125.0, 100.0, 4.0, true, 0), 0, listOf(0x20C040, 0xD03030, null, null), 30.0, listOf(0x20C040, 0xD03030), IntArray(8))
            val done = CountDownLatch(1); val seen = HashSet<Int>(); var broken = false
            val c = Canvas3d<LiveScene>({ broken = true; done.countDown() }, { bad -> LiveDrawer(bad).let { d -> d to { x -> d.scene = x } } }) { b -> for (y in 0 until b.height) for (x in 0 until b.width) seen += b.getColor(x, y) and 0xF0F0F0; done.countDown() }
            c.draw(s, 400, 300); assertTrue(done.await(30, TimeUnit.SECONDS)); c.close(); assertFalse("it couldn't draw", broken); return seen
        }
        val half = colours(80); assertTrue("only ${half.size} colors", half.size > 60); 
    }
}
