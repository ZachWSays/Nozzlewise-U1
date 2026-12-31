package app.printdeck

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * What the pages take for "the app is on the screen". A window that is closed to the tray isn't drawn again, so its pages never leave,
 * and Compose's own answer stays yes: until 0.2.16 the cameras went on playing in there.
 */
object Shown : LifecycleOwner {
    private val state = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.CREATED }
    override val lifecycle: Lifecycle get() = state
    fun set(on: Boolean) { state.currentState = if (on) Lifecycle.State.RESUMED else Lifecycle.State.CREATED }
}
