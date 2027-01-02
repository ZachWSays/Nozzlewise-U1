package app.printdeck

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The printed lines of a G-code file, ready to draw. Each takes [EACH] bytes: from x, y, to x, y as floats, then top z, width and height
 * in steps of [STEP] mm and the [kinds] index as shorts, with 16 times the nozzle and 256 times the object added to the last. [starts] says where each layer begins, with the total at the end.
 * [ends] is where in the file each line stops, and [objects] are the names of the parts that can be skipped, the first being number 1.
 */
class Toolpath(val chunks: List<ByteBuffer>, val starts: IntArray, val heights: FloatArray, val used: Set<Int>, val tools: Set<Int> = setOf(0), val ends: IntArray = IntArray(0), val objects: List<String> = emptyList(), /** How each line is printed, where that was asked for. */ val gauge: Gauge? = null) {
    val layers get() = heights.size
    val total get() = starts.last()
    fun line(i: Int): List<Float> = chunks[i / CHUNK].let { b -> val at = i % CHUNK * EACH; List(4) { b.getFloat(at + 4 * it) } + List(3) { (b.getShort(at + 16 + 2 * it).toInt() and 0xFFFF) * STEP } + (word(i) % 16).toFloat() }
    private fun word(i: Int) = chunks[i / CHUNK].getShort(i % CHUNK * EACH + 22).toInt() and 0xFFFF
    fun tool(i: Int) = word(i) shr 4 and 15
    fun kind(i: Int) = word(i) and 15
    /** How wide a line is for 1, or how thick for 2. */
    fun shape(i: Int, which: Int) = ((chunks[i / CHUNK].getShort(i % CHUNK * EACH + 16 + 2 * which).toInt() and 0xFFFF) * 5) / 1000.0
    /** One of a line's x, y, x, y, without making anything new. */
    fun end(i: Int, which: Int) = chunks[i / CHUNK].getFloat(i % CHUNK * EACH + 4 * which)
    fun top(i: Int) = (chunks[i / CHUNK].getShort(i % CHUNK * EACH + 16).toInt() and 0xFFFF) * STEP
    /** The layer that line [i] is in. */
    fun layerOf(i: Int): Int { val n = starts.binarySearch(i); return (if (n >= 0) n else -n - 2).coerceIn(0, layers - 1) }
    /** How many lines the printer has read when it is at [byte] in the file. */
    fun readBy(byte: Long): Int { var a = 0; var b = ends.size; while (a < b) { val m = (a + b) ushr 1; if (ends[m] <= byte) a = m + 1 else b = m }; return a }
    /** The box around all of it: from x, y, to x, y. */
    val around: FloatArray by lazy { val r = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE); for (i in 0 until total) for (k in 0..3) { val v = end(i, k); val a = k % 2; if (v < r[a]) r[a] = v; if (v > r[a + 2]) r[a + 2] = v }; r }

    /** Only the lines that can be seen from outside, which is far less to draw. */
    fun shell(): Toolpath {
        val out = ArrayList<ByteBuffer>(); var n = 0; val from = IntArray(starts.size); val b = ByteArray(EACH)
        for (l in 0 until layers) { from[l] = n; for (i in starts[l] until starts[l + 1]) { if (word(i) % 16 in HIDDEN) continue
            if (n % CHUNK == 0) out += ByteBuffer.allocateDirect(CHUNK * EACH).order(ByteOrder.nativeOrder())
            chunks[i / CHUNK].duplicate().apply { position(i % CHUNK * EACH) }.get(b); out.last().put(b); n++ } }
        from[layers] = n; out.forEach { it.rewind() }
        return Toolpath(out, from, heights, used, tools)
    }
    class TooDetailed : Exception()

    companion object {
        const val EACH = 24; const val CHUNK = 1 shl 17; const val STEP = 0.005f; private const val MOST = 4_000_000
        /** Orca's own names and colors. */
        val kinds = listOf("Outer wall" to 0xFF7D38, "Inner wall" to 0xFFE64D, "Sparse infill" to 0xB03029, "Internal solid infill" to 0x9654CC, "Top surface" to 0xF04040, "Bottom surface" to 0x665CC7,
            "Overhang wall" to 0x3F5FFF, "Bridge" to 0x4D80BA, "Internal Bridge" to 0x6FA8D8, "Gap infill" to 0xE8E8E8, "Support" to 0x35C94A, "Support interface" to 0x1E8A35, "Skirt" to 0x00A88A, "Brim" to 0x00A88A, "Ironing" to 0xFF9A80, "Other" to 0x5ED194)
        /** Inner wall, infill, inner bridge and gap infill. */
        private val HIDDEN = setOf(1, 2, 3, 8, 9)

        fun read(f: File, full: Boolean = false): Toolpath? {
            val gauge = if (full) Gauge() else null
            val chunks = ArrayList<ByteBuffer>(); var n = 0; var started = false
            val starts = ArrayList<Int>(); val heights = ArrayList<Float>(); val used = HashSet<Int>()
            var x = 0.0; var y = 0.0; var z = 0.0; var e = 0.0; var relative = false; var far = true; var width = 0.45f; var height = 0.2f; var kind = kinds.lastIndex; var tool = 0; val tools = HashSet<Int>()
            var ends = IntArray(1 shl 14); var at = 0L; val objects = ArrayList<String>(); var part = 0
            fun short(v: Float) = (v / STEP).roundToInt().coerceIn(0, 65535).toShort()
            fun add(bx: Double, by: Double) {
                if (!started) return // a line to clean the nozzle isn't part of the print
                if (n >= MOST) throw TooDetailed()
                if (n % CHUNK == 0) chunks += ByteBuffer.allocateDirect(CHUNK * EACH).order(ByteOrder.nativeOrder())
                chunks.last().putFloat(x.toFloat()).putFloat(y.toFloat()).putFloat(bx.toFloat()).putFloat(by.toFloat()).putShort(short(z.toFloat())).putShort(short(width)).putShort(short(height)).putShort((kind + 16 * tool + 256 * part).toShort()); if (n == ends.size) ends = ends.copyOf(n * 2); ends[n] = at.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(); n++; used += kind; tools += tool; gauge?.line()
                heights[heights.lastIndex] = maxOf(heights.last(), z.toFloat())
            }
            f.inputStream().use { from ->
                val all = Lines(from)
                while (true) {
                    val l = all.next() ?: break; at = all.at
                    if (l.isEmpty()) continue
                    if (l[0] == ';') {
                        when {
                            l == ";LAYER_CHANGE" || l.startsWith(";LAYER:") -> { if (heights.isNotEmpty() && starts.last() == n) { starts.removeAt(starts.lastIndex); heights.removeAt(heights.lastIndex) }; starts += n; heights += 0f; started = true; gauge?.layer(heights.size) }
                            l.startsWith(";TYPE:") -> kind = kinds.indexOfFirst { it.first.equals(l.substring(6).trim(), true) }.let { if (it < 0) kinds.lastIndex else it }
                            l.startsWith(";WIDTH:") -> l.substring(7).toFloatOrNull()?.let { width = it }
                            l.startsWith(";HEIGHT:") -> l.substring(8).toFloatOrNull()?.let { height = it }
                            else -> gauge?.note(l)
                        }
                        continue
                    }
                    when {
                        l[0] == 'T' && l.length > 1 && l[1] in '0'..'9' -> { tool = l.substring(1).substringBefore(' ').substringBefore(';').toIntOrNull()?.takeIf { it < 16 } ?: tool; gauge?.tool(tool) }
                        l.startsWith("EXCLUDE_OBJECT_START") -> { val name = String(l.toByteArray(Charsets.ISO_8859_1)).substringAfter("NAME=", "").substringBefore(' ').trim('"', '\''); part = if (name.isEmpty()) 0 else { if (name !in objects && objects.size < 255) objects += name; objects.indexOf(name) + 1 } }
                        l.startsWith("EXCLUDE_OBJECT_END") -> part = 0
                        l.startsWith("M83") -> relative = true
                        l.startsWith("M82") -> relative = false
                        l.startsWith("G91") -> far = false
                        l.startsWith("G90") -> far = true
                        l.startsWith("G92") -> numbers(l) { c, v -> if (c == 'E') e = v }
                        l.length > 3 && l[0] == 'G' && l[1] in '0'..'3' && l[2] == ' ' -> {
                            var bx = x; var by = y; var bz = z; var push = 0.0; var i = 0.0; var j = 0.0
                            numbers(l) { c, v -> when (c) { 'X' -> bx = if (far) v else x + v; 'Y' -> by = if (far) v else y + v; 'Z' -> bz = if (far) v else z + v; 'E' -> if (relative || !far) push = v else { push = v - e; e = v }; 'I' -> i = v; 'J' -> j = v; 'F' -> gauge?.feed(v) } }
                            val prints = push > 0 && (bx != x || by != y || l[1] > '1')
                            gauge?.move(if (l[1] > '1') 0.0 else bx - x, if (l[1] > '1') 0.0 else by - y, bz - z, if (l[1] > '1') arc(x, y, bx, by, i, j, l[1] == '2') else 0.0, push); z = bz
                            if (prints && l[1] > '1') {
                                val cx = x + i; val cy = y + j; val r = hypot(i, j); val from = atan2(y - cy, x - cx); var turn = atan2(by - cy, bx - cx) - from
                                if (l[1] == '2') { if (turn >= -1e-9) turn -= 2 * PI } else if (turn <= 1e-9) turn += 2 * PI
                                val steps = (abs(turn) * r).toInt().coerceIn(2, 200)
                                for (s in 1..steps) { val a = from + turn * s / steps; val px = if (s == steps) bx else cx + r * cos(a); val py = if (s == steps) by else cy + r * sin(a); add(px, py); x = px; y = py }
                            } else if (prints) add(bx, by)
                            x = bx; y = by
                        }
                        gauge != null -> gauge.command(l)
                    }
                }
            }
            if (heights.isNotEmpty() && starts.last() == n) { starts.removeAt(starts.lastIndex); heights.removeAt(heights.lastIndex) }
            if (n == 0) return null
            starts += n; chunks.forEach { it.rewind() }
            return Toolpath(chunks, starts.toIntArray(), heights.toFloatArray(), used, tools, ends.copyOf(n), objects, gauge?.done(heights.size))
        }

        /** How long a curve is. */
        private fun arc(x: Double, y: Double, bx: Double, by: Double, i: Double, j: Double, clock: Boolean): Double { var turn = atan2(by - y - j, bx - x - i) - atan2(-j, -i); if (clock) { if (turn >= -1e-9) turn -= 2 * PI } else if (turn <= 1e-9) turn += 2 * PI; return abs(turn) * hypot(i, j) }

        /** The lines of a file, and [at]: how many bytes it had up to the end of the last one. */
        private class Lines(private val from: java.io.InputStream) {
            var at = 0L; private set
            private val b = ByteArray(1 shl 16); private var i = 0; private var n = 0; private var long = ByteArray(0)
            fun next(): String? {
                var start = i; var any = false; long = NONE
                while (true) {
                    if (i == n) { if (n > start) long += b.copyOfRange(start, n); n = from.read(b); i = 0; start = 0; if (n <= 0) { n = 0; return if (any) text(0, 0) else null } }
                    any = true; at++
                    if (b[i++] == NEW) return text(start, i - 1)
                }
            }
            private fun text(a: Int, z: Int): String { val s = if (long.isEmpty()) String(b, a, z - a, Charsets.ISO_8859_1) else String(long + b.copyOfRange(a, z), Charsets.ISO_8859_1); return if (s.endsWith('\r')) s.dropLast(1) else s }
            private companion object { val NONE = ByteArray(0); const val NEW = '\n'.code.toByte() }
        }

        /** Reads "X1.5 E.03" without making a string of each number, since there can be millions. */
        internal inline fun numbers(l: String, f: (Char, Double) -> Unit) {
            var i = 2
            while (i < l.length) {
                val c = l[i++]; if (c == ';') return
                if (c !in 'A'..'Z') continue
                var minus = false; var whole = 0L; var parts = 1.0; var dot = false; var any = false
                while (i < l.length) { val d = l[i]; if (d == '-') minus = true else if (d == '.') dot = true else if (d in '0'..'9') { whole = whole * 10 + (d - '0'); any = true; if (dot) parts *= 10 } else break; i++ }
                if (any) f(c, (if (minus) -whole else whole) / parts)
            }
        }
    }
}
