package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<Context> { error("no context") }
class Configuration(val screenWidthDp: Int)
val LocalConfiguration = compositionLocalOf { Configuration(400) }
