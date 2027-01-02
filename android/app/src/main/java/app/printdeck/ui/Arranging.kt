package app.printdeck.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.printdeck.Arrange
import app.printdeck.Section
import kotlin.math.abs
import kotlin.math.roundToInt

/** Inside a box that is half as wide as the page. */
val LocalNarrow = staticCompositionLocalOf { false }

/** Two things side by side, or one above the other in a narrow box. */
@Composable
fun Beside(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) =
    if (LocalNarrow.current) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { first(Modifier.fillMaxWidth()); second(Modifier.fillMaxWidth()) }
    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { first(Modifier.weight(1f)); second(Modifier.weight(1f)) }

/** The same, where the second keeps its own width. It is told whether it stands below. */
@Composable
fun Beside(gap: Arrangement.HorizontalOrVertical, first: @Composable (Modifier) -> Unit, second: @Composable (Boolean) -> Unit) =
    if (LocalNarrow.current) Column(Modifier.fillMaxWidth(), gap) { first(Modifier); second(true) }
    else Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically) { first(Modifier.weight(1f)); second(false) }

/** The boxes of a page in two columns. What shows nothing right now takes no room. Halves go left and right in turn, and each side stacks by itself, evened out at the bottom where little is missing. With large text everything takes the whole width. */
@Composable
fun Boxes(parts: List<Section>, show: @Composable (String) -> Unit) {
    val room = LocalConfiguration.current.screenWidthDp / 2f / LocalDensity.current.fontScale >= 150
    val halves = parts.map { it.half && room }
    Layout({ parts.forEachIndexed { i, p -> key(p.id) { CompositionLocalProvider(LocalNarrow provides halves[i]) { Box(propagateMinConstraints = true) { show(p.id) } } } } }) { all, c ->
        val gap = 14.dp.roundToPx(); val between = 10.dp.roundToPx(); val even = 56.dp.roundToPx(); val w = c.maxWidth; val part = (w - between) / 2
        val out = ArrayList<Triple<Placeable, Int, Int>>(); var y = 0; val run = ArrayList<Pair<Measurable, Int>>()
        fun flush() { if (run.isEmpty()) return; if (y > 0) y += gap
            val cols = listOf(0, 1).map { k -> run.filterIndexed { i, _ -> i % 2 == k } }; val high = cols.map { l -> l.sumOf { it.second } + gap * (l.size - 1).coerceAtLeast(0) }; val end = high.max()
            cols.forEachIndexed { k, l -> var top = y; l.forEachIndexed { i, (m, h) ->
                val p = m.measure(Constraints(part, part, h + if (i == l.lastIndex && end - high[k] <= even) end - high[k] else 0, Constraints.Infinity)); out += Triple(p, k * (part + between), top); top += p.height + gap } }
            y = out.takeLast(run.size).maxOf { it.third + it.first.height }; run.clear() }
        all.forEachIndexed { i, m ->
            if (halves[i]) m.maxIntrinsicHeight(part).let { if (it > 0) run += m to it }
            else { val p = m.measure(Constraints(w, w)); if (p.height > 0) { flush(); if (y > 0) y += gap; out += Triple(p, 0, y); y += p.height } }
        }
        flush()
        layout(w, y) { out.forEach { (p, x, top) -> p.place(x, top) } }
    }
}

/** Starts and ends moving things on a page. */
@Composable
fun ArrangeButton(on: Boolean, set: (Boolean) -> Unit) = IconButton({ set(!on) }) { if (on) Icon(Icons.Outlined.Check, "Done", tint = onPage(MaterialTheme.colorScheme.primary)) else Icon(Icons.Outlined.DashboardCustomize, "Edit layout") }

/**
 * The boxes of a page, each as a tile, to put in order and to size. A tile moves by its dots at once, or from anywhere after holding it.
 * The bar on its edge drags it to half or the whole width; a tap on the bar does the same. [save] gets the result after each change.
 */
@Composable
fun Arranging(parts: List<Section>, m: Modifier, save: (List<Section>) -> Unit, reset: (() -> Unit)?, done: () -> Unit) {
    BackHandler { done() }
    val scroll = rememberScrollState(); val density = LocalDensity.current; val feel = LocalHapticFeedback.current
    var tall by remember { mutableFloatStateOf(0f) }; var wide by remember { mutableFloatStateOf(0f) }; var start by remember { mutableFloatStateOf(0f) }
    val gap = 10.dp; val high = maxOf(64.dp, with(density) { 50.sp.toDp() } + 12.dp); val step = with(density) { (high + gap).toPx() }; val space = with(density) { gap.toPx() }
    val dots = with(density) { 48.dp.toPx() }; val edge = with(density) { 32.dp.toPx() }; val slop = with(density) { 8.dp.toPx() }
    var list by remember { mutableStateOf(parts) }
    var held by remember { mutableStateOf<String?>(null) }; var at by remember { mutableStateOf(Offset.Zero) } // the tile being moved, and its corner
    var sizing by remember { mutableStateOf<String?>(null) }; var reach by remember { mutableFloatStateOf(0f) } // the tile being sized, and its width
    // Boxes come and go with the printer's state, but not while a finger is on one.
    LaunchedEffect(parts) { if (held == null && sizing == null) list = parts }
    val keep by rememberUpdatedState(save)
    val cells = Arrange.pack(list.map { it.half }); val rows = (cells.lastOrNull()?.row ?: -1) + 1
    fun half() = (wide - space) / 2
    fun left(col: Int) = col * (half() + space)
    fun tick() = feel.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    /** Tries the held tile in every place and takes the one nearest to the finger. */
    fun settle() { val from = list.indexOfFirst { it.id == held }; if (from < 0) return
        fun far(to: Int): Float { val l = Arrange.move(list, from, to); val c = Arrange.pack(l.map { it.half })[to]; return abs(c.row * step - at.y) + abs(left(c.col) - at.x) * 0.6f }
        val to = list.indices.minBy(::far); if (to != from && far(to) < far(from) - slop) { list = Arrange.move(list, from, to); tick() } }
    fun size(id: String, half: Boolean) { val i = list.indexOfFirst { it.id == id }; if (i >= 0 && list[i].fits && list[i].half != half) { list = list.toMutableList().also { it[i] = it[i].copy(half = half) }; tick() } }
    fun hide(id: String) { list = list.map { if (it.id == id) it.copy(off = !it.off) else it }; tick(); keep(list) }
    // Near the edge of the screen the page moves along.
    val pull by remember(step) { derivedStateOf { if (held == null) 0 else (start + at.y - scroll.value).let { y -> if (y < step * 0.3f && scroll.canScrollBackward) -1 else if (y + step > tall - step * 0.2f && scroll.canScrollForward) 1 else 0 } } }
    LaunchedEffect(pull) { while (pull != 0) { withFrameNanos { }; val gone = scroll.scrollBy(pull * step / 9); if (gone == 0f) break; at = at.copy(y = at.y + gone); settle() } }
    Column(m.fillMaxSize().onSizeChanged { tall = it.height.toFloat() }.verticalScroll(scroll).padding(16.dp, 4.dp, 16.dp, 28.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().onSizeChanged { start = it.height + with(density) { 16.dp.toPx() } }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Quiet(if (list.any { it.fits }) "Drag the dots to move a box, and the bar on its edge to make it half or full width." else "Drag into the order you like." + if (list.any { it.hides }) " The eye leaves a box out." else "", Modifier.weight(1f)); if (reset != null) TextButton(reset) { Text("Reset") }
        }
        Box(Modifier.fillMaxWidth().height((high + gap) * rows).onSizeChanged { wide = it.width.toFloat() }.pointerInput(step) {
            awaitEachGesture {
                val down = awaitFirstDown(); val p = down.position; val now = Arrange.pack(list.map { it.half })
                val i = now.indices.firstOrNull { k -> now[k].let { c -> c.row == (p.y / step).toInt() && p.x >= left(c.col) && p.x <= left(c.col) + if (c.half) half() else wide } } ?: return@awaitEachGesture
                val c = now[i]; val s = list[i]; val x = p.x - left(c.col); val w = if (c.half) half() else wide
                val out = if (c.col == 1) x else w - x // from the edge that faces the middle of the page
                if (s.fits && out < edge) {
                    down.consume(); reach = w; sizing = s.id; var far = 0f
                    val ended = drag(down.id) { e -> val by = (e.position.x - p.x) * if (c.col == 1) -1 else 1; far = maxOf(far, abs(by)); reach = (w + by).coerceIn(half(), wide); if (far > slop) size(s.id, reach < (half() + wide) / 2); e.consume() }
                    if (ended && far <= slop) size(s.id, !c.half)
                    sizing = null; keep(list); return@awaitEachGesture
                }
                if (s.hides && out < dots) { down.consume(); var far = 0f; if (drag(down.id) { e -> far = maxOf(far, (e.position - p).getDistance()); e.consume() } && far <= slop) hide(s.id); return@awaitEachGesture }
                val grip = if (c.col == 1 && s.fits) x - edge else x
                if (grip < dots) down.consume() else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val corner = Offset(left(c.col), c.row * step); val grab = p - corner; at = corner; held = s.id; feel.performHapticFeedback(HapticFeedbackType.LongPress)
                try { drag(down.id) { e -> at = (e.position - grab).let { Offset(it.x.coerceIn(0f, wide - w), it.y.coerceIn(-step / 4, step * ((Arrange.pack(list.map { l -> l.half }).last().row) + 0.25f))) }; settle(); e.consume() } }
                finally { held = null; keep(list) }
            }
        }) {
            if (wide > 0) list.forEachIndexed { i, s -> key(s.id) {
                val c = cells[i]; val up = held == s.id; val pulled = sizing == s.id; val calm = spring<Float>(stiffness = 500f)
                val y by animateFloatAsState(if (up) at.y else c.row * step, if (up) snap() else calm, label = "y")
                val x by animateFloatAsState(if (up) at.x else if (pulled && c.col == 1) wide - reach else left(c.col), if (up || pulled) snap() else calm, label = "x")
                val w by animateFloatAsState(if (pulled) reach else if (c.half) half() else wide, if (pulled) snap() else calm, label = "width")
                val now = parts.find { it.id == s.id } ?: s
                Box(Modifier.zIndex(if (up || pulled) 1f else 0f).offset { IntOffset(x.roundToInt(), y.roundToInt()) }.width(with(density) { w.toDp() }).height(high)) {
                    Tile(now, up || pulled, c.col == 1, Modifier.testTag("part ${s.id}").semantics(mergeDescendants = true) { customActions = listOfNotNull(
                        CustomAccessibilityAction("Move up") { list = Arrange.move(list, i, i - 1); keep(list); true }.takeIf { i > 0 }, CustomAccessibilityAction("Move down") { list = Arrange.move(list, i, i + 1); keep(list); true }.takeIf { i < list.lastIndex },
                        CustomAccessibilityAction(if (s.half) "Make full width" else "Make half width") { size(s.id, !s.half); keep(list); true }.takeIf { s.fits }, CustomAccessibilityAction(if (s.off) "Show it" else "Leave it out") { hide(s.id); true }.takeIf { s.hides }) })
                }
            } }
        }
    }
}

@Composable
private fun Tile(s: Section, up: Boolean, right: Boolean, m: Modifier) = OnBox {
    val c = MaterialTheme.colorScheme; val ink = if (up) c.onSecondaryContainer else c.onSurface; val faint = if (up) ink else c.onSurfaceVariant
    val bar: @Composable RowScope.() -> Unit = { if (s.fits) Box(Modifier.width(32.dp), Alignment.Center) { Box(Modifier.size(5.dp, 28.dp).background(if (up) ink else c.primary, CircleShape)) } }
    Row(m.fillMaxSize().clip(corner(0.8f)).box(0.8f, if (up) c.secondaryContainer else c.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        if (right) bar()
        Box(Modifier.width(44.dp), Alignment.Center) { Icon(Icons.Outlined.DragIndicator, null, Modifier.size(24.dp), tint = faint) }
        Column(Modifier.weight(1f).padding(end = if (right || !s.fits) 12.dp else 0.dp)) {
            Text(s.name, color = if (s.off) faint else ink, style = MaterialTheme.typography.titleSmall, maxLines = if (s.now == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            s.now?.let { Text(it, color = faint, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (s.hides) Box(Modifier.width(48.dp), Alignment.Center) { Icon(if (s.off) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (s.off) "Left out" else "Shown", tint = if (s.off) faint else c.primary) }
        if (!right) bar()
    }
}
