package app.printdeck.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.printdeck.Look
import app.printdeck.Picture
import app.printdeck.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

private var last: Pair<String, ImageBitmap>? = null // only touched on the main thread

/** The copy named [file], or null while it is read and if it is gone. */
@Composable
fun rememberPicture(file: String): ImageBitmap? {
    val ctx = LocalContext.current; var got by remember(file) { mutableStateOf(last?.takeIf { it.first == file }?.second) }
    LaunchedEffect(file) { if (got == null) got = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(Picture.file(ctx, file).path)?.asImageBitmap() }.getOrNull() }?.also { last = file to it } }
    return got
}

/** [p] where it was put, with enough of the page colour [bg] over it for text to stay readable. */
fun DrawScope.picture(p: Picture, b: ImageBitmap, bg: Int) = clipRect {
    val s = p.place(size.width, size.height, b.width, b.height)
    drawImage(b, dstOffset = IntOffset(s.left.roundToInt(), s.top.roundToInt()), dstSize = IntSize(s.width.roundToInt().coerceAtLeast(1), s.height.roundToInt().coerceAtLeast(1)), alpha = 1f - p.faded(bg) / 100f, filterQuality = FilterQuality.Medium)
}

/** Picks, shows and changes the picture behind the pages. [adjust] is called with the look to go back to. */
@Composable
fun PicturePanel(look: Look, snack: SnackbarHostState, adjust: (Look) -> Unit) {
    val ctx = LocalContext.current; val repo = ctx.repo; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { from ->
        if (from != null) scope.launch {
            busy = true
            val p = withContext(Dispatchers.IO) { try { Picture.import(ctx, from) } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null } }
            busy = false
            if (p == null) snack.showSnackbar("Couldn't open this picture") else { val was = repo.look.value; repo.setLook(was.copy(picture = p), false); adjust(was) }
        }
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Panel {
        PanelTitle("Your own background"); val p = look.picture
        if (p == null) {
            Quiet("Puts a photo or picture from your phone behind every page. It stays on this phone.")
            Secondary(if (busy) "Opening" else "Choose a picture", Modifier.fillMaxWidth(), !busy, onClick = choose)
        } else {
            Toggle("Show it", if (p.on || look.limit == null) null else "In place of the theme's own", p.on) { repo.setLook(look.copy(picture = p.copy(on = it))) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Secondary("Move and resize", Modifier.weight(1f)) { repo.setLook(look.copy(picture = p.copy(on = true)), false); adjust(look) }
                Secondary(if (busy) "Opening" else "Choose another", Modifier.weight(1f), !busy, onClick = choose)
            }
            Secondary("Remove", Modifier.fillMaxWidth()) { repo.setLook(look.copy(picture = null)) }
        }
    }
}

/** Moves and resizes the picture where it really is, behind the page. Nothing is saved until "Use it". */
@Composable
fun PictureEditor(was: Look, done: () -> Unit) {
    val repo = LocalContext.current.repo; val look by repo.look.collectAsState(); val p = look.picture ?: return LaunchedEffect(Unit) { done() }
    val b = rememberPicture(p.file); val now by rememberUpdatedState(b); var room by remember { mutableStateOf(IntSize.Zero) }
    val bg = MaterialTheme.colorScheme.background.toArgb() and 0xFFFFFF
    fun change(f: (Picture, Float, Float, ImageBitmap) -> Picture) { val l = repo.look.value; val q = l.picture; val i = now; if (q != null && i != null && room != IntSize.Zero) repo.setLook(l.copy(picture = f(q, room.width.toFloat(), room.height.toFloat(), i)), false) }
    fun drop() { repo.setLook(was); done() }
    BackHandler { drop() }
    Box(Modifier.fillMaxSize().onSizeChanged { room = it }.semantics { contentDescription = "Your background" }.pointerInput(p.file) {
        detectTransformGestures { at, pan, zoom, _ -> change { q, w, h, i -> q.moved(w, h, i.width, i.height, pan.x, pan.y, zoom, at.x, at.y) } }
    }) {
        // Touches on the box are for the box.
        Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(12.dp).widthIn(max = 520.dp).pointerInput(Unit) { detectTransformGestures { _, _, _, _ -> } }) {
            Panel {
                Quiet("Drag the picture to move it, pinch to resize it.")
                if (b != null && room != IntSize.Zero) {
                    val least = ln(Picture.whole(room.width.toFloat(), room.height.toFloat(), b.width, b.height)); val most = ln(Picture.MOST)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Size", Modifier.widthIn(min = 44.dp)); Slider(ln(p.zoom).coerceIn(least, most), { v -> change { q, w, h, i -> q.moved(w, h, i.width, i.height, 0f, 0f, exp(v) / q.zoom) } }, Modifier.weight(1f).semantics { contentDescription = "Size" }, valueRange = least..most)
                    }
                    val floor = p.least(bg)
                    if (floor < 90) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Fade", Modifier.widthIn(min = 44.dp)); Slider(p.faded(bg).toFloat().coerceIn(floor.toFloat(), 90f), { v -> change { q, _, _, _ -> q.copy(fade = v.roundToInt()) } }, Modifier.weight(1f).semantics { contentDescription = "Fade" }, valueRange = floor.toFloat()..90f)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Secondary("Fill screen", Modifier.weight(1f)) { change { q, _, _, _ -> q.copy(zoom = 1f, x = 0.5f, y = 0.5f) } }
                        Secondary("Show it all", Modifier.weight(1f)) { change { q, w, h, i -> q.copy(zoom = Picture.whole(w, h, i.width, i.height), x = 0.5f, y = 0.5f) } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Secondary("Cancel", Modifier.weight(1f)) { drop() }
                    Primary("Use it", Modifier.weight(1f), b != null) { repo.setLook(repo.look.value); done() }
                }
            }
        }
    }
}
