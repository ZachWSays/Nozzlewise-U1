package app.printdeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixNormal
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.printdeck.Drawn
import app.printdeck.Eye
import app.printdeck.Marks
import app.printdeck.Mesh
import app.printdeck.Paints
import app.printdeck.Scene
import app.printdeck.Shaders
import app.printdeck.Tint
import app.printdeck.Spot
import app.printdeck.Surface as Skin
import app.printdeck.Turned
import app.printdeck.sight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class Tool(val label: String) { Brush("Brush"), Fill("Bucket fill"), Erase("Erase") }

/**
 * Painting on one model: supports, or colors with a [palette]. The view tells it where fingers go and it works out the rest away from the screen's own thread: a big model
 * takes a moment for each stroke, and the picture must keep moving. [done] gets the marks after every stroke.
 * With a palette and no [start], it goes on from the model's own colors.
 */
class Painter(val mesh: Mesh, val turned: Turned, val percent: Double, private val spot: Spot, start: Marks?, val palette: Paints? = null, private val done: (Marks) -> Unit) {
    private val scope = MainScope()
    var tool by mutableStateOf(Tool.Brush); var mark by mutableIntStateOf(palette?.let { p -> (p.inks.firstOrNull { it.offered && it.number != p.base } ?: p.inks[0]).number } ?: Marks.WANTED)
    /** The colors that [look] is drawn in. */
    val dyes = palette?.inks?.map { Shaders.lit(it.colour) } ?: COLOURS
    /** Across, in millimetres on the bed. */
    var wide by mutableFloatStateOf(8f)
    /** A bucket stops at edges sharper than this. */
    var edge by mutableFloatStateOf(30f)
    /** What is painted, to draw. */
    var look by mutableStateOf<Drawn?>(null); private set
    var ready by mutableStateOf(false); private set
    var trouble by mutableStateOf<String?>(null); private set
    /** Where the brush is on the picture, and how big it looks there. */
    var ring by mutableStateOf<Triple<Float, Float, Float>?>(null); private set
    var now by mutableStateOf(start); private set
    private val before = mutableStateListOf<Marks?>()
    val undoable get() = before.isNotEmpty()

    private var skin: Skin? = null; private var hand: Skin.Hand? = null
    private val work = Channel<() -> Unit>(Channel.UNLIMITED)
    private class At(val x: Double, val y: Double)
    private var last: At? = null

    init {
        scope.launch {
            try {
                val from = if (palette == null || start != null) start else withContext(Dispatchers.Default) { palette.before() }; now = from; settled = from
                withContext(Dispatchers.Default) { look = from?.let(::drawn); Skin(mesh).let { it to it.Hand(from) } }.let { (s, h) -> skin = s; hand = h; ready = true }
                withContext(Dispatchers.Default) { for (f in work) { f(); while (true) (work.tryReceive().getOrNull() ?: break)(); val d = drawn(hand!!.marks()); withContext(Dispatchers.Main) { look = d } } }
            } catch (e: OutOfMemoryError) { ready = false; skin = null; hand = null; trouble = "This model is too detailed to paint on here." }
        }
    }

    private fun drawn(m: Marks) = if (palette == null) m.drawn(mesh) else m.drawn(mesh, palette::tone)
    private fun line(eye: Eye, x: Double, y: Double, w: Int, h: Int) = eye.ray(x, y, w, h).let { (o, d) -> turned.sight(percent, spot, o, d) }
    /** Whether the model is under this place on the picture. */
    fun over(eye: Eye, x: Double, y: Double, w: Int, h: Int): Boolean { val (o, d) = line(eye, x, y, w, h); return skin?.hit(o, d) != null }
    private val mm get() = percent / 100

    /** Shows how much the brush would cover here. */
    fun hover(eye: Eye, x: Double, y: Double, w: Int, h: Int) {
        if (tool == Tool.Fill) { ring = null; return }
        val (o, d) = line(eye, x, y, w, h); val t = skin?.hit(o, d)?.second
        // The line's own length is one for each step away from the eye, whatever the model's size.
        ring = if (t == null) null else Triple(x.toFloat(), y.toFloat(), (wide / 2 * eye.pixels(t, h)).toFloat())
    }
    fun leave() { ring = null }

    fun touch(eye: Eye, x: Double, y: Double, w: Int, h: Int) { last = At(x, y); hover(eye, x, y, w, h); put(eye, listOf(At(x, y)), w, h) }
    fun drag(eye: Eye, x: Double, y: Double, w: Int, h: Int) {
        val a = last ?: return; hover(eye, x, y, w, h); val step = ((ring?.third ?: 16f) * 0.4).coerceAtLeast(3.0); val far = hypot(x - a.x, y - a.y); if (far < step && far < 6) return
        val n = ceil(far / step).toInt().coerceIn(1, 200); last = At(x, y); put(eye, List(n) { At(a.x + (x - a.x) * (it + 1) / n, a.y + (y - a.y) * (it + 1) / n) }, w, h)
    }
    private fun put(eye: Eye, all: List<At>, w: Int, h: Int) {
        val s = skin ?: return; val m = if (tool == Tool.Erase) 0 else mark; val fill = tool == Tool.Fill; val r = wide / 2.0 / mm; val fine = (wide / 12.0).coerceIn(0.1, 0.5) / mm; val sharp = edge.toDouble()
        work.trySend { val to = hand!!; for (p in all) { val (o, d) = line(eye, p.x, p.y, w, h); val (n, t) = s.hit(o, d) ?: continue; if (fill) to.fill(n, sharp, m) else to.dab(n, DoubleArray(3) { o[it] + d[it] * t }, d, r, fine, m) } }
    }
    /** The finger is off. What it did stays, unless it turned out to be the first of two that move the view. */
    fun lift(keep: Boolean) {
        last = null; ring = null; if (skin == null) return
        if (keep) work.trySend { val m = hand!!.marks(); m.none; m.kept; scope.launch(Dispatchers.Main) { settle(m) } } else back(settled)
    }
    /** What the strokes so far came to, which [now] shows a moment later. */
    private var settled = start
    private fun settle(m: Marks) { before += now; while (before.size > keeps) before.removeAt(0); now = m; settled = m; done(m) }
    private val keeps = (30_000_000 / mesh.triangles.coerceAtLeast(1)).coerceIn(3, 50)
    private fun back(m: Marks?) { val s = skin ?: return; work.trySend { hand = s.Hand(m) } }

    /** Nothing more will be painted. The last strokes are still finished. */
    fun close() { work.close() }

    fun undo() { if (before.isEmpty()) return; val m = before.removeAt(before.lastIndex); now = m; settled = m; back(m); done(m ?: Marks.blank(mesh.triangles)) }
    fun clear() { if (now?.none != false) return; val m = Marks.blank(mesh.triangles); back(m); settle(m) }

    companion object { val COLOURS = listOf(0x2390F5, 0xE63A34) }
}

/** The ring that shows how big the brush is. */
@Composable
fun BrushRing(p: Painter, modifier: Modifier) = Canvas(modifier) { p.ring?.let { (x, y, r) -> val at = Offset(x, y); drawCircle(Color.Black, r + 1.dp.toPx(), at, style = Stroke(3.5.dp.toPx())); drawCircle(Color.White, r + 1.dp.toPx(), at, style = Stroke(1.8.dp.toPx())) } }

/** What there is to paint with. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaintPanel(p: Painter, modifier: Modifier, note: String, close: () -> Unit) = Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp, 12.dp), Arrangement.spacedBy(12.dp)) {
    p.trouble?.let { Text(it, color = onPage(MaterialTheme.colorScheme.error)); Primary("Done", Modifier.fillMaxWidth(), onClick = close); return@Column }
    val erase = p.tool == Tool.Erase
    if (p.palette != null) Inks(p.palette, if (erase) null else p.mark) { p.mark = it; if (erase) p.tool = Tool.Brush }
    else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        listOf(Marks.WANTED to "Support here", Marks.BLOCKED to "Block here").forEachIndexed { i, (m, words) ->
            SegmentedButton(!erase && p.mark == m, { p.mark = m; if (erase) p.tool = Tool.Brush }, SegmentedButtonDefaults.itemShape(i, 2), Modifier.fillMaxHeight(), icon = {}) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.size(14.dp).background(rgb(Painter.COLOURS[i]), CircleShape)); Text(words, Modifier.weight(1f, false), maxLines = 2, textAlign = TextAlign.Center) } }
        }
    }
    val tool: @Composable (Tool, Modifier) -> Unit = { t, m -> Pick(when (t) { Tool.Brush -> Icons.Outlined.Brush; Tool.Fill -> Icons.Outlined.FormatColorFill; Tool.Erase -> Icons.Outlined.AutoFixNormal }, t.label, p.tool == t, true, m) { p.tool = t } }
    val undo: @Composable (Modifier) -> Unit = { m -> Pick(Icons.AutoMirrored.Outlined.Undo, "Undo", null, p.undoable, m, p::undo) }
    // With large letters they need two rows.
    BoxWithConstraints {
        val row = Modifier.fillMaxWidth().height(IntrinsicSize.Min); val gap = Arrangement.spacedBy(8.dp)
        if (maxWidth > 300.dp * LocalDensity.current.fontScale) Row(row, gap) { Tool.entries.forEach { tool(it, Modifier.weight(1f)) }; undo(Modifier.weight(1f)) }
        else Column(verticalArrangement = gap) { Row(row, gap) { tool(Tool.Brush, Modifier.weight(1f)); tool(Tool.Fill, Modifier.weight(1f)) }; Row(row, gap) { tool(Tool.Erase, Modifier.weight(1f)); undo(Modifier.weight(1f)) } }
    }
    val fill = p.tool == Tool.Fill
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(if (fill) "Stop at edges over" else if (erase) "Eraser size" else "Brush size")
        if (fill) Slider(p.edge, { p.edge = it.roundToInt().toFloat() }, Modifier.weight(1f).semantics { contentDescription = "Sharpest edge the bucket goes over" }, valueRange = 1f..90f)
        else Slider(p.wide, { p.wide = it.roundToInt().toFloat() }, Modifier.weight(1f).semantics { contentDescription = "Brush size" }, valueRange = 1f..40f)
        Text(if (fill) "${p.edge.roundToInt()}°" else "${p.wide.roundToInt()} mm", Modifier.widthIn(min = 48.dp), textAlign = TextAlign.End)
    }
    Quiet(if (!p.ready) "Getting the model ready to paint on." else if (fill) "Tap a face to paint it up to its edges. Dragging turns the view, two fingers slide and zoom." else note, Modifier.heightIn(min = with(LocalDensity.current) { (MaterialTheme.typography.bodyMedium.lineHeight * 2).toDp() }))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Secondary("Clear all", Modifier.weight(1f), p.now?.none == false, onClick = p::clear); Primary("Done", Modifier.weight(1.3f), onClick = close) }
}

/** The filaments to paint with, each with the number of its nozzle. */
@Composable
private fun Inks(all: Paints, chosen: Int?, choose: (Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val ink = MaterialTheme.colorScheme; val shape = corner(0.6f)
    Text("Paint with", style = MaterialTheme.typography.titleSmall)
    all.inks.filter { it.offered }.sortedBy { it.nozzle ?: 99 }.chunked(4).forEach { row -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        row.forEach { k -> val on = k.number == chosen; val name = k.mix?.name ?: "Nozzle ${k.nozzle!! + 1}"
            Column(Modifier.weight(1f).fillMaxHeight().clip(shape).background(if (on) ink.secondaryContainer else ink.surfaceContainerHigh).border(1.5.dp, if (on) ink.primary else Color.Transparent, shape)
                .selectable(on, true, Role.RadioButton) { choose(k.number) }.semantics { contentDescription = name }.padding(4.dp, 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(32.dp).background(rgb(k.colour), CircleShape).border(1.dp, ink.outline, CircleShape), Alignment.Center) { if (k.nozzle != null) Text("${k.nozzle + 1}", color = if (Tint.luminance(k.colour) > 0.3) Color.Black else Color.White, style = MaterialTheme.typography.labelLarge) }
                Text(k.words.ifEmpty { name }, color = if (on) ink.onSecondaryContainer else ink.onSurface, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            } }
        repeat(if (all.inks.count { it.offered } > 4) 4 - row.size else 0) { Spacer(Modifier.weight(1f)) }
    } }
}

/** A button with a picture over its name. */
@Composable
fun Pick(icon: ImageVector, label: String, on: Boolean?, enabled: Boolean, modifier: Modifier, click: () -> Unit) {
    val ink = MaterialTheme.colorScheme; val shape = corner(0.6f)
    Column(modifier.fillMaxHeight().alpha(if (enabled) 1f else 0.5f).clip(shape).background(if (on == true) ink.secondaryContainer else ink.surfaceContainerHigh).border(1.5.dp, if (on == true) ink.primary else Color.Transparent, shape)
        .selectable(on == true, enabled, if (on == null) Role.Button else Role.RadioButton, onClick = click).padding(4.dp, 10.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        val c = if (on == true) ink.onSecondaryContainer else ink.onSurface
        Icon(icon, null, tint = c); Text(label, color = c, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

/** A cut through a counterbored hole, with what gets printed over it. */
@Composable
fun BorePicture(kind: String, modifier: Modifier) {
    val body = MaterialTheme.colorScheme.outline; val layer = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val w = size.width; val h = size.height; val t = h * 0.13f; val step = h * 0.48f
        for (left in listOf(true, false)) { fun x(a: Float, wide: Float) = if (left) a else w - a - wide
            drawRect(body, Offset(x(0f, w * 0.24f), 0f), Size(w * 0.24f, h)); drawRect(body, Offset(x(0f, w * 0.40f), 0f), Size(w * 0.40f, step)) }
        if (kind == "sacrificiallayer") drawRect(layer, Offset(w * 0.24f, step - t), Size(w * 0.52f, t))
        if (kind == "partiallybridge") { drawRect(layer, Offset(w * 0.24f, step - t), Size(w * 0.16f, t)); drawRect(layer, Offset(w * 0.60f, step - t), Size(w * 0.16f, t)) }
    }
}
