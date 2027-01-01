package app.printdeck.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.printdeck.Look
import app.printdeck.Palette
import app.printdeck.Tint
import app.printdeck.repo
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
fun AppearanceLink(open: () -> Unit) = Panel(Modifier.clip(corner()).clickable(onClick = open)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) { PanelTitle("Appearance"); Quiet("Colors, font, box corners and logo") }
        val c = MaterialTheme.colorScheme
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(c.background, c.onSurface, c.primary).forEach { Box(Modifier.size(22.dp).background(it, CircleShape).border(1.dp, c.outline, CircleShape)) } }
    }
}

private class Role(val name: String, val note: String, val get: (Look) -> Int?, val set: (Look, Int?) -> Look, val now: (Palette) -> Int)
private val ROLES = listOf(
    Role("Text", "Titles and readings", { it.text }, { l, c -> l.copy(text = c) }, { it.onBox }),
    Role("Background", "Behind everything", { it.background }, { l, c -> l.copy(background = c) }, { it.background }),
    Role("Info boxes", "Panels, menus and the bottom bar", { it.box }, { l, c -> l.copy(box = c) }, { it.box }),
    Role("Accent", "Buttons, sliders and the logo", { it.accent }, { l, c -> l.copy(accent = c) }, { it.accent }),
)

/** Every change applies to the whole app at once; the preview stays put while the choices scroll under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(snack: SnackbarHostState, back: () -> Unit) {
    val repo = LocalContext.current.repo
    val look by repo.look.collectAsState()
    val dark = isSystemInDarkTheme()
    val palette = remember(look, dark) { Palette.of(look, dark) }
    var open by rememberSaveable { mutableStateOf("") }
    var themes by rememberSaveable { mutableStateOf(false) }
    var before by rememberSaveable { mutableStateOf<String?>(null) }
    before?.let { was -> return PictureEditor(remember(was) { Look.from(JSONObject(was)) }) { before = null } }
    var reset by remember { mutableStateOf(false) }
    Opened(open.isNotEmpty()) { open = "" }
    Scaffold(
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) },
        topBar = { TopAppBar({ Text("Appearance") }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }, colors = barColors()) },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            Preview(Modifier.padding(16.dp, 0.dp, 16.dp, 14.dp))
            HorizontalDivider(color = LocalQuiets.current.text.copy(alpha = 0.35f))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp, 14.dp, 16.dp, 28.dp), Arrangement.spacedBy(14.dp)) {
                FoldPanel("Theme", Look.THEMES.find { look.sameColors(it.second) }?.first ?: "Your own", themes, { themes = it }) {
                    Look.THEMES.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { (n, t) -> ThemeTile(n, t, dark, look.sameColors(t), row.any { it.second.limit != null }, Modifier.weight(1f)) { open = ""; repo.setLook(look.wear(t)) } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } }
                    }
                    if (look.plain) Quiet("Original follows your phone's light and dark setting.")
                }
                PicturePanel(look, snack) { before = it.toJson().toString() }
                Panel {
                    PanelTitle("Your own colors")
                    ROLES.forEach { r ->
                        val picked = r.get(look)
                        val shown = picked ?: r.now(palette)
                        Column {
                            Row(Modifier.fillMaxWidth().clip(corner(0.5f)).clickable(onClickLabel = "Change ${r.name.lowercase()} color") { open = if (open == r.name) "" else r.name }.heightIn(min = 52.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                                Box(Modifier.size(38.dp).background(rgb(shown), corner(0.5f)).border(1.dp, MaterialTheme.colorScheme.outline, corner(0.5f)))
                                Column(Modifier.weight(1f)) { Text(r.name, style = MaterialTheme.typography.bodyLarge); Quiet(r.note) }
                                Text(if (picked == null) "Automatic" else Tint.hex(picked), style = MaterialTheme.typography.labelMedium)
                            }
                            AnimatedVisibility(open == r.name) { ColorPicker(shown, picked != null, { repo.setLook(r.set(look, null)) }) { c, keep -> repo.setLook(r.set(repo.look.value, c), keep) } }
                        }
                    }
                    if (palette.shifted.isNotEmpty()) Quiet("Your ${palette.shifted.joinToString(" and ")} color is hard to see on these backgrounds, so the app adjusts it just enough to read.")
                }
                Panel {
                    PanelTitle("Font")
                    FONTS.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { f -> FontTile(f, look.font == f.id, Modifier.weight(1f)) { repo.setLook(look.copy(font = f.id)) } } } }
                }
                Panel {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { PanelTitle("Box corners"); PanelTitle(if (look.corner == 0) "Square" else "${look.corner}") }
                    Slider(look.corner.toFloat(), { repo.setLook(look.copy(corner = it.roundToInt()), false) }, Modifier.semantics { contentDescription = "Box corners" }, valueRange = 0f..Look.MAX_CORNER.toFloat(), onValueChangeFinished = { repo.setLook(repo.look.value) })
                }
                if (look.picture?.on != true) Panel { Toggle("Logo in the background", null, look.logo) { repo.setLook(look.copy(logo = it)) } }
                if (look != Look()) Secondary("Back to the original look", Modifier.fillMaxWidth()) { reset = true }
            }
        }
    }
    if (reset) Confirm("Go back to the original look?", if (look.picture == null) "This clears your colors, font and corner choices." else "This clears your colors, font and corner choices and removes your background picture.", "Reset", close = { reset = false }) { open = ""; repo.setLook(Look()) }
}

/** A stand-in printer, so every choice has something real to land on even with nothing printing. */
@Composable
private fun Preview(m: Modifier) = Panel(m.semantics { contentDescription = "Preview" }) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Preview printer", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Printing", color = LocalStateColors.current.good, style = MaterialTheme.typography.titleSmall)
            Quiet("Nozzle 215°   Bed 60°")
        }
        GrowingPrint(null, 0.62f, Modifier.size(58.dp))
        Text("62%", style = MaterialTheme.typography.headlineMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Primary("Pause", Modifier.weight(1f)) {}; Secondary("Cancel", Modifier.weight(1f)) {} }
}

@Composable
private fun ThemeTile(name: String, t: Look, dark: Boolean, on: Boolean, tall: Boolean, m: Modifier, pick: () -> Unit) {
    val p = remember(t, dark) { Palette.of(t, dark) }; val cat = if (t.bean) androidx.compose.ui.res.painterResource(app.printdeck.R.drawable.bean) else null
    Column(m.clip(corner(0.5f)).clickable(onClick = pick).semantics { selected = on }.padding(bottom = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().height(if (tall) 96.dp else 62.dp).clip(corner(0.5f)).background(rgb(p.background)).then(if (t.limit == null) Modifier else Modifier.drawBehind { if (t.vice) vice(null) else if (t.seventies) seventies(null) else if (t.island) island(null) else if (t.bean) bean(null, cat!!) else if (t.arcade) arcade(false) else if (t.quest) quest(null) else glass(null) }).border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, corner(0.5f)).padding(11.dp)) {
            Row((if (t.limit != null) Modifier.fillMaxWidth().height(36.dp).border(if (t.seventies || t.island) 2.dp else 1.dp, if (t.vice) neon else if (t.seventies) stripes else if (t.island) androidx.compose.ui.graphics.SolidColor(rgb(app.printdeck.Island.RIM)) else if (t.bean) androidx.compose.ui.graphics.SolidColor(rgb(app.printdeck.Bean.RIM)) else if (t.arcade) androidx.compose.ui.graphics.SolidColor(rgb(app.printdeck.Arcade.RIM)) else if (t.quest) androidx.compose.ui.graphics.SolidColor(rgb(app.printdeck.Quest.RIM)) else rim, corner(0.3f)) else Modifier.fillMaxSize()).then(if (t.glass) Modifier.clip(corner(0.3f)).drawBehind { pane(rgb(p.box)) } else Modifier.background(rgb(p.box), corner(0.3f))).padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { Bar(28, p.onBox); Bar(18, p.quiet) }
                Box(Modifier.size(16.dp).background(rgb(p.accent), CircleShape))
            }
        }
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun Bar(w: Int, c: Int) = Box(Modifier.width(w.dp).height(4.dp).background(rgb(c), CircleShape))

@Composable
private fun FontTile(f: AppFont, on: Boolean, m: Modifier, pick: () -> Unit) = Box(
    m.heightIn(min = 56.dp).clip(buttonCorner()).background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
        .border(if (on) 2.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, buttonCorner()).clickable(onClick = pick).semantics { selected = on }.padding(10.dp), Alignment.Center,
) { Text(f.name, fontFamily = f.title, fontWeight = if (f.title !== f.family) FontWeight.SemiBold else null, fontSize = MaterialTheme.typography.titleSmall.fontSize, textAlign = TextAlign.Center, color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface) }

/** A square for shade, a strip for hue and a box for an exact code. */
@Composable
fun ColorPicker(color: Int, picked: Boolean, auto: () -> Unit, set: (Int, Boolean) -> Unit) {
    var h by remember { mutableFloatStateOf(0f) }
    var s by remember { mutableFloatStateOf(0f) }
    var v by remember { mutableFloatStateOf(0f) }
    var hex by remember { mutableStateOf(Tint.hex(color)) }
    fun mine() = Color.hsv(h, s, v).toArgb() and 0xFFFFFF
    LaunchedEffect(color) { // changed somewhere else: a theme, the code box or Automatic
        if (color != mine()) {
            val a = FloatArray(3); android.graphics.Color.colorToHSV(0xFF000000.toInt() or color, a)
            if (a[1] > 0.01f && a[2] > 0.01f) h = a[0].coerceIn(0f, 359f) // greys have no hue of their own, so keep the last one
            s = a[1]; v = a[2]
        }
        if (Tint.parse(hex) != color) hex = Tint.hex(color)
    }
    val send by rememberUpdatedState(set)
    Column(Modifier.padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = "Shade" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                fun at(p: Offset) { s = (p.x / size.width).coerceIn(0f, 1f); v = 1f - (p.y / size.height).coerceIn(0f, 1f); send(mine(), false) }
                at(down.position)
                while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; if (!c.pressed) break; c.consume(); at(c.position) }
                send(mine(), true)
            }
        }.clip(corner(0.5f))) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(h, 1f, 1f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val r = 11.dp.toPx(); val at = Offset((s * size.width).coerceIn(r, size.width - r), ((1 - v) * size.height).coerceIn(r, size.height - r))
            drawCircle(Color.hsv(h, s, v), r, at); drawCircle(Color.Black, r + 1.dp.toPx(), at, style = Stroke(1.dp.toPx())); drawCircle(Color.White, r, at, style = Stroke(3.dp.toPx()))
        }
        Column {
            Box(Modifier.fillMaxWidth().height(14.dp).background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }), RoundedCornerShape(7.dp)))
            Slider(h, { h = it; set(mine(), false) }, Modifier.semantics { contentDescription = "Hue" }, valueRange = 0f..359f, onValueChangeFinished = { set(mine(), true) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(hex, { x -> hex = x.take(7); Tint.parse(x)?.takeIf { x.removePrefix("#").length == 6 }?.let { set(it, true) } }, Modifier.weight(1f), label = { Text("Color code") }, singleLine = true, isError = Tint.parse(hex) == null,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, false, KeyboardType.Ascii))
            if (picked) TextButton(auto) { Text("Automatic") }
        }
    }
}
