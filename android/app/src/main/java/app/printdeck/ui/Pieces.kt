package app.printdeck.ui

import androidx.compose.runtime.withFrameNanos
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import app.printdeck.Meta
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.printdeck.Moonraker
import app.printdeck.PrinterState
import app.printdeck.Repo
import app.printdeck.Webcam
import app.printdeck.repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(corner()).box().padding(18.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) { OnBox { content() } }

/** Asks the printers again at once. */
@Composable
fun RefreshButton(ids: List<String>, also: () -> Unit = {}) {
    val repo = LocalContext.current.repo; val busy by repo.refreshing.collectAsState()
    IconButton({ also(); repo.refresh(ids) }, enabled = busy.isEmpty()) {
        if (busy.any { it in ids }) CircularProgressIndicator(Modifier.size(22.dp).semantics { contentDescription = "Refreshing" }, strokeWidth = 2.dp) else Icon(Icons.Outlined.Refresh, "Refresh")
    }
}

/** A heading that opens what is under it. Closed, it says in a few words how things are set. */
@Composable
fun FoldRow(title: String, now: String, open: Boolean, set: (Boolean) -> Unit, small: Boolean = false) {
    Opened(open) { set(false) }
    // Closed from its far end, it would leave the page somewhere below.
    val here = remember { BringIntoViewRequester() }; var was by remember { mutableStateOf(open) }
    LaunchedEffect(open) { if (was && !open) { withFrameNanos { }; here.bringIntoView() }; was = open }
    FoldHead(title, now, open, set, small, Modifier.bringIntoViewRequester(here))
}

/** Back closes what is open instead of leaving the page. Of several, the one opened last goes first, as each only listens from then on. */
@Composable
fun Opened(open: Boolean, close: () -> Unit) { if (open) BackHandler(onBack = close) }

/** Goes one step back, as the phone's own button does. */
@Composable
fun BackArrow() { val to = LocalOnBackPressedDispatcherOwner.current; IconButton({ to?.onBackPressedDispatcher?.onBackPressed() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }

@Composable
private fun FoldHead(title: String, now: String, open: Boolean, set: (Boolean) -> Unit, small: Boolean, mod: Modifier) = Row(
    mod.fillMaxWidth().clip(corner(0.4f)).clickable(onClickLabel = if (open) "Close" else "Open", role = Role.Button) { set(!open) }.semantics { stateDescription = if (open) "Open" else "Closed" }.heightIn(min = 48.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { if (small) Text(title) else PanelTitle(title); if (!open && now.isNotEmpty()) Quiet(now) }
    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
}

@Composable
fun FoldPanel(title: String, now: String, open: Boolean, set: (Boolean) -> Unit, content: @Composable ColumnScope.() -> Unit) = Panel {
    FoldRow(title, now, open, set)
    if (open) { content(); TextButton({ set(false) }, Modifier.align(Alignment.End), shape = buttonCorner()) { Text("Close") } }
}

/** For text fields that sit on the page rather than in a box: they bring their own box color. */
@Composable
fun pageField() = MaterialTheme.colorScheme.surfaceContainer.let { OutlinedTextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it) }

@Composable
fun PanelTitle(s: String) = Text(s, style = MaterialTheme.typography.titleMedium)

@Composable
fun Quiet(s: String, modifier: Modifier = Modifier) = Text(s, modifier, color = LocalQuiets.current.text, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Primary(s: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    (LocalLook.current.glass && enabled).let { g ->
        Button(onClick, modifier.heightIn(min = 52.dp).shiny(g, MaterialTheme.colorScheme.primary, buttonCorner()), enabled, shape = buttonCorner(),
            colors = if (g) ButtonDefaults.buttonColors(Color.Transparent) else ButtonDefaults.buttonColors()) { Text(s, textAlign = TextAlign.Center) }
    }

@Composable
fun Secondary(s: String, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) =
    MaterialTheme.colorScheme.let { c ->
        val g = LocalLook.current.glass && enabled; val fill = if (danger) c.errorContainer else c.secondaryContainer
        FilledTonalButton(onClick, modifier.heightIn(min = 52.dp).shiny(g, fill, buttonCorner()), enabled, shape = buttonCorner(),
            colors = if (g) ButtonDefaults.filledTonalButtonColors(Color.Transparent, if (danger) c.onErrorContainer else c.onSecondaryContainer) else if (danger) ButtonDefaults.filledTonalButtonColors(fill, c.onErrorContainer) else ButtonDefaults.filledTonalButtonColors(),
        ) { Text(s, textAlign = TextAlign.Center) }
    }

@Composable
fun Toggle(title: String, note: String?, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge); note?.let { Quiet(it) } }
        Switch(on, set)
    }

@Composable
fun Confirm(title: String, text: String, action: String, danger: Boolean = false, close: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = close, title = { Text(title) }, text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
    confirmButton = {
        Button({ close(); onYes() }, shape = buttonCorner(), colors = if (danger) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors()) { Text(action) }
    },
    dismissButton = { TextButton(close) { Text("Back") } },
)

class Thumb(val image: Bitmap, val top: Int, val bottom: Int)
private val thumbs = LruCache<String, Thumb>(80)

/** Loads a slicer preview and finds where the model sits in it, ignoring the transparent margin. */
@Composable
fun rememberThumb(c: Moonraker?, meta: Meta?): Thumb? {
    val path = meta?.thumb; val name = path?.let { "${meta.modified} $it" } // a file sliced again keeps its name but not its picture
    // Without the key, the state would go on holding the picture of the print before.
    return key(c, name) {
        produceState(name?.let(thumbs::get)) {
            if (value != null || c == null || path == null || name == null) return@produceState
            value = runCatching {
                val b = c.bytes(c.fileUrl(path).toString())
                withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(b, 0, b.size)?.let(::measure) }
            }.getOrNull()?.also { thumbs.put(name, it) }
        }.value
    }
}

private fun measure(b: Bitmap): Thumb {
    val row = IntArray(b.width)
    fun solid(y: Int): Boolean { b.getPixels(row, 0, b.width, 0, y, b.width, 1); return row.any { (it ushr 24) > 40 } }
    val top = (0 until b.height).firstOrNull(::solid) ?: 0
    val bottom = (b.height - 1 downTo 0).firstOrNull(::solid)?.plus(1) ?: b.height
    return Thumb(b, top, bottom)
}

/** The app's one flourish: the model fills in from the bed up as it prints. */
@Composable
fun GrowingPrint(thumb: Thumb?, progress: Float, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), label = "progress")
    val done = if (LocalLook.current.glass) LocalStateColors.current.good else MaterialTheme.colorScheme.primary // the green bar of old
    val rest = MaterialTheme.colorScheme.outlineVariant
    val owl = painterResource(app.printdeck.R.drawable.ic_owl)
    val grey = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    Canvas(modifier.aspectRatio(1f).semantics { contentDescription = "${(progress * 100).toInt()} percent printed" }) {
        if (thumb == null) {
            // No picture in the file, so the owl is printed instead. It takes x 28 to 80 and y 25 to 84 of the drawing's 108 units.
            val u = size.height / 62; val side = 108 * u; val y = u * (60.5f - 59 * p)
            fun part(top: Float, bottom: Float, c: Color) = clipRect(top = top, bottom = bottom) { translate(size.width / 2 - 54 * u, -23.5f * u) { with(owl) { draw(Size(side, side), colorFilter = ColorFilter.tint(c)) } } }
            part(0f, y, rest); part(y, size.height, done)
            return@Canvas
        }
        val img = thumb.image.asImageBitmap()
        val k = minOf(size.width / img.width, size.height / img.height)
        val w = (img.width * k).toInt(); val h = (img.height * k).toInt()
        val at = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt())
        val y = at.y + (thumb.bottom - (thumb.bottom - thumb.top) * p) * k
        clipRect(bottom = y) { drawImage(img, dstOffset = at, dstSize = IntSize(w, h), alpha = 0.28f, colorFilter = grey) }
        clipRect(top = y) { drawImage(img, dstOffset = at, dstSize = IntSize(w, h)) }
        if (p > 0f && p < 1f) drawRect(done, Offset(at.x.toFloat(), y - 1.dp.toPx()), Size(w.toFloat(), 2.dp.toPx()))
    }
}
