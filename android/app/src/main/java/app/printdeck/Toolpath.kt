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
 * in steps of [STEP] mm and the [kinds] index as shorts, with 16 times the nozzle added to the last. [starts] says where each layer begins, with the total at the end.
 */
class Toolpath(val chunks: List<ByteBuffer>, val starts: IntArray, val heights: FloatArray, val used: Set<Int>, val tools: Set<Int> = setOf(0)) {
    val layers get() = heights.size
    val total get() = starts.last()
    fun line(i: Int): List<Float> = chunks[i / CHUNK].let { b -> val at = i % CHUNK * EACH; List(4) { b.getFloat(at + 4 * it) } + List(3) { (b.getShort(at + 16 + 2 * it).toInt() and 0xFFFF) * STEP } + (b.getShort(at + 22) % 16).toFloat() }
    class TooDetailed : Exception()

    companion object {
        const val EACH = 24; const val CHUNK = 1 shl 17; const val STEP = 0.005f; private const val MOST = 4_000_000
        /** Orca's own names and colours. */
        val kinds = listOf("Outer wall" to 0xFF7D38, "Inner wall" to 0xFFE64D, "Sparse infill" to 0xB03029, "Internal solid infill" to 0x9654CC, "Top surface" to 0xF04040, "Bottom surface" to 0x665CC7,
            "Overhang wall" to 0x3F5FFF, "Bridge" to 0x4D80BA, "Internal Bridge" to 0x6FA8D8, "Gap infill" to 0xE8E8E8, "Support" to 0x35C94A, "Support interface" to 0x1E8A35, "Skirt" to 0x00A88A, "Brim" to 0x00A88A, "Ironing" to 0xFF9A80, "Other" to 0x5ED194)

        fun read(f: File): Toolpath? {
            val chunks = ArrayList<ByteBuffer>(); var n = 0; var started = false
            val starts = ArrayList<Int>(); val heights = ArrayList<Float>(); val used = HashSet<Int>()
            var x = 0.0; var y = 0.0; var z = 0.0; var e = 0.0; var relative = false; var far = true; var width = 0.45f; var height = 0.2f; var kind = kinds.lastIndex; var tool = 0; val tools = HashSet<Int>()
            fun short(v: Float) = (v / STEP).roundToInt().coerceIn(0, 65535).toShort()
            fun add(bx: Double, by: Double) {
                if (!started) return // a line to clean the nozzle isn't part of the print
                if (n >= MOST) throw TooDetailed()
                if (n % CHUNK == 0) chunks += ByteBuffer.allocateDirect(CHUNK * EACH).order(ByteOrder.nativeOrder())
                chunks.last().putFloat(x.toFloat()).putFloat(y.toFloat()).putFloat(bx.toFloat()).putFloat(by.toFloat()).putShort(short(z.toFloat())).putShort(short(width)).putShort(short(height)).putShort((kind + 16 * tool).toShort()); n++; used += kind; tools += tool
                heights[heights.lastIndex] = maxOf(heights.last(), z.toFloat())
            }
            f.bufferedReader(bufferSize = 1 shl 16).useLines { all ->
                for (l in all) {
                    if (l.isEmpty()) continue
                    if (l[0] == ';') {
                        when {
                            l == ";LAYER_CHANGE" -> { if (heights.isNotEmpty() && starts.last() == n) { starts.removeAt(starts.lastIndex); heights.removeAt(heights.lastIndex) }; starts += n; heights += 0f; started = true }
                            l.startsWith(";TYPE:") -> kind = kinds.indexOfFirst { it.first.equals(l.substring(6).trim(), true) }.let { if (it < 0) kinds.lastIndex else it }
                            l.startsWith(";WIDTH:") -> l.substring(7).toFloatOrNull()?.let { width = it }
                            l.startsWith(";HEIGHT:") -> l.substring(8).toFloatOrNull()?.let { height = it }
                        }
                        continue
                    }
                    when {
                        l[0] == 'T' && l.length in 2..3 && l[1] in '0'..'9' -> tool = l.substring(1).trim().toIntOrNull()?.takeIf { it < 16 } ?: tool
                        l.startsWith("M83") -> relative = true
                        l.startsWith("M82") -> relative = false
                        l.startsWith("G91") -> far = false
                        l.startsWith("G90") -> far = true
                        l.startsWith("G92") -> numbers(l) { c, v -> if (c == 'E') e = v }
                        l.length > 3 && l[0] == 'G' && l[1] in '0'..'3' && l[2] == ' ' -> {
                            var bx = x; var by = y; var bz = z; var push = 0.0; var i = 0.0; var j = 0.0
                            numbers(l) { c, v -> when (c) { 'X' -> bx = if (far) v else x + v; 'Y' -> by = if (far) v else y + v; 'Z' -> bz = if (far) v else z + v; 'E' -> if (relative || !far) push = v else { push = v - e; e = v }; 'I' -> i = v; 'J' -> j = v } }
                            val prints = push > 0 && (bx != x || by != y || l[1] > '1')
                            z = bz
                            if (prints && l[1] > '1') {
                                val cx = x + i; val cy = y + j; val r = hypot(i, j); val from = atan2(y - cy, x - cx); var turn = atan2(by - cy, bx - cx) - from
                                if (l[1] == '2') { if (turn >= -1e-9) turn -= 2 * PI } else if (turn <= 1e-9) turn += 2 * PI
                                val steps = (abs(turn) * r).toInt().coerceIn(2, 200)
                                for (s in 1..steps) { val a = from + turn * s / steps; val px = if (s == steps) bx else cx + r * cos(a); val py = if (s == steps) by else cy + r * sin(a); add(px, py); x = px; y = py }
                            } else if (prints) add(bx, by)
                            x = bx; y = by
                        }
                    }
                }
            }
            if (heights.isNotEmpty() && starts.last() == n) { starts.removeAt(starts.lastIndex); heights.removeAt(heights.lastIndex) }
            if (n == 0) return null
            starts += n; chunks.forEach { it.rewind() }
            return Toolpath(chunks, starts.toIntArray(), heights.toFloatArray(), used, tools)
        }

        /** Reads "X1.5 E.03" without making a string of each number, since there can be millions. */
        private inline fun numbers(l: String, f: (Char, Double) -> Unit) {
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
