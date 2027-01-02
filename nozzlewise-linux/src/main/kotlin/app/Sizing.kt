package app.printdeck

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.FrameWindowScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.printdeck.ui.Panel
import app.printdeck.ui.PanelTitle
import app.printdeck.ui.Quiet
import java.awt.Toolkit
import kotlin.math.roundToInt

/**
 * How large everything is drawn. On Wayland the desktop leaves it to a program like this one to enlarge itself on a sharp screen, and Java only
 * does so when GDK_SCALE is set. The desktop tells it as the dots per inch for text, 96 being the usual size: GNOME and Cinnamon in the settings
 * they pass to every program (XSETTINGS), KDE in the screen's resources. A larger text size set there counts too.
 */
object Sizing {
    val CHOICES = listOf(100, 125, 150, 175, 200, 250)
    private const val DPI = "gnome.Xft/DPI"
    /** What the desktop asks for, in percent. It can change while the app runs. */
    var desktop by mutableStateOf(100); private set
    /** The owner's own choice in percent, or 0 to follow the desktop. */
    var own by mutableStateOf(0); private set
    val percent get() = if (own > 0) own else desktop
    private var save: (Int) -> Unit = {}

    /** From a number of dots per inch. Never smaller than usual, and in steps of 5, as a hair more or less only blurs. */
    fun percent(dpi: Double?) = if (dpi == null || dpi.isNaN()) 100 else (dpi / 96 * 20).roundToInt().coerceIn(20, 80) * 5
    /** The line Xft.dpi in the screen's resources. */
    fun resource(all: String?): Double? = all?.lineSequence()?.firstOrNull { it.startsWith("Xft.dpi:") }?.substringAfter(':')?.trim()?.toDoubleOrNull()

    /** Before the first window opens. */
    fun start(own: Int, save: (Int) -> Unit) {
        this.own = own.takeIf { it in CHOICES } ?: 0; this.save = save
        if (WINDOWS) return look(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration)
        runCatching { val t = Toolkit.getDefaultToolkit(); desktop = percent(said(t.getDesktopProperty(DPI)) ?: resource(resources())); t.addPropertyChangeListener(DPI) { e -> said(e.newValue)?.let { java.awt.EventQueue.invokeLater { desktop = percent(it) } } } }
            .onFailure { android.util.Log.w("PrintDeck", "The desktop's scaling isn't known", it) }
    }
    /** Windows tells it for each screen, and Java passes it on. */
    fun look(c: java.awt.GraphicsConfiguration?) { if (WINDOWS && c != null) desktop = percent(c.defaultTransform.scaleX * 96) }
    private fun said(v: Any?) = (v as? Int)?.takeIf { it > 0 }?.let { it / 1024.0 }
    private fun resources(): String? = runCatching {
        val k = Class.forName("sun.awt.X11.XToolkit"); val root = k.getDeclaredMethod("getDefaultRootWindow").apply { isAccessible = true }.invoke(null) as Long
        val a = Class.forName("sun.awt.X11.XAtom"); val atom = a.getDeclaredMethod("get", String::class.java).apply { isAccessible = true }.invoke(null, "RESOURCE_MANAGER")
        a.getDeclaredMethod("getProperty", Long::class.java).apply { isAccessible = true }.invoke(atom, root) as String?
    }.getOrNull()

    fun choose(p: Int) { own = p; save(p) }
}

/** Everything in a window at the size of [Sizing], whatever Java itself makes of the screen, and open to [Fingers]. */
@Composable
fun FrameWindowScope.Sized(content: @Composable () -> Unit) {
    LaunchedEffect(window) { try { while (!window.isShowing) delay(50); if (WINDOWS) { Sizing.look(window.graphicsConfiguration); window.addPropertyChangeListener("graphicsConfiguration") { Sizing.look(window.graphicsConfiguration) } } else Fingers.on(window); awaitCancellation() } finally { Fingers.off(window) } }
    val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(Sizing.percent / 100f, d.fontScale), content = content)
}

/** In Appearance. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SizePanel() = Panel {
    PanelTitle("Size")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(0) + Sizing.CHOICES).forEach { p -> FilterChip(Sizing.own == p, { Sizing.choose(p) }, { Text(if (p == 0) "Automatic" else "$p%") }) }
    }
    Quiet(if (Sizing.own == 0) if (WINDOWS) "Follows the scale of your screen in Windows, now ${Sizing.desktop}%." else "Follows your desktop's scaling and text size, now ${Sizing.desktop}%." else "Your desktop asks for ${Sizing.desktop}%.")
}
