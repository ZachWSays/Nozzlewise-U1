package app.printdeck

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.printdeck.ui.Zoom
import org.junit.Assert.*
import org.junit.Test

class ZoomTest {
    private val room = IntSize(1000, 500)
    /** Where a point of the frame is in the picture, both from the middle. */
    private fun Zoom.under(at: Offset) = (at - Offset(500f, 250f) - shift) / scale

    @Test fun `what is between the fingers stays there`() {
        val z = Zoom(); val at = Offset(600f, 200f); val was = z.under(at); z.change(2f, at, Offset.Zero, room); assertEquals(2f, z.scale); assertEquals(was, z.under(at))
        z.change(1.5f, at, Offset.Zero, room); assertEquals(was.x, z.under(at).x, 0.01f); assertEquals(was.y, z.under(at).y, 0.01f)
    }

    @Test fun `it stays within the frame and the limits`() {
        val z = Zoom(); z.change(1f, Offset.Zero, Offset(300f, 300f), room); assertEquals(Offset.Zero, z.shift); assertFalse(z.near)
        z.change(100f, Offset.Zero, Offset.Zero, room); assertEquals(5f, z.scale); z.change(1f, Offset.Zero, Offset(9999f, -9999f), room); assertEquals(Offset(2000f, -1000f), z.shift)
        z.change(0.01f, Offset(900f, 10f), Offset.Zero, room); assertEquals(1f, z.scale); assertEquals(0f, z.shift.getDistance(), 0.001f)
        z.toggle(Offset(1000f, 0f), room); assertEquals(2.5f, z.scale); assertEquals(Offset(-750f, 375f), z.shift); z.toggle(Offset.Zero, room); assertFalse(z.near); assertEquals(Offset.Zero, z.shift)
    }
}
