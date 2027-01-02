package app.printdeck.ui

import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.printdeck.*
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/** What dragging with the left button does. The right button always slides and the wheel zooms. While something is painted, the left button paints and the right one turns the view. */
enum class Finger(val label: String) { Look("Look"), Move("Move"), Face("Lay on a face") }

/** Moves what stands on the bed. See the phone app's View3d.kt. */
interface Hands {
    fun take(o: DoubleArray, d: DoubleArray, on: Pair<Double, Double>?): Boolean
    fun drag(x: Double, y: Double)
    fun drop()
}

/** The same picture as on the phone, for a mouse. See the phone app's View3d.kt for what the values mean. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun View3d(bed: Bed, mesh: Mesh?, turned: Turned?, placed: Placed?, percent: Double, path: Toolpath?, layer: Int, finger: Finger, modifier: Modifier, tints: List<Int> = emptyList(), plain: Int? = null, spools: List<Int> = emptyList(), tower: DoubleArray? = null, wrong: Boolean = false, coats: List<Coat> = emptyList(), painter: Painter? = null, parts: List<Chunk> = emptyList(), ring: FloatArray? = null, hands: Hands? = null, about: Any? = mesh, knife: app.printdeck.Knife? = null, ghosts: List<app.printdeck.Ghost> = emptyList(), shades: app.printdeck.Shades? = null, tap: (DoubleArray, DoubleArray) -> Unit) {
    var size by remember { mutableStateOf(IntSize.Zero) }; var eye by remember { mutableStateOf<Eye?>(null) }; var broken by remember { mutableStateOf(false) }; var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    fun fit() {
        if (size.height == 0) return
        val aspect = size.width.toDouble() / size.height; val now = eye; val p = placed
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

    val ink = MaterialTheme.colorScheme; val e = eye
    // What is wrong is red: all of it, unless it is known which.
    val bad = placed?.trouble != null && parts.none { it.wrong }
    val scene = e?.let {
        Scene(it, bed, mesh.takeIf { path == null && turned != null && placed != null }, if (turned != null && placed != null) placed.spots.map { s -> turned.matrix(percent, s) } else emptyList(), path, layer.coerceIn(0, (path?.layers ?: 1) - 1),
            ink.background.toArgb(), ink.surfaceContainer.toArgb(), ink.outlineVariant.toArgb(), if (bad) ink.error.toArgb() else plain?.let { app.printdeck.Shaders.lit(it) } ?: ink.primary.toArgb(), if (bad) emptyList() else tints, spools, tower, (if (wrong) ink.error else ink.primary).toArgb(), (if (wrong) ink.errorContainer else ink.secondaryContainer).toArgb(),
            if (path != null || turned == null || placed == null) emptyList() else if (painter != null) painter.look?.let { l -> listOf(Coat(l, placed.spots.map { s -> turned.matrix(percent, s) })) }.orEmpty() else coats, painter?.dyes ?: Painter.COLOURS, if (painter?.palette != null) 1f else 1.4f, if (path != null || turned == null || placed == null) emptyList() else parts, ink.error.toArgb(), ring, knife, if (path != null) emptyList() else ghosts, shades)
    }
    val old = remember { ArrayDeque<org.jetbrains.skia.Bitmap>() }
    val canvas = remember { Canvas3d<Scene>({ java.awt.EventQueue.invokeLater { broken = true } }, { bad -> SceneDrawer(bad).let { d -> d to { s -> d.scene = s } } }) { b -> java.awt.EventQueue.invokeLater { shown = b.asComposeImageBitmap(); old.addLast(b); while (old.size > 3) old.removeFirst().close() /* these are large, and Java wouldn't notice */ } } }
    DisposableEffect(canvas) { onDispose { canvas.close() } }
    if (scene != null) SideEffect { canvas.draw(scene, size.width, size.height) }

    val doing by rememberUpdatedState(finger); val onTap by rememberUpdatedState(tap); val mover by rememberUpdatedState(hands); val brush by rememberUpdatedState(painter)
    Box(modifier.clipToBounds().onSizeChanged { size = it }) {
        shown?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Box(Modifier.fillMaxSize().semantics { contentDescription = if (path != null) "The finished layers in 3D" else "The model on the bed in 3D" }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { val ev = awaitPointerEvent(); if (ev.type == PointerEventType.Scroll) { val n = ev.changes.sumOf { it.scrollDelta.y.toDouble() }; val at = ev.changes[0].position
                eye = if (brush == null) eye?.pinch(1.12.pow(-n), 0.0, 0.0, this.size.height) else eye?.zoom(1.12.pow(-n), at.x.toDouble(), at.y.toDouble(), this.size.width, this.size.height); ev.changes.forEach { it.consume() } }
                else brush?.let { b -> val c = ev.changes[0]; if (ev.type == PointerEventType.Exit || c.type == PointerType.Touch) { if (ev.type == PointerEventType.Exit) b.leave() } else if (ev.type == PointerEventType.Move && !c.pressed) eye?.let { b.hover(it, c.position.x.toDouble(), c.position.y.toDouble(), this.size.width, this.size.height) } } } } }
            .pointerInput(Unit) { awaitEachGesture {
                // awaitFirstDown would let the right and middle buttons pass.
                var first: PointerInputChange?; do first = awaitPointerEvent().changes.firstOrNull { it.changedToDownIgnoreConsumed() } while (first == null); val down = first; val touch = down.type == PointerType.Touch; val slop = if (touch) viewConfiguration.touchSlop else 4.dp.toPx(); var many = false; val slide = currentEvent.buttons.let { it.isSecondaryPressed || it.isTertiaryPressed } || currentEvent.keyboardModifiers.isShiftPressed
                brush?.let { b ->
                    // Shift slides the view, as it does elsewhere.
                    val push = currentEvent.keyboardModifiers.isShiftPressed; val w = this.size.width; val h = this.size.height; fun Offset.on(f: (Eye, Double, Double, Int, Int) -> Unit) { eye?.let { f(it, x.toDouble(), y.toDouble(), w, h) } }
                    val over = !slide && eye?.let { b.over(it, down.position.x.toDouble(), down.position.y.toDouble(), w, h) } == true; val strokes = over && b.tool != Tool.Fill; var moved = false
                    // A mouse paints at once, but the first finger may be one of two.
                    var painting = strokes && !touch; if (painting) down.position.on(b::touch)
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.count { it.pressed } > 1) {
                            if (painting) { painting = false; b.lift(ev.changes[0].uptimeMillis - down.uptimeMillis > 300) }
                            many = true; val d = ev.calculatePan(); val c = ev.calculateCentroid(); eye = eye?.slide(ev.calculateZoom().toDouble(), d.x.toDouble(), d.y.toDouble(), c.x.toDouble(), c.y.toDouble(), w, h); ev.changes.forEach { it.consume() }; continue
                        }
                        if (many) { ev.changes.forEach { it.consume() }; if (ev.changes.none { it.pressed }) break; continue }
                        val p = ev.changes.firstOrNull { it.id == down.id } ?: break; if (!p.pressed) { if (p.isConsumed) many = true; break }
                        if (!moved && (p.position - down.position).getDistance() > slop) moved = true; val d = p.position - p.previousPosition
                        if (painting || moved && strokes) { if (!painting) { painting = true; down.position.on(b::touch) }; p.position.on(b::drag) }
                        else if (moved) eye = if (push) eye?.pinch(1.0, d.x.toDouble(), d.y.toDouble(), h) else eye?.orbit(d.x.toDouble(), d.y.toDouble())
                        ev.changes.forEach { it.consume() }
                    }
                    if (painting) b.lift(true) else if (!moved && !many && over) { down.position.on(b::touch); b.lift(true) }
                    return@awaitEachGesture
                }
                var moved = false; var held: Pair<Double, Double>? = null; var taken: Hands? = null
                fun bedAt(p: Offset) = eye?.onBed(p.x.toDouble(), p.y.toDouble(), this.size.width, this.size.height)
                try { while (true) {
                    val ev = awaitPointerEvent()
                    // Two fingers zoom and slide the view, as on the phone. The one that stays behind does nothing more.
                    if (ev.changes.count { it.pressed } > 1) { many = true; val by = ev.calculatePan(); eye = eye?.pinch(ev.calculateZoom().toDouble(), by.x.toDouble(), by.y.toDouble(), this.size.height); ev.changes.forEach { it.consume() }; continue }
                    if (many) { ev.changes.forEach { it.consume() }; if (ev.changes.none { it.pressed }) break; continue }
                    val p = ev.changes.firstOrNull { it.id == down.id } ?: break; if (!p.pressed) { if (p.isConsumed) many = true; break }
                    if (!moved && (p.position - down.position).getDistance() > slop) { moved = true; held = bedAt(if (touch) p.previousPosition else down.position); if (doing == Finger.Move && !slide && held != null) taken = mover?.takeIf { h -> eye?.ray(down.position.x.toDouble(), down.position.y.toDouble(), this.size.width, this.size.height)?.let { (o, d) -> h.take(o, d, bedAt(down.position)) } == true } }
                    val d = p.position - p.previousPosition
                    if (!moved) Unit
                    else if (slide) eye = eye?.pinch(1.0, d.x.toDouble(), d.y.toDouble(), this.size.height)
                    else if (taken != null) { val h = held; val b = bedAt(p.position); if (h != null && b != null) taken?.drag(b.first - h.first, b.second - h.second) }
                    else eye = eye?.orbit(d.x.toDouble(), d.y.toDouble())
                    ev.changes.forEach { it.consume() }
                } } finally { taken?.drop() }
                if (!moved && !many && !slide && doing == Finger.Face) eye?.ray(down.position.x.toDouble(), down.position.y.toDouble(), this.size.width, this.size.height)?.let { (o, d) -> onTap(o, d) }
            } })
        painter?.let { BrushRing(it, Modifier.fillMaxSize()) }
        if (e != null && size.height > 0 && !broken) {
            val m = remember(e, size) { e.matrix(size.width.toDouble() / size.height) }; val x = ((bed.left + bed.right) / 2).toFloat(); val y = (bed.front - bed.deep * 0.04).toFloat(); val w = m[3] * x + m[7] * y + m[15]
            if (w > 1) Text("Front", Modifier.offset { IntOffset((((m[0] * x + m[4] * y + m[12]) / w + 1) / 2 * size.width).roundToInt() - 20.dp.roundToPx(), ((1 - (m[1] * x + m[5] * y + m[13]) / w) / 2 * size.height).roundToInt() - 8.dp.roundToPx()) }, color = LocalQuiets.current.text, style = MaterialTheme.typography.labelMedium)
        }
        if (broken) Text("This computer couldn't draw the 3D picture. Slicing still works.", Modifier.align(Alignment.Center).padding(32.dp), textAlign = TextAlign.Center)
        else IconButton(::fit, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Outlined.CenterFocusStrong, "Fit the view to the model") }
    }
}
