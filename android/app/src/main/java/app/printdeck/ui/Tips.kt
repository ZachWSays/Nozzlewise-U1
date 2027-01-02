package app.printdeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.printdeck.BuildConfig

private class Tip(val icon: ImageVector, val title: String, val text: String)

/** What can't be seen by looking at the screen. The same list is in both README files. */
private val TIPS = listOf(
    "Printers" to listOfNotNull(
        Tip(Icons.Outlined.TouchApp, "Hold a printer in the list", if (BuildConfig.U1) "For updates, print history, maintenance, settings and remote access." else "For updates, print history, maintenance, settings and power."),
        Tip(Icons.Outlined.Palette, if (BuildConfig.U1) "Tap a toolhead" else "Tap a U1 toolhead", "To set its filament, color, temperature and nozzle size, or to load and unload it. With Spoolman on the paxx12 firmware, also to choose its spool."),
        Tip(Icons.Outlined.Straighten, if (BuildConfig.U1) "Calibrate the printer" else "Calibrate the U1", "In the menu at the top right of its page, or in the list's own menu. The app says which ones run by themselves and which need you."),
        if (BuildConfig.U1) null else Tip(Icons.Outlined.Palette, "Tap Loaded filament", "On the Creator Pro, to say which filament and color is in it."),
        Tip(Icons.Outlined.SwapHoriz, if (BuildConfig.U1) "Print with other nozzles" else "Print with other U1 nozzles", "In the window before a print starts, tap the nozzle beside a color. It is for that print only, and nothing has to be sliced again."),
        Tip(Icons.Outlined.Fullscreen, "Tap the video", "For the full screen button. Zoom with two fingers, or tap twice."),
        Tip(Icons.Outlined.ViewInAr, "Tap 3D print on the video", "To watch the print grow in 3D, with the nozzle at work. Drag to turn it, and use the slider to look back at earlier layers."),
        Tip(Icons.Outlined.Block, "Tap Skip objects during a print", "To leave out one part that failed. The rest keeps printing."),
        Tip(Icons.Outlined.DashboardCustomize, "Tap the grid button on a printer's page", "To move its boxes by their dots, and to make them half or full width by the bar on their edge."),
    ),
    "Models and slicing" to listOf(
        Tip(Icons.Outlined.Shield, "Tap the shield in the 3Drop tab", "To show ads again, if a page doesn't work without them. They are blocked from the start."),
        Tip(Icons.Outlined.Download, "Download a whole kit", "Get every part in the 3Drop tab, one by one or as a ZIP. Then tap Choose and tick the ones for this plate."),
        Tip(Icons.Outlined.ViewInAr, "Drag with one finger", "With Look on, it turns the view. With Move on, it moves a model or the prime tower. Arrange spaces them all neatly again."),
        Tip(Icons.Outlined.ZoomOutMap, "Use two fingers", "To zoom and slide the view at any time."),
        Tip(Icons.Outlined.OpenWith, "Tap Lay on a face", "Then tap the side of the model that should sit on the bed."),
        Tip(Icons.Outlined.ContentCut, "Cut a model in two", "Tap Cut under the model's size. It can add pins and holes, so the halves line up when you put them back together."),
        Tip(Icons.Outlined.Category, "Change only part of a model", "Tap Modifiers beside Cut. Put a shape over the part, then give it more infill or walls, another filament, a hole, or its own supports."),
        Tip(Icons.Outlined.Science, "Print a calibration", "Under Calibration prints in the Slice tab, or with Tune beside a filament of your own. Tap the part that came out best and the app saves it for that filament."),
        Tip(Icons.Outlined.AddCircle, "Add your own filament", "In the list where you choose one, tap Add filament. Give it any name and say which one it is closest to. You can rename or delete it there too."),
        Tip(Icons.Outlined.Palette, "Color the layers by speed or heat", "After slicing, tap Color by to see the speed, flow, temperature, fan, layer time and more of every line."),
        Tip(Icons.Outlined.Tune, "Speed, temperature and surface", "They are under Advanced settings in the Slice tab, with ironing, fuzzy skin and vase mode. Your presets stay as they are."),
        Tip(Icons.Outlined.Brush, "Paint supports", "Open Supports in the Slice tab with Normal or Tree on. Blue gets a support, red never does. Fill a whole face with one tap."),
        Tip(Icons.Outlined.FormatColorFill, "Paint colors", "On a U1, under Print with in the Slice tab. Paint the model with your loaded spools, by brush or a whole face at a time."),
        Tip(Icons.Outlined.Palette, "Mix a color", "On a U1, open a color's nozzle list in the Slice tab. Two or three spools take turns layer by layer to look like a new color."),
        Tip(Icons.Outlined.Share, "Share a model to Nozzlewise", "From your files or another app, and it opens in the Slice tab."),
    ),
    "Around the app" to listOf(
        Tip(Icons.Outlined.Vibration, "When the printer needs you", "A window comes up in the middle of the screen, and a notification if the app is closed."),
        Tip(Icons.Outlined.Widgets, "Put your printer on the home screen", "Hold an empty spot there, choose Widgets, then Nozzlewise."),
    ),
)

@Composable
fun TipsLink(open: () -> Unit) = Panel(Modifier.clip(corner()).clickable(onClick = open)) { PanelTitle("Tips"); Quiet("What to tap and what to hold") }

@Composable
fun TipsScreen(snack: SnackbarHostState, back: () -> Unit) = Page("Tips", back, snack) {
    TIPS.forEach { (part, tips) ->
        Panel {
            PanelTitle(part)
            tips.forEach { t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(16.dp)) {
                    Icon(t.icon, null, Modifier.padding(top = 2.dp).size(26.dp), MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) { Text(t.title, style = MaterialTheme.typography.bodyLarge); Quiet(t.text) }
                }
            }
        }
    }
}

/** On the first screen, until it is tapped away or the person has held a printer. */
@Composable
fun HoldHint(got: () -> Unit, tips: () -> Unit) = OnBox { Panel {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(Icons.Outlined.TouchApp, null, Modifier.size(30.dp), MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) { PanelTitle("Hold your printer for more"); Quiet("Updates, print history, maintenance and settings.") }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.End) { TextButton(tips) { Text("See all tips") }; TextButton(got) { Text("Got it") } }
} }
