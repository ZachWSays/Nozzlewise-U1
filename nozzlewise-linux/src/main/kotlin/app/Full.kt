package app.printdeck

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import kotlin.math.ceil

/**
 * A page of its own that fills the screen the main window is on, and keeps that from going dark. The main window itself never goes full screen: when it left that, Java asked for
 * the size of the whole screen once more, Mint's window manager took that for a wish to be full screen, and the window stayed without its bar.
 * On Windows the window only covers the screen, which hides the taskbar. Java's own full screen takes the screen over by Direct3D, where the app's drawing turns white.
 */
@Composable
fun FullWindow(close: () -> Unit, content: @Composable () -> Unit) {
    val screen = remember { (Desk.window?.graphicsConfiguration ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration) }; val b = screen.bounds; val m = screen.device.displayMode; val t = screen.defaultTransform
    // Whole dots: a hair of the screen left free would keep the taskbar there.
    val w = if (WINDOWS) ceil(m.width / t.scaleX).toInt() else b.width; val h = if (WINDOWS) ceil(m.height / t.scaleY).toInt() else b.height
    Window(close, rememberWindowState(position = WindowPosition(b.x.dp, b.y.dp), size = DpSize(w.dp, h.dp)), title = "Nozzlewise camera", icon = painterResource(R.drawable.ic_mark), undecorated = true) {
        // Only once it is on the screen: before that it would stay out of sight.
        LaunchedEffect(Unit) { while (!window.isShowing) delay(20); delay(100); if (!WINDOWS) screen.device.fullScreenWindow = window; window.toFront(); window.requestFocus() }
        DisposableEffect(Unit) { Tray.awake(true); onDispose { Tray.awake(false) } }
        // Whatever has the keyboard, these two always lead back.
        DisposableEffect(Unit) {
            val keys = KeyEventDispatcher { e -> (e.keyCode == KeyEvent.VK_ESCAPE || e.keyCode == KeyEvent.VK_F11).also { if (it && e.id == KeyEvent.KEY_PRESSED) close() } }
            val all = KeyboardFocusManager.getCurrentKeyboardFocusManager(); all.addKeyEventDispatcher(keys); onDispose { all.removeKeyEventDispatcher(keys) }
        }
        DisposableEffect(Unit) { onDispose { if (screen.device.fullScreenWindow == window) screen.device.fullScreenWindow = null; Desk.window?.toFront() } }
        Sized(content)
    }
}
