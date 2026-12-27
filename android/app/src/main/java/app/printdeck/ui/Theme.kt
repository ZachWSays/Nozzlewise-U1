package app.printdeck.ui

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Size
import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.printdeck.Look
import app.printdeck.Palette
import app.printdeck.Tint
import app.printdeck.R

/** Aubergine and filament tan. State colours are separate so the accent never doubles as a warning. */
private val Dark = darkColorScheme(
    primary = Color(0xFFE4CDA4), onPrimary = Color(0xFF33211A), secondary = Color(0xFFE4CDA4), onSecondary = Color(0xFF33211A), secondaryContainer = Color(0xFF4A375C), onSecondaryContainer = Color(0xFFF3EAF8),
    background = Color(0xFF1E1429), onBackground = Color(0xFFF3EBF7), surface = Color(0xFF1E1429), onSurface = Color(0xFFF3EBF7),
    surfaceVariant = Color(0xFF3A2A49), onSurfaceVariant = Color(0xFFBFAFCB), outline = Color(0xFF6D5A7E), outlineVariant = Color(0xFF453455),
    surfaceContainerLow = Color(0xFF281C35), surfaceContainer = Color(0xFF2B1F39), surfaceContainerHigh = Color(0xFF342644), surfaceContainerHighest = Color(0xFF3E2E50),
    error = Color(0xFFFF8A75), onError = Color(0xFF3B0C05), errorContainer = Color(0xFF64251C), onErrorContainer = Color(0xFFFFDAD2),
)
private val Light = lightColorScheme(
    primary = Color(0xFF6B4632), onPrimary = Color(0xFFFFF7EA), secondary = Color(0xFF6B4632), onSecondary = Color(0xFFFFF7EA), secondaryContainer = Color(0xFFDDCFE8), onSecondaryContainer = Color(0xFF2A1B38),
    background = Color(0xFFF1ECF6), onBackground = Color(0xFF25182F), surface = Color(0xFFF1ECF6), onSurface = Color(0xFF25182F),
    surfaceVariant = Color(0xFFDFD4E8), onSurfaceVariant = Color(0xFF63526F), outline = Color(0xFF8C7A99), outlineVariant = Color(0xFFD0C2DB),
    surfaceContainerLow = Color(0xFFFBF8FD), surfaceContainer = Color(0xFFFBF8FD), surfaceContainerHigh = Color(0xFFE9E0F0), surfaceContainerHighest = Color(0xFFDFD4E8),
    error = Color(0xFFB3301F), onError = Color.White, errorContainer = Color(0xFFFFDAD2), onErrorContainer = Color(0xFF5B150B),
)

data class StateColors(val good: Color, val warn: Color)
val LocalStateColors = staticCompositionLocalOf { StateColors(Color.Green, Color.Yellow) }

/** Secondary text and accent for whatever is behind them: the page, or a box on it. */
data class Quiets(val text: Color, val accent: Color)
val LocalQuiets = compositionLocalOf { Quiets(Color.Gray, Color.Gray) }
val LocalLook = compositionLocalOf { Look() }
fun rgb(c: Int) = Color(0xFF000000.toInt() or c)

/** Corner radius for boxes ([part] = 1) and smaller things inside them, all following the one slider. */
@Composable
fun corner(part: Float = 1f): CornerBasedShape = LocalLook.current.let { val r = CornerSize((it.corner * part).dp); if (it.arcade) PixelCorners(r, r, r, r) else RoundedCornerShape(r) }
@Composable
fun buttonCorner(): CornerBasedShape = if (LocalLook.current.material) RoundedCornerShape(50) else corner(0.7f)

/** [c] adjusted to stay readable straight on the page, which can be light while boxes are dark or the other way round. */
@Composable
fun onPage(c: Color): Color = Color(0xFF000000.toInt() or (MaterialTheme.colorScheme.background.toArgb() and 0xFFFFFF).let { b -> LocalLook.current.behind(b)?.let { Tint.readable(c.toArgb() and 0xFFFFFF, 4.0, b, it) } ?: Tint.readable(c.toArgb() and 0xFFFFFF, 4.0, b) })

/** Colours for anything drawn on a box. */
@Composable
fun OnBox(content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides c.onSurface, LocalQuiets provides Quiets(c.onSurfaceVariant, c.primary), content = content)
}

@OptIn(ExperimentalTextApi::class)
private fun variable(id: Int) = FontFamily(listOf(400, 500, 600, 700).map { Font(id, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

class AppFont(val id: String, val name: String, val scale: Float, val family: FontFamily, /** For the larger text. */ val title: FontFamily = family, /** How much larger that has to be to look the same size. */ val grow: Float = 1f)
val FONTS = listOf(
    AppFont("barlow", "Barlow", 1f, FontFamily(Font(R.font.barlow_regular), Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold), Font(R.font.barlow_bold, FontWeight.Bold))),
    AppFont("phone", "Phone default", 0.96f, FontFamily.Default),
    AppFont("atkinson", "Atkinson", 0.98f, variable(R.font.atkinson)),
    AppFont("nunito", "Nunito", 0.97f, variable(R.font.nunito)),
    AppFont("space", "Space Grotesk", 0.95f, variable(R.font.space_grotesk)),
    AppFont("oxanium", "Oxanium", 0.98f, variable(R.font.oxanium)),
    AppFont("bitter", "Bitter", 0.93f, variable(R.font.bitter)),
    AppFont("mono", "JetBrains Mono", 0.86f, variable(R.font.jetbrains_mono)),
    AppFont(app.printdeck.Seventies.FONT, "Groovy", 0.97f, variable(R.font.nunito), FontFamily(Font(R.font.caprasimo, FontWeight.SemiBold))),
    AppFont(app.printdeck.Island.FONT, "Cosy", 0.98f, variable(R.font.nunito), variable(R.font.fredoka)),
    AppFont(app.printdeck.Arcade.FONT, "Pixel", 1f, variable(R.font.space_grotesk), FontFamily(Font(R.font.jersey, FontWeight.SemiBold)), 1.16f),
    AppFont(app.printdeck.Quest.FONT, "Legend", 1f, variable(R.font.nunito), variable(R.font.cinzel)),
)

private fun typography(f: AppFont, light: Boolean): Typography {
    fun t(size: Int, line: Int, weight: FontWeight) = (if (light && weight == FontWeight.SemiBold) FontWeight.Medium else weight).let { w -> TextStyle(fontFamily = if (size >= 18) f.title else f.family, fontSize = (size * f.scale * if (size >= 18) f.grow else 1f).sp, lineHeight = line.sp, fontWeight = w, fontFeatureSettings = "tnum") }
    return Typography(
        displayLarge = t(64, 64, FontWeight.SemiBold), displayMedium = t(44, 46, FontWeight.SemiBold), headlineMedium = t(28, 33, FontWeight.SemiBold), headlineSmall = t(24, 29, FontWeight.SemiBold),
        titleLarge = t(22, 27, FontWeight.SemiBold), titleMedium = t(18, 23, FontWeight.SemiBold), titleSmall = t(16, 21, FontWeight.SemiBold),
        bodyLarge = t(17, 25, FontWeight.Normal), bodyMedium = t(16, 22, FontWeight.Normal), bodySmall = t(14, 19, FontWeight.Normal),
        labelLarge = t(16, 20, FontWeight.SemiBold), labelMedium = t(14, 18, FontWeight.Medium), labelSmall = t(13, 16, FontWeight.Medium),
    )
}

private fun scheme(p: Palette): ColorScheme = (if (p.boxLight) Light else Dark).copy(
    primary = rgb(p.accent), onPrimary = rgb(p.onAccent), secondary = rgb(p.accent), onSecondary = rgb(p.onAccent), secondaryContainer = rgb(p.soft), onSecondaryContainer = rgb(p.onSoft),
    background = rgb(p.background), onBackground = rgb(p.onBackground), surface = rgb(p.box), onSurface = rgb(p.onBox), surfaceVariant = rgb(p.raisedMore), onSurfaceVariant = rgb(p.quiet),
    outline = rgb(p.outline), outlineVariant = rgb(p.line), surfaceContainerLow = rgb(p.box), surfaceContainer = rgb(p.box), surfaceContainerHigh = rgb(p.raised), surfaceContainerHighest = rgb(p.raisedMore),
    inverseSurface = rgb(p.onBox), inverseOnSurface = rgb(p.box),
)

@Composable
fun PrintDeckTheme(look: Look, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = remember(look, dark) { Palette.of(look, dark) }
    val colors = remember(p) { if (look.plain) (if (dark) Dark else Light) else if (look.material && Look.THEMES.any { it.second.sameColors(look) }) (if (p.boxLight) lightColorScheme() else darkColorScheme()) else scheme(p).let { if (look.vice) it.copy(errorContainer = Color(0xFF7A1238), onErrorContainer = Color(0xFFFFDCE6)) else if (look.seventies) it.copy(errorContainer = Color(0xFF8E2F12), onErrorContainer = Color(0xFFFFEBDD)) else if (look.bean) it.copy(secondaryContainer = rgb(app.printdeck.Bean.BUTTON), onSecondaryContainer = rgb(p.onBox), errorContainer = Color(0xFF8A2430), onErrorContainer = Color(0xFFFFE3E0)) else if (look.arcade) it.copy(errorContainer = Color(0xFF8E1C4A), onErrorContainer = Color(0xFFFFE1EA)) else if (look.glass) it.copy(errorContainer = Color(0xFF8C1D22), onErrorContainer = Color.White) else it } }
    val type = remember(look.font, look.material) { typography(FONTS.find { it.id == look.font } ?: FONTS[0], look.material) }
    val r = look.corner / 20f
    val shapes = remember(r) { Shapes(RoundedCornerShape((4 * r).dp), RoundedCornerShape((8 * r).dp), RoundedCornerShape((12 * r).dp), RoundedCornerShape((16 * r).dp), RoundedCornerShape((28 * r).dp)) }
    val s = if (look.vice && !p.boxLight) StateColors(Color(0xFF5FF0D8), Color(0xFFFFC46B)) else if (look.seventies && !p.boxLight) StateColors(Color(0xFFB9C65A), Color(0xFFF39A5B)) else if (look.bean && !p.boxLight) StateColors(Color(0xFFB4D982), Color(0xFFFFD36B)) else if (look.glass && !p.boxLight) StateColors(Color(0xFFA6EE6B), Color(0xFFFFCF6B)) else if (p.boxLight) StateColors(Color(0xFF256B38), Color(0xFF8A5600)) else StateColors(Color(0xFF93D3A0), Color(0xFFF6BE5B))
    val view = LocalView.current
    SideEffect { // clock and battery icons have to follow the chosen background, not the phone's setting
        (view.context as? Activity)?.window?.let { w -> WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = p.backgroundLight; isAppearanceLightNavigationBars = p.backgroundLight } }
    }
    MaterialTheme(colors, shapes, type) {
        CompositionLocalProvider(LocalStateColors provides s, LocalLook provides look, LocalContentColor provides colors.onBackground,
            LocalQuiets provides Quiets(rgb(p.quietOnBackground), rgb(p.accentOnBackground)), content = content)
    }
}

/** The page behind every screen, with the app's mark set large and faint in the corner the way Fluidd sets its printer logo. */
@Composable
fun Backdrop(content: @Composable () -> Unit) {
    val mark = LocalQuiets.current.accent; val owl = painterResource(R.drawable.ic_owl)
    val look = LocalLook.current; val show = look.logo
    val mine = look.picture?.takeIf { it.on }; val photo = mine?.let { rememberPicture(it.file) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (mine != null) { val bg = MaterialTheme.colorScheme.background.toArgb() and 0xFFFFFF; if (photo != null) Canvas(Modifier.fillMaxSize()) { picture(mine, photo, bg) } }
        else if (look.vice) Canvas(Modifier.fillMaxSize()) { vice(owl.takeIf { show }) }
        else if (look.seventies) Canvas(Modifier.fillMaxSize()) { seventies(owl.takeIf { show }) }
        else if (look.island) Canvas(Modifier.fillMaxSize()) { island(owl.takeIf { show }) }
        else if (look.bean) painterResource(R.drawable.bean).let { cat -> Canvas(Modifier.fillMaxSize()) { bean(owl.takeIf { show }, cat) } }
        else if (look.arcade) Canvas(Modifier.fillMaxSize()) { arcade(show) }
        else if (look.quest) Canvas(Modifier.fillMaxSize()) { quest(owl.takeIf { show }) }
        else if (look.glass) Canvas(Modifier.fillMaxSize()) { glass(owl.takeIf { show }) }
        else if (show) Canvas(Modifier.fillMaxSize()) {
            // The owl takes the middle 51 by 59 of the drawing's 108 units.
            val w = maxOf(size.width * 0.5f, minOf(size.width, 440.dp.toPx())); val side = w * 108 / 62
            translate(size.width - side * 0.7f, size.height - side * 0.76f) { with(owl) { draw(Size(side, side), alpha = 0.09f, colorFilter = ColorFilter.tint(mark)) } }
        }
        content()
    }
}
