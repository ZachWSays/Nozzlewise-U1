package android.util

object Log { fun i(tag: String, s: String) = println("$tag $s"); fun e(tag: String, s: String, e: Throwable? = null) = println("$tag $s ${e ?: ""}"); fun w(tag: String, s: String) = println("$tag $s") }
