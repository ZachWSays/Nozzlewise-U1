package app.printdeck.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.printdeck.Backup
import app.printdeck.repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupPanel(snack: SnackbarHostState) {
    val ctx = LocalContext.current; val repo = ctx.repo; val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<Backup.Saved?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { to ->
        if (to != null) scope.launch {
            val r = runCatching { val text = repo.backup(); withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) } } }
            snack.showSnackbar(if (r.isSuccess) "Backup saved" else "Couldn't save the backup")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) scope.launch {
            try { found = withContext(Dispatchers.IO) { Backup.read((ctx.contentResolver.openInputStream(from) ?: throw IOException()).use { s -> val b = s.readBytes(); String(b, Charsets.UTF_8) }) }
            } catch (e: Backup.Trouble) { snack.showSnackbar(e.message!!) } catch (e: IOException) { snack.showSnackbar("Couldn't read this file") } catch (e: SecurityException) { snack.showSnackbar("Android wouldn't let Nozzlewise read this file") }
        }
    }
    Panel {
        PanelTitle("Backup")
        Quiet("Puts your printers, slicing presets, alerts and colours in one file, for another phone or a new one. Your own background picture isn't in it. Keys and passwords aren't in it: ${if (app.printdeck.BuildConfig.U1) "set up remote access again on the other phone, if you use it." else "on the other phone you sign in to Tailscale and enter those again."}")
        Secondary("Save a backup", Modifier.fillMaxWidth()) { save.launch("Nozzlewise backup ${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())}.json") }
        Secondary("Restore a backup", Modifier.fillMaxWidth()) { open.launch(arrayOf("*/*")) }
    }
    found?.let { b ->
        val day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(b.at))
        Confirm("Restore this backup?", "It's from $day and has ${b.printers.size} ${if (b.printers.size == 1) "printer" else "printers"} and presets for ${b.presets.size}. They replace the printers, presets, alerts and colours on this phone. Keys saved on this phone stay. Nothing changes on the printers.", "Restore", true, { found = null }) {
            scope.launch { snack.showSnackbar(try { repo.restore(b); "Backup restored" } catch (e: IOException) { "Couldn't restore it: ${e.message}" }) }
        }
    }
}
