package androidx.activity.compose

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** What Escape and the mouse's back button do. The one that came last goes first, as on a phone. */
object Backs {
    private class One(val on: () -> Boolean, val run: () -> Unit)
    private val all = ArrayList<One>()
    fun add(on: () -> Boolean, run: () -> Unit): () -> Unit { val o = One(on, run); all += o; return { all -= o } }
    fun go(): Boolean = all.lastOrNull { it.on() }?.let { it.run(); true } ?: false
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val on by rememberUpdatedState(enabled); val run by rememberUpdatedState(onBack)
    DisposableEffect(Unit) { val end = Backs.add({ on }) { run() }; onDispose { end() } }
}

/** For an arrow on the page that does the same. */
object LocalOnBackPressedDispatcherOwner { val current: LocalOnBackPressedDispatcherOwner? get() = this; val onBackPressedDispatcher get() = this; fun onBackPressed() { Backs.go() } }

class Launcher<I>(private val go: (I) -> Unit) { fun launch(i: I) = go(i) }

@Composable
fun <I> rememberLauncherForActivityResult(contract: ActivityResultContract<I>, onResult: (Uri?) -> Unit): Launcher<I> {
    val then by rememberUpdatedState(onResult)
    // After the click that asked for it has been dealt with: the window stands still while the other is open.
    return remember(contract::class) { Launcher { i -> java.awt.EventQueue.invokeLater { then(contract.ask(i)) } } }
}
