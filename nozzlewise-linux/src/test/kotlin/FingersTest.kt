package app.printdeck

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class FingersTest {
    private fun f(id: Int, x: Int = 0) = Touches.Finger(id, x.toFloat(), 0f)
    @Test fun `two fingers come and go`() {
        val h = Hand()
        assertEquals(1, h.got(Touches.BEGIN, f(1), 0)!!.down.size); assertEquals(2, h.got(Touches.BEGIN, f(2), 0)!!.down.size)
        assertEquals(listOf(f(1, 9), f(2)), h.got(Touches.MOVE, f(1, 9), 0)!!.down)
        val t = h.got(Touches.END, f(1, 9), 0)!!; assertEquals(listOf(f(2)), t.down); assertEquals(f(1, 9), t.gone)
        assertEquals(0, h.got(Touches.END, f(2), 0)!!.down.size)
        assertNull(h.got(Touches.MOVE, f(2), 0)); assertNull(h.got(Touches.END, f(2), 0))
    }
    @Test fun `the desktop's own gesture presses nothing`() {
        val h = Hand(); h.got(Touches.BEGIN, f(1), 0); h.got(Touches.BEGIN, f(2), 0)
        assertEquals(Touches.STOP, h.got(Touches.BEGIN, f(3), 0)!!.kind)
        for (i in 1..3) { assertNull(h.got(Touches.MOVE, f(i, 5), 0)); assertNull(h.got(Touches.END, f(i), 0)) }
        assertEquals(Touches.BEGIN, h.got(Touches.BEGIN, f(4), 0)!!.kind)
    }
    @Test fun `the display's key`() {
        val o = ByteArrayOutputStream(); val d = DataOutputStream(o)
        fun entry(n: String, name: String, key: Int) { d.writeShort(256); for (p in listOf("box".toByteArray(), n.toByteArray(), name.toByteArray(), byteArrayOf(key.toByte()))) { d.writeShort(p.size); d.write(p) } }
        entry("1", "MIT-MAGIC-COOKIE-1", 1); entry("0", "XDM", 2); entry("0", "MIT-MAGIC-COOKIE-1", 3); entry("", "MIT-MAGIC-COOKIE-1", 4)
        assertArrayEquals(byteArrayOf(3), cookieIn(o.toByteArray().inputStream(), "0")); assertArrayEquals(byteArrayOf(4), cookieIn(o.toByteArray().inputStream(), "7"))
        assertNull(cookieIn(ByteArray(0).inputStream(), "0"))
    }
    @Test fun `no part of a finger's way over a page is lost`() {
        var sum = 0; val s = app.printdeck.ui.Steps(1.75f) { _, by -> sum += by }; repeat(100) { s.go(false, -1f) }; assertEquals(-57, sum)
    }
}
