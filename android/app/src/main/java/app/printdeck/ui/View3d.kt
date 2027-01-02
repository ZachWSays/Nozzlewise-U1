package app.printdeck.ui

import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.printdeck.Bed
import app.printdeck.Chunk
import app.printdeck.Coat
import app.printdeck.Eye
import app.printdeck.Mesh
import app.printdeck.Placed
import app.printdeck.Scene
import app.printdeck.SceneDrawer
import app.printdeck.Toolpath
import app.printdeck.Turned
import app.printdeck.matrix
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Four samples for each point on the screen, so edges aren't jagged, or one where the graphics chip can't. */
private object Smooth : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        for (samples in listOf(4, 0)) {
            val want = intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, 0x40 /* OpenGL ES 3 */, EGL10.EGL_SAMPLES, samples, EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_NONE)
            val n = IntArray(1); val all = arrayOfNulls<EGLConfig>(64)
            if (!egl.eglChooseConfig(display, want, all, all.size, n) || n[0] == 0) continue
            fun size(c: EGLConfig, what: Int) = IntArray(1).also { egl.eglGetConfigAttrib(display, c, what, it) }[0]
            // The list starts with the deepest colors, which this doesn't need, and may offer more samples than asked for.
            all.take(n[0]).filterNotNull().minByOrNull { size(it, EGL10.EGL_SAMPLES) * 100 + size(it, EGL10.EGL_RED_SIZE) + size(it, EGL10.EGL_ALPHA_SIZE) }?.let { return it }
        }
        throw IllegalArgumentException("no OpenGL ES 3 here")
    }
}

/** What one finger does, except while something is painted: then it paints, or turns the view beside the model. Two always zoom and slide. */
enum class Finger(val label: String) { Look("Look"), Move("Move"), Face("Lay on a face") }

/** Moves what stands on the bed. [take] gets the line of sight under the finger and where that meets the bed, and says whether there is something to move. Without that, the view turns. */
interface Hands {
    fun take(o: DoubleArray, d: DoubleArray, on: Pair<Double, Double>?): Boolean
    /** How far from where it was taken, in mm. */
    fun drag(x: Double, y: Double)
    fun drop()
}

/**
 * The bed with the model on it, or with the finished layers up to [layer] when there is a [path].
 * [hands] move what is under the finger, [tap] gets the line of sight there. [parts], [ring], [knife] and the rest are as in [Scene]. The view is fitted anew when [about] changes.
 * [tints], [spools] and [tower] are as in [Scene], and [wrong] when the tower can't stand there. [plain] is the color of a model printed in one, if the spool's is known.
 * [coats] are what was painted on it, [ghosts] the shapes put over it, and with a [painter] fingers paint.
 */
@Composable
fun View3d(bed: Bed, mesh: Mesh?, turned: Turned?, placed: Placed?, percent: Double, path: Toolpath?, layer: Int, finger: Finger, modifier: Modifier, tints: List<Int> = emptyList(), plain: Int? = null, spools: List<Int> = emptyList(), tower: DoubleArray? = null, wrong: Boolean = false, coats: List<Coat> = emptyList(), painter: Painter? = null, parts: List<Chunk> = emptyList(), ring: FloatArray? = null, hands: Hands? = null, about: Any? = mesh, knife: app.printdeck.Knife? = null, ghosts: List<app.printdeck.Ghost> = emptyList(), shades: app.printdeck.Shades? = null, tap: (DoubleArray, DoubleArray) -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var eye by remember { mutableStateOf<Eye?>(null) }
    var broken by remember { mutableStateOf(false) }
    fun fit() {
        if (size.height == 0) return
        val aspect = size.width.toDouble() / size.height; val now = eye
        val p = placed
        val seen = if (p == null) Eye.seeing((bed.left + bed.right) / 2, (bed.front + bed.back) / 2, 0.0, hypot(bed.wide, bed.deep) * 0.45, aspect) else {
            val x0 = p.spots.minOf { it.x }; val x1 = p.spots.maxOf { it.x } + p.size[0]; val y0 = p.spots.minOf { it.y }; val y1 = p.spots.maxOf { it.y } + p.size[1]
            Eye.seeing((x0 + x1) / 2, (y0 + y1) / 2, p.size[2] / 2, (hypot(hypot(x1 - x0, y1 - y0), p.size[2]) / 2 * 1.25).coerceAtLeast(35.0), aspect)
        }
        eye = if (now == null) seen else seen.copy(yaw = now.yaw, pitch = now.pitch)
    }
    LaunchedEffect(about, bed, placed != null, size != IntSize.Zero) { fit() }

    // Overhangs are seen from below, so that is where painting supports starts. Afterwards the view is as it was.
    var first by remember { mutableStateOf<Eye?>(null) }
    LaunchedEffect(painter != null, size != IntSize.Zero) { if (size.height == 0) return@LaunchedEffect; if (painter != null) { if (first == null) first = eye; fit(); if (painter.palette == null) eye = eye?.copy(pitch = -25.0) } else first?.let { first = null; eye = it } }

    val ink = MaterialTheme.colorScheme
    val e = eye
    // What is wrong is red: all of it, unless it is known which.
    val bad = placed?.trouble != null && parts.none { it.wrong }
    val scene = e?.let {
        Scene(it, bed, mesh.takeIf { path == null && turned != null && placed != null }, if (turned != null && placed != null) placed.spots.map { s -> turned.matrix(percent, s) } else emptyList(), path, layer.coerceIn(0, (path?.layers ?: 1) - 1),
            ink.background.toArgb(), ink.surfaceContainer.toArgb(), ink.outlineVariant.toArgb(), if (bad) ink.error.toArgb() else plain?.let { app.printdeck.Shaders.lit(it) } ?: ink.primary.toArgb(), if (bad) emptyList() else tints, spools, tower, (if (wrong) ink.error else ink.primary).toArgb(), (if (wrong) ink.errorContainer else ink.secondaryContainer).toArgb(),
            if (path != null || turned == null || placed == null) emptyList() else if (painter != null) painter.look?.let { l -> listOf(Coat(l, placed.spots.map { s -> turned.matrix(percent, s) })) }.orEmpty() else coats, painter?.dyes ?: Painter.COLOURS, if (painter?.palette != null) 1f else 1.4f, if (path != null || turned == null || placed == null) emptyList() else parts, ink.error.toArgb(), ring, knife, if (path != null) emptyList() else ghosts, shades)
    }
    val context = LocalContext.current
    val drawer = remember { SceneDrawer { Handler(Looper.getMainLooper()).post { broken = true } } }
    val surface = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(3); setEGLConfigChooser(Smooth); preserveEGLContextOnPause = true
            setRenderer(drawer); renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }
    val life = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life) {
        val o = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) surface.onResume() else if (ev == Lifecycle.Event.ON_PAUSE) surface.onPause() }
        life.addObserver(o); onDispose { life.removeObserver(o); surface.onPause() }
    }

    val doing by rememberUpdatedState(finger); val onTap by rememberUpdatedState(tap); val mover by rememberUpdatedState(hands); val brush by rememberUpdatedState(painter)
    Box(modifier.clipToBounds().onSizeChanged { size = it }) {
        AndroidView({ surface }, Modifier.fillMaxSize()) { if (scene != null) { drawer.scene = scene; it.requestRender() } }
        Box(Modifier.fillMaxSize().semantics { contentDescription = if (path != null) "The finished layers in 3D" else "The model on the bed in 3D" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false); var moved = false; var many = false
                brush?.let { b ->
                    val w = this.size.width; val h = this.size.height; fun Offset.on(f: (Eye, Double, Double, Int, Int) -> Unit) { eye?.let { f(it, x.toDouble(), y.toDouble(), w, h) } }
                    val over = eye?.let { b.over(it, down.position.x.toDouble(), down.position.y.toDouble(), w, h) } == true; val strokes = over && b.tool != Tool.Fill; var painting = false
                    do {
                        val ev = awaitPointerEvent(); val on = ev.changes.filter { it.pressed }
                        if (on.size > 1) {
                            // The first of two fingers may have painted a bit before the second came.
                            if (painting) { painting = false; b.lift(on[0].uptimeMillis - down.uptimeMillis > 300) }
                            many = true; val d = ev.calculatePan(); val c = ev.calculateCentroid(); eye = eye?.slide(ev.calculateZoom().toDouble(), d.x.toDouble(), d.y.toDouble(), c.x.toDouble(), c.y.toDouble(), w, h)
                        } else if (on.size == 1 && !many) {
                            val p = on[0]; if (!moved && (p.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            if (moved && strokes) { if (!painting) { painting = true; down.position.on(b::touch) }; p.position.on(b::drag) }
                            else if (moved) { val d = p.position - p.previousPosition; eye = eye?.orbit(d.x.toDouble(), d.y.toDouble()) }
                        }
                        ev.changes.forEach { it.consume() }
                    } while (on.isNotEmpty())
                    if (painting) b.lift(true) else if (!moved && !many && over) { down.position.on(b::touch); b.lift(true) }
                    return@awaitEachGesture
                }
                var held: Pair<Double, Double>? = null; var taken: Hands? = null
                fun bedAt(p: Offset) = eye?.onBed(p.x.toDouble(), p.y.toDouble(), this.size.width, this.size.height)
                try { do {
                    val ev = awaitPointerEvent(); val on = ev.changes.filter { it.pressed }
                    if (on.size > 1) {
                        many = true; val pan = ev.calculatePan(); val zoom = ev.calculateZoom()
                        eye = eye?.pinch(zoom.toDouble(), pan.x.toDouble(), pan.y.toDouble(), this.size.height)
                    } else if (on.size == 1 && !many) {
                        val p = on[0]
                        if (!moved && (p.position - down.position).getDistance() > viewConfiguration.touchSlop) { moved = true; held = bedAt(p.previousPosition); if (doing == Finger.Move && held != null) taken = mover?.takeIf { h -> eye?.ray(down.position.x.toDouble(), down.position.y.toDouble(), this.size.width, this.size.height)?.let { (o, d) -> h.take(o, d, bedAt(down.position)) } == true } }
                        if (moved && taken != null) { val h = held; val b = bedAt(p.position); if (h != null && b != null) taken?.drag(b.first - h.first, b.second - h.second) }
                        else if (moved) { val d = p.position - p.previousPosition; eye = eye?.orbit(d.x.toDouble(), d.y.toDouble()) }
                    }
                    ev.changes.forEach { it.consume() }
                } while (on.isNotEmpty())
                } finally { taken?.drop() }
                if (!moved && !many && doing == Finger.Face) eye?.ray(down.position.x.toDouble(), down.position.y.toDouble(), this.size.width, this.size.height)?.let { (o, d) -> onTap(o, d) }
            }
        })
        painter?.let { BrushRing(it, Modifier.fillMaxSize()) }
        if (e != null && size.height > 0 && !broken) {
            // Which edge is the front is otherwise lost after turning the view.
            val m = remember(e, size) { e.matrix(size.width.toDouble() / size.height) }; val x = ((bed.left + bed.right) / 2).toFloat(); val y = (bed.front - bed.deep * 0.04).toFloat()
            val w = m[3] * x + m[7] * y + m[15]
            if (w > 1) Text("Front", Modifier.offset { IntOffset((((m[0] * x + m[4] * y + m[12]) / w + 1) / 2 * size.width).roundToInt() - 20.dp.roundToPx(), ((1 - (m[1] * x + m[5] * y + m[13]) / w) / 2 * size.height).roundToInt() - 8.dp.roundToPx()) }, color = LocalQuiets.current.text, style = MaterialTheme.typography.labelMedium)
        }
        if (broken) Text("This phone couldn't draw the 3D picture. Slicing still works.", Modifier.align(Alignment.Center).padding(32.dp), textAlign = TextAlign.Center)
        else IconButton(::fit, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Outlined.CenterFocusStrong, "Fit the view to the model") }
    }
}
