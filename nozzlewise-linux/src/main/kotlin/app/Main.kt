package app.printdeck

import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.Backs
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.printdeck.ui.BrowseScreen
import app.printdeck.ui.SliceScreen
import app.printdeck.ui.StartDialog
import app.printdeck.ui.WebScreen
import app.printdeck.ui.AddPrinter
import app.printdeck.ui.AppearanceScreen
import app.printdeck.ui.Attention
import app.printdeck.ui.Backdrop
import app.printdeck.ui.EditPrinter
import app.printdeck.ui.HistoryScreen
import app.printdeck.ui.Home
import app.printdeck.ui.Later
import app.printdeck.ui.LocalChosen
import app.printdeck.ui.LocalFold
import app.printdeck.ui.LocalWide
import app.printdeck.ui.CalibrationScreen
import app.printdeck.ui.MaintenanceScreen
import app.printdeck.ui.NoNetwork
import app.printdeck.ui.PrintDeckTheme
import app.printdeck.ui.PrinterScreen
import app.printdeck.ui.SettingsScreen
import app.printdeck.ui.Setup
import app.printdeck.ui.Connected
import app.printdeck.ui.FindPrinter
import app.printdeck.ui.RemoteScreen
import app.printdeck.ui.Welcome
import app.printdeck.ui.Splash
import app.printdeck.ui.Strip
import app.printdeck.ui.Tabs
import app.printdeck.ui.TipsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.input.key.key as pressed

private const val WIDE = 900

/** On Linux, Java tells of a scroll to the side as a press of button 4 or 5, which elsewhere are Back and Forward. Those are 6 and 7 here. */
/** On Windows they are what they are, and a scroll to the side is one. */
object Sideways { val BACK = if (WINDOWS) 4 else 6; fun of(button: Int) = if (WINDOWS) 0 else when (button) { 4 -> -1; 5 -> 1; else -> 0 } }

/**
 * The camera check has to load before anything is drawn. The drawing library has a C++ library of its own inside, and if that one comes first,
 * the camera check mixes it up with the system's and takes the whole app down.
 */
internal fun loadFirst() { runCatching { ai.onnxruntime.OrtEnvironment.getEnvironment() }.onFailure { android.util.Log.w("PrintDeck", "No camera check", it) } }

@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    if ("--browser" in args) return org.cef.browser.browser()
    // The window's name for the desktop, so that it goes with the icon in the menu.
    runCatching { val t = java.awt.Toolkit.getDefaultToolkit(); t.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(t, BuildConfig.APP) }
    if (!Desk.first(args.firstOrNull { it.startsWith("hit ") } ?: if ("--quit" in args) "quit" else "show")) return
    if (WINDOWS && !BuildConfig.TEST_SERVER) runCatching { // started from the menu, what it reports would go nowhere
        val f = java.io.File(android.Folders.cache.also { it.mkdirs() }, "app.log"); if (f.exists()) f.copyTo(java.io.File(f.parentFile, "app before.log"), true); java.io.PrintStream(java.io.FileOutputStream(f), true).let { System.setErr(it); System.setOut(it) } }
    loadFirst(); Win.angle()
    System.setProperty("org.bytedeco.javacpp.cachedir", java.io.File(android.Folders.cache, "native").path)
    Menu.follow(); val app = App(); val prefs = app.getSharedPreferences("window", 0)
    Sizing.start(prefs.getInt("size", 0)) { prefs.edit().putInt("size", it).apply() }
    // Java counts a window in its own units. Its size is kept in the app's, so that it holds as much after the scaling has changed.
    val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
    fun unit() = (Sizing.percent / 100f / screen.defaultTransform.scaleX.toFloat())
    application(exitProcessOnExit = true) {
        val repo = remember { app.repo }
        var sure by remember { mutableStateOf(false) }
        fun end() {
            // Half a calibration would leave the printer hot and waiting, so quitting takes a second time.
            if (repo.calibrating.value.isNotEmpty() && !sure) { sure = true; Desk.shown = true; Desk.front++; repo.messages.tryEmit("The printer is still calibrating. Stop that first, or quit once more."); return }
            if (!WINDOWS) Desk.after(); Tray.stop(); Notifier.finish(); app.fetcher.close(); app.slicer.cancel(); android.FilePreferences.finish(); exitApplication()
        }
        Desk.quit = ::end
        LaunchedEffect(Unit) { Tray.start(repo, this) }
        LaunchedEffect(Unit) { app.updater.follow() }
        LaunchedEffect(Unit) { while (true) { delay(60_000); app.remote.look(); delay(4 * 3_600_000L) } } // at most once a day it asks
        fun close() {
            repo.setVisible(false)
            if (!WatchService.wanted(repo) && repo.calibrating.value.isEmpty()) return end()
            Desk.shown = false; app.fetcher.rest()
            if (!prefs.getBoolean("stayed", false)) { prefs.edit().putBoolean("stayed", true).apply(); Notifier(app).staying() }
        }
        run { // hidden, never removed: without any window the app would end
            val at = rememberWindowState(size = DpSize((prefs.getInt("w", 1240).coerceIn(380, 6000) * unit()).coerceAtMost(maxOf(380f, screen.bounds.width.toFloat())).dp, (prefs.getInt("h", 840).coerceIn(480, 4000) * unit()).coerceAtMost(maxOf(480f, screen.bounds.height.toFloat())).dp), placement = if (prefs.getBoolean("large", false)) WindowPlacement.Maximized else WindowPlacement.Floating)
            val opened = remember { at.size }
            // The desktop puts its frame around the window after it opens, which takes a few pixels off. Saved each time, it would shrink with every start.
            LaunchedEffect(at.size, at.placement) { delay(800); if (at.placement != WindowPlacement.Fullscreen) prefs.edit().putBoolean("large", at.placement == WindowPlacement.Maximized).apply { if (at.placement == WindowPlacement.Floating && (abs(at.size.width.value - opened.width.value) > 24 || abs(at.size.height.value - opened.height.value) > 24)) { putInt("w", (at.size.width.value / unit()).toInt()); putInt("h", (at.size.height.value / unit()).toInt()) } }.apply() }
            LaunchedEffect(at.isMinimized, Desk.shown) { val on = Desk.shown && !at.isMinimized; repo.setVisible(on); Shown.set(on) }
            Window(::close, at, visible = Desk.shown, title = BuildConfig.NAME, icon = painterResource(R.drawable.ic_mark), onKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) false else if (e.pressed == Key.Escape) Backs.go() else if (e.isCtrlPressed && e.pressed == Key.Q) { end(); true } else if (e.isCtrlPressed && e.pressed == Key.W) { close(); true } else false
            }) {
                LaunchedEffect(Sizing.percent) { val u = unit(); window.minimumSize = java.awt.Dimension(minOf((380 * u).toInt(), screen.bounds.width), minOf((480 * u).toInt(), screen.bounds.height * 3 / 4)) }
                DisposableEffect(Unit) { Desk.window = window; onDispose { Desk.window = null } }
                LaunchedEffect(Desk.front) { if (Desk.front > 0) { at.isMinimized = false; window.toFront(); window.requestFocus() } }
                // Nothing is drawn and no video fetched while it is hidden.
                if (Desk.shown) Sized { CompositionLocalProvider(LocalContext provides app, androidx.lifecycle.compose.LocalLifecycleOwner provides Shown) {
                    val look by repo.look.collectAsState()
                    PrintDeckTheme(look) {
                        Box(Modifier.fillMaxSize().onPointerEvent(PointerEventType.Press) { if (it.awtEventOrNull?.button == Sideways.BACK) Backs.go() }) {
                            Backdrop { BoxWithConstraints(Modifier.fillMaxSize()) { val w = with(LocalDensity.current) { constraints.maxWidth.toDp().value.toInt() }; /* maxWidth itself keeps the old size when only that is changed */ CompositionLocalProvider(LocalConfiguration provides Configuration(w)) { Root(repo, w >= WIDE, ::end) } } }
                            if (!greeted) Splash { greeted = true } else Alarm(repo)
                        }
                    }
                } }
            }
        }
    }
}

private var greeted by mutableStateOf(System.getProperty("nozzlewise.home") != null)

/** What waits for a person, in the middle of the window. */
@Composable
private fun Alarm(repo: Repo) {
    val open by repo.alerts.open.collectAsState(); val all by repo.printers.collectAsState()
    open.firstOrNull()?.let { a -> val id = a.printer
        Attention(a, all.find { it.printer.id == id }?.printer?.name.orEmpty(), open.size - 1, { repo.got(a) }, { repo.got(a); Desk.target = "printer/$id" }, { repo.hold(id); repo.got(a) }, { repo.ignoreCamera(id) }) { repo.choose(a, it) } }
}

/** The same pages as on the phone, by the same names. In a [wide] window the list of printers stays on the left. */
@Composable
private fun Root(repo: Repo, wide: Boolean, quit: () -> Unit) {
    val printers by repo.printers.collectAsState(); val tail by repo.tail.collectAsState(); val searching by repo.searching.collectAsState(); val settings by repo.settings.collectAsState()
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }; var last by rememberSaveable { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }; val quiet = remember { SnackbarHostState() }; val scope = rememberCoroutineScope()
    fun go(s: String) { stack = stack + s }
    /** From the list beside a page, which then starts over. */
    fun jump(s: String) { stack = listOf("home", s) }
    fun back() { stack = stack.dropLast(1).ifEmpty { listOf("home") } }
    LaunchedEffect(Unit) { repo.messages.collect { m -> snack.currentSnackbarData?.dismiss(); launch { snack.showSnackbar(m) } } }
    val wish by LocalContext.current.slicer.wish.collectAsState(); LaunchedEffect(wish) { if (wish != null && stack.last() != "slice") jump("slice") }
    LaunchedEffect(Desk.target) { Desk.target?.let { jump(it); Desk.target = null } }
    BackHandler(stack.size > 1) { back() }

    val online by repo.online.collectAsState(); var offline by remember { mutableStateOf(!online) }
    LaunchedEffect(online) { if (online) offline = false else { delay(2_000); offline = true } }
    val at = stack.last(); val part = if (at == "browse" || at == "slice") at else "home"
    fun tab(s: String) { stack = listOf("home", s).distinct() }

    @Composable fun page(at: String) {
        val s = printers.find { it.printer.id == at.substringAfter('/', "") }
        when {
            at == "browse" -> BrowseScreen(snack, offline) { go("slice") }
            at == "slice" -> { val ctx = LocalContext.current; val parcel by repo.parcel.collectAsState()
                SliceScreen(snack, printers, repo::readSpools, parcel, { id, x -> repo.send(id, ctx.slicer.gcode, x) }, repo::stopSending, { repo.askToStart(true) }, {})
                (parcel as? Parcel.There)?.takeIf { it.ask }?.let { p -> val to = printers.find { it.printer.id == p.id }; val n = to?.snap; if (to != null && n != null) StartDialog(to, n, p.path, p.meta, { repo.askToStart(false) }, nozzles = p.cut.with.keys) { stack = listOf("home", "printer/${to.printer.id}") } } }
            at.startsWith("web/") && s != null -> WebScreen(s.printer, snack, ::back)
            at == "add" -> if (repo.lan != null) FindPrinter(snack, ::back) { stack = listOf("home", "met/$it") } else AddPrinter(searching, snack, ::back)
            at == "settings" -> SettingsScreen(tail, snack, ::back, { go("updates") }, { go("remote/$it") }, { go("tips") }) { go("look") }
            at == "updates" -> app.printdeck.ui.UpdatesScreen(snack, ::back)
            at == "tips" -> TipsScreen(snack, ::back)
            at == "look" -> AppearanceScreen(snack, ::back)
            s == null -> Later(if (printers.isEmpty()) "No printers yet" else "Choose a printer", if (printers.isEmpty()) "Nozzlewise looks for them on your Tailscale network." else "They are in the list on the left.")
            at.startsWith("met/") -> Connected(s, snack, ::back) { stack = listOf("home", "remote/${s.printer.id}") }
            at.startsWith("remote/") -> RemoteScreen(s, snack, ::back)
            at.startsWith("history/") -> HistoryScreen(s, snack, ::back)
            at.startsWith("care/") -> MaintenanceScreen(s, snack, ::back)
            at.startsWith("tune/") -> CalibrationScreen(s, snack, ::back)
            at.startsWith("edit/") -> EditPrinter(s, snack, ::back) { stack = listOf("home") }
            else -> key(s.printer.id) { PrinterScreen(s, snack, ::back, { go("edit/${s.printer.id}") }, { go("web/${s.printer.id}") }, { go("history/${s.printer.id}") }, { go("care/${s.printer.id}") }, calibrate = { go("tune/${s.printer.id}") }) }
        }
    }
    val hint by repo.hint.collectAsState(); val updater = LocalContext.current.updater; val news by updater.news.collectAsState()
    LaunchedEffect(Desk.shown) { if (Desk.shown) updater.glance() }
    @Composable fun list(beside: Boolean) = Home(printers, tail, searching, settings.watch, if (beside) quiet else snack, { if (beside) jump("printer/$it") else go("printer/$it") }, { if (!beside) Tabs(part, ::tab) }, { if (beside) jump("add") else go("add") }, { if (beside) jump("settings") else go("settings") }, go = { if (beside) jump(it) else go(it) }, refresh = { updater.glance(now = true) }, news = news, update = { if (beside) jump("updates") else go("updates") }, notNow = updater::notNow, hint = hint, hinted = repo::hinted)
    @Composable fun setup(): Boolean {
        if (offline) { NoNetwork { runCatching { if (WINDOWS) started("explorer.exe", "ms-settings:network").start() else started("nm-connection-editor").start() } }; return true }
        if (repo.lan != null) { // the U1 edition: no sign-in, a search on the home network
            if (printers.isNotEmpty()) return false
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 620.dp)) { if (at in setOf("add", "settings", "updates", "tips", "look")) page(at) else Welcome { go("add") } } }
            return true
        }
        if (tail.needsLogin || tail.state == "NeedsMachineAuth" || printers.isEmpty() && !tail.running) {
            Setup(tail, opening) { scope.launch { opening = true; val url = repo.signInUrl(); if (url == null) repo.messages.tryEmit("Tailscale didn't answer. Check your connection and try again.") else if (!Desk.browse(url)) repo.messages.tryEmit("Couldn't open a web browser to sign in"); opening = false } }
            return true
        }
        return false
    }

    if (!wide) {
        if (part != "home") Column { Box(Modifier.weight(1f)) { page(part) }; Tabs(part, ::tab) }
        else if (!setup()) { if (at == "home") list(false) else page(at) }
        return
    }
    Row(Modifier.fillMaxSize()) {
        NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer, header = { androidx.compose.foundation.Image(painterResource(R.drawable.ic_mark), null, Modifier.size(64.dp)) }) {
            listOf(Triple("home", "Printers", Icons.Outlined.Print), Triple("browse", "3Drop", Icons.Outlined.TravelExplore), Triple("slice", "Slice", Icons.Outlined.Layers)).forEach { (k, n, i) -> NavigationRailItem(part == k && at != "settings", { tab(k) }, { Icon(i, null) }, label = { Text(n) }) }
            Spacer(Modifier.weight(1f))
            NavigationRailItem(at == "settings", { jump("settings") }, { Icon(Icons.Outlined.Settings, null) }, label = { Text("Settings") })
            NavigationRailItem(false, quit, { Icon(Icons.Outlined.PowerSettingsNew, null) }, label = { Text("Quit") }); Spacer(Modifier.height(8.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val all = with(LocalDensity.current) { constraints.maxWidth.toDp() }
            if (part != "home") page(part) else if (!setup()) {
                val id = at.substringAfter('/', "").ifEmpty { null }; if (id != null) last = id
                val chosen = last?.takeIf { l -> printers.any { it.printer.id == l } } ?: printers.firstOrNull()?.printer?.id
                val prefs = LocalContext.current.getSharedPreferences("window", 0); var folded by remember { mutableStateOf(prefs.getBoolean("folded", false)) }
                fun fold(f: Boolean) { folded = f; prefs.edit().putBoolean("folded", f).apply() }
                val slim = folded && printers.isNotEmpty(); val side = if (slim) app.printdeck.ui.STRIP.toFloat() else (all.value * 0.32f).coerceIn(320f, 420f)
                Row {
                    if (slim) Strip(printers, chosen, { fold(false) }, { jump("add") }) { jump("printer/$it") }
                    else Box(Modifier.width(side.dp).fillMaxHeight()) { CompositionLocalProvider(LocalConfiguration provides Configuration(side.toInt()), LocalChosen provides chosen, LocalFold provides { fold(true) }) { list(true) } }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.weight(1f).fillMaxHeight()) { CompositionLocalProvider(LocalConfiguration provides Configuration((all.value - side).toInt()), LocalWide provides true) { page(if (at == "home") "printer/$chosen" else at) } }
                }
            }
        }
    }
}
