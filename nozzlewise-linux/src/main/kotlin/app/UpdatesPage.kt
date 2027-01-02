package app.printdeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.printdeck.BuildConfig
import app.printdeck.Desk
import app.printdeck.Menu
import app.printdeck.Pack
import app.printdeck.Parcel
import app.printdeck.Releases
import app.printdeck.SliceState
import app.printdeck.Updater
import app.printdeck.Updater.Step
import app.printdeck.repo
import app.printdeck.SYSTEM
import app.printdeck.WINDOWS
import app.printdeck.slicer
import app.printdeck.updater

@Composable
fun UpdatesLink(open: () -> Unit) = Panel(Modifier.clip(corner()).clickable(onClick = open)) { PanelTitle("Check for updates"); Quiet("This is Nozzlewise ${BuildConfig.VERSION_NAME} for $SYSTEM") }

/** The phone's page, with what differs on a computer. */
@Composable
fun UpdatesScreen(snack: SnackbarHostState, back: () -> Unit) {
    val ctx = LocalContext.current; val u = ctx.updater
    val step by u.step.collectAsState(); val trouble by u.trouble.collectAsState(); val key by u.key.collectAsState(); val tells by u.tells.collectAsState()
    val slice by ctx.slicer.state.collectAsState(); val parcel by ctx.repo.parcel.collectAsState(); val tuning by ctx.repo.calibrating.collectAsState()
    var typed by remember { mutableStateOf("") }; var forget by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (u.open && u.step.value.let { it is Step.Idle || it is Step.Newest }) u.check() }
    // The app ends to become the new one, and with it whatever it is in the middle of.
    fun busy() = when { ctx.slicer.state.value is SliceState.Working -> "A slice is running. Let it finish first."; ctx.repo.parcel.value is Parcel.Going -> "A file is being sent to a printer. Let it finish first."; ctx.repo.calibrating.value.isNotEmpty() -> "A printer is calibrating. Let it finish first."; else -> null }
    val wait = remember(slice, parcel, tuning) { busy() }

    Page("Updates", back, snack) {
        Panel {
            PanelTitle("Nozzlewise ${BuildConfig.VERSION_NAME} for $SYSTEM")
            when (val s = step) {
                Step.Idle -> if (!u.open) Quiet("It can look for new versions once you give it a GitHub access key, below.")
                Step.Checking -> Text("Looking on GitHub")
                Step.Newest -> Text("This is the newest version.")
                is Step.Found -> {
                    Text("Version ${s.r.version} is available, %.0f MB.".format(s.r.bytes / 1e6))
                    if (s.r.notes.isNotEmpty()) Quiet(s.r.notes)
                    Primary("Download and install", Modifier.fillMaxWidth(), wait == null) { u.install(s.r) { busy() == null } }
                    Quiet(wait ?: (if (WINDOWS) "Windows won't ask for anything." else if (Pack.here == Pack.AppImage) "It takes the place of the file you started." else "Your computer asks for your password, then installs it.") + " Nozzlewise closes and opens again by itself. Your printers, presets and settings stay, and a print that is running isn't affected.")
                }
                is Step.Getting -> { Text("Downloading ${s.r.version}, ${s.percent}%"); LinearProgressIndicator({ s.percent / 100f }, Modifier.fillMaxWidth()); Secondary("Stop") { u.stop() } }
                is Step.Installing -> { Text("Installing ${s.r.version}"); if (!WINDOWS && Pack.here != Pack.AppImage) Quiet("Enter your password in the window your computer opens. After that it takes a minute.") }
                is Step.Done -> { Text(if (WINDOWS) "Version ${s.r.version} is ready. It goes in when Nozzlewise restarts." else "Version ${s.r.version} is installed."); Primary("Restart Nozzlewise", Modifier.fillMaxWidth(), wait == null) { Updater.restart() }; wait?.let { Quiet(it) } }
            }
            trouble?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (u.open && (step is Step.Idle || step is Step.Newest || step is Step.Found)) Secondary("Check again", Modifier.fillMaxWidth()) { u.check() }
            Secondary("See the downloads", Modifier.fillMaxWidth()) { Desk.browse(Updater.PAGE) }
        }
        if (u.open) Panel { Toggle("Tell me about new versions", "Looks every few hours while Nozzlewise runs, also when its window is closed, and sends a notification", tells) { u.tell(it) } }
        if (Pack.here == Pack.AppImage) MenuPanel()
        if (!BuildConfig.U1) Panel {
            PanelTitle("GitHub access key")
            if (key.isEmpty()) {
                Quiet("Nozzlewise's repository is private, so GitHub wants a key before it shows the releases. The button below opens the page for making one. Under \"Repository access\" pick \"Only select repositories\" and choose Nozzlewise, set how long the key should last, and make it. It can only read that one repository.")
                Secondary("Make a key on GitHub", Modifier.fillMaxWidth()) { Desk.browse(Releases.NEW_KEY) }
                OutlinedTextField(typed, { typed = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Access key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Primary("Use this key", Modifier.fillMaxWidth(), typed.isNotEmpty() && typed.all { it in '!'..'~' } && step !is Step.Checking) { u.check(typed) }
            } else {
                Quiet("A key is saved on this computer. It's only ever sent to GitHub.")
                Secondary("Remove the key", danger = true) { forget = true }
            }
        }
    }
    if (forget) Confirm("Remove the access key?", "Nozzlewise can't look for updates until you enter one again. To make the key itself useless, delete it on GitHub too.", "Remove key", true, { forget = false }) { typed = ""; u.forget() }
}

/** An AppImage is one file that nothing on the computer knows of. This puts it in the applications menu, for this person only. */
@Composable
private fun MenuPanel() {
    var there by remember { mutableStateOf(Menu.there()) }; var why by remember { mutableStateOf<String?>(null) }
    Panel {
        PanelTitle("Applications menu"); Quiet(if (there) "Nozzlewise is in your applications menu. If you move or rename its file, open it once from there." else "Put Nozzlewise in your applications menu, so that you don't have to look for its file. Keep the file where it is.")
        why?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (there) Secondary("Take it out of the menu", Modifier.fillMaxWidth()) { Menu.remove(); there = Menu.there() } else Secondary("Put it in the menu", Modifier.fillMaxWidth()) { why = Menu.add(); there = Menu.there() }
    }
}
