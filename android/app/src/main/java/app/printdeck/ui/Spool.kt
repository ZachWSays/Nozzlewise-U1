package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.printdeck.Filaments
import app.printdeck.Inside
import app.printdeck.Printer
import app.printdeck.PrinterState
import app.printdeck.Tint
import app.printdeck.Shared
import app.printdeck.repo
import kotlinx.coroutines.launch

/** A cardboard spool with this color wound on it; grey when the color isn't known. */
@Composable
fun SpoolPicture(colour: Int?, size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) {
    val c = colour ?: 0x9A98A5
    fun dark(t: Float) = rgb(Tint.mix(c, 0, t))
    fun light(t: Float) = rgb(Tint.mix(c, 0xFFFFFF, t))
    // Drawn on a square of 100. The two sides stand 32 apart, turned so that each is a narrow oval.
    scale(this.size.width / 100, this.size.width / 100, Offset.Zero) {
        fun oval(x: Float, rx: Float, ry: Float, b: Brush) = drawOval(b, Offset(x - rx, 50 - ry), Size(2 * rx, 2 * ry))
        fun oval(x: Float, rx: Float, ry: Float, k: Long) = drawOval(Color(k), Offset(x - rx, 50 - ry), Size(2 * rx, 2 * ry))
        val back = 34f; val front = 66f; val rx = 18.2f; val ry = 34.2f
        oval(back - 2.6f, 24f, 45f, 0xFF80592F); oval(back, 24f, 45f, 0xFFA87B49)
        val wound = Path().apply { moveTo(front, 50 - ry); lineTo(back, 50 - ry); arcTo(Rect(back - rx, 50 - ry, back + rx, 50 + ry), 270f, -180f, false); lineTo(front, 50 + ry); close() }
        drawPath(wound, Brush.verticalGradient(0f to light(0.38f), 0.35f to rgb(c), 1f to dark(0.42f), startY = 50 - ry, endY = 50 + ry))
        val thread = if (Tint.luminance(c) < 0.02) light(0.28f) else dark(0.24f)
        for (i in 1..8) (back + i * 32f / 9).let { x -> drawArc(thread, 90f, 180f, false, Offset(x - rx, 50 - ry), Size(2 * rx, 2 * ry), style = Stroke(1.1f)) }
        oval(front - 2.6f, 24f, 45f, 0xFF80592F)
        oval(front, 24f, 45f, Brush.linearGradient(listOf(Color(0xFFDDB584), Color(0xFFB98A55)), Offset(front - 24, 5f), Offset(front + 24, 95f)))
        drawOval(Color(0xFFA87B49), Offset(front - 22.6f, 7.2f), Size(45.2f, 85.6f), style = Stroke(0.8f))
        oval(front, 5.9f, 11f, 0xFF80592F); oval(front - 0.9f, 5f, 9.4f, 0xFF201F25)
    }
}

/** For a printer that can't say what is on its spool holder. */
@Composable
fun LoadedFilament(s: PrinterState) {
    var open by remember { mutableStateOf(false) }; val p = s.printer
    Panel(Modifier.clip(corner()).clickable(onClickLabel = "Change loaded filament") { open = true }) {
        val words = @Composable { m: Modifier -> Column(m, Arrangement.spacedBy(2.dp)) {
            Quiet("Loaded filament")
            Text(p.loaded.ifEmpty { "Not set" }, style = MaterialTheme.typography.headlineSmall)
            if (p.loaded.isEmpty()) Quiet("Tap to say what's on the spool") else SpoolColour(p.loadedColour)
        } }
        if (LocalNarrow.current) { SpoolPicture(p.loadedColour, 72.dp); words(Modifier) }
        else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            SpoolPicture(p.loadedColour, 88.dp); words(Modifier.weight(1f)); Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
    if (open) PickLoaded(s) { open = false }
}

@Composable
fun SpoolColour(c: Int?) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (c != null) Box(Modifier.size(14.dp).background(rgb(c), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
    Quiet(c?.let(Filaments::colourName) ?: "Color not set")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickLoaded(s: PrinterState, close: () -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) { LoadedMenu(s, close) }

private val COMMON = listOf("PLA", "Silk PLA", "PLA-CF", "PETG", "PCTG", "ABS", "ASA", "TPU", "PA", "PC")

/** What is on the spool, kept in the app. Each tap is saved at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoadedMenu(s: PrinterState, close: () -> Unit) = OnBox {
    val repo = LocalContext.current.repo; val p = s.printer
    fun set(f: (Printer) -> Printer) { repo.state(p.id)?.printer?.let { was -> f(was).takeIf { it != was }?.let { repo.edit(it.copy(loadedAt = Shared.now(was.loadedAt))) } } }
    var typing by remember { mutableStateOf(p.loaded.isNotEmpty() && p.loaded !in COMMON) }; var other by remember { mutableStateOf(p.loaded.takeIf { it !in COMMON }.orEmpty()) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            SpoolPicture(p.loadedColour, 112.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Text(p.loaded.ifEmpty { "Not set" }, style = MaterialTheme.typography.headlineMedium); if (p.loaded.isEmpty()) Quiet("What's on the spool?") else SpoolColour(p.loadedColour) }
        }
        Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(4.dp)) {
            Text("Filament", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                COMMON.forEach { t -> FilterChip(p.loaded == t, { typing = false; other = ""; set { it.copy(loaded = t) } }, { Text(t) }) }
                FilterChip(typing, { typing = !typing }, { Text("Something else") })
            }
            if (typing) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                OutlinedTextField(other, { other = it.take(20) }, Modifier.weight(1f), label = { Text("Filament") }, singleLine = true)
                Secondary("Save", enabled = other.isNotBlank() && other.trim() != p.loaded) { set { it.copy(loaded = other.trim()) } }
            }
        }
        if (p.loaded.isNotEmpty()) {
            Text("Color", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleMedium)
            Colours(p.loadedColour, 6) { x -> set { it.copy(loadedColour = x) } }
        }
        Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(4.dp)) {
            val size = p.sizes[0]; val scope = rememberCoroutineScope()
            Text("Nozzle size", style = MaterialTheme.typography.titleMedium)
            Sizes(size ?: 0.4, true) { to -> scope.launch { repo.setSize(p.id, 0, to) } }
            Quiet("Layer heights and speeds in the slicer follow it. This is only saved here." + (if (size != null && size != 0.4) " Klipper has to know as well: set nozzle_diameter to ${Inside.trim(size)} in printer.cfg." else if (size != null) " In printer.cfg, nozzle_diameter has to say 0.4 as well." else ""))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (p.loaded.isNotEmpty()) TextButton({ set { it.copy(loaded = "", loadedColour = null) }; close() }) { Text("Not set") }
            Primary("Done", Modifier.weight(1f), onClick = close)
        }
    }
}
