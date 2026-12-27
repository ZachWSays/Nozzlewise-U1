package app.printdeck.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.printdeck.BuildConfig
import app.printdeck.Parcel
import app.printdeck.Release
import app.printdeck.Releases
import app.printdeck.SliceState
import app.printdeck.Updater.Step
import app.printdeck.repo
import app.printdeck.slicer
import app.printdeck.updater

@Composable
fun UpdatesLink(open: () -> Unit) = Panel(Modifier.clip(corner()).clickable(onClick = open)) { PanelTitle("Check for updates"); Quiet("This is Nozzlewise ${BuildConfig.VERSION_NAME}") }

@Composable
fun UpdatesScreen(snack: SnackbarHostState, back: () -> Unit) {
    val ctx = LocalContext.current; val u = ctx.updater
    val step by u.step.collectAsStateWithLifecycle(); val trouble by u.trouble.collectAsStateWithLifecycle(); val key by u.key.collectAsStateWithLifecycle()
    val slice by ctx.slicer.state.collectAsStateWithLifecycle(); val parcel by ctx.repo.parcel.collectAsStateWithLifecycle()
    var typed by remember { mutableStateOf("") }; var forget by remember { mutableStateOf(false) }; var wanted by remember { mutableStateOf<Release?>(null) }
    LaunchedEffect(Unit) { if (u.step.value.let { it is Step.Idle || it is Step.Newest }) u.check() }
    val permit = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val r = wanted; wanted = null; if (r != null) { if (u.allowed) u.install(r) else u.trouble.value = "Android needs \"Allow from this source\" to be on for Nozzlewise before it can install an update." }
    }
    fun install(r: Release) { if (u.allowed) u.install(r) else { wanted = r; permit.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))) } }

    Page("Updates", back, snack) {
        Panel {
            PanelTitle("Nozzlewise ${BuildConfig.VERSION_NAME}")
            when (val s = step) {
                Step.Idle -> Unit
                Step.Checking -> { Text("Looking on GitHub"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                Step.Newest -> Text("This is the newest version.")
                is Step.Found -> {
                    Text("Version ${s.r.version} is available, %.0f MB.".format(s.r.bytes / 1e6))
                    if (s.r.notes.isNotEmpty()) Quiet(s.r.notes)
                    // Installing ends the app, and with it whatever it is in the middle of.
                    val busy = when { slice is SliceState.Working -> "A slice is running. Let it finish first."; parcel is Parcel.Going -> "A file is being sent to a printer. Let it finish first."; else -> null }
                    Primary("Download and install", Modifier.fillMaxWidth(), busy == null) { install(s.r) }
                    Quiet(busy ?: "Your printers, presets and settings stay. A print that is running isn't affected. Nozzlewise closes while Android installs it, and watching starts again by itself.")
                }
                is Step.Getting -> { Text("Downloading ${s.r.version}, ${s.percent}%"); LinearProgressIndicator({ s.percent / 100f }, Modifier.fillMaxWidth()); Secondary("Stop") { u.stop() } }
                is Step.Installing -> { Text("Android is installing ${s.r.version}. It asks you first."); LinearProgressIndicator(Modifier.fillMaxWidth()); Secondary("Ask again", Modifier.fillMaxWidth()) { u.step.value = Step.Found(s.r); u.install(s.r) } }
            }
            trouble?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (step is Step.Idle || step is Step.Newest || step is Step.Found) Secondary("Check again", Modifier.fillMaxWidth()) { u.check() }
        }
        if (u.open) Panel { val tells by u.tells.collectAsStateWithLifecycle(); Toggle("Tell me about new versions", "Looks every few hours, also when Nozzlewise is closed, and sends a notification", tells) { u.tell(it) } }
        if (!BuildConfig.U1) Panel {
            PanelTitle("GitHub access key")
            if (key.isEmpty()) {
                Quiet("Nozzlewise's repository is private, so GitHub wants a key before it shows the releases. The button below opens the page for making one. Under \"Repository access\" pick \"Only select repositories\" and choose Nozzlewise, set how long the key should last, and make it. It can only read that one repository.")
                Secondary("Make a key on GitHub", Modifier.fillMaxWidth()) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Releases.NEW_KEY))) } }
                OutlinedTextField(typed, { typed = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Access key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
                Primary("Use this key", Modifier.fillMaxWidth(), typed.isNotEmpty() && typed.all { it in '!'..'~' } && step !is Step.Checking) { u.check(typed) }
            } else {
                Quiet("A key is saved on this phone. It's only ever sent to GitHub.")
                Secondary("Remove the key", danger = true) { forget = true }
            }
        }
    }
    if (forget) Confirm("Remove the access key?", "Nozzlewise can't look for updates until you enter one again. To make the key itself useless, delete it on GitHub too.", "Remove key", true, { forget = false }) { typed = ""; u.forget() }
}
