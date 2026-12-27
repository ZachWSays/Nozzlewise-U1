package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class HangingTest {
    /** A print of rectangles: for each layer of 0.2 mm, left, front, right and back, drawn as an outer wall and filled in with lines along x. */
    private fun print(vararg layers: List<List<Double>>, type: String = "Outer wall", thick: Double = 0.2): Toolpath {
        val s = StringBuilder("G90\nM83\n")
        layers.forEachIndexed { n, boxes ->
            s.append(";LAYER_CHANGE\nG1 Z%.2f\n;WIDTH:0.45\n".format((n + 1) * thick))
            for ((l, f, r, b) in boxes) {
                s.append(";TYPE:$type\nG1 X$l Y$f\nG1 X$r Y$f E1\nG1 X$r Y$b E1\nG1 X$l Y$b E1\nG1 X$l Y$f E1\n;TYPE:Internal solid infill\n")
                var y = f + 0.4; while (y < b) { s.append("G1 X$l Y$y\nG1 X$r Y$y E1\n"); y += 0.4 }
            }
        }
        val f = File.createTempFile("hang", ".gcode"); try { f.writeText(s.toString()); return Toolpath.read(f)!! } finally { f.delete() }
    }
    private fun box(l: Double, f: Double, r: Double, b: Double) = listOf(l, f, r, b)
    private fun stack(n: Int, vararg b: List<Double>) = Array(n) { b.toList() }

    @Test fun `a block needs nothing`() { assertNull(Hanging.of(print(*stack(20, box(0.0, 0.0, 20.0, 20.0))))) }

    @Test fun `an arm out of the side hangs`() {
        val h = Hanging.of(print(*stack(20, box(0.0, 0.0, 10.0, 10.0)), *stack(5, box(0.0, 0.0, 25.0, 10.0))))
        assertEquals(20, h!!.layer); assertEquals(4.2f, h.height, 0.01f)
    }

    @Test fun `a bridge between two posts is held`() {
        val posts = stack(20, box(0.0, 0.0, 5.0, 10.0), box(25.0, 0.0, 30.0, 10.0))
        assertNull(Hanging.of(print(*posts, *stack(5, box(0.0, 0.0, 30.0, 10.0)))))
    }

    @Test fun `a part that begins in the air`() {
        assertEquals(20, Hanging.of(print(*stack(20, box(0.0, 0.0, 10.0, 10.0)), *stack(5, box(0.0, 0.0, 10.0, 10.0), box(20.0, 0.0, 23.0, 3.0))))!!.layer)
    }

    @Test fun `a slope is fine until it is too flat`() {
        fun slope(step: Double) = print(*Array(40) { listOf(box(0.0, 0.0, 10 + it * step, 20.0)) })
        assertNull("45 degrees", Hanging.of(slope(0.2))); assertNull("about 34 degrees", Hanging.of(slope(0.3))); assertNotNull("about 14 degrees", Hanging.of(slope(0.8)))
    }

    @Test fun `the same slopes in thin and thick layers`() {
        for (thick in listOf(0.12, 0.28)) { fun slope(degrees: Double) = print(*Array(80) { listOf(box(0.0, 0.0, 10 + it * thick / Math.tan(Math.toRadians(degrees)), 20.0)) }, thick = thick)
            assertNull("45 degrees, $thick", Hanging.of(slope(45.0))); assertNull("35 degrees, $thick", Hanging.of(slope(35.0))); assertNotNull("12 degrees, $thick", Hanging.of(slope(12.0))) }
    }

    @Test fun `with supports there is nothing to say`() {
        val f = File.createTempFile("hang", ".gcode")
        try { f.writeText("G90\nM83\n;LAYER_CHANGE\nG1 Z.2\n;TYPE:Support\nG1 X10 E1\n;LAYER_CHANGE\nG1 Z2\n;TYPE:Outer wall\nG1 X50 Y50\nG1 X90 E1\n"); assertNull(Hanging.of(Toolpath.read(f)!!)) } finally { f.delete() }
    }

    /** Runs only here: HANG is a list of G-code files from the engine, to see what is said about each. */
    @Test fun `real slices`() {
        for (path in System.getenv("HANG")?.split(':') ?: return) {
            val p = Toolpath.read(File(path)) ?: continue; val t = System.nanoTime(); val h = Hanging.of(p)
            println("HANG $path ${p.layers} layers ${p.total} lines: ${h ?: "fine"} in ${(System.nanoTime() - t) / 1_000_000} ms")
        }
    }
}
