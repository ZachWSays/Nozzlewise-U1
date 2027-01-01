package android.os

@JsFun("() => performance.now()") private external fun clock(): Double
object SystemClock { fun elapsedRealtime() = clock().toLong() }
