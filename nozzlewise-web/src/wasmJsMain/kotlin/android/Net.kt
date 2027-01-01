package android.net

/** A file that the visitor chose. It is read here in the page and goes nowhere. */
class Uri(val name: String, val bytes: ByteArray) { companion object { fun encode(s: String) = s.map { if (it.isLetterOrDigit() || it in "-_.") "$it" else "%" + it.code.toString(16) }.joinToString("") } }
