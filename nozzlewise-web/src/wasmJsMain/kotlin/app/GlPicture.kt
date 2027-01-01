package app.printdeck.ui

import android.opengl.GLES30
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import app.printdeck.Drawer
import app.printdeck.LiveDrawer
import app.printdeck.LiveScene
import app.printdeck.Scene
import app.printdeck.SceneDrawer
import app.printdeck.Skiko
import kotlin.math.max
import kotlin.math.roundToInt
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** A picture that WebGL draws. [run] gets what draws a scene. */
@Composable
fun GlPicture(modifier: Modifier, broken: () -> Unit, run: suspend (draw: (LiveScene) -> Boolean) -> Unit) = Glass(modifier, broken, { Glass3d.live }, { d, s: LiveScene -> d.scene = s }, run)

/** The bed of the Slice tab, which is drawn again only when something about it changed. */
@Composable
fun BenchPicture(scene: Scene?, modifier: Modifier, broken: () -> Unit) {
    val now = rememberUpdatedState(scene); val size = remember { mutableIntStateOf(0) }
    Glass(modifier.onSizeChanged { size.intValue = it.width * 10007 + it.height }, broken, { Glass3d.bench }, { d, s: Scene -> d.scene = s }) { draw -> snapshotFlow { now.value to size.intValue }.collect { (s, _) -> if (s != null) { withFrameNanos {}; now.value?.let(draw) } } }
}

@Composable
private fun <D : Drawer, S> Glass(modifier: Modifier, broken: () -> Unit, which: () -> D, give: (D, S) -> Unit, run: suspend (draw: (S) -> Boolean) -> Unit) {
    val onBroken by rememberUpdatedState(broken); val doing by rememberUpdatedState(run); val view = remember { Glass3d() }; var drawn by remember { mutableIntStateOf(0) }
    Canvas(modifier.onSizeChanged { view.wide = it.width; view.high = it.height }) {
        drawn; view.image?.let { i -> drawIntoCanvas { it.nativeCanvas.drawImageRect(i, Rect.makeWH(i.width.toFloat(), i.height.toFloat()), Rect.makeWH(size.width, size.height), SamplingMode.LINEAR, null, true) } }
    }
    LaunchedEffect(view) { Skiko.ready(); if (!GLES30.there) onBroken() else doing { s -> val ok = view.draw(which) { give(it, s) }; if (Glass3d.dead) onBroken() else if (ok) drawn++; ok } }
    DisposableEffect(view) { onDispose { view.close() } }
}

private class Glass3d {
    var wide = 0; var high = 0; var image: Image? = null; private var pixels: Bitmap? = null
    fun <D : Drawer> draw(which: () -> D, give: (D) -> Unit): Boolean {
        if (dead || wide == 0 || high == 0) return false
        val k = minOf(1f, MOST / max(wide, high)); val w = (wide * k).roundToInt().coerceAtLeast(1); val h = (high * k).roundToInt().coerceAtLeast(1)
        val drawer = which(); GLES30.resize(w, h); drawer.onSurfaceChanged(null, w, h); give(drawer); drawer.onDrawFrame(null); if (dead) return false
        val b = pixels?.takeIf { it.width == w && it.height == h } ?: Bitmap().also { it.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)); pixels?.close(); pixels = it }
        GLES30.copyTo(b.peekPixels()!!.addr, w, h); b.notifyPixelsChanged(); val was = image; image = Image.makeFromBitmap(b); was?.close(); return true
    }
    fun close() { image?.close(); image = null; pixels?.close(); pixels = null }

    companion object {
        /** The longest side in points, as every picture is copied by hand. */
        private const val MOST = 1100f
        var dead = false
        /** One for the box on the page and the full screen alike, so a print is only once in the graphics memory. */
        val live by lazy { LiveDrawer { dead = true }.also { GLES30.resize(8, 8); it.onSurfaceCreated(null, null) } }
        val bench by lazy { SceneDrawer { dead = true }.also { GLES30.resize(8, 8); it.onSurfaceCreated(null, null) } }
    }
}

