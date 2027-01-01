package java.util

class Date(val time: Long)
enum class Locale { US, ROOT }

class BitSet(n: Int = 64) {
    private var w = LongArray((n + 63) / 64)
    private fun room(i: Int) { if (i shr 6 >= w.size) w = w.copyOf(maxOf(w.size * 2, (i shr 6) + 1)) }
    fun set(i: Int) { room(i); w[i shr 6] = w[i shr 6] or (1L shl i) }
    fun set(i: Int, on: Boolean) = if (on) set(i) else clear(i)
    fun set(a: Int, b: Int) { for (i in a until b) set(i) }
    fun clear(i: Int) { if (i shr 6 < w.size) w[i shr 6] = w[i shr 6] and (1L shl i).inv() }
    fun clear() = w.fill(0); fun clear(a: Int, b: Int) { for (i in a until b) clear(i) }
    operator fun get(i: Int) = i shr 6 < w.size && w[i shr 6] ushr i and 1L != 0L
    fun nextSetBit(from: Int): Int { var k = from shr 6; if (k >= w.size) return -1; var v = w[k] and (-1L shl from); while (v == 0L) { if (++k >= w.size) return -1; v = w[k] }; return k * 64 + v.countTrailingZeroBits() }
    fun nextClearBit(from: Int): Int { var i = from; while (get(i)) i++; return i }
    fun cardinality() = w.sumOf { it.countOneBits() }; val isEmpty get() = w.all { it == 0L }; fun isEmpty() = isEmpty; fun length(): Int { for (k in w.indices.reversed()) if (w[k] != 0L) return k * 64 + 64 - w[k].countLeadingZeroBits(); return 0 }; fun size() = w.size * 64
    fun or(o: BitSet) { if (o.w.size > w.size) w = w.copyOf(o.w.size); for (i in o.w.indices) w[i] = w[i] or o.w[i] }
    fun and(o: BitSet) { for (i in w.indices) w[i] = w[i] and (o.w.getOrNull(i) ?: 0L) }
    fun andNot(o: BitSet) { for (i in w.indices) w[i] = w[i] and (o.w.getOrNull(i) ?: 0L).inv() }
    fun intersects(o: BitSet) = (0 until minOf(w.size, o.w.size)).any { w[it] and o.w[it] != 0L }
    fun clone(): Any = BitSet().also { it.w = w.copyOf() }
    override fun equals(other: Any?) = other is BitSet && (0 until maxOf(w.size, other.w.size)).all { (w.getOrNull(it) ?: 0L) == (other.w.getOrNull(it) ?: 0L) }; override fun hashCode() = w.contentHashCode()
}

class PriorityQueue<T>(private val by: Comparator<in T>) {
    constructor(@Suppress("UNUSED_PARAMETER") n: Int, by: Comparator<in T>) : this(by)
    private val h = ArrayList<T>(); val size get() = h.size; fun isEmpty() = h.isEmpty(); fun isNotEmpty() = h.isNotEmpty(); fun peek(): T? = h.firstOrNull()
    fun add(v: T): Boolean { h += v; var i = h.lastIndex; while (i > 0) { val p = (i - 1) / 2; if (by.compare(h[i], h[p]) >= 0) break; val t = h[i]; h[i] = h[p]; h[p] = t; i = p }; return true }
    operator fun plusAssign(v: T) { add(v) }
    fun poll(): T? { if (h.isEmpty()) return null; val r = h[0]; val last = h.removeAt(h.lastIndex); if (h.isNotEmpty()) { h[0] = last; var i = 0; while (true) { var c = 2 * i + 1; if (c >= h.size) break; if (c + 1 < h.size && by.compare(h[c + 1], h[c]) < 0) c++; if (by.compare(h[c], h[i]) >= 0) break; val t = h[i]; h[i] = h[c]; h[c] = t; i = c } }; return r }
}

object Base64 {
    private val b = kotlin.io.encoding.Base64.Default
    object Out { fun encodeToString(a: ByteArray) = b.encode(a); fun withoutPadding() = this }
    object In { fun decode(s: String): ByteArray = b.decode(s.trim()) }
    fun getEncoder() = Out; fun getDecoder() = In
}
object Collections { fun <T> synchronizedSet(s: MutableSet<T>) = s }
class TreeMap<K : Comparable<K>, V> { fun getOrPut(k: K, f: () -> V): V = all.getOrPut(k, f); private val all = HashMap<K, V>(); operator fun get(k: K) = all[k]; operator fun set(k: K, v: V) { all[k] = v }; val entries get() = all.entries.sortedBy { it.key }; val keys get() = all.keys.sorted(); val values get() = entries.map { it.value }; fun isEmpty() = all.isEmpty(); val size get() = all.size }
class Random(seed: Long) { private val r = kotlin.random.Random(seed); fun nextDouble() = r.nextDouble(); fun nextInt(n: Int) = r.nextInt(n); fun nextFloat() = r.nextFloat(); fun nextGaussian() = List(12) { r.nextDouble() }.sum() - 6 }
