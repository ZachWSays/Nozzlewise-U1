package app.printdeck.ui

import app.printdeck.WINDOWS
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.printdeck.Browser
import app.printdeck.BrowserKit
import app.printdeck.HOME
import app.printdeck.Printer
import app.printdeck.Desk
import app.printdeck.Repo
import app.printdeck.Sideways
import app.printdeck.fetcher
import app.printdeck.haul
import app.printdeck.repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.awt.Cursor
import java.awt.event.KeyEvent
import org.json.JSONObject
import java.awt.event.MouseEvent

/** Something that is fetched once, before a page can be used. */
class Getting(private val f: ((() -> Boolean), (Int) -> Unit) -> String?) {
    val percent = MutableStateFlow<Int?>(null); val trouble = MutableStateFlow<String?>(null); val done = MutableStateFlow(0); private val scope: CoroutineScope = MainScope()
    fun start() { if (percent.value != null) return; percent.value = 0; trouble.value = null; scope.launch(Dispatchers.IO) { val t = runCatching { f({ percent.value != null }) { p -> if (percent.value != null) percent.value = p } }.getOrElse { it.message ?: "Something went wrong." }; if (percent.value != null) trouble.value = t; percent.value = null; done.value++ } }
    fun stop() { percent.value = null }
}
val kit = Getting { on, tell -> BrowserKit.fetch(on, tell) }

@Composable
fun GetIt(title: String, text: String, button: String, what: Getting, stop: () -> Unit = what::stop) {
    val p by what.percent.collectAsState(); val t by what.trouble.collectAsState()
    Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(title, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineMedium); Quiet(text, Modifier.widthIn(max = 480.dp))
        t?.let { Text(it, Modifier.widthIn(max = 480.dp), color = MaterialTheme.colorScheme.error) }
        val n = p; if (n == null) Primary(button) { what.start() } else { if (n > 0) LinearProgressIndicator({ n / 100f }, Modifier.width(320.dp)) else LinearProgressIndicator(Modifier.width(320.dp)); Secondary("Stop", onClick = stop) }
    }
}

private fun clip() = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as String }.getOrDefault("")
/** Keys the browser doesn't act on by itself here. */
private val EDIT = mapOf(KeyEvent.VK_C to "c", KeyEvent.VK_V to "v", KeyEvent.VK_X to "x", KeyEvent.VK_A to "a", KeyEvent.VK_Z to "z", KeyEvent.VK_Y to "y")

/** A web page only gets a mouse from here. So a tap is a click, dragging turns the wheel and lets the page glide on, and dragging after holding still drags, for a slider or a handle in the page. */
internal suspend fun PointerInputScope.finger(order: (String, JSONObject.() -> Unit) -> Unit, scale: Float, wake: () -> Unit) = coroutineScope {
    var glide: Job? = null; var before = 0L; var where = Offset.Zero
    fun mouse(id: Int, at: Offset, n: Int = 0, button: Int = 0, mods: Int = 0) = order("mouse") { put("id", id); put("mods", mods); put("x", (at.x / scale).toInt()); put("y", (at.y / scale).toInt()); put("n", n); put("b", button) }
    awaitEachGesture {
        // Only fingers. PageView passes a mouse on as it is; taken for a finger as well, it pushed the page the wrong way at its scrollbar, and clicked twice.
        val down = awaitFirstDown(); if (down.type != PointerType.Touch) return@awaitEachGesture; val at = down.position; val caught = glide?.isActive == true; glide?.cancel(); wake(); down.consume()
        val steps = Steps(scale) { along, by -> order("wheel") { put("mods", if (along) MouseEvent.SHIFT_DOWN_MASK else 0); put("x", (at.x / scale).toInt()); put("y", (at.y / scale).toInt()); put("by", by); put("n", 1) } }
        val speed = VelocityTracker(); speed.addPosition(down.uptimeMillis, at); var along: Boolean? = null; var drags = false; var last = at; val holds = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
        while (true) {
            val ev = if (along == null && !drags) { val left = holds - System.currentTimeMillis(); if (left <= 0) null else withTimeoutOrNull(left) { awaitPointerEvent() } } else awaitPointerEvent()
            if (ev == null) { drags = true; mouse(MouseEvent.MOUSE_MOVED, at); mouse(MouseEvent.MOUSE_PRESSED, at, 1, 1, MouseEvent.BUTTON1_DOWN_MASK); continue }
            val c = ev.changes.firstOrNull { it.id == down.id } ?: break; val off = c.isConsumed; val go = c.position - last; last = c.position; if (c.pressed) speed.addPosition(c.uptimeMillis, c.position); ev.changes.forEach { it.consume() }
            if (!c.pressed) {
                if (drags) mouse(MouseEvent.MOUSE_RELEASED, last, 1, 1)
                else if (off) Unit
                else if (along != null) { val v = speed.calculateVelocity().let { if (along) it.x else it.y }; if (abs(v) > 50.dp.toPx()) { val a = along; glide = launch { var was = 0f; AnimationState(0f, v).animateDecay(splineBasedDecay(this@finger)) { steps.go(a, value - was); was = value } } } }
                // A finger that stops a gliding page only stops it.
                else if (!caught) { val n = if (c.uptimeMillis - before < 400 && (at - where).getDistance() < 24.dp.toPx()) 2 else 1; before = c.uptimeMillis; where = at
                    mouse(MouseEvent.MOUSE_MOVED, at); mouse(MouseEvent.MOUSE_PRESSED, at, n, 1, MouseEvent.BUTTON1_DOWN_MASK); mouse(MouseEvent.MOUSE_RELEASED, at, n, 1); mouse(MouseEvent.MOUSE_CLICKED, at, n, 1) }
                break
            }
            if (drags) { mouse(MouseEvent.MOUSE_DRAGGED, last, 1, 1, MouseEvent.BUTTON1_DOWN_MASK); continue }
            if (along == null) { val d = last - at; if (d.getDistance() > viewConfiguration.touchSlop) along = abs(d.x) > abs(d.y) }
            else steps.go(along, if (along) go.x else go.y)
        }
    }
}
/** Whole steps for the page out of a finger's way over the screen. What is left of one counts for the next. */
class Steps(private val scale: Float, private val turn: (along: Boolean, by: Int) -> Unit) { private var rest = 0f; fun go(along: Boolean, by: Float) { rest += by / scale; val n = rest.toInt(); if (n != 0) { rest -= n; turn(along, n) } } }

/** The place of a key on the keyboard, which Java keeps to itself. Chromium goes by it on Windows. */
private val SCAN by lazy { runCatching { KeyEvent::class.java.getDeclaredField("scancode").apply { isAccessible = true } }.getOrNull() }
private fun scan(e: KeyEvent): Long = runCatching { SCAN?.getLong(e) }.getOrNull() ?: 0L

/** The page of [b], with mouse and keys passed on. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PageView(b: Browser, modifier: Modifier) {
    val focus = remember { FocusRequester() }; val scale = LocalDensity.current.density
    LaunchedEffect(b) { runCatching { focus.requestFocus() } }
    fun mouse(e: MouseEvent, x: Float, y: Float, id: Int = e.id) = b.order("mouse") { put("id", id); put("mods", e.modifiersEx); put("x", (x / scale).toInt()); put("y", (y / scale).toInt()); put("n", e.clickCount); put("b", e.button) }
    Box(modifier.onSizeChanged { s -> if (s.width > 0 && s.height > 0) b.order("size") { put("w", s.width); put("h", s.height); put("scale", scale.toDouble()) } }
        .focusRequester(focus).onFocusChanged { f -> b.order("focus") { put("on", f.isFocused) } }
        .onPreviewKeyEvent { k -> val e = k.awtEventOrNull; val edit = if (e != null && e.isControlDown && !e.isAltDown) EDIT[e.keyCode] else null
            if (e == null || e.isControlDown && e.keyCode in setOf(KeyEvent.VK_Q, KeyEvent.VK_W)) false else if (edit != null) { if (e.id == KeyEvent.KEY_PRESSED) b.order("edit") { put("what", if (edit == "z" && e.isShiftDown) "y" else edit); if (edit == "v") put("text", clip()) }; true } else { b.order("key") { put("id", e.id); put("mods", e.modifiersEx); put("code", e.keyCode); put("char", e.keyChar.code); if (WINDOWS) put("scan", scan(e)) }; true } }
        .focusable().pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(b.cursor.takeIf { it in 0..13 } ?: 0)))
        .pointerInput(b) { var rest = 0f; awaitPointerEventScope { while (true) {
            val ev = awaitPointerEvent(); val c = ev.changes.firstOrNull() ?: continue; if (c.type == PointerType.Touch) continue; val e = ev.awtEventOrNull; val at = c.position
            when (ev.type) {
                PointerEventType.Press -> { val side = Sideways.of(e?.button ?: 0)
                    if (side != 0) b.order("wheel") { put("mods", MouseEvent.SHIFT_DOWN_MASK); put("x", (at.x / scale).toInt()); put("y", (at.y / scale).toInt()); put("by", -100); put("n", side) }
                    else { runCatching { focus.requestFocus() }; if (e != null && e.button <= 3) mouse(e, at.x, at.y) } }
                PointerEventType.Release -> if (e != null && e.button <= 3) mouse(e, at.x, at.y)
                PointerEventType.Move, PointerEventType.Exit -> if (e != null) mouse(e, at.x, at.y, if (ev.type == PointerEventType.Exit) MouseEvent.MOUSE_EXITED else if (e.modifiersEx and (MouseEvent.BUTTON1_DOWN_MASK or MouseEvent.BUTTON2_DOWN_MASK or MouseEvent.BUTTON3_DOWN_MASK) != 0) MouseEvent.MOUSE_DRAGGED else MouseEvent.MOUSE_MOVED)
                PointerEventType.Scroll -> { val d = c.scrollDelta; rest += (if (d.y != 0f) d.y else d.x) * 100; val by = rest.toInt(); rest -= by // a touchpad sends parts of a step
                    if (by != 0) b.order("wheel") { put("mods", (e?.modifiersEx ?: 0) or if (d.x != 0f && d.y == 0f) MouseEvent.SHIFT_DOWN_MASK else 0); put("x", (at.x / scale).toInt()); put("y", (at.y / scale).toInt()); put("by", -by); put("n", 1) } }
            }
            ev.changes.forEach { it.consume() }
        } } }.pointerInput(b) { finger(b::order, scale) { runCatching { focus.requestFocus() } } }) { Spacer(Modifier.fillMaxSize().clipToBounds().drawBehind { drawIntoCanvas { b.picture.draw(it.nativeCanvas) } }) }
}

/** How far a page is isn't known. This moves a few times a second: one that glides has the whole window drawn again 60 times a second, for as long as a page loads. */
@Composable
private fun Along() { var p by remember { mutableFloatStateOf(0.08f) }; LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(300); p += (0.95f - p) * 0.08f } }; LinearProgressIndicator({ p }, Modifier.fillMaxWidth()) }

/** 3Drop, and the sites it leads to. Models that are downloaded here gather in a list, until the owner puts them on a plate in the Slice tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(snack: SnackbarHostState, offline: Boolean, slice: () -> Unit) {
    val ctx = LocalContext.current; val fetcher = ctx.fetcher
    val going by fetcher.going.collectAsStateWithLifecycle(); val trouble by fetcher.trouble.collectAsStateWithLifecycle(); val waiting by fetcher.waiting.collectAsStateWithLifecycle()
    val parts by ctx.haul.parts.collectAsStateWithLifecycle(); var choosing by remember { mutableStateOf(false) }; val got by kit.done.collectAsState(); val there = remember(got) { BrowserKit.here }
    val b = fetcher.browser; val place = b?.url?.let { u -> android.net.Uri.host(u)?.removePrefix("www.") }?.let { if (it == "three-drop.com") "3Drop" else it } ?: "3Drop"
    if (choosing) HaulDialog({ choosing = false }) { choosing = false; slice() }
    LaunchedEffect(trouble) { trouble?.let { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long); fetcher.trouble.value = null } }
    BackHandler(b?.canGoBack == true) { b?.back() }
    // A window that is closed to the tray may keep this page as it is, without drawing it again: so both look at the window too.
    DisposableEffect(Desk.shown) { fetcher.seen = Desk.shown; onDispose { fetcher.seen = false } }

    Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, topBar = {
        // The site's own name, always in sight, as this is where people sign in.
        TopAppBar({ Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { if (b?.canGoBack == true) IconButton({ b.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            actions = { if (there) { FilterChip(fetcher.block, { fetcher.block(!fetcher.block) }, { Text("Block ads") }); IconButton({ if (b == null || b.over) fetcher.fresh(b?.url) else b.again() }) { Icon(Icons.Outlined.Refresh, "Load again") }; IconButton({ if (b == null || b.over) fetcher.fresh() else b.go(HOME) { if (fetcher.browser === b) fetcher.fresh() } }) { Icon(Icons.Outlined.Home, "3Drop") } } }, colors = barColors())
    }) { pad ->
        if (!there) { GetIt("Look for models here", "3Drop opens inside Nozzlewise. That needs a browser of its own (Chromium, 150 MB), which is fetched once. Your other browsers aren't touched.", "Get the browser", kit); return@Scaffold }
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (b?.loading != false) Along() else Spacer(Modifier.height(4.dp))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val scale = LocalDensity.current.density.toDouble(); val w = constraints.maxWidth; val h = constraints.maxHeight
                LaunchedEffect(b == null, Desk.shown) { if (Desk.shown && fetcher.browser == null) fetcher.open(w, h, scale) }
                if (b != null && !b.over) PageView(b, Modifier.fillMaxSize())
                if (b?.failed == true) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
                    Quiet(if (offline) "You're offline. Connect to the internet to look for models." else if (b.over) "The browser stopped. Print watching isn't affected." else "This page didn't load."); Primary("Try again") { if (b.over) fetcher.fresh(b.url) else b.again() }
                } }
            }
            going?.let { g -> Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                if (g.percent != null) LinearProgressIndicator({ g.percent / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text("Getting ${g.name}" + if (waiting > 0) ", $waiting more" else "", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Secondary("Stop") { fetcher.stop() } }
            } }
            if (parts.isNotEmpty()) HaulBar(parts.size, Modifier.padding(16.dp, 8.dp)) { choosing = true }
        }
    }
}

/** Fluidd or Mainsail itself, at home directly and elsewhere through the app's own Tailscale. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(p: Printer, snack: SnackbarHostState, back: () -> Unit) {
    val repo = LocalContext.current.repo; val got by kit.done.collectAsState(); val there = remember(got) { BrowserKit.here }; var b by remember { mutableStateOf<Browser?>(null) }; var again by remember { mutableIntStateOf(0) }
    val home = remember { repo.lan != null && repo.way(p) == Repo.Way.Home }; val at = if (home || p.away.isEmpty()) p.web else "http://${p.away}"
    DisposableEffect(again) { onDispose { b?.close(); b = null } }
    BackHandler(b?.canGoBack == true) { b?.back() }
    Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, topBar = { TopAppBar({ Text(p.name) }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }, actions = { b?.takeIf { !it.over }?.let { x -> IconButton({ x.again() }) { Icon(Icons.Outlined.Refresh, "Load again") } } }, colors = barColors()) }) { pad ->
        if (!there) GetIt("The printer's own page", "Fluidd and Mainsail open inside Nozzlewise. That needs a browser of its own (Chromium, 150 MB), which is fetched once. Your other browsers aren't touched.", "Get the browser", kit)
        else if (b?.failed == true) Column(Modifier.padding(pad).padding(20.dp), Arrangement.spacedBy(12.dp)) { Quiet("The web interface at $at didn't load."); Primary("Try again") { again++ } }
        else BoxWithConstraints(Modifier.fillMaxSize().padding(pad)) {
            val scale = LocalDensity.current.density.toDouble(); val w = constraints.maxWidth; val h = constraints.maxHeight; val port = repo.proxyPort
            LaunchedEffect(again) { b = Browser(at, w, h, scale, if (home) "direct://" else port?.let { "http://127.0.0.1:$it" } ?: "direct://", if (home) null else repo.proxyKey) { _, _ -> } }
            b?.let { PageView(it, Modifier.fillMaxSize()) }
        }
    }
}
