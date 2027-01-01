package java.security

/** Only tells files apart here, so a simple sum does. */
class MessageDigest { private var a = -3750763034362895579L; private var b = 1469598103934665603L
    fun update(x: ByteArray, at: Int = 0, n: Int = x.size) { for (i in at until at + n) { a = (a xor (x[i].toLong() and 255)) * 1099511628211L; b = (b + x[i]) * 6364136223846793005L + 1442695040888963407L } }
    fun digest() = ByteArray(32) { ((if (it / 8 % 2 == 0) a else b) ushr (it % 8 * 8)).toByte() }
    fun digest(x: ByteArray): ByteArray { update(x); return digest() }
    companion object { @Suppress("UNUSED_PARAMETER") fun getInstance(s: String) = MessageDigest() } }
