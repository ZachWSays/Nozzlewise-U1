package app.printdeck

import org.junit.Assert.*
import org.junit.Test

class SlicerTest {
    @Test fun `only STL files are let through`() {
        fun binary(n: Int, name: String = "") = ByteArray(84 + n * 50).also { b -> name.toByteArray().copyInto(b); for (i in 0..3) b[80 + i] = (n shr (8 * i)).toByte() }
        fun ok(b: ByteArray) = Stl.looksRight(b.copyOf(minOf(b.size, 1024)), b.size.toLong())
        assertTrue(ok(binary(12))); assertTrue(ok(binary(300, "solid from a CAD program"))); assertTrue(ok(binary(300) + ByteArray(2)))
        assertTrue(ok("solid cube\n facet normal 0 0 1\n outer loop".toByteArray()))
        assertFalse(ok(binary(300).copyOf(9000))) // cut short
        assertFalse(ok("PK\u0003\u0004".toByteArray() + ByteArray(5000) { it.toByte() })); assertFalse(ok("solid ground".toByteArray())); assertFalse(ok(ByteArray(0)))
    }
}
