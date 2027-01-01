package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.printdeck.AirFilter
import app.printdeck.Light
import app.printdeck.Link
import app.printdeck.Power
import app.printdeck.PowerOff
import app.printdeck.PrinterState
import app.printdeck.TopCover
import app.printdeck.pretty
import app.printdeck.repo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** A 0 to 100% slider that shows your choice until the printer confirms it, rather than jumping back. */
@Composable
fun PercentSlider(name: String, value: Double, enabled: Boolean = true, send: (Int) -> Unit) {
    var mine by remember { mutableStateOf<Float?>(null) }
    var sent by remember { mutableStateOf(0) }
    val real = (value * 100).toFloat()
    LaunchedEffect(sent) { if (sent > 0) { delay(6000); mine = null } }
    LaunchedEffect(real) { mine?.let { if (sent > 0 && abs(it - real) < 3) mine = null } }
    val shown = mine ?: real
    Column {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(name, Modifier.weight(1f)); Text(if (shown < 0.5f) "Off" else "${shown.roundToInt()}%", style = MaterialTheme.typography.titleMedium)
        }
        Slider(shown, { mine = (it / 5).roundToInt() * 5f }, Modifier.semantics { contentDescription = name }, enabled, 0f..100f,
            onValueChangeFinished = { mine?.let { sent++; send(it.roundToInt()) } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverPanel(s: PrinterState, c: TopCover, chamber: Double?) = Panel {
    val repo = LocalContext.current.repo
    FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { PanelTitle("Top cover"); chamber?.let { Quiet("Chamber ${it.roundToInt()}°") } }
    PercentSlider("Exhaust fan", c.exhaust, enabled = !c.holdsHeat) { v -> repo.command(s.printer.id) { coverFan("exhaust", v, c) } }
    PercentSlider("Circulation fan", c.circulation) { v -> repo.command(s.printer.id) { coverFan("inner", v, c) } }
    when {
        c.holdsHeat -> Quiet("This print keeps the chamber warm, so the printer holds the exhaust off.")
        c.mode == 1 -> Quiet("This print cools the chamber, so the printer may change the exhaust speed itself.")
    }
}

@Composable
fun FilterPanel(s: PrinterState, f: AirFilter) = Panel {
    val repo = LocalContext.current.repo
    var mine by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(mine) { if (mine != null) { delay(8000); mine = null } }
    LaunchedEffect(f.running) { if (mine == f.running) mine = null }
    val name = f.name
    Beside(Arrangement.spacedBy(8.dp), { m -> Box(m) { PanelTitle(name) } }) {
        Switch(mine ?: f.running, { on -> mine = on; repo.command(s.printer.id) { filter(f, on) } }, Modifier.semantics { contentDescription = name }, enabled = f.connected && !f.busy)
    }
    when {
        !f.connected -> Quiet("The printer can't reach DragonBreath. Check that it's powered and on Wi-Fi.")
        f.fault != null -> {
            Quiet("DragonBreath has a fault: ${f.fault.replace('_', ' ')}. Its heater stays off until the cause is fixed and the fault is cleared.")
            Secondary("Clear fault") { repo.command(s.printer.id, "Fault cleared") { gcode("DRAGONBREATH_RESET") } }
        }
        f.reason == "heater" -> Quiet("The blower is running for the heater, so the air is already being filtered.")
        f.reason == "thermal_purge" -> Quiet("The blower is cooling the heater down. You can turn the filter on once it stops.")
        f.reason == "auto_filter" -> Quiet("DragonBreath is filtering by itself because the bed is hot.")
    }
}

/** Switching on is one tap. Switching off happens only from here, and only when it's safe or the person insists. */
@Composable
fun PowerPanel(s: PrinterState) {
    val plug = s.printer.plug ?: return
    val repo = LocalContext.current.repo
    val id = s.printer.id
    var ask by remember { mutableStateOf(false) }
    val step = s.powerStep
    val known = s.link == Link.Online && PowerOff.known(s.snap)
    val wait = if (known) PowerOff.blocker(s.snap!!) else null
    Panel {
        PanelTitle("Power")
        when {
            step != null -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("$step. Keep the plug on until this finishes.") }
            s.switchedOff -> { Quiet("${plug.name} is off."); Primary("Turn on", Modifier.fillMaxWidth()) { repo.powerOn(id) } }
            s.booting && s.link == Link.Offline -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("The power is on. The printer appears here once it has started, which takes a minute or two.") }
            else -> {
                s.powerNote?.let { Text(it, color = LocalStateColors.current.warn) }
                if (wait != null) Quiet(wait)
                else if (!known) Quiet(if (s.power == Power.On) "The plug is on, but the printer can't confirm it's safe to switch off." else "The printer can't confirm it's safe to switch off.")
                Secondary("Switch off", Modifier.fillMaxWidth(), enabled = wait == null, danger = true) { ask = true }
                if (!known && s.link == Link.Offline && s.power != Power.On) Secondary("Turn on", Modifier.fillMaxWidth()) { repo.powerOn(id) }
            }
        }
    }
    if (ask) AskSwitchOff(s) { ask = false }
}

/** A light's switch and color, with sliders for hue, saturation and brightness to fold out. One that is only white has its brightness in the open. */
@Composable
fun LightPanel(s: PrinterState, l: Light, only: Boolean) {
    val repo = LocalContext.current.repo
    val white = l.id in s.whiteOnly; val apart = l.id in s.withWhite
    val now = s.glow(l)
    var mine by remember { mutableStateOf<List<Double>?>(null) }
    var last by rememberSaveable { mutableStateOf(repo.lit(s, l)) } // to return to when switched on
    LaunchedEffect(mine) { if (mine != null) { delay(5000); mine = null } }
    LaunchedEffect(l.color) { if (now.max() > 0.01) last = now }
    val c = mine ?: now; val on = c.max() > 0.01
    fun send(v: List<Double>) { mine = v; if (v.max() > 0.01) last = v; repo.command(s.printer.id) { light(l, v) } }

    var open by rememberSaveable { mutableStateOf(false) }
    Opened(open && !white) { open = false }
    // The sliders stay where they were put as long as the light shows what they come to, since a coarse light can't show every color.
    val shown = if (on) c else last
    var hsb by rememberSaveable { mutableStateOf(listOf(0f, 0f, 1f)) }; var moving by remember { mutableStateOf(false) }
    fun made(x: List<Float>) = Light.nearest(x[0], x[1], x[2], l.coarse) + shown[3]
    LaunchedEffect(shown) { if (!moving && !white && made(hsb).zip(shown).any { (a, b) -> abs(a - b) > 0.02 }) hsb = Light.hsb(shown, hsb[0]) }

    Panel {
        val head = @Composable { m: Modifier -> Box(m) { PanelTitle(if (only) "Light" else pretty(l.name)) } }; val switch = @Composable {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (on && !white) Box(Modifier.size(24.dp).background((if (moving) made(hsb) else c).let { v -> v.take(3).map { (it + v[3]).coerceAtMost(1.0).toFloat() } }.let { (r, g, b) -> Color(r, g, b) }, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                Switch(on, { send(if (it) last else listOf(0.0, 0.0, 0.0, 0.0)) }, Modifier.semantics { contentDescription = "Light on or off" })
                if (!white) IconButton({ open = !open }) { Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Hide the light's color" else "Show the light's color") }
            }
        }
        if (!LocalNarrow.current || only && white) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { head(Modifier.weight(1f)); switch() } else { head(Modifier); switch() }
        if (white) { if (on) PercentSlider("Brightness", c[3]) { send(listOf(0.0, 0.0, 0.0, it / 100.0)) } }
        else if (open) {
            fun move(i: Int, v: Float) { moving = true; hsb = hsb.mapIndexed { k, x -> if (k == i) v else x } }; fun done() { send(made(hsb)); moving = false }
            val full = Color.hsv(hsb[0], 1f, 1f)
            ColourSlider("H", "Hue", hsb[0], 359f, "${hsb[0].roundToInt()}°", (0..6).map { Color.hsv(it * 60f % 360, 1f, 1f) }, full, { move(0, it) }, ::done)
            ColourSlider("S", "Saturation", hsb[1], 1f, "${(hsb[1] * 100).roundToInt()}%", listOf(Color.White, full), Color.hsv(hsb[0], hsb[1], 1f), { move(1, it) }, ::done)
            // Down to a little light only: off is the switch's work.
            ColourSlider("B", "Brightness", hsb[2], 1f, "${(hsb[2] * 100).roundToInt()}%", listOf(Color.Black, Color.White), Color.hsv(0f, 0f, hsb[2]), { move(2, if (l.coarse) (it * 3).roundToInt().coerceAtLeast(1) / 3f else it.coerceAtLeast(0.05f)) }, ::done)
            if (apart) PercentSlider("White", shown[3]) { send(shown.take(3) + it / 100.0) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColourSlider(letter: String, name: String, value: Float, most: Float, words: String, track: List<Color>, thumb: Color, move: (Float) -> Unit, done: () -> Unit) {
    val c = MaterialTheme.colorScheme; val narrow = LocalNarrow.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (narrow) 6.dp else 12.dp), Alignment.CenterVertically) {
        Text(letter, Modifier.widthIn(min = 14.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
        Slider(value.coerceIn(0f, most), move, Modifier.weight(1f).semantics { contentDescription = name; stateDescription = words }, onValueChangeFinished = done, valueRange = 0f..most,
            thumb = { Box(Modifier.size(28.dp).shadow(3.dp, CircleShape).background(thumb, CircleShape).border(2.dp, Color.White, CircleShape)) },
            track = { Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.horizontalGradient(track), CircleShape).border(1.dp, c.outlineVariant, CircleShape)) })
        if (!narrow) Text(words, Modifier.clip(corner(0.35f)).background(c.surfaceContainerHighest).widthIn(min = 60.dp).padding(6.dp, 8.dp).clearAndSetSemantics {}, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}
