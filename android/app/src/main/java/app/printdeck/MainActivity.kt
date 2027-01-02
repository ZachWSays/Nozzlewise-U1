package app.printdeck

import app.printdeck.ui.Attention
import app.printdeck.ui.TipsScreen
import app.printdeck.ui.Splash
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import android.animation.ValueAnimator
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.printdeck.ui.AddPrinter
import app.printdeck.ui.EditPrinter
import app.printdeck.ui.HistoryScreen
import app.printdeck.ui.CalibrationScreen
import app.printdeck.ui.MaintenanceScreen
import app.printdeck.ui.Home
import app.printdeck.ui.NoNetwork
import app.printdeck.ui.AppearanceScreen
import app.printdeck.ui.Backdrop
import app.printdeck.ui.BrowseScreen
import app.printdeck.ui.PrintDeckTheme
import app.printdeck.ui.PrinterScreen
import app.printdeck.ui.SettingsScreen
import app.printdeck.ui.Setup
import app.printdeck.ui.SliceScreen
import app.printdeck.ui.Connected
import app.printdeck.ui.FindPrinter
import app.printdeck.ui.RemoteScreen
import app.printdeck.ui.Welcome
import app.printdeck.ui.StartDialog
import app.printdeck.ui.Tabs
import app.printdeck.ui.UpdatesScreen
import app.printdeck.ui.WebScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var asked = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var target by mutableStateOf<String?>(null)
    private var splash by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) take(intent)
        splash = savedInstanceState == null && greets(intent)
        setContent { val look by repo.look.collectAsStateWithLifecycle(); PrintDeckTheme(look) {
            val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f; LaunchedEffect(dark) { startIn(dark) }
            Backdrop { Root(repo, target, { target = null }, ::openPage, { runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) } }, ::askToNotify) }
            // Not while the owl is being printed: a window would stand in front of it.
            if (splash) Splash { splash = false } else { val open by repo.alerts.open.collectAsStateWithLifecycle(); val all by repo.printers.collectAsStateWithLifecycle()
                open.firstOrNull()?.let { a -> val id = a.printer
                    Attention(a, all.find { it.printer.id == id }?.printer?.name.orEmpty(), open.size - 1, { repo.got(a) }, { repo.got(a); target = "printer/$id" }, { repo.hold(id); repo.got(a) }, { repo.ignoreCamera(id) }) { repo.choose(a, it) } } }
        } }
        WatchService.sync(this, repo); updater.plan()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); splash = false; take(intent) }

    /** Only the first time after the app was closed, from its icon: nobody who taps an alert or opens a file should wait for it. */
    private fun greets(i: Intent) = !greeted && i.action == Intent.ACTION_MAIN && i.getStringExtra("printer") == null && i.getStringExtra("page") == null && ValueAnimator.areAnimatorsEnabled().also { greeted = true }
    /** Android 12 and newer show a plain screen before the app's own first one. This has it fit the theme the next time. */
    private fun startIn(dark: Boolean) { if (Build.VERSION.SDK_INT >= 31) splashScreen.setSplashScreenTheme(if (dark) R.style.Theme_PrintDeck else R.style.Theme_PrintDeck_Light) }

    /** A tapped notification, or a model or a link that another app hands over. */
    private fun take(i: Intent) {
        i.getStringExtra("printer")?.let { target = "printer/$it" }
        i.getStringExtra("page")?.let { if (it == "updates" || it.startsWith("remote/")) target = it }
        val file = when (i.action) { Intent.ACTION_VIEW -> i.data; Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java); else -> null }
        if (file != null) { if (file.scheme == "content") { slicer.open(file); target = "slice" } } // never a path, which could point at Nozzlewise's own files
        else if (i.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let(Links::first)?.let { fetcher.page.value = it; target = "browse" }
    }
    override fun onStart() { super.onStart(); repo.setVisible(true) }
    override fun onStop() { repo.setVisible(false); super.onStop() }

    private fun openPage(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { repo.messages.tryEmit("Install a web browser to sign in") } }
    private fun askToNotify() { if (!asked && Build.VERSION.SDK_INT >= 33) { asked = true; permission.launch(Manifest.permission.POST_NOTIFICATIONS) } }

    companion object { private var greeted = false }
}

/** Screens are plain strings ("printer/<id>") so the back stack survives rotation without a navigation library. */
@Composable
private fun Root(repo: Repo, target: String?, opened: () -> Unit, openPage: (String) -> Unit, openSettings: () -> Unit, askToNotify: () -> Unit) {
    val printers by repo.printers.collectAsStateWithLifecycle()
    val tail by repo.tail.collectAsStateWithLifecycle()
    val searching by repo.searching.collectAsStateWithLifecycle()
    val settings by repo.settings.collectAsStateWithLifecycle()
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    var opening by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun go(s: String) { stack = stack + s }
    fun back() { stack = stack.dropLast(1).ifEmpty { listOf("home") } }

    LaunchedEffect(Unit) { repo.messages.collect { m -> snack.currentSnackbarData?.dismiss(); launch { snack.showSnackbar(m) } } }
    LaunchedEffect(target) { target?.let { stack = listOf("home", it); opened() } }
    LaunchedEffect(printers.isEmpty()) { if (printers.isNotEmpty()) askToNotify() }
    BackHandler(stack.size > 1) { back() }

    val slicer = LocalContext.current.slicer; val updater = LocalContext.current.updater
    val wish by slicer.wish.collectAsStateWithLifecycle(); LaunchedEffect(wish) { if (wish != null && stack.last() != "slice") stack = listOf("home", "slice") }
    val online by repo.online.collectAsStateWithLifecycle()
    var offline by remember { mutableStateOf(!online) }
    LaunchedEffect(online) { if (online) offline = false else { delay(2_000); offline = true } } // ignore the blink when moving from Wi-Fi to mobile data
    // Slicing needs no network, so it stays within reach without one.
    val tabs = @Composable { Tabs(stack.last()) { stack = listOf("home", it).distinct() } }
    if (stack.last() == "slice") {
        val parcel by repo.parcel.collectAsStateWithLifecycle()
        SliceScreen(snack, printers, repo::readSpools, parcel, { id, s -> repo.send(id, slicer.gcode, s) }, repo::stopSending, { repo.askToStart(true) }, tabs)
        (parcel as? Parcel.There)?.takeIf { it.ask }?.let { p ->
            val s = printers.find { it.printer.id == p.id }; val n = s?.snap
            if (s != null && n != null) StartDialog(s, n, p.path, p.meta, { repo.askToStart(false) }, nozzles = p.cut.with.keys) { stack = listOf("home", "printer/${s.printer.id}") }
        }
        return
    }
    if (stack.last() == "browse") { BrowseScreen(snack, offline, tabs) { go("slice") }; return }
    if (offline) { Column { Box(Modifier.weight(1f)) { NoNetwork { openSettings() } }; tabs() }; return }

    if (repo.lan != null) { // the U1 edition: no sign-in, a search on the home network
        if (stack.last() == "find") { FindPrinter(snack, ::back) { stack = listOf("home", "met/$it") }; return }
        if (printers.isEmpty()) { Welcome { go("find") }; return }
    } else if (tail.needsLogin || tail.state == "NeedsMachineAuth" || printers.isEmpty() && !tail.running) {
        Setup(tail, opening) { scope.launch { opening = true; repo.signInUrl()?.let(openPage) ?: repo.messages.tryEmit("Tailscale didn't answer. Check your connection and try again."); opening = false } }
        return
    }
    val at = stack.last()
    val s = printers.find { it.printer.id == at.substringAfter('/', "") }
    when {
        at == "add" -> AddPrinter(searching, snack, ::back)
        s != null && at.startsWith("met/") -> Connected(s, snack, ::back) { stack = listOf("home", "remote/${s.printer.id}") }
        s != null && at.startsWith("remote/") -> RemoteScreen(s, snack, ::back)
        at == "settings" -> SettingsScreen(tail, snack, ::back, { go("updates") }, { go("remote/$it") }, { go("tips") }) { go("look") }
        at == "updates" -> UpdatesScreen(snack, ::back)
        at == "tips" -> TipsScreen(snack, ::back)
        at == "look" -> AppearanceScreen(snack, ::back)
        s != null && at.startsWith("printer/") -> PrinterScreen(s, snack, ::back, { go("edit/${s.printer.id}") }, { go("web/${s.printer.id}") }, { go("history/${s.printer.id}") }, { go("care/${s.printer.id}") }, calibrate = { go("tune/${s.printer.id}") })
        s != null && at.startsWith("history/") -> HistoryScreen(s, snack, ::back)
        s != null && at.startsWith("care/") -> MaintenanceScreen(s, snack, ::back)
        s != null && at.startsWith("tune/") -> CalibrationScreen(s, snack, ::back)
        s != null && at.startsWith("edit/") -> EditPrinter(s, snack, ::back) { stack = listOf("home") }
        s != null && at.startsWith("web/") -> WebScreen(s.printer, snack, ::back)
        else -> { val hint by repo.hint.collectAsStateWithLifecycle(); val news by updater.news.collectAsStateWithLifecycle(); LifecycleResumeEffect(Unit) { updater.glance(); onPauseOrDispose { } }; Home(printers, tail, searching, settings.watch, snack, { go("printer/$it") }, tabs, { go(if (repo.lan != null) "find" else "add") }, { go("settings") }, { updater.glance(now = true) }, news, { stack = listOf("home", "settings", "updates") }, updater::notNow, ::go, hint, repo::hinted) }
    }
}
