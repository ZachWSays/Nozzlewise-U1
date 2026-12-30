package app.printdeck.ui

import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Lets a web page rest while the app isn't on the screen, unless it is [busy] with a download. A web view goes on by itself otherwise.
 * Its timers are shared by every page in the app, so they always start again when this one goes.
 */
@Composable
fun WebRest(web: WebView?, busy: () -> Boolean = { false }) {
    val owner = LocalLifecycleOwner.current; val now by rememberUpdatedState(busy)
    DisposableEffect(web, owner) {
        if (web == null) return@DisposableEffect onDispose { }
        web.resumeTimers() // an earlier page may have gone with the app in the background
        var resting = false
        fun wake() { if (resting) { resting = false; web.resumeTimers(); web.onResume() } }
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { if (!now()) { resting = true; web.onPause(); web.pauseTimers() } } else if (e == Lifecycle.Event.ON_START) wake() }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o); wake() }
    }
}
