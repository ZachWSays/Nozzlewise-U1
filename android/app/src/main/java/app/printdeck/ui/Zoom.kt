package app.printdeck.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.printdeck.PrinterState
import app.printdeck.Webcam
import kotlinx.coroutines.delay

/** How closely a picture is looked at. [shift] is how far its middle has moved, in pixels of the screen. */
class Zoom {
    var scale by mutableFloatStateOf(1f); private set
    var shift by mutableStateOf(Offset.Zero); private set
    val near get() = scale > 1f

    /** [by] times as close, with what is under [at] staying there, then moved along by [pan]. The picture never leaves its frame. */
    fun change(by: Float, at: Offset, pan: Offset, room: IntSize) {
        val new = (scale * by).coerceIn(1f, MOST).let { if (it < 1.02f) 1f else it }; val from = at - Offset(room.width / 2f, room.height / 2f)
        val to = from - (from - shift) * (new / scale) + pan; val x = room.width * (new - 1) / 2; val y = room.height * (new - 1) / 2
        scale = new; shift = Offset(to.x.coerceIn(-x, x), to.y.coerceIn(-y, y))
    }
    fun toggle(at: Offset, room: IntSize) = if (near) reset() else change(DOUBLE, at, Offset.Zero, room)
    fun reset() { scale = 1f; shift = Offset.Zero }

    companion object { const val MOST = 5f; const val DOUBLE = 2.5f }
}

/** The part of a picture that [zoom] shows. Whatever holds it has to cut off the rest. */
fun Modifier.zoomed(zoom: Zoom) = graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.shift.x; translationY = zoom.shift.y }

/** Two fingers zoom, one moves a picture that is zoomed in. Anything else is left to the page, so that it can scroll. */
private suspend fun PointerInputScope.pinch(zoom: Zoom, ready: () -> Boolean, touched: () -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    var moved = Offset.Zero; var ours = false
    do {
        val e = awaitPointerEvent(); val fingers = e.changes.count { it.pressed }
        if (e.changes.any { it.isConsumed } && !ours) break // the page is scrolling already
        if (fingers < 2 && !zoom.near || !ready() && !zoom.near) continue
        val by = if (fingers > 1) e.calculateZoom() else 1f; val pan = e.calculatePan(); moved += pan
        // A finger that only trembles is a tap.
        if (!ours) { if (fingers < 2 && moved.getDistance() < viewConfiguration.touchSlop) continue; ours = true }
        val at = e.calculateCentroid(useCurrent = false)
        if (at != Offset.Unspecified) { zoom.change(by, at, pan, size); touched() }
        e.changes.forEach { if (it.positionChanged() || fingers > 1) it.consume() }
    } while (e.changes.any { it.pressed })
}

/** Buttons that come with a tap and go by themselves after a while, later for someone who needs the time. */
private class Buttons(first: Boolean) { var shown by mutableStateOf(first); var asked by mutableIntStateOf(0); fun show() { shown = true; asked++ } }

@Composable
private fun rememberButtons(cam: Webcam, first: Boolean): Buttons {
    val b = remember(cam) { Buttons(first) }; val help = LocalAccessibilityManager.current
    LaunchedEffect(b, b.asked, b.shown) { if (b.shown) { delay(help?.calculateRecommendedTimeoutMillis(4_000, containsIcons = true, containsControls = true) ?: 4_000); b.shown = false } }
    return b
}

@Composable
private fun Round(icon: ImageVector, what: String, m: Modifier, tap: () -> Unit) = IconButton(tap, m.size(48.dp).background(Color(0xCC120B19), CircleShape)) { Icon(icon, what, Modifier.size(28.dp), Color.White) }

/** A camera on a page: a tap brings the full screen button, and from then on two fingers zoom in it. */
@Composable
fun ZoomCamera(s: PrinterState, cam: Webcam, modifier: Modifier, full: () -> Unit) {
    val zoom = remember(cam) { Zoom() }; val buttons = rememberButtons(cam, false)
    Box(modifier.touch(zoom, cam, { buttons.shown }, "Show the full screen button", buttons::show) { buttons.show() }) {
        Camera(s, cam, Modifier.fillMaxSize(), fill = !cam.screen, zoom = zoom)
        if (buttons.shown) Round(Icons.Outlined.Fullscreen, "Full screen", Modifier.align(Alignment.BottomStart).padding(8.dp), full)
        CameraPicker(s, cam, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

private fun Modifier.touch(zoom: Zoom, cam: Webcam, ready: () -> Boolean, label: String, touched: () -> Unit, tap: () -> Unit) = this
    .semantics { onClick(label) { tap(); true } }
    .pointerInput(cam) { pinch(zoom, ready, touched) }
    .pointerInput(cam) { detectTapGestures(onDoubleTap = { zoom.toggle(it, size); touched() }) { tap() } }

/** The camera over the whole phone, lying on its side unless the picture itself stands up. */
@Composable
fun FullCamera(s: PrinterState, cam: Webcam, close: () -> Unit) {
    val activity = LocalContext.current.activity(); val lying = cam.rotation % 180 == 0
    DisposableEffect(activity, lying) {
        val before = activity?.requestedOrientation
        if (lying) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (before != null) activity.requestedOrientation = before }
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current; val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect { window?.run {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            // Also beside the front camera, which else leaves a bar there.
            if (android.os.Build.VERSION.SDK_INT >= 28) attributes = attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            WindowCompat.getInsetsController(this, view).run { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
        } }
        val zoom = remember(cam) { Zoom() }; val buttons = rememberButtons(cam, true)
        Box(Modifier.fillMaxSize().background(Color.Black).touch(zoom, cam, { true }, "Show or hide the buttons", {}) { if (buttons.shown) buttons.shown = false else buttons.show() }) {
            Camera(s, cam, Modifier.fillMaxSize(), fill = false, zoom = zoom)
            if (buttons.shown) Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
                Round(Icons.Outlined.Close, "Close full screen", Modifier.align(Alignment.TopStart), close)
                CameraPicker(s, cam, Modifier.align(Alignment.TopEnd))
            }
        }
    }
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()
