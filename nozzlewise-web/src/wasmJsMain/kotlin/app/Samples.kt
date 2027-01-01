package app.printdeck.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.printdeck.Web
import app.printdeck.slicer
import kotlinx.coroutines.launch

class Sampled(val file: String, val name: String, val about: String) { companion object { fun find(file: String) = ALL.find { it.file == file } } }
private val ALL = listOf(
    Sampled("planter", "Twisted planter", "2 colors. A good one to start with."), Sampled("ball", "Patchwork ball", "3 colors, one for each patch."), Sampled("owl", "Little owl", "One color, for you to paint."),
    Sampled("hook", "Wall hook", "Its arms hang over, so it needs supports."), Sampled("boat", "3DBenchy", "The little boat that everyone prints."), Sampled("egg", "Striped egg", "2 colors, and a small foot."),
    Sampled("vase", "Ripple vase", "For vase mode, under Advanced."), Sampled("knob", "Star knob", "Small and quick."),
)

/** In place of 3Drop, which is a browser with the real model sites and can't be shown inside a web page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Samples(tabs: @Composable () -> Unit, opened: () -> Unit) {
    val slicer = LocalContext.current.slicer; val scope = rememberCoroutineScope(); var wait by remember { mutableStateOf<String?>(null) }
    Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar({ Text("3Drop") }, colors = barColors()) }, bottomBar = tabs) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                Text("The real app doesn't look like this", style = MaterialTheme.typography.titleMedium)
                Text("There, this tab is a web browser. It opens 3Drop, which searches several model sites at once, and what you download goes straight to the slicer. A web page can't do that, so here are a few models to try.", style = MaterialTheme.typography.bodyMedium)
            } }
            ALL.forEach { m ->
                Card({ if (wait == null) { wait = m.file; scope.launch { try { val b = Web.bytes("models/${m.file}.bin"); slicer.open(Uri("${m.name}.3mf", b)); opened() } catch (e: java.io.IOException) { wait = null } } } }, Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(m.name, style = MaterialTheme.typography.titleMedium); Text(if (wait == m.file) "Opening…" else m.about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            }
        }
    }
}
