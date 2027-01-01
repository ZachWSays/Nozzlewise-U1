package app.printdeck.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.printdeck.FoundU1
import app.printdeck.Kind
import app.printdeck.Lan
import app.printdeck.Link
import app.printdeck.NotU1
import app.printdeck.PrinterState
import app.printdeck.R
import app.printdeck.RemoteAccess.Step
import app.printdeck.Unauthorized
import app.printdeck.remote
import app.printdeck.repo
import app.printdeck.tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// The U1 edition's first steps: finding the printer on the home network, and remote access for whoever wants it.

@Composable
fun Welcome(find: () -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp, 40.dp, 20.dp, 20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Image(painterResource(R.drawable.ic_mark), null, Modifier.size(150.dp))
    Text("Nozzlewise for U1", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Text("Watch, control and print to your Snapmaker U1 from your phone.", color = LocalQuiets.current.text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.height(40.dp))
    Panel { PanelTitle("Before you start"); Quiet("Switch your U1 on."); Quiet("Connect this phone to the same Wi-Fi as the printer.") }
    Primary("Find my printer", Modifier.fillMaxWidth(), onClick = find)
    Text("No account needed. Not made by or connected with Snapmaker.", color = LocalQuiets.current.text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
}

/** One step of a list, with its number, or a tick once it is [done]. */
@Composable
private fun Step(n: Int, title: String, text: String, done: Boolean = false) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(28.dp).background(if (done) LocalStateColors.current.good else c.surfaceContainerHighest, CircleShape), Alignment.Center) {
        if (done) Icon(Icons.Outlined.Check, "Done", Modifier.size(18.dp), tint = c.surface) else Text("$n", color = c.onSurface, style = MaterialTheme.typography.labelLarge)
    }
    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); Quiet(text) }
}

/** Searches as soon as it opens. [met] gets the id of the printer that was connected. */
@Composable
fun FindPrinter(snack: SnackbarHostState, back: () -> Unit, met: (String) -> Unit) {
    val repo = LocalContext.current.repo; val lan = repo.lan ?: return; val scope = rememberCoroutineScope()
    val here by lan.here.collectAsState()
    var found by remember { mutableStateOf<List<FoundU1>?>(null) }; var round by remember { mutableStateOf(0) }
    var typing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(round, here?.place) { found = null; found = if (here == null) emptyList() else try { lan.find() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() } }
    Opened(typing) { typing = false }
    FindPage(here != null, found, typing, snack, back, { round++ }, { typing = true }, { scope.launch { met(repo.meet(it)) } }) { address ->
        val host = address.substringAfter("://").substringBefore('/').substringBefore(':'); val port = address.substringAfter("://").substringAfter(':', "").substringBefore('/').toIntOrNull() ?: Lan.PORT
        try { met(repo.meet(Lan.ask(lan.http, host, port))); null }
        catch (e: CancellationException) { throw e } catch (e: Unauthorized) { met(repo.meet(FoundU1(host, port, Lan.MODEL, ""))); null }
        catch (e: NotU1) { e.message } catch (e: Exception) { "Nothing answers at this address. Check the number and that the printer is on." }
    }
}

@Composable
fun FindPage(wifi: Boolean, found: List<FoundU1>?, typing: Boolean, snack: SnackbarHostState, back: () -> Unit, again: () -> Unit, type: () -> Unit, connect: (FoundU1) -> Unit, address: suspend (String) -> String?) = Page("Find my printer", back, snack) {
    val scope = rememberCoroutineScope()
    when {
        !wifi -> Panel { PanelTitle("This phone isn't on Wi-Fi"); Quiet("Connect it to the same Wi-Fi as the printer. The search then starts by itself.") }
        found == null -> Panel { PanelTitle("Looking for your U1"); LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("This takes a few seconds.") }
        found.isEmpty() -> Panel {
            PanelTitle("No U1 found")
            Step(1, "Is it switched on?", "Starting up takes about a minute.")
            Step(2, "Same Wi-Fi?", "Guest networks often keep devices apart.")
            Step(3, "VPN on this phone?", "Switch it off and try again.")
        }
        else -> found.forEach { f -> Panel { Column { PanelTitle(f.name); Quiet(f.host) }; Primary("Connect", Modifier.fillMaxWidth()) { connect(f) } } }
    }
    if (typing || found?.isEmpty() == true && wifi) Panel {
        var text by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var why by remember { mutableStateOf<String?>(null) }
        fun go() { if (busy || text.isBlank()) return; busy = true; why = null; scope.launch { try { why = address(text.trim()) } finally { busy = false } } }
        Column { PanelTitle("Type the address"); Quiet("It's in the network settings on the printer's screen.") }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("192.168.") }, label = { Text("Address") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { go() })
        why?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (text.isNotBlank()) Secondary(if (busy) "Checking" else "Connect", enabled = !busy) { go() }
    }
    if (wifi && found != null) {
        if (found.isEmpty()) Primary("Search again", Modifier.fillMaxWidth(), onClick = again) else Link("Search again", again)
        if (found.isNotEmpty() && !typing) Link("Type the address", type)
    }
}

@Composable
private fun Link(s: String, tap: () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) { TextButton(tap) { Text(s, color = onPage(MaterialTheme.colorScheme.primary)) } }

/** Right after a printer was found. */
@Composable
fun Connected(s: PrinterState, snack: SnackbarHostState, back: () -> Unit, remote: () -> Unit) = Page(s.printer.name, back, snack) {
    val repo = LocalContext.current.repo; val set by repo.settings.collectAsState(); val n = s.snap?.heaters.orEmpty().count { it.tool != null }
    Panel {
        when (s.link) {
            Link.Online -> { Ticked("Connected"); Quiet(stateWord(s) + "." + (if (n > 0) " $n ${if (n == 1) "nozzle" else "nozzles"} found." else "")) }
            Link.NeedsKey -> { PanelTitle("The printer wants a key"); Quiet("Tap Done, then the printer, and Nozzlewise shows how to let this phone in.") }
            Link.Offline -> { PanelTitle("It stopped answering"); Quiet("Nozzlewise keeps trying and will connect by itself.") }
            Link.Connecting -> { PanelTitle("Connecting"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }
    Panel {
        PanelTitle("Tell me when")
        listOf(Kind.Finished to "A print finishes", Kind.Problem to "Something goes wrong", Kind.Paused to "A print pauses").forEach { (k, l) -> Toggle(l, null, k in set.notify) { on -> repo.setSettings(set.copy(notify = if (on) set.notify + k else set.notify - k)) } }
        Quiet("Works while this phone is on your home Wi-Fi.")
    }
    Primary("Done", Modifier.fillMaxWidth(), onClick = back)
    if (s.printer.away.isEmpty()) Link("Set up remote access", remote)
}

@Composable
private fun Ticked(s: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { PanelTitle(s); Icon(Icons.Outlined.Check, null, Modifier.size(22.dp)) }

@Composable
fun RemoteScreen(s: PrinterState, snack: SnackbarHostState, back: () -> Unit) {
    val ctx = LocalContext.current; val r = ctx.remote; val id = s.printer.id
    val step by r.step.collectAsState(); val trouble by r.trouble.collectAsState(); val done by r.done.collectAsState(); val tail by ctx.repo.tail.collectAsState()
    fun open(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { ctx.repo.messages.tryEmit("Install a web browser to sign in") } }
    LaunchedEffect(id) { r.forget(); r.look() }
    val newest by r.newest.collectAsState(); val due = remember(newest, s.printer) { r.due(s.printer) }
    var doing by rememberSaveable { mutableStateOf("install") }; fun go(what: String, password: String? = null) { doing = what; when (what) { "remove" -> r.remove(id, password); "update" -> r.update(id, password); else -> r.install(id, password) } }
    RemotePage(s, step, trouble, done, tail.running, snack, back, { go("install") }, { go("remove") }, { p -> go(doing, p) }, r::stop, ::open, due, doing == "update", { go("update") }) { ctx.repo.endRemote() }
}

/** Everything about remote access on one page, so that it can be left and come back to. [off] ends it on this phone alone. */
@Composable
fun RemotePage(s: PrinterState, step: Step, trouble: String?, done: Int, phone: Boolean, snack: SnackbarHostState, back: () -> Unit, install: () -> Unit, remove: () -> Unit, password: (String) -> Unit, stop: () -> Unit, open: (String) -> Unit, due: String? = null, updating: Boolean = false, update: () -> Unit = {}, off: () -> Unit) = Page("Remote access", back, snack) {
    val on = s.printer.away.isNotEmpty(); val busy = step is Step.Working || step is Step.SignIn; var ask by remember { mutableStateOf(false) }; var askOff by remember { mutableStateOf(false) }
    val good = LocalStateColors.current.good
    if (on && updating && step is Step.Working) Panel {
        PanelTitle("Updating Tailscale"); Text(step.what)
        if (step.percent != null) LinearProgressIndicator({ step.percent / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
        Quiet("Keep Nozzlewise open. Remote access is off for a moment.")
    } else if (on && !busy && step !is Step.Password) {
        if (step is Step.Updated) Panel { Ticked("Updated"); Quiet("The printer has Tailscale ${step.version}. You can turn Root Access off again on its screen.") }
        else if (due != null) Panel {
            PanelTitle("Tailscale $due is available"); Quiet("At home, turn on Root Access on the printer: Settings, Maintenance, Root Access, then Open. Then tap Update. If the new version doesn't connect, the old one comes back by itself.")
            if (updating && trouble != null) Text(trouble, color = MaterialTheme.colorScheme.error)
            Primary("Update", Modifier.fillMaxWidth(), onClick = update)
        }
        Panel {
            if (phone) { Ticked("Ready"); Quiet("You can reach your U1 from anywhere.") } else { PanelTitle("Connecting"); Quiet("This phone isn't connected to Tailscale just now. Nozzlewise keeps trying.") }
            listOf("Printer" to true, "This phone" to phone).forEach { (what, up) -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(what); Text(if (up) (if (what == "Printer") "Set up" else "Connected") else "Not connected", color = if (up) good else LocalStateColors.current.warn) } }
        }
        trouble?.takeIf { !updating || due == null }?.let { Panel { Text(it, color = MaterialTheme.colorScheme.error); if (!updating) Secondary("Try again", onClick = install) } }
        if (step is Step.Done) {
            Panel { PanelTitle("Last step"); Quiet("Turn Root Access off again on the printer's screen. Remote access keeps working.") }
            if (!step.stays) Caution("This firmware offers no way to start it with the printer. After the printer has been off, install it again here.")
        }
        Panel { PanelTitle("Keep it signed in"); Quiet("Tailscale signs devices out after about six months. To prevent that, open your Tailscale admin page, choose the printer, and switch off its key expiry."); Secondary("Open admin page") { open("https://login.tailscale.com/admin/machines") } }
        TextButton({ askOff = true }, Modifier.fillMaxWidth()) { Text("Stop using it on this phone", color = onPage(MaterialTheme.colorScheme.primary)) }
        TextButton({ ask = true }, Modifier.fillMaxWidth()) { Text("Remove from the printer", color = onPage(MaterialTheme.colorScheme.error)) }
    } else {
        if (step is Step.Removed) Panel { Ticked("Removed"); Quiet("The printer is as it was before. You can turn Root Access off again on its screen.") }
        Panel { PanelTitle("Use Nozzlewise away from home"); Quiet("Installs Tailscale, a free private connection, on your printer. Only devices you sign in can use it.") }
        Panel {
            Step(1, "Turn on Root Access", "On the printer: Settings, Maintenance, Root Access, then Open.", done > 0 || busy && step != Step.Working("Checking the printer"))
            Step(2, "Install on the printer", "About a minute. The app does it for you.", done > 0)
            Step(3, "Sign in to Tailscale", "Once for the printer and once for this phone.", done > 2)
        }
        when (step) {
            is Step.Working -> Panel {
                Text(step.what); if (step.percent != null) LinearProgressIndicator({ step.percent / 100f }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                Quiet("Keep Nozzlewise open."); Secondary("Stop", onClick = stop)
            }
            is Step.SignIn -> Panel {
                PanelTitle(if (step.phone) "Now sign in this phone" else "Sign in the printer")
                if (step.approve) Quiet("Your Tailscale network wants an admin to approve new devices. Approve ${if (step.phone) "this phone" else "the printer"} on the admin page, and this goes on by itself.")
                else Quiet(if (step.phone) "Use the same account as for the printer." else "A page opens in your browser. Sign in, or make a free account there, then tap Connect and come back here.")
                Primary(if (step.approve) "Open admin page" else "Sign in to Tailscale", Modifier.fillMaxWidth()) { open(if (step.approve) "https://login.tailscale.com/admin/machines" else step.url) }
                LinearProgressIndicator(Modifier.fillMaxWidth()); Quiet("Waiting for you to sign in."); Secondary("Stop", onClick = stop)
            }
            is Step.Password -> Panel {
                var text by remember { mutableStateOf("") }
                PanelTitle("The printer has its own password"); Quiet(if (step.wrong) "That password wasn't right. Try again." else "Someone changed the password for root on this printer. Enter it here. It's used once and not saved.")
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Password for root") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
                Primary("Continue", Modifier.fillMaxWidth(), enabled = text.isNotEmpty()) { password(text) }
            }
            else -> {
                trouble?.let { Panel { Text(it, color = MaterialTheme.colorScheme.error) } }
                Caution("This changes your printer's software. A firmware update removes it, and you can install it again here.")
                Primary(if (trouble != null) "Try again" else "Install", Modifier.fillMaxWidth(), onClick = install)
            }
        }
    }
    if (ask) Confirm("Remove remote access?", "Takes Tailscale off the printer and ends it on this phone. Root Access has to be on, and the phone on the same Wi-Fi as the printer. Other phones lose remote access too.", "Remove", true, { ask = false }) { remove() }
    if (askOff) Confirm("Stop using it on this phone?", "The printer keeps its remote access for your other devices. This phone then only reaches it at home.", "Stop using it", true, { askOff = false }) { off() }
}

@Composable
private fun Caution(text: String) { val warn = LocalStateColors.current.warn; Panel { Text("Good to know", color = warn, style = MaterialTheme.typography.titleMedium); Text(text, style = MaterialTheme.typography.bodyMedium) } }
