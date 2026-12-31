package app.printdeck.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import app.printdeck.Canvas3d
import app.printdeck.FullWindow
import app.printdeck.LiveDrawer
import app.printdeck.LiveScene
import org.jetbrains.skia.Bitmap
import java.awt.EventQueue
import kotlin.math.pow
import kotlin.math.roundToInt

/** See the phone app's GlPicture.kt. The picture is drawn out of sight and handed over, so it is no larger or more frequent than looks good. */
@Composable
fun GlPicture(modifier: Modifier, broken: () -> Unit, run: suspend (draw: (LiveScene) -> Boolean) -> Unit) {
    val onBroken by rememberUpdatedState(broken); val doing by rememberUpdatedState(run); var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    val on = remember { Frames({ EventQueue.invokeLater { onBroken() } }) { shown = it.asComposeImageBitmap() } }
    DisposableEffect(on) { onDispose { on.canvas.close() } }
    LaunchedEffect(on) { doing(on::draw) }
    Box(modifier.onSizeChanged { on.sized(it.width, it.height) }) { shown?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) } }
}

/** All but the drawing itself runs where the window does. */
private class Frames(broken: () -> Unit, private val show: (Bitmap) -> Unit) {
    private var wide = 0; private var high = 0; private var last: LiveScene? = null; private var busy = false; private var at = 0L; private val old = ArrayDeque<Bitmap>()
    val canvas = Canvas3d<LiveScene>(broken, { bad -> LiveDrawer(bad).let { d -> d to { s -> d.scene = s } } }) { b -> EventQueue.invokeLater {
        busy = false; show(b); old.addLast(b); while (old.size > 3) old.removeFirst().close() // these are large, and Java wouldn't notice
    } }
    fun draw(s: LiveScene): Boolean { val now = System.nanoTime(); if (busy || wide == 0 || now - at < 45_000_000) return false; at = now; busy = true; last = s; canvas.draw(s, wide, high); return true }
    fun sized(w: Int, h: Int) { if (w < 1 || h < 1) return; val by = minOf(1.0, 1500.0 / maxOf(w, h)); wide = (w * by).roundToInt().coerceAtLeast(1); high = (h * by).roundToInt().coerceAtLeast(1); last?.let { busy = true; canvas.draw(it, wide, high) } }
}

/** The wheel scrolls the page until the picture has been clicked, and again once the mouse has left it. */
fun Modifier.wheel3d(always: Boolean, zoom: (Double) -> Unit): Modifier = composed {
    val onZoom by rememberUpdatedState(zoom)
    pointerInput(always) { awaitPointerEventScope { var mine = always; while (true) { val ev = awaitPointerEvent(PointerEventPass.Initial); when (ev.type) {
        PointerEventType.Press -> mine = true
        PointerEventType.Exit -> mine = always
        PointerEventType.Scroll -> if (mine) { onZoom(1.12.pow(-ev.changes.sumOf { it.scrollDelta.y.toDouble() })); ev.changes.forEach { it.consume() } }
    } } } }
}

@Composable
fun FullPage(lying: Boolean, close: () -> Unit, content: @Composable () -> Unit) = FullWindow(close, content)
