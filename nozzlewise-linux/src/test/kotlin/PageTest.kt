@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
package app.printdeck

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.scene.ComposeScenePointer
import app.printdeck.ui.finger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTest {
    /** A mouse that drags a page's scrollbar was taken for a finger as well, which pushed the page the other way. */
    @Test fun `only a finger pushes a page`() {
        val said = ArrayList<String>(); lateinit var s: ImageComposeScene; var now = 0L
        edt { s = ImageComposeScene(400, 400) { Box(Modifier.fillMaxSize().pointerInput(Unit) { finger({ what, _ -> said += what }, 1f) {} }) }; s.render(0) }
        fun go(type: PointerType, kind: PointerEventType, y: Float, down: Boolean) = edt { now += 16_000_000; s.sendPointerEvent(kind, listOf(ComposeScenePointer(PointerId(1), Offset(200f, y), down, type)), timeMillis = System.currentTimeMillis(), buttons = PointerButtons(isPrimaryPressed = down && type == PointerType.Mouse), button = if (type == PointerType.Mouse) PointerButton.Primary else null); s.render(now) }
        fun drag(type: PointerType) { go(type, PointerEventType.Press, 100f, true); for (i in 1..10) go(type, PointerEventType.Move, 100f + i * 15, true); go(type, PointerEventType.Release, 250f, false) }
        fun tap(type: PointerType) { go(type, PointerEventType.Press, 100f, true); go(type, PointerEventType.Release, 100f, false) }
        drag(PointerType.Mouse); tap(PointerType.Mouse); assertEquals(emptyList<String>(), said)
        drag(PointerType.Touch); assertTrue(said.isNotEmpty() && said.all { it == "wheel" }); edt { s.close() }
    }
    private fun edt(f: () -> Unit) = javax.swing.SwingUtilities.invokeAndWait(f)
}
