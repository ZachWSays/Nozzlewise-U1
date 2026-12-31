package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<Context> { error("no context") }

/** How wide the part of the window is that a page has to itself. */
class Configuration(val screenWidthDp: Int)
val LocalConfiguration = androidx.compose.runtime.compositionLocalOf { Configuration(400) }
