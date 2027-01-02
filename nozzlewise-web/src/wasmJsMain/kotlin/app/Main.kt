package app.printdeck

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.Backs
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.ComposeViewport
import app.printdeck.ui.Backdrop
import app.printdeck.ui.Home
import app.printdeck.ui.PrintDeckTheme
import app.printdeck.ui.PrinterScreen
import app.printdeck.ui.Sampled
import app.printdeck.ui.Samples
import app.printdeck.ui.SliceScreen
import app.printdeck.ui.StartDialog
import app.printdeck.ui.Tabs
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@JsFun("() => { document.documentElement.classList.add('ready'); window.parent !== window && window.parent.postMessage('nozzlewise-ready', '*') }") private external fun shown()
@JsFun("(s) => { window.parent !== window && window.parent.postMessage(s, '*') }") private external fun tell(s: String)
/** What the page around it asks for: open:<model>, go:<page> or look:<theme>. */
@JsFun("(f) => window.addEventListener('message', e => { if (e.source === window.parent && e.source !== window && typeof e.data === 'string') f(e.data); })") private external fun asked(f: (String) -> Unit)

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    CoroutineScope(Dispatchers.Main).launch {
        val all = R.names.keys.map { id -> launch { R.fetch(listOf(id)) } } + launch { listOf("ready", "snapmaker", "orca", "spool").forEach { android.content.Assets.all["slicing/$it.json"] = Web.unpacked("slicing/$it.bin") }; android.content.Assets.all["slicing/settings.txt"] = Web.unpacked("slicing/settings.bin") } + launch { Sample.read() }; all.forEach { it.join() }
        val phone = Context(); phone.repo.run()
        document.addEventListener("keydown") { e -> if ((e as org.w3c.dom.events.KeyboardEvent).key == "Escape") Backs.go() }
        ComposeViewport(document.getElementById("app")!!) {
            CompositionLocalProvider(LocalContext provides phone) {
                val look by phone.repo.look.collectAsState(); val printers by phone.repo.printers.collectAsState(); val snack = remember { SnackbarHostState() }
                var stack by remember { mutableStateOf(listOf("home", "printer/u1")) }
                fun go(to: String) { if (to == "home") stack = listOf("home") else if (to.startsWith("printer/")) stack = stack + to else if (to == "slice" || to == "browse") stack = listOf("home", to) else if (to == "settings") stack = stack + "appearance" else phone.repo.messages.tryEmit("This page isn't in the demo.") }
                LaunchedEffect(Unit) { phone.repo.messages.collect { m -> snack.currentSnackbarData?.dismiss(); launch { snack.showSnackbar(m) } } }
                // The website shows what to do next, and has buttons that open something here.
                var started by remember { mutableStateOf(false) }; val model by phone.slicer.model.collectAsState(); val state by phone.slicer.state.collectAsState()
                LaunchedEffect(model) { started = false }
                val step = if (started) 3 else if (state is SliceState.Done) 2 else if (model != null) 1 else 0
                LaunchedEffect(step, stack) { tell("nozzlewise-step:$step:${stack.last().substringBefore('/')}") }
                val wish by phone.slicer.wish.collectAsState(); LaunchedEffect(wish) { if (wish != null && stack.last() != "slice") stack = listOf("home", "slice") }
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                LaunchedEffect(Unit) { asked { m -> scope.launch {
                    val what = m.substringAfter(':')
                    when (m.substringBefore(':')) {
                        "look" -> Look.THEMES.find { it.first == what }?.let { phone.repo.setLook(look.wear(it.second)) }
                        "go" -> go(what)
                        "open" -> Sampled.find(what)?.let { s -> phone.repo.askToStart(false); val b = try { Web.bytes("models/${s.file}.bin") } catch (e: java.io.IOException) { return@launch }; stack = listOf("home"); androidx.compose.runtime.withFrameNanos {}; phone.slicer.open(android.net.Uri("${s.name}.3mf", b), false); stack = listOf("home", "slice") }
                    }
                } } }
                LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos {}; shown() }
                PrintDeckTheme(look) { Backdrop {
                    BackHandler(stack.size > 1) { stack = stack.dropLast(1) }
                    val tabs = @Composable { Tabs(stack.last(), ::go) }
                    if (stack.last() == "slice") {
                        val parcel by phone.repo.parcel.collectAsState(); val slicer = phone.slicer
                        SliceScreen(snack, printers, phone.repo::readSpools, parcel, { id, s -> phone.repo.send(id, slicer, s) }, phone.repo::stopSending, { phone.repo.askToStart(true) }, tabs)
                        (parcel as? Parcel.There)?.takeIf { it.ask }?.let { p -> val s = printers.find { it.printer.id == p.id }; val n = s?.snap
                            if (s != null && n != null) StartDialog(s, n, p.path, p.meta, { phone.repo.askToStart(false) }, nozzles = p.cut.with.keys) { started = true; stack = listOf("home", "printer/${s.printer.id}") } }
                        return@Backdrop
                    }
                    if (stack.last() == "browse") { Samples(tabs) { go("slice") }; return@Backdrop }
                    val s = printers.find { "printer/${it.printer.id}" == stack.last() }
                    if (s != null) PrinterScreen(s, snack, { stack = listOf("home") }, { go("edit") }, { go("web") }, { go("history") }, { go("care") }, 0) { go("tune") }
                    else if (stack.last() == "appearance") app.printdeck.ui.AppearanceScreen(snack) { stack = stack.dropLast(1) }
                    else Home(printers, TailState("Running"), false, false, snack, { go("printer/$it") }, { Tabs("home", ::go) }, { go("add") }, { go("settings") }, go = ::go)
                } }
            }
        }
    }
}
