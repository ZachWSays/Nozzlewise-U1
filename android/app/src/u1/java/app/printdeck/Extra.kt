package app.printdeck

/** Themes that only this edition has: none. The other edition has one with a picture, and what the shared code asks about it is answered here. */
val EXTRA: List<Pair<String, Look>> get() = emptyList<Pair<String, Look>>()

/** Names for printers by their network name, besides the U1's. */
val KNOWN = emptyMap<String, String>()

object Bean { const val NIGHT = -1; const val FUR = 0; const val RIM = 0; const val BUTTON = 0; val scene = emptyList<Int>() }
