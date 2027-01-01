// Zip files as Java reads them, so a 3MF opens here the way it does on the phone. What is written isn't pressed together.
package java.util.zip

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

open class ZipException(s: String) : IOException(s)
class ZipEntry(val name: String, internal val at: Int = 0, internal val packed: Int = 0, val size: Long = 0, internal val how: Int = 0) { val isDirectory get() = name.endsWith("/") }

class ZipFile(f: File) : AutoCloseable {
    private val b = f.readBytes(); private val all = ArrayList<ZipEntry>()
    private fun two(i: Int) = if (i + 1 >= b.size || i < 0) throw ZipException("short") else (b[i].toInt() and 255) or (b[i + 1].toInt() and 255 shl 8); private fun four(i: Int) = two(i) or (two(i + 2) shl 16)
    init {
        var e = b.size - 22; while (e >= 0 && four(e) != 0x06054b50) e--; if (e < 0) throw ZipException("no end")
        var i = four(e + 16); repeat(two(e + 10)) {
            if (four(i) != 0x02014b50) throw ZipException("no entry"); val n = two(i + 28); val from = four(i + 42); if (four(from) != 0x04034b50) throw ZipException("no file")
            all += ZipEntry(b.decodeToString(i + 46, i + 46 + n), from + 30 + two(from + 26) + two(from + 28), four(i + 20), four(i + 24).toLong() and 0xFFFFFFFFL, two(i + 10)); i += 46 + n + two(i + 30) + two(i + 32)
        }
    }
    class Enumeration(private val l: List<ZipEntry>) { fun asSequence() = l.asSequence(); fun toList() = l }
    fun entries() = Enumeration(all); fun getEntry(name: String) = all.find { it.name == name }
    fun getInputStream(e: ZipEntry): InputStream { if (e.at + e.packed > b.size) throw ZipException("short"); val p = b.copyOfRange(e.at, e.at + e.packed); return ByteArrayInputStream(if (e.how == 0) p else Puff(p, 0, e.size.toInt()).out()) }
    override fun close() {}
}
class ZipInputStream(from: InputStream) : InputStream() {
    private val f = File("zip in").also { it.writeBytes(from.readBytes()) }; private val z = ZipFile(f).also { f.delete() }; private val l = z.entries().toList().iterator(); private var now: InputStream = ByteArrayInputStream(ByteArray(0))
    val nextEntry: ZipEntry? get() = if (l.hasNext()) l.next().also { now = z.getInputStream(it) } else null
    override fun read(b: ByteArray, at: Int, n: Int) = now.read(b, at, n)
}
class InflaterInputStream(from: InputStream) : InputStream() { private val of by lazy { ByteArrayInputStream(Puff(from.readBytes(), 2, 0).out()) }; override fun read(b: ByteArray, at: Int, n: Int) = of.read(b, at, n) }

class Deflater(@Suppress("UNUSED_PARAMETER") level: Int = 0, private val bare: Boolean = false) {
    private var all = ByteArray(0); private var out: ByteArray? = null; private var i = 0
    fun setInput(b: ByteArray) { all = b }; fun finish() { out = stored(all, bare) }; fun finished() = out.let { it != null && i >= it.size }; fun end() {}
    fun deflate(to: ByteArray): Int { val o = out ?: return 0; val n = minOf(to.size, o.size - i); o.copyInto(to, 0, i, i + n); i += n; return n }
    companion object { const val BEST_SPEED = 1; const val BEST_COMPRESSION = 9; const val DEFAULT_COMPRESSION = -1
        fun stored(b: ByteArray, bare: Boolean): ByteArray { val o = ByteArrayOutputStream(b.size + b.size / 1000 + 16); if (!bare) { o.write(0x78); o.write(1) }; var i = 0
            do { val n = minOf(65535, b.size - i); o.write(if (i + n == b.size) 1 else 0); o.write(n); o.write(n shr 8); o.write(n.inv()); o.write(n.inv() shr 8); o.write(b, i, n); i += n } while (i < b.size)
            if (!bare) { var x = 1; var y = 0; for (v in b) { x = (x + (v.toInt() and 255)) % 65521; y = (y + x) % 65521 }; for (v in listOf(y shr 8, y, x shr 8, x)) o.write(v) }; return o.toByteArray() } }
}
class DeflaterOutputStream(private val to: OutputStream, @Suppress("UNUSED_PARAMETER") d: Deflater? = null) : OutputStream() { private val all = ByteArrayOutputStream(); override fun write(b: ByteArray, at: Int, n: Int) = all.write(b, at, n); override fun close() { to.write(Deflater.stored(all.toByteArray(), false)); to.close() } }
class CRC32 { private var c = -1; val value get() = (c.inv().toLong()) and 0xFFFFFFFFL; fun update(b: ByteArray) { for (v in b) c = (c ushr 8) xor T[(c xor v.toInt()) and 255] }; private companion object { val T = IntArray(256) { var k = it; repeat(8) { k = if (k and 1 != 0) (k ushr 1) xor -306674912 else k ushr 1 }; k } } }

/** Unpacks "deflate", RFC 1951. */
private class Puff(private val b: ByteArray, private var i: Int, room: Int) {
    private var o = ByteArray(maxOf(1024, room)); private var n = 0; private var hold = 0L; private var has = 0
    private fun need(k: Int) { while (has < k) { hold = hold or ((if (i < b.size) b[i].toLong() and 255 else if (i > b.size + 8) throw ZipException("short") else 0L) shl has); i++; has += 8 } }
    private fun bits(k: Int): Int { need(k); val v = (hold and ((1L shl k) - 1)).toInt(); hold = hold ushr k; has -= k; return v }
    private fun put(v: Byte) { if (n == o.size) o = o.copyOf(n * 2); o[n++] = v }
    private class Tree(l: IntArray) { val count = IntArray(16); val sym = IntArray(l.size); val quick = IntArray(1024)
        init { for (v in l) count[v]++; count[0] = 0; val at = IntArray(17); for (k in 1..15) at[k + 1] = at[k] + count[k]; for (s in l.indices) if (l[s] != 0) sym[at[l[s]]++] = s
            var code = 0; var s = 0; for (k in 1..10) { repeat(count[k]) { var r = 0; for (q in 0 until k) if (code shr q and 1 != 0) r = r or (1 shl (k - 1 - q)); var j = r; while (j < 1024) { quick[j] = sym[s] shl 4 or k; j += 1 shl k }; code++; s++ }; code = code shl 1 } } }
    private fun sym(t: Tree): Int {
        need(15); val q = t.quick[(hold and 1023).toInt()]; if (q != 0) { val k = q and 15; hold = hold ushr k; has -= k; return q shr 4 }
        var code = 0; var first = 0; var at = 0; for (k in 1..15) { code = code or ((hold ushr (k - 1)).toInt() and 1); val c = t.count[k]; if (code - c < first) { hold = hold ushr k; has -= k; return t.sym[at + code - first] }; at += c; first = (first + c) shl 1; code = code shl 1 }
        throw ZipException("bad code")
    }
    fun out(): ByteArray {
        do { val last = bits(1); when (bits(2)) {
            0 -> { val drop = has % 8; bits(drop); val k = bits(16); bits(16); repeat(k) { put(bits(8).toByte()) } }
            1 -> codes(Tree(IntArray(288) { if (it < 144) 8 else if (it < 256) 9 else if (it < 280) 7 else 8 }), Tree(IntArray(30) { 5 }))
            2 -> { val a = bits(5) + 257; val d = bits(5) + 1; val c = bits(4) + 4; val l = IntArray(19); for (k in 0 until c) l[ORDER[k]] = bits(3); val t = Tree(l); val all = IntArray(a + d); var k = 0
                while (k < a + d) { val s = sym(t); if (s < 16) all[k++] = s else { val v = if (s == 16) all.getOrElse(k - 1) { throw ZipException("bad") } else 0; var r = if (s == 16) 3 + bits(2) else if (s == 17) 3 + bits(3) else 11 + bits(7); while (r-- > 0) { if (k >= all.size) throw ZipException("bad"); all[k++] = v } } }
                codes(Tree(all.copyOf(a)), Tree(all.copyOfRange(a, a + d))) }
            else -> throw ZipException("bad block") } } while (last == 0)
        return if (n == o.size) o else o.copyOf(n)
    }
    private fun codes(a: Tree, d: Tree) { while (true) { val s = sym(a); if (s < 256) put(s.toByte()) else if (s == 256) return else { val k = s - 257; if (k > 28) throw ZipException("bad"); val len = LEN[k] + bits(LX[k]); val q = sym(d); if (q > 29) throw ZipException("bad"); val far = DIST[q] + bits(DX[q]); if (far > n) throw ZipException("bad"); repeat(len) { put(o[n - far]) } } } }
    private companion object {
        val ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)
        val LX = IntArray(29) { if (it < 8 || it == 28) 0 else (it - 4) / 4 }; val LEN = IntArray(29).also { var v = 3; for (k in 0..27) { it[k] = v; v += 1 shl LX[k] }; it[28] = 258 }
        val DX = IntArray(30) { if (it < 4) 0 else (it - 2) / 2 }; val DIST = IntArray(30).also { var v = 1; for (k in 0..29) { it[k] = v; v += 1 shl DX[k] } }
    }
}
