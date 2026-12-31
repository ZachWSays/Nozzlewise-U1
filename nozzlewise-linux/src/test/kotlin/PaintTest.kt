@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
package app.printdeck

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import app.printdeck.ui.Finger
import app.printdeck.ui.Hands
import app.printdeck.ui.Painter
import app.printdeck.ui.View3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaintTest {
    /** A finger paints and two don't, and so for the buttons of a mouse. */
    @Test fun `what paints and what turns`() {
        val m = Mesh(Make(Painted.TEE, emptyList()).drawn.xyz, null); val t = Turned.of(m, Turn()); val spot = Spot(0.0, 0.0); var got: Marks? = null; var painted = 0; var tapped = 0; var moved = 0.0
        lateinit var p: Painter; edt { p = Painter(m, t, 100.0, spot, null) { got = it; painted++ } }
        fun wait(f: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!f()) { check(System.currentTimeMillis() < end) { "waited too long" }; Thread.sleep(20) } }
        wait { p.ready }
        val placed = Placed(doubleArrayOf(60.0, 16.0, 20.0), listOf(spot), 0.0, 0.0, null); var paint = true
        lateinit var s: ImageComposeScene; var now = 0L; val middle = Offset(400f, 300f)
        fun on(painter: Painter?) = edt { s = ImageComposeScene(800, 600) { View3d(Bed(-100.0, -100.0, 100.0, 100.0, 200.0), m, t, placed, 100.0, null, 0, Finger.Move, Modifier.fillMaxSize(), painter = painter, hands = object : Hands { override fun take(o: DoubleArray, d: DoubleArray, on: Pair<Double, Double>?) = true; override fun drag(x: Double, y: Double) { moved = x }; override fun drop() {} }, tap = { _, _ -> tapped++ }) } }
        fun frames(n: Int = 5) = repeat(n) { edt { now += 16_000_000; s.render(now) }; Thread.sleep(5) }
        fun touch(kind: PointerEventType, vararg at: Pair<Offset, Boolean>) { edt { now += 16_000_000; s.sendPointerEvent(kind, at.mapIndexed { i, (o, d) -> ComposeScenePointer(PointerId(i + 1L), o, d, PointerType.Touch) }, timeMillis = now / 1_000_000, button = if (kind == PointerEventType.Press) PointerButton.Primary else null) }; frames(1) }
        fun mouse(kind: PointerEventType, at: Offset, b: PointerButton, down: Boolean) { edt { now += 16_000_000; s.sendPointerEvent(kind, at, timeMillis = now / 1_000_000, buttons = PointerButtons(isPrimaryPressed = down && b == PointerButton.Primary, isSecondaryPressed = down && b == PointerButton.Secondary), button = if (kind == PointerEventType.Move) null else b) }; frames(1) }
        fun drag(b: PointerButton, from: Offset) { mouse(PointerEventType.Move, from, b, false); mouse(PointerEventType.Press, from, b, true); for (i in 1..8) mouse(PointerEventType.Move, from + Offset(i * 8f, 0f), b, true); mouse(PointerEventType.Release, from + Offset(64f, 0f), b, false); Thread.sleep(300) }
        on(p); frames(20)
        touch(PointerEventType.Press, middle to true); touch(PointerEventType.Release, middle to false); wait { painted == 1 }; assertTrue(got!!.wanted)
        touch(PointerEventType.Press, middle to true); for (i in 1..8) touch(PointerEventType.Move, middle + Offset(i * 6f, 0f) to true); touch(PointerEventType.Release, middle + Offset(48f, 0f) to false); wait { painted == 2 }
        // Two fingers, the first of them on the model.
        touch(PointerEventType.Press, middle to true); touch(PointerEventType.Press, middle to true, middle + Offset(60f, 0f) to true); for (i in 1..8) touch(PointerEventType.Move, middle - Offset(i * 2f, 0f) to true, middle + Offset(60f + i * 2, 0f) to true)
        touch(PointerEventType.Release, middle to false, middle + Offset(76f, 0f) to true); touch(PointerEventType.Release, middle to false, middle + Offset(76f, 0f) to false); Thread.sleep(300); assertEquals(2, painted)
        // They slide the view: the model is where they took it, and no longer where it was.
        val off = Offset(250f, 0f); fun two(by: Offset) { touch(PointerEventType.Press, middle to true); touch(PointerEventType.Press, middle to true, middle + Offset(60f, 0f) to true); for (i in 1..10) touch(PointerEventType.Move, middle + by * (i / 10f) to true, middle + Offset(60f, 0f) + by * (i / 10f) to true); touch(PointerEventType.Release, middle + by to false, middle + Offset(60f, 0f) + by to true); touch(PointerEventType.Release, middle + by to false, middle + Offset(60f, 0f) + by to false); Thread.sleep(300) }
        fun tap(at: Offset) { touch(PointerEventType.Press, at to true); touch(PointerEventType.Release, at to false); Thread.sleep(300) }
        two(off); tap(middle); assertEquals(2, painted); tap(middle + off); wait { painted == 3 }; two(-off); painted = 2
        drag(PointerButton.Primary, middle); wait { painted == 3 }
        drag(PointerButton.Secondary, middle); assertEquals(3, painted)
        edt { s.close(); p.close() }
        // Without a brush, one finger or the left button moves the model and the right one doesn't.
        on(null); frames(20)
        drag(PointerButton.Secondary, middle); assertEquals(0.0, moved, 0.0); drag(PointerButton.Primary, middle); assertTrue(moved != 0.0); moved = 0.0
        touch(PointerEventType.Press, middle to true); for (i in 1..8) touch(PointerEventType.Move, middle + Offset(i * 6f, 0f) to true); touch(PointerEventType.Release, middle + Offset(48f, 0f) to false); assertTrue(moved != 0.0); assertEquals(0, tapped)
        edt { s.close() }
    }
    private fun edt(f: () -> Unit) { var bad: Throwable? = null; java.awt.EventQueue.invokeAndWait { try { f() } catch (e: Throwable) { bad = e } }; bad?.let { throw it } }
}
