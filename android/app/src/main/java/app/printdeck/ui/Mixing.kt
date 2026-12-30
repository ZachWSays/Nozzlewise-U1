package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.Mix
import app.printdeck.Tint
import kotlin.math.roundToInt

/** A nozzle as the mixing page needs it: its [colour], if known, the [words] for what is in it and the [kind] of material. Null words mean it is empty. */
class Pot(val nozzle: Int, val colour: Int?, val words: String?, val kind: String)

/** What a nozzle is drawn in when nobody knows its colour. */
const val UNKNOWN = 0xB0B0B0

/** Which nozzles may join those in [with]. */
fun List<Pot>.joining(with: List<Int>): List<Pot> { val kind = with.firstNotNullOfOrNull { n -> find { it.nozzle == n }?.kind }; return filter { it.words != null && (kind == null || it.kind == kind) } }
fun List<Pot>.mixable() = any { joining(listOf(it.nozzle)).size > 1 && it.words != null }

/** Makes a colour of two or three loaded filaments. [start] is the mix there is, or one to begin with. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixSheet(pots: List<Pot>, start: Mix?, close: () -> Unit, use: (Mix) -> Unit) =
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) { OnBox { MixMenu(pots, start, use) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixMenu(pots: List<Pot>, start: Mix?, use: (Mix) -> Unit) {
    // How many layers each chosen nozzle prints in a row.
    var share by remember { mutableStateOf(start?.parts?.toMap()?.takeIf { s -> s.keys.all { n -> pots.any { it.nozzle == n && it.words != null } } } ?: pots.firstNotNullOfOrNull { p -> pots.joining(listOf(p.nozzle)).takeIf { p.words != null && it.size > 1 } }?.take(2)?.associate { it.nozzle to 1 }.orEmpty()) }
    val chosen = share.keys.sorted(); val mix = Mix(chosen.map { it to share.getValue(it) }).takeIf { it.fits(pots.size) }?.tidy(); val may = pots.joining(chosen).map { it.nozzle }
    fun known(n: Int) = pots.find { it.nozzle == n }?.colour
    fun tint(n: Int) = known(n) ?: UNKNOWN
    fun named(n: Int) = known(n)?.let(app.printdeck.Filaments::colour)?.name?.lowercase()?.takeIf { w -> chosen.count { c -> known(c)?.let(app.printdeck.Filaments::colour)?.name?.lowercase() == w } == 1 } ?: "nozzle ${n + 1}"
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(24.dp, 4.dp, 24.dp, 24.dp), Arrangement.spacedBy(14.dp)) {
        Text("Mix a colour", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            val edge = Modifier.fillMaxWidth().height(96.dp).clip(corner()).border(1.dp, MaterialTheme.colorScheme.outlineVariant, corner())
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Box(edge.background(mix?.colour(::tint)?.let(::rgb) ?: Color.Transparent).semantics { contentDescription = "How the mix looks, " + (mix?.colour(::tint)?.let(Tint::hex) ?: "nothing chosen yet") }); Under("From a distance, about")
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Canvas(edge) { mix?.let { m ->
                    val round = m.order; val high = 7.dp.toPx(); var y = size.height; var i = 0
                    while (y > 0) { drawRect(rgb(tint(m.parts[round[i++ % round.size]].first)), Offset(0f, y - high), androidx.compose.ui.geometry.Size(size.width, high)); drawLine(Color.Black.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y -= high }
                } }; Under("Close up")
            }
        }
        Text("Pick 2 or 3 spools", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            pots.forEach { p ->
                val on = p.nozzle in share; val can = on || p.nozzle in may && share.size < 3
                Column(Modifier.weight(1f).clip(corner(0.6f)).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, corner(0.6f))
                    .toggleable(on, can, Role.Checkbox) { now -> share = if (now) share + (p.nozzle to 1) else share - p.nozzle }.alpha(if (can) 1f else 0.45f).padding(4.dp, 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    Box(Modifier.size(32.dp).background(if (p.words == null) Color.Transparent else rgb(p.colour ?: UNKNOWN), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                    val ink = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                    Text(if (LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 330) "${p.nozzle + 1}" else "Nozzle ${p.nozzle + 1}", color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    Text(if (p.words == null) "Empty" else p.words.ifEmpty { "Not set" }, color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
        if (pots.any { p -> p.words != null && p.nozzle !in may }) Quiet("Only filaments of the same kind can be mixed, or the layers may not hold together.")
        Text("How much of each", style = MaterialTheme.typography.titleMedium)
        if (chosen.size == 2) {
            val (a, b) = chosen; val at = Mix.RATIOS.indexOfFirst { (x, y) -> x * share.getValue(b) == y * share.getValue(a) }.let { if (it < 0) 2 else it }
            Slider(at.toFloat(), { v -> Mix.RATIOS[v.roundToInt().coerceIn(0, 4)].let { (x, y) -> share = mapOf(a to x, b to y) } }, Modifier.semantics { contentDescription = "How much of each"; stateDescription = mix?.words(::known).orEmpty() }, valueRange = 0f..4f, steps = 3,
                track = { Box(Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(rgb(tint(a))) + Mix.RATIOS.map { (x, y) -> rgb(Mix(listOf(a to x, b to y)).colour(::tint)) } + rgb(tint(b)))).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) })
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Quiet("More ${named(a)}"); Quiet("More ${named(b)}") }
        } else if (chosen.size == 3) chosen.forEach { n ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).background(rgb(tint(n)), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                Slider(share.getValue(n).toFloat(), { v -> share = share + (n to v.roundToInt().coerceIn(1, 3)) }, Modifier.weight(1f).semantics { contentDescription = "Layers of ${named(n)}" }, valueRange = 1f..3f, steps = 1)
                Text("${share.getValue(n)}", style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(mix?.words(::known)?.replaceFirstChar { it.uppercase() } ?: "Pick ${if (share.isEmpty()) "two spools" else "one more spool"} to see the mix.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Column(Modifier.fillMaxWidth().clip(corner()).box(edged = false).padding(16.dp, 12.dp)) { OnBox {
            Text((if (chosen.any { known(it) == null }) "The app doesn't know every colour here, so the picture shows those as grey. " else "") + "It changes nozzle on almost every layer, so it takes about twice as long and uses much more filament. Thin layers blend best, and gentle slopes show stripes.", style = MaterialTheme.typography.bodyMedium)
        } }
        Primary("Use this mix", Modifier.fillMaxWidth(), enabled = mix != null) { mix?.let(use) }
    }
}

@Composable
private fun Under(words: String) = Text(words, color = LocalQuiets.current.text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
