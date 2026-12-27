package app.printdeck

import java.util.BitSet
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The first place in a finished slice where something is printed on nothing. Layer [layer], counted from 0, is [height] mm up.
 *
 * It is found in the lines themselves and not in the model, so holes, copies and colours are right by themselves, and a bridge
 * that is held at both ends isn't mistaken for a part that hangs. It is a judgement: a warning, never a reason to refuse.
 */
data class Hanging(val layer: Int, val height: Float) {
    companion object {
        private const val CELL = 0.15f
        private const val FAR = 1f // and this is air
        private const val BRIDGE = 50f
        private const val LOW = 0.8f // so close to the bed, a rounded edge sags onto it at worst
        private const val ALONE = 2.5f; private const val WIDE = 6f; private const val STEEP = 4f; private const val LASTING = 1.6f // mm. The top of a round hole is as flat, but not for so long
        private val outside = setOf("Outer wall", "Overhang wall", "Bottom surface", "Bridge").map(::kind).toSet()
        private val apart = setOf("Support", "Support interface", "Skirt", "Brim", "Other").map(::kind).toSet() // the tower is "Other"
        private val supports = setOf(kind("Support"), kind("Support interface"))
        private val inside = kind("Inner wall"); private val sparse = kind("Sparse infill")
        private fun kind(name: String) = Toolpath.kinds.indexOfFirst { it.first == name }

        fun of(p: Toolpath): Hanging? {
            if (p.used.any { it in supports }) return null // the slicer has dealt with it, in the way the owner asked for
            var left = Float.MAX_VALUE; var front = Float.MAX_VALUE; var right = -Float.MAX_VALUE; var back = -Float.MAX_VALUE
            p.each(0, p.total) { x, y, bx, by, _, k -> if (k !in apart) { left = minOf(left, x, bx); right = maxOf(right, x, bx); front = minOf(front, y, by); back = maxOf(back, y, by) } }
            if (left > right) return null
            left -= 2; front -= 2; val wide = ((right - left + 2) / CELL).toInt() + 1; val deep = ((back - front + 2) / CELL).toInt() + 1
            var below = BitSet(wide * deep); var here = BitSet(wide * deep)

            /** Whether the layer below has anything within [r] of this point. */
            fun held(x: Float, y: Float, r: Float): Boolean {
                val cx = (x - left) / CELL; val cy = (y - front) / CELL; val c = r / CELL
                for (j in floor(cy - c).toInt().coerceAtLeast(0)..ceil(cy + c).toInt().coerceAtMost(deep - 1)) for (i in floor(cx - c).toInt().coerceAtLeast(0)..ceil(cx + c).toInt().coerceAtMost(wide - 1))
                    if ((i - cx) * (i - cx) + (j - cy) * (j - cy) <= c * c && below[j * wide + i]) return true
                return false
            }
            /** Counts the gaps between the infill of the layer below as part of it: a wall inside a model, where two colours meet, may stand on them. */
            fun close(l: Int) {
                val todo = IntQueue()
                fun look(i: Int, j: Int) { if (i in 0 until wide && j in 0 until deep && !below[j * wide + i]) { below.set(j * wide + i); todo.add(j * wide + i) } }
                p.each(p.starts[l], p.starts[l + 1]) { x, y, bx, by, w, k ->
                    if (k == sparse) {
                        val n = maxOf(1, ceil(hypot(bx - x, by - y) / CELL).toInt()); val c = w / 2 / CELL + 1
                        for (s in 0..n) {
                            val cx = (x + (bx - x) * s / n - left) / CELL; val cy = (y + (by - y) * s / n - front) / CELL
                            for (j in ceil(cy - c).toInt()..floor(cy + c).toInt()) for (i in ceil(cx - c).toInt()..floor(cx + c).toInt()) if ((i - cx) * (i - cx) + (j - cy) * (j - cy) <= c * c) look(i, j)
                        }
                    }
                }
                while (todo.size > 0) { val a = todo.take(); val i = a % wide; val j = a / wide; look(i - 1, j); look(i + 1, j); look(i, j - 1); look(i, j + 1) }
            }
            fun fill(x: Float, y: Float, bx: Float, by: Float, width: Float) {
                val n = maxOf(1, ceil(hypot(bx - x, by - y) / CELL).toInt()); val c = maxOf(width / 2, CELL * 0.71f) / CELL
                for (s in 0..n) {
                    val cx = (x + (bx - x) * s / n - left) / CELL; val cy = (y + (by - y) * s / n - front) / CELL
                    for (j in ceil(cy - c).toInt()..floor(cy + c).toInt()) for (i in ceil(cx - c).toInt()..floor(cx + c).toInt()) if ((i - cx) * (i - cx) + (j - cy) * (j - cy) <= c * c && i in 0 until wide && j in 0 until deep) here.set(j * wide + i)
                }
            }

            var lasting = 0; var near = 0.3f
            val chain = Chain()
            for (l in 0 until p.layers) {
                var alone = 0f; var open = 0f; var steep = 0f
                fun weigh() {
                    alone = 0f; open = 0f; steep = 0f
                    // One unbroken line at a time, cut into short steps.
                    val done = { chain.weigh { area, whole, air -> if (air) { open += area; if (whole) alone = maxOf(alone, area) }; steep += area }; chain.clear() }
                    p.each(p.starts[l], p.starts[l + 1]) { x, y, bx, by, w, k ->
                        if (k in outside || k == inside) {
                            // An inner wall is only here because the wall of a bridge goes on as one. It may well cross the infill.
                            fun state(x: Float, y: Float) = if (k == inside || held(x, y, near)) 0 else if (held(x, y, FAR)) 1 else 2
                            if (!chain.goesOn(x, y)) { done(); chain.add(x, y, 0f, state(x, y)) }
                            val n = maxOf(1, ceil(hypot(bx - x, by - y) / 0.5f).toInt())
                            for (s in 1..n) { val px = x + (bx - x) * s / n; val py = y + (by - y) * s / n; chain.add(px, py, w, state(px, py)) }
                        }
                    }
                    done()
                }
                // Further than this from the layer below is a steep overhang: about 22 degrees from flat, for lines of the usual width.
                // Printed one after another: the next model starts on the bed again.
                val fresh = l == 0 || p.heights[l] < p.heights[l - 1]; if (fresh) { below.clear(); lasting = 0 }
                val thick = if (!fresh) (p.heights[l] - p.heights[l - 1]).coerceIn(0.04f, 0.6f) else 0.2f; near = (thick * 2.5f - 0.2f).coerceIn(0.12f, 0.7f)
                val many = ceil(LASTING / thick - 0.01f).toInt()
                if (!fresh && p.heights[l] > LOW) { weigh(); if (open >= ALONE || steep >= STEEP) { close(l - 1); weigh() } }
                lasting = if (steep >= STEEP) lasting + 1 else 0
                if (alone >= ALONE || open >= WIDE) return Hanging(l, p.heights[l])
                if (lasting >= many) return Hanging(l - many + 1, p.heights[l - many + 1])
                p.each(p.starts[l], p.starts[l + 1]) { x, y, bx, by, w, k -> if (k !in apart) fill(x, y, bx, by, w) }
                val t = below; below = here; here = t; here.clear()
            }
            return null
        }

        // In a chain, 0 is held by the layer below, 1 only just, 2 not at all.

        private inline fun Toolpath.each(from: Int, to: Int, f: (Float, Float, Float, Float, Float, Int) -> Unit) {
            for (i in from until to) {
                val b = chunks[i / Toolpath.CHUNK]; val at = i % Toolpath.CHUNK * Toolpath.EACH
                f(b.getFloat(at), b.getFloat(at + 4), b.getFloat(at + 8), b.getFloat(at + 12), (b.getShort(at + 18).toInt() and 0xFFFF) * Toolpath.STEP, b.getShort(at + 22) % 16)
            }
        }
    }

    private class IntQueue { private var all = IntArray(1024); var size = 0; fun add(v: Int) { if (size == all.size) all = all.copyOf(2 * size); all[size++] = v }; fun take() = all[--size] }

    /** An unbroken line as points, with how each is held. */
    private class Chain {
        private var x = FloatArray(1024); private var y = FloatArray(1024); private var w = FloatArray(1024); private var how = ByteArray(1024); private var n = 0
        fun clear() { n = 0 }
        fun goesOn(px: Float, py: Float) = n > 0 && hypot(px - x[n - 1], py - y[n - 1]) < 0.05f
        fun add(px: Float, py: Float, width: Float, state: Int) {
            if (n == x.size) { x = x.copyOf(2 * n); y = y.copyOf(2 * n); w = w.copyOf(2 * n); how = how.copyOf(2 * n) }
            x[n] = px; y[n] = py; w[n] = width; how[n++] = state.toByte()
        }

        /** Reports each stretch that nothing holds: its area, whether the whole line is like that, and whether it gets as far as open air. */
        fun weigh(report: (Float, Boolean, Boolean) -> Unit) {
            if (n < 2) return
            val first = (0 until n).firstOrNull { how[it] == 0.toByte() }
            // A loop may begin in the middle of a bridge. Going round from a place that is held sees the bridge as one.
            val loop = first != null && hypot(x[0] - x[n - 1], y[0] - y[n - 1]) < 1f
            val start = if (loop) first!! else 0; val count = if (loop) n else n - 1
            var from = -1; var long = 0f; var area = 0f; var air = false
            fun end(last: Int, heldAfter: Boolean) {
                if (from < 0) return
                val heldBefore = how[from] == 0.toByte(); val chord = hypot(x[last] - x[from], y[last] - y[from])
                val bridge = air && heldBefore && heldAfter && long <= BRIDGE && chord >= 0.9f * long
                // One bridge is fine. A straight ledge looks the same, but comes back layer after layer.
                if (long >= 1f) report(area, first == null, air && !bridge)
                from = -1; long = 0f; area = 0f; air = false
            }
            if (how[start] != 0.toByte()) { from = start; air = how[start] == 2.toByte() }
            for (s in 1..count) {
                val a = (start + s - 1) % n; val b = (start + s) % n
                val free = how[b] != 0.toByte()
                if (free && from < 0) from = a
                if (from >= 0) { val d = hypot(x[b] - x[a], y[b] - y[a]); long += d; area += d * w[b]; if (how[b] == 2.toByte()) air = true }
                if (!free) end(b, true)
            }
            end((start + count) % n, false)
        }
    }
}
