// Pages and pictures that the demo shows in a simpler way than the phone, or not at all.
package app.printdeck.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.pow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import app.printdeck.PrinterState
import app.printdeck.Snapshot
import app.printdeck.Web
import app.printdeck.Webcam

/** One picture from the camera of a real U1. It gets dark when the light goes out, like the real one. */
@Composable
fun Camera(s: PrinterState, cam: Webcam, modifier: Modifier = Modifier, fill: Boolean = true, awake: Boolean = true, zoom: Zoom? = null) {
    val picture by produceState<ImageBitmap?>(null, cam) { value = runCatching { android.graphics.BitmapFactory.decodeByteArray(Web.bytes(cam.snapshot), 0, 0)?.asImageBitmap() }.getOrNull() }
    val light = s.snap?.lights.orEmpty().maxOfOrNull { it.color.max() } ?: 1.0
    Box(modifier.clipToBounds().background(Color(0xFF120B19)).semantics { contentDescription = "Camera on ${s.printer.name}" }, Alignment.Center) {
        picture?.let { Image(it, null, Modifier.fillMaxSize().then(if (zoom != null) Modifier.zoomed(zoom) else Modifier), contentScale = if (fill) ContentScale.Crop else ContentScale.Fit) }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (0.72 * (1 - light)).toFloat())))
        Text("Sample picture", Modifier.align(Alignment.BottomEnd).padding(10.dp, 6.dp), color = Color.White, fontSize = 12.sp, style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Color.Black, blurRadius = 4f)))
    }
}
@Composable fun StillCamera(s: PrinterState, cam: Webcam, modifier: Modifier = Modifier) = Camera(s, cam, modifier)
@Composable fun CameraPicker(s: PrinterState, now: Webcam, modifier: Modifier) {}

@Composable
fun FullPage(@Suppress("UNUSED_PARAMETER") lying: Boolean, close: () -> Unit, content: @Composable () -> Unit) = androidx.compose.ui.window.Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { BackHandler(onBack = close); Box(Modifier.fillMaxSize().background(Color.Black)) { content() } }

fun Modifier.keepScreenOn() = this
/** Only a mouse has a wheel. In the page it scrolls on, in full screen it zooms. */
fun Modifier.wheel3d(always: Boolean, zoom: (Double) -> Unit): Modifier = if (!always) this else pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); if (e.type == PointerEventType.Scroll) { val d = e.changes.sumOf { it.scrollDelta.y.toDouble() }; zoom(1.1.pow(-d.coerceIn(-3.0, 3.0))); e.changes.forEach { it.consume() } } } } }

@Composable fun CalibrationNote(s: PrinterState, open: () -> Unit) {}
@Composable fun BackgroundUse(frame: @Composable (@Composable () -> Unit) -> Unit) {}
@Composable fun HoldHint(got: () -> Unit, tips: () -> Unit) {}
@Composable fun rememberPicture(file: String): ImageBitmap? = null
fun androidx.compose.ui.graphics.drawscope.DrawScope.picture(p: app.printdeck.Picture, b: ImageBitmap, bg: Int) {}
@Composable fun PicturePanel(look: app.printdeck.Look, snack: androidx.compose.material3.SnackbarHostState, adjust: (app.printdeck.Look) -> Unit) {}
@Composable fun PictureEditor(was: app.printdeck.Look, done: () -> Unit) {}

