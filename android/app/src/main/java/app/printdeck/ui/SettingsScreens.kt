package app.printdeck.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as Sys
import android.webkit.HttpAuthHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import app.printdeck.BuildConfig
import app.printdeck.Kind
import app.printdeck.Printer
import app.printdeck.PrinterState
import app.printdeck.TailState
import app.printdeck.repo
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Page(title: String, back: () -> Unit, snack: SnackbarHostState, content: @Composable ColumnScope.() -> Unit) = Scaffold(
    containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) },
    topBar = { TopAppBar({ Text(title) }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }, colors = barColors()) },
) { pad -> Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp, 4.dp, 16.dp, 28.dp), Arrangement.spacedBy(14.dp), content = content) }

/** Shown until Android is told not to put the app to sleep, which would delay alerts. */
@SuppressLint("BatteryLife")
@Composable
fun BackgroundUse(frame: @Composable (@Composable () -> Unit) -> Unit) {
    val ctx = LocalContext.current
    fun allowed() = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    var ok by remember { mutableStateOf(allowed()) }
    var back by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) { ok = allowed(); back++; app.printdeck.WatchService.sync(ctx, ctx.repo); onPauseOrDispose {} }
    val heard = remember(back) { androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    if (!heard) frame {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PanelTitle("Notifications are off")
            Quiet("Android is blocking Nozzlewise's alerts, so you won't hear about finished or failed prints.")
            Primary("Turn on notifications") { ctx.startActivity(Intent(Sys.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Sys.EXTRA_APP_PACKAGE, ctx.packageName)) }
        }
    } else if (!ok) frame {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PanelTitle("Get alerts on time")
            Quiet("Android puts apps to sleep, which can delay alerts. Allow Nozzlewise to run in the background, and its watching notification will also only show during a print.")
            Primary("Allow background use") { ctx.startActivity(Intent(Sys.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(t: TailState, snack: SnackbarHostState, back: () -> Unit, updates: () -> Unit, remote: (String) -> Unit = {}, tips: () -> Unit = {}, look: () -> Unit) {
    val ctx = LocalContext.current
    val repo = ctx.repo
    val s by repo.settings.collectAsState()
    var out by remember { mutableStateOf(false) }
    Page("Settings", back, snack) {
        AppearanceLink(look)
        UpdatesLink(updates)
        TipsLink(tips)
        Panel {
            Toggle("Watch my printers", "Keeps checking when the app is closed", s.watch) { repo.setSettings(s.copy(watch = it)) }
            if (s.watch) BackgroundUse { it() }
        }
        Panel {
            PanelTitle("Cameras on the main screen")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(true to "Always", false to "Only while printing").forEach { (v, l) -> FilterChip(s.cameras == v, { repo.setSettings(s.copy(cameras = v)) }, { Text(l) }) } }
            if (s.cameras) Quiet("On mobile data, a printer that isn't printing shows a new picture every minute instead of video.")
        }
        if (s.watch) Panel {
            PanelTitle("Tell me when")
            listOf(Kind.Started to "A print starts", Kind.ThirdLayer to "The third layer is done", Kind.Finished to "A print finishes", Kind.Paused to "A print pauses", Kind.Cancelled to "A print is cancelled", Kind.Problem to "Something goes wrong", Kind.Care to "Maintenance is due")
                .forEach { (k, l) -> Toggle(l, null, k in s.notify) { on -> repo.setSettings(s.copy(notify = if (on) s.notify + k else s.notify - k)) } }
        }
        if (s.watch) Panel {
            PanelTitle("Camera check")
            Quiet("Looks for spaghetti and loose prints every 20 seconds, on this phone. It misses some failures, so treat it as a second pair of eyes. Turn it on or off in each printer's settings.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.88f to "Fewer alerts", 0.75f to "Balanced", 0.6f to "More alerts").forEach { (v, l) -> FilterChip(s.threshold == v, { repo.setSettings(s.copy(threshold = v)) }, { Text(l) }) }
            }
        }
        if (!BuildConfig.U1) GoveePanel(s.goveeKey)
        if (BuildConfig.U1) Panel {
            val went by repo.shared.collectAsState(); val all by repo.printers.collectAsState()
            PanelTitle("Share filaments")
            Toggle("Share filaments between my devices", "What you choose for each toolhead, and the filaments you add and tune, are the same in Nozzlewise on every phone and computer that has this on.", s.share) { repo.setSettings(s.copy(share = it)) }
            if (s.share) all.forEach { p -> went[p.printer.id].let { why -> if (p.printer.id in went) Quiet(if (why == null) "Working with ${p.printer.name}." else "${p.printer.name} didn't take it: $why") else Quiet("Starts when ${p.printer.name} is on.") } }
            Quiet("It's kept on your own printer and goes nowhere else. Keys and passwords are never shared. Anyone else who uses Nozzlewise with this printer and has this on sees these filaments too, and can change them.")
        }
        BackupPanel(snack)
        if (BuildConfig.U1) Panel {
            val all by repo.printers.collectAsState(); PanelTitle("Remote access"); Quiet("Use Nozzlewise away from home, over a free private connection.")
            all.forEach { p -> Secondary((if (p.printer.away.isEmpty()) "Set up" else "Manage") + if (all.size > 1) " for ${p.printer.name}" else "", Modifier.fillMaxWidth()) { remote(p.printer.id) } }
        } else Panel {
            PanelTitle("Tailscale")
            Text(if (t.running) "Connected as ${t.self.substringBefore('.')}" else "Not connected")
            if (t.account.isNotEmpty()) Quiet(t.account)
            if (t.expiry > 0) Quiet("Sign-in lasts until ${DateFormat.getDateInstance().format(Date(t.expiry * 1000))}. To keep it for good, disable key expiry for this device in the Tailscale admin page.")
            Secondary("Sign out", danger = true) { out = true }
        }
        Quiet("Nozzlewise ${BuildConfig.VERSION_NAME}. Camera check uses the PrintGuard Light model, copyright 2026 Oliver Bravery, under AGPL-3.0. ${if (BuildConfig.U1) "Slicing presets from OrcaSlicer, under AGPL-3.0. JSch copyright JCraft and Matthias Wiedemann, BSD-3-Clause. " else ""}Tailscale library copyright Tailscale Inc, BSD-3-Clause. Typefaces under the SIL Open Font License.${if (BuildConfig.U1) " Not made by or connected with Snapmaker." else ""}")
    }
    if (out) Confirm("Sign out of Tailscale?", "Nozzlewise can't reach or watch your printers until you sign in again.", "Sign out", true, { out = false }) { repo.signOut(); back() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoveePanel(saved: String) {
    val repo = LocalContext.current.repo
    val scope = rememberCoroutineScope()
    val plugs by repo.plugs.collectAsState()
    val printers by repo.printers.collectAsState()
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf(false) }
    fun connect(k: String) { scope.launch { busy = true; try { repo.connectGovee(k) } finally { busy = false } } }
    LaunchedEffect(saved) { if (saved.isNotEmpty() && plugs == null) connect(saved) }
    Panel {
        PanelTitle("Smart plugs")
        if (saved.isEmpty()) {
            Quiet("Turn your printers on and off through Govee. In the Govee Home app, open Settings, About Us, Apply for API Key. Govee emails you the key to paste here.")
            OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Govee API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
            Primary(if (busy) "Checking" else "Connect Govee", enabled = key.isNotEmpty() && !busy) { connect(key) }
        } else {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val list = plugs ?: printers.mapNotNull { it.printer.plug }
            if (list.isEmpty() && !busy) Quiet("No plugs found on this Govee account.")
            else Quiet("Pick the plug each printer is on. Check it carefully: the wrong one would cut power to something else.")
            if (list.isNotEmpty()) printers.forEach { p ->
                Text(p.printer.name)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(p.printer.plug == null, { repo.setPlug(p.printer.id, null) }, { Text("None") })
                    list.forEach { g ->
                        val taken = printers.any { it.printer.id != p.printer.id && it.printer.plug?.device == g.device }
                        FilterChip(p.printer.plug?.device == g.device, { repo.setPlug(p.printer.id, g) }, { Text(g.name) }, enabled = !taken)
                    }
                }
            }
            Secondary("Refresh plugs", enabled = !busy) { connect(saved) }
            Secondary("Remove Govee key", danger = true) { forget = true }
        }
    }
    if (forget) Confirm("Remove the Govee key?", "Nozzlewise can no longer switch your printers on or off. Your plugs and Google Home aren't affected.", "Remove key", true, { forget = false }) { key = ""; repo.forgetGovee() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditPrinter(s: PrinterState, snack: SnackbarHostState, back: () -> Unit, removed: () -> Unit) {
    val repo = LocalContext.current.repo
    val p = s.printer
    var name by remember { mutableStateOf(p.name) }
    var host by remember { mutableStateOf(p.host) }
    var port by remember { mutableStateOf("${p.port}") }
    var key by remember { mutableStateOf(p.apiKey) }
    var gone by remember { mutableStateOf(false) }
    val valid = name.isNotBlank() && validHost(host) && port.toIntOrNull() in 1..65535
    Page("Printer settings", back, snack) {
        Panel {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            Address(host, port, { host = it }) { port = it }
            OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("API key (only if the printer asks)") }, singleLine = true)
            Primary("Save changes", enabled = valid) { repo.edit(p.copy(name = name.trim(), host = host.trim(), port = port.toInt(), apiKey = key)); back() }
        }
        Panel {
            PanelTitle("Camera")
            if (s.webcam == null) Quiet("This printer has no camera set up. Add one in Fluidd or Mainsail and it appears here.") else {
                if (s.webcams.count { !it.screen } > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { s.webcams.filterNot { it.screen }.forEach { c -> FilterChip(c == s.webcam, { repo.edit(p.copy(camera = c.name)) }, { Text(c.name) }) } }
                val how by repo.videoMode.collectAsState()
                how[p.id]?.let { Quiet("Now showing $it") }
                Toggle("Check the print by camera", "Alerts you if it looks like it's failing", p.watchCamera) { repo.edit(p.copy(watchCamera = it)) }
                if (p.watchCamera) Toggle("Pause automatically", "Pauses the print when the camera check raises an alert. A false alarm will pause a good print.", p.autoPause) { repo.edit(p.copy(autoPause = it)) }
            }
        }
        Secondary("Remove printer", danger = true) { gone = true }
    }
    if (gone) Confirm("Remove ${p.name}?", "It disappears from Nozzlewise. Nothing changes on the printer.", "Remove", true, { gone = false }) { removed(); repo.remove(p.id) }
}

fun validHost(h: String) = h.isNotBlank() && Regex("[A-Za-z0-9.-]+").matches(h.trim())

@Composable
private fun Address(host: String, port: String, setHost: (String) -> Unit, setPort: (String) -> Unit) {
    OutlinedTextField(host, setHost, Modifier.fillMaxWidth(), label = { Text(if (BuildConfig.U1) "Address on your home network" else "Tailscale name or address") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
    OutlinedTextField(port, { x -> setPort(x.filter(Char::isDigit).take(5)) }, Modifier.fillMaxWidth(), label = { Text("Moonraker port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
fun AddPrinter(searching: Boolean, snack: SnackbarHostState, back: () -> Unit) {
    val repo = LocalContext.current.repo
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("7125") }
    Page("Add a printer", back, snack) {
        Panel {
            PanelTitle("Find it for me")
            Quiet("Checks every device on your Tailscale network for Klipper.")
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            Primary(if (searching) "Searching" else "Search", enabled = !searching) { repo.findPrinters(announce = true) }
        }
        Panel {
            PanelTitle("Or enter it yourself")
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            Address(host, port, { host = it }) { port = it }
            Secondary("Add printer", enabled = name.isNotBlank() && validHost(host) && port.toIntOrNull() in 1..65535) { repo.add(Printer(UUID.randomUUID().toString(), name.trim(), host.trim(), port.toInt())); back() }
        }
    }
}

/** Without a size of its own, Android tells the page that the window is 0 high. Menus as tall as the window, such as Fluidd's, then can't be seen. */
fun WebView.fillsScreen() { layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT) }

/** Fluidd or Mainsail itself, loaded through the in-app tunnel. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(p: Printer, snack: SnackbarHostState, back: () -> Unit) {
    val ctx = LocalContext.current
    val repo = ctx.repo
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }; WebRest(web); var deeper by remember { mutableStateOf(false) }
    Opened(deeper && !failed) { web?.goBack() } // the arrow at the top leaves the page
    val home = remember { repo.lan != null && repo.way(p) == app.printdeck.Repo.Way.Home }; val at = if (home || p.away.isEmpty()) p.web else "http://${p.away}"
    val supported = remember { WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE) }
    DisposableEffect(p.id) {
        val port = repo.proxyPort
        if (home) ready = true else if (supported && port != null) ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule("http://127.0.0.1:$port").removeImplicitRules().build(), ctx.mainExecutor) { ready = true }
        onDispose { if (supported && !home) ProxyController.getInstance().clearProxyOverride(ctx.mainExecutor) {} }
    }
    @OptIn(ExperimentalMaterial3Api::class)
    Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, topBar = { TopAppBar({ Text(p.name) }, navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }, colors = barColors()) }) { pad ->
        if (!supported && !home) Quiet("Update Android System WebView in the Play Store to use this.", Modifier.padding(pad).padding(20.dp))
        else if (failed) Quiet("The web interface at $at didn't load. Go back and try again.", Modifier.padding(pad).padding(20.dp))
        else if (ready) AndroidView({ c ->
            WebView(c).apply {
                fillsScreen()
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = object : WebViewClient() {
                    override fun doUpdateVisitedHistory(v: WebView, u: String?, r: Boolean) { deeper = v.canGoBack() }
                    // Without this, a crash inside the web engine would take the whole app down.
                    override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean { failed = true; return true }
                    override fun onReceivedError(v: WebView, q: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) { if (q.isForMainFrame) failed = true }
                    override fun onReceivedHttpError(v: WebView, q: android.webkit.WebResourceRequest, e: android.webkit.WebResourceResponse) { if (q.isForMainFrame && e.statusCode == 502) failed = true }
                    override fun onReceivedHttpAuthRequest(v: WebView, h: HttpAuthHandler, host: String, realm: String?) { if (realm == "printdeck" && host.startsWith("127.0.0.1")) h.proceed("printdeck", repo.proxyKey) else h.cancel() }
                }
                loadUrl(at); web = this
            }
        }, Modifier.fillMaxSize().padding(pad), onRelease = { it.destroy(); web = null })
    }
}
