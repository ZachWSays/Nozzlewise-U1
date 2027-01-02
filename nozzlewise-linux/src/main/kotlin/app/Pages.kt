package app.printdeck.ui

import app.printdeck.OrcaKit
import app.printdeck.WINDOWS
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.material3.LinearProgressIndicator
import app.printdeck.Orca
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import app.printdeck.BuildConfig
import app.printdeck.Section
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.printdeck.Link
import app.printdeck.PrinterState

/** The list of printers and a page stand side by side. */
val LocalWide = staticCompositionLocalOf { false }
/** Whether a printer's pages fit beside its name at the top. Elsewhere they are in a bar at the bottom, as on the phone, so that the emergency stop always has its place. */
val onTop @Composable get() = LocalWide.current && LocalConfiguration.current.screenWidthDp >= 660
/** In the list: the printer whose page is beside it. */
val LocalChosen = staticCompositionLocalOf<String?> { null }

/** Folds the list of printers, where it stands beside a page. */
val LocalFold = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun FoldButton(what: String, open: Boolean, go: () -> Unit) = IconButton(go) { Icon(if (open) Icons.AutoMirrored.Outlined.MenuOpen else Icons.Outlined.Menu, what) }

/** The folded list: every printer by name and state, without pictures. */
@Composable
fun Strip(all: List<PrinterState>, chosen: String?, unfold: () -> Unit, add: () -> Unit, open: (String) -> Unit) = Column(Modifier.width(STRIP.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { FoldButton("Show the list of printers", false, unfold) }
    all.forEach { s -> OnBox {
        Column(Modifier.fillMaxWidth().clip(corner()).box().then(if (s.printer.id == chosen) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, corner()) else Modifier).clickable { open(s.printer.id) }.padding(8.dp, 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Text(s.printer.name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(stateWord(s), color = stateColor(s), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            s.snap?.takeIf { s.link == Link.Online && it.busy }?.let { Text("${(it.progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium) }
        }
    } }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { IconButton(add) { Icon(Icons.Outlined.Add, "Add a printer") } }
}
const val STRIP = 116

/** The right mouse button does what holding does. */
fun Modifier.onRight(key: Any?, run: () -> Unit) = pointerInput(key) { awaitEachGesture { val e = awaitPointerEvent(); if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; run() } } }

/** The mouse wheel does what two fingers do. While [ready] says no, it moves the page. */
fun Modifier.wheel(key: Any?, zoom: Zoom, ready: () -> Boolean, touched: () -> Unit) = pointerInput(key) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent()
    if (e.type != PointerEventType.Scroll || !ready() && !zoom.near) continue; val c = e.changes.first(); if (c.isConsumed) continue
    zoom.change(Math.pow(1.2, -c.scrollDelta.y.toDouble()).toFloat(), c.position, androidx.compose.ui.geometry.Offset.Zero, size); c.consume(); touched() } } }

/** On a wide page the camera and the temperatures stand on the left and the rest on the right, each side in the owner's order. */
@Composable
fun Boxes(parts: List<Section>, show: @Composable (String) -> Unit) = BoxWithConstraints {
    val w = maxWidth
    @Composable fun column(l: List<Section>, share: Float) = CompositionLocalProvider(LocalConfiguration provides Configuration((w.value * share).toInt())) { PhoneBoxes(l, show) }
    val (left, right) = parts.partition { it.id.substringBefore(' ') in setOf("camera", "heads", "heat", "watching") }
    if (w >= 660.dp && right.isNotEmpty() && left.any { it.id == "camera" }) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Box(Modifier.weight(1.3f)) { column(left, 0.56f) }; Box(Modifier.weight(1f)) { column(right, 0.43f) } }
    else Box(Modifier.widthIn(max = 760.dp)) { column(parts, 1f) }
}

/** Where a part of the phone app will come. */
@Composable
fun Later(title: String, text: String) = Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Text(title, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineMedium); Quiet(text, Modifier.widthIn(max = 460.dp))
}

private val orca = app.printdeck.ui.Getting { on, tell -> var p: Process? = null; Thread({ while (on()) Thread.sleep(300); p?.destroy() }, "orca").apply { isDaemon = true; start() }; if (WINDOWS) OrcaKit.fetch(on, tell) else Orca.fetch({ p = it }, tell) }

/** Offers to get OrcaSlicer when it isn't there. */
@Composable
fun OrcaPanel() {
    val done by orca.done.collectAsState(); val p by orca.percent.collectAsState(); val t by orca.trouble.collectAsState()
    val there by produceState<Boolean?>(null, done) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Orca.version() != null } }
    if (there != false) return
    Panel {
        PanelTitle("OrcaSlicer isn't here yet"); Quiet(if (WINDOWS) "It does the slicing, behind this page and without its own window. Nozzlewise can get it from its makers, about 200 MB to download and 600 MB on the disk. An OrcaSlicer that you already use stays as it is." else "It does the slicing, behind this page and without its own window. Nozzlewise can get it from Flathub, for you alone and without a password. That is about 1 GB to download and 2.5 GB on the disk, with all it runs on. An OrcaSlicer from Flathub that you already use is used here too.")
        t?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val n = p; if (n == null) Primary("Get OrcaSlicer") { orca.start() } else { if (n > 0) LinearProgressIndicator({ n / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("This can take several minutes. You can go on using Nozzlewise."); Secondary("Stop") { orca.stop() } }
    }
}
