// What Kotlin has by itself on a phone and not in a browser.
package app.printdeck

import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

@JsFun("() => Date.now()") private external fun date(): Double
@JsFun("() => performance.now()") private external fun clock(): Double

object System { fun currentTimeMillis() = date().toLong(); fun nanoTime() = (clock() * 1e6).toLong() }
object Math {
    const val PI = kotlin.math.PI
    fun round(v: Double): Long = kotlin.math.floor(v + 0.5).toLong(); fun round(v: Float): Int = kotlin.math.floor(v + 0.5f).toInt()
    fun abs(v: Double) = kotlin.math.abs(v); fun abs(v: Int) = kotlin.math.abs(v); fun ceil(v: Double) = kotlin.math.ceil(v); fun hypot(a: Double, b: Double) = kotlin.math.hypot(a, b)
    fun cbrt(v: Double) = kotlin.math.cbrt(v); fun toRadians(v: Double) = v * PI / 180; fun toDegrees(v: Double) = v * 180 / PI; fun floorMod(a: Int, b: Int) = a.mod(b); fun floor(v: Double) = kotlin.math.floor(v); fun max(a: Int, b: Int) = maxOf(a, b); fun sin(v: Double) = kotlin.math.sin(v); fun cos(v: Double) = kotlin.math.cos(v)
}

fun String.format(@Suppress("UNUSED_PARAMETER") l: Locale, vararg v: Any?): String = format(*v)
fun String.Companion.format(@Suppress("UNUSED_PARAMETER") l: Locale, form: String, vararg v: Any?): String = form.format(*v)
/** The few kinds of %-words the app uses. */
fun String.format(vararg v: Any?): String {
    var n = 0
    return Regex("%([-+0 ,#]*)(\\d*)(?:\\.(\\d+))?([a-zA-Z%])").replace(this) { m ->
        val (flags, wide, small, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val x = v[n++]
        val s = when (kind) {
            "d" -> (x as Number).toLong().let { if ('+' in flags && it >= 0) "+$it" else "$it" }
            "f" -> fixed((x as Number).toDouble(), small.toIntOrNull() ?: 6).let { if ('+' in flags && !it.startsWith("-")) "+$it" else it }
            "x", "X" -> ((x as? Int)?.toUInt()?.toString(16) ?: ((x as? Byte)?.toUByte()?.toString(16) ?: (x as Number).toLong().toString(16))).let { if (kind == "X") it.uppercase() else it }
            else -> "$x"
        }
        val w = wide.toIntOrNull() ?: 0
        if ('-' in flags) s.padEnd(w) else if ('0' in flags) (if (s.startsWith("-") || s.startsWith("+")) s.take(1) + s.drop(1).padStart(w - 1, '0') else s.padStart(w, '0')) else s.padStart(w)
    }
}
private fun fixed(v: Double, places: Int): String {
    val k = 10.0.pow(places); val all = kotlin.math.floor(abs(v) * k + 0.5).toLong(); val s = "$all".padStart(places + 1, '0')
    return (if (v < 0 && all != 0L) "-" else "") + if (places == 0) s else s.dropLast(places) + "." + s.takeLast(places)
}
object Said { fun said(form: String, v: Array<out Any?>): String = form.format(*v) }
class Charset(val wide: Boolean)
object Charsets { val UTF_8 = Charset(true); val ISO_8859_1 = Charset(false); val US_ASCII = ISO_8859_1 }
fun String(b: ByteArray, c: Charset = Charsets.UTF_8) = String(b, 0, b.size, c)
fun String(b: ByteArray, at: Int, n: Int, c: Charset): String = if (c.wide) b.decodeToString(at, at + n) else buildString(n) { for (i in at until at + n) append((b[i].toInt() and 255).toChar()) }
fun String.toByteArray(c: Charset = Charsets.UTF_8) = if (c.wide) encodeToByteArray() else ByteArray(length) { this[it].code.toByte() }
object Integer { fun bitCount(v: Int) = v.countOneBits(); fun highestOneBit(v: Int) = v.takeHighestOneBit(); fun parseInt(s: String, r: Int) = s.toInt(r) }
object Character { fun digit(c: Char, r: Int) = c.digitToIntOrNull(r) ?: -1 }
inline fun <T> synchronized(@Suppress("UNUSED_PARAMETER") on: Any, f: () -> T): T = f()
/** A browser has no thread to spare, so this is the same one. */
val kotlinx.coroutines.Dispatchers.IO get() = Default
class OutOfMemoryError : Throwable()
class SecurityException : Exception()
fun <K> MutableMap<K, Int>.merge(k: K, v: Int, f: (Int, Int) -> Int): Int? { val n = this[k]?.let { f(it, v) } ?: v; this[k] = n; return n }
fun <T : Comparable<T>> Iterable<T>.toSortedSet(): Set<T> = toSet().sorted().toCollection(LinkedHashSet())
