package android.os

object Build {
    /** The computer's own name, by which it shows in Tailscale. */
    val MODEL: String by lazy { runCatching { java.io.File("/etc/hostname").readText().trim() }.getOrNull()?.substringBefore('.')?.ifEmpty { null } ?: System.getenv("HOSTNAME") ?: "linux" }
    object VERSION { const val SDK_INT = 0 }
}
object SystemClock { fun elapsedRealtime() = System.nanoTime() / 1_000_000 }
