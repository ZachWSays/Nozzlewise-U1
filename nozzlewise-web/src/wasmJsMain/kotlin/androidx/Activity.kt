package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** What the browser's back button and Escape do. The one that came last goes first, as on a phone. */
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

object LocalOnBackPressedDispatcherOwner { val current: LocalOnBackPressedDispatcherOwner? get() = this; val onBackPressedDispatcher get() = this; fun onBackPressed() { Backs.go() } }
