package app.printdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.BackHand
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.printdeck.Alert
import app.printdeck.Choice
import app.printdeck.Until

/** What needs a person, in the middle of the screen on whatever page they are. It takes a tap to close: a slip of the finger beside it shouldn't. */
@Composable
fun Attention(a: Alert, printer: String, more: Int, got: () -> Unit, open: () -> Unit, pause: () -> Unit, fine: () -> Unit, choose: (Choice) -> Unit) =
    Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) { AttentionCard(a, printer, more, got, open, pause, fine, choose) }

@Composable
fun AttentionCard(a: Alert, printer: String, more: Int, got: () -> Unit, open: () -> Unit, pause: () -> Unit, fine: () -> Unit, choose: (Choice) -> Unit) {
    val c = MaterialTheme.colorScheme; val calm = a.until == Until.Pulled || a.until == Until.Prompt || a.until == Until.Resumed
    Surface(Modifier.fillMaxWidth().widthIn(max = 480.dp), corner(1.3f), c.surfaceContainerHigh, c.onSurface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(76.dp).background(if (calm) c.primaryContainer else c.errorContainer, CircleShape), Alignment.Center) {
                Icon(when (a.until) { Until.Pulled -> Icons.Outlined.BackHand; Until.Prompt -> Icons.AutoMirrored.Outlined.HelpOutline; Until.Resumed -> Icons.Outlined.Pause; else -> Icons.Outlined.WarningAmber }, null, Modifier.size(40.dp), if (calm) c.onPrimaryContainer else c.onErrorContainer)
            }
            Text(printer, color = c.onSurfaceVariant, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(a.title, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            if (a.text.isNotBlank()) Text(a.text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
                val wide = Modifier.fillMaxWidth()
                when {
                    a.until == Until.Prompt -> { a.choices.forEach { Primary(it.label, wide) { choose(it) } }; Secondary("Close", wide, onClick = got) }
                    a.camera -> { Primary("Open printer", wide, onClick = open); Secondary("Pause print", wide, onClick = pause); Secondary("It's fine", wide, onClick = fine) }
                    a.offerPause -> { Primary("Pause print", wide, onClick = pause); Secondary("Keep printing", wide, onClick = got) }
                    a.until == Until.Pulled -> Primary("Got it", wide, onClick = got)
                    else -> { Primary("Got it", wide, onClick = got); Secondary("Open printer", wide, onClick = open) }
                }
            }
            if (more > 0) Text(if (more == 1) "One more after this" else "$more more after this", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
