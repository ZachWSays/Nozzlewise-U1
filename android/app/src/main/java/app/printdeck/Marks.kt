package app.printdeck

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What is painted on one triangle: a mark for all of it, or smaller triangles, see [parts]. The app only halves, from corner [from] to the middle of the
 * side across. Files from other slicers also have three sides halved, which makes four; two halved sides are read as two halvings.
 */
class Twig private constructor(val mark: Int, val from: Int, val kids: List<Twig>) {
    val whole get() = kids.isEmpty()
    /** The same paint as the engines read it, see [Paint]. */
    fun text(): String { val s = StringBuilder(); fun go(t: Twig) { if (t.whole) leaf(t.mark, s) else { s.append(DIGITS[t.kids.size - 1 or (t.from shl 2)]); for (i in t.kids.indices.reversed()) go(t.kids[i]) } }; go(this); return s.reverse().toString() }
    /** The same places, for the triangle with its corners listed in another order: corner i was corner [was] i. */
    fun relisted(was: List<Int>): Twig {
        if (whole || was == PLAIN) return this
        // The corners as 0 to 2 and the middles of the sides across from them as 3 to 5: every new piece is one of the old ones.
        val old = names(kids.size, from, PLAIN); val start = if (kids.size == 2) was.indexOf(from) else 0
        return Twig(0, start, names(kids.size, start, was).map { n -> val o = old.indexOfFirst { it.containsAll(n) }; kids[o].relisted(n.map(old[o]::indexOf)) })
    }
    fun turnedOver() = relisted(OVER)
    fun has(m: Int): Boolean = if (whole) mark == m else kids.any { it.has(m) }
    /** With other smaller triangles in the same places. */
    fun with(kids: List<Twig>) = if (kids.all { it.whole && it.mark == kids[0].mark }) kids[0] else Twig(0, from, kids)

    companion object {
        private const val DIGITS = "0123456789ABCDEF"
        private val PLAIN = listOf(0, 1, 2); private val OVER = listOf(0, 2, 1)
        private val leaves = List(Dye.MOST + 1) { Twig(it, 0, emptyList()) }
        /** Filaments past the second take another digit or two. The text is written from its end here. */
        private fun leaf(m: Int, to: StringBuilder) { if (m < 3) to.append(DIGITS[m shl 2]) else { to.append('C'); if (m < 18) to.append(DIGITS[m - 3]) else to.append('F').append(DIGITS[m - 18]) } }
        fun leaf(mark: Int) = leaves[mark]
        fun half(from: Int, a: Twig, b: Twig) = if (a.whole && b.whole && a.mark == b.mark) a else Twig(0, from, listOf(a, b))
        private fun four(k: List<Twig>) = if (k.all { it.whole && it.mark == k[0].mark }) k[0] else Twig(0, 0, k)

        /** The [n] pieces that a triangle with corners [c] is cut into, by the same rule as [Paint.split]. */
        private fun <T> cut(n: Int, from: Int, c: List<T>, middle: (T, T) -> T): List<List<T>> {
            val a = c[from]; val b = c[(from + 1) % 3]; val e = c[(from + 2) % 3]
            if (n == 2) return middle(b, e).let { listOf(listOf(a, b, it), listOf(it, e, a)) }
            val m = middle(a, b); val k = middle(b, e); val o = middle(e, a); return listOf(listOf(a, m, o), listOf(m, b, k), listOf(k, e, o), listOf(m, k, o))
        }
        private fun names(n: Int, from: Int, c: List<Int>) = cut(n, from, c) { x, y -> 6 - x - y }

        /** Null for paint that is damaged or has marks over [most], which supports don't have. */
        fun of(s: String, most: Int = 2): Twig? {
            var i = s.length
            fun go(deep: Int): Twig? {
                if (i == 0 || deep > 60) return null; val c = Character.digit(s[--i], 16); if (c < 0) return null; val sides = c and 3; val from = c shr 2
                if (sides == 0) {
                    var m = from; if (from == 3) { if (most < 3 || i == 0) return null; m = Character.digit(s[--i], 16); if (m == 15) { if (i == 0) return null; m += Character.digit(s[--i], 16) }; m += 3 }
                    return if (m in 0..most) leaf(m) else null
                }
                if (sides < 3 && from > 2) return null
                val k = arrayOfNulls<Twig>(sides + 1); for (n in sides downTo 0) k[n] = go(deep + 1) ?: return null
                return when (sides) {
                    1 -> half(from, k[0]!!, k[1]!!)
                    2 -> half((from + 1) % 3, k[2]!!, half(0, k[0]!!.relisted(listOf(2, 0, 1)), k[1]!!))
                    else -> four(k.map { it!! })
                }
            }
            return go(0)?.takeIf { i == 0 }
        }

        /** The smaller triangles of [t], nine numbers each, in the order of [kids]. */
        fun parts(t: DoubleArray, w: Twig): List<DoubleArray> = cut(w.kids.size, w.from, listOf(t.copyOfRange(0, 3), t.copyOfRange(3, 6), t.copyOfRange(6, 9))) { p, q -> DoubleArray(3) { (p[it] + q[it]) / 2 } }.map { (p, q, r) -> p + q + r }
    }
}

/**
 * Where the owner wants supports under a model and where not, or the colors in a [Dye], painted on the triangles of its [Mesh], in that order. [whole] has the
 * mark of each one, or [PARTS] for those in [parts]. It never changes: every stroke makes a new one.
 */
class Marks(val whole: ByteArray, val parts: Map<Int, Twig>) {
    val none by lazy { parts.isEmpty() && whole.all { it == 0.toByte() } }
    fun has(m: Int) = whole.any { it == m.toByte() } || parts.values.any { it.has(m) }
    val wanted by lazy { has(WANTED) }; val blocked by lazy { has(BLOCKED) }
    /** For the engines, or null where nothing is painted. [mirrored] when they get the corners of this triangle the other way around. */
    fun text(n: Int, mirrored: Boolean): String? = when (val w = whole[n].toInt()) { 0 -> null; PARTS -> parts.getValue(n).let { if (mirrored) it.turnedOver() else it }.text(); else -> Twig.leaf(w).text() }

    /** Short enough to keep with the model. A 3 stands for [PARTS], and higher marks are one more than they are. */
    val kept: String by lazy {
        val b = ByteArrayOutputStream()
        DataOutputStream(DeflaterOutputStream(b)).use { o ->
            o.writeInt(whole.size); var i = 0; while (i < whole.size) { var j = i; while (j < whole.size && whole[j] == whole[i]) j++; o.writeByte(whole[i].toInt().let { if (it == PARTS) 3 else if (it >= 3) it + 1 else it }); o.writeInt(j - i); i = j }
            for (n in parts.keys.sorted()) { val s = parts.getValue(n).text(); o.writeInt(n); o.writeInt(s.length); o.writeBytes(s) }
        }
        Base64.getEncoder().encodeToString(b.toByteArray())
    }

    /** What is painted, to draw over the model. [to] gives the tone for a triangle and its mark, or less than 0 for nothing. For supports that is 0 for the places to support and 1 for those to keep free. */
    fun drawn(m: Mesh, to: (Int, Int) -> Int = { _, mark -> mark - 1 }): Drawn? {
        var n = 0; fun count(i: Int, t: Twig): Int = if (t.whole) (if (to(i, t.mark) < 0) 0 else 1) else t.kids.sumOf { count(i, it) }
        for (i in whole.indices) { val w = whole[i].toInt(); if (w != PARTS && to(i, w) >= 0) n++ }; for ((i, t) in parts) n += count(i, t); if (n == 0) return null
        val xyz = Mesh.room(n * 9); val tone = ByteArray(n); var at = 0; val v = m.xyz
        for (i in whole.indices) { val w = whole[i].toInt(); if (w == PARTS) continue; val c = to(i, w); if (c >= 0) { for (k in 0..8) xyz.put(v.get(9 * i + k)); tone[at++] = c.toByte() } }
        fun go(n: Int, t: Twig, p: DoubleArray) { if (t.whole) { val c = to(n, t.mark); if (c >= 0) { for (x in p) xyz.put(x.toFloat()); tone[at++] = c.toByte() } } else Twig.parts(p, t).forEachIndexed { i, q -> go(n, t.kids[i], q) } }
        for ((i, t) in parts) go(i, t, DoubleArray(9) { v.get(9 * i + it).toDouble() })
        return Drawn(xyz.apply { rewind() }, tone)
    }

    companion object {
        const val WANTED = 1; const val BLOCKED = 2; const val PARTS = -1
        fun blank(triangles: Int) = Marks(ByteArray(triangles), emptyMap())

        /** What a file says of each triangle, in the order and with the corners of the mesh. */
        fun of(said: List<Twig?>): Marks? = made(said).takeIf { !it.none }
        /** The same, even when nothing is painted. */
        fun made(said: List<Twig?>): Marks {
            val whole = ByteArray(said.size); val parts = HashMap<Int, Twig>()
            said.forEachIndexed { i, t -> if (t != null) if (t.whole) whole[i] = t.mark.toByte() else { whole[i] = PARTS.toByte(); parts[i] = t } }
            return Marks(whole, parts)
        }

        /** What [kept] wrote, or null when it isn't for a model with this many triangles. */
        fun of(kept: String, triangles: Int, most: Int = 2): Marks? = try {
            DataInputStream(InflaterInputStream(ByteArrayInputStream(Base64.getDecoder().decode(kept)))).use { d ->
                if (d.readInt() != triangles) return null
                val whole = ByteArray(triangles); var i = 0; var split = 0
                while (i < triangles) { val m = d.readByte().toInt().let { if (it == 3) PARTS else if (it > 3) it - 1 else if (it < 0) return null else it }; val n = d.readInt(); if (m > most || n <= 0 || n > triangles - i) return null; whole.fill(m.toByte(), i, i + n); i += n; if (m == PARTS) split += n }
                val parts = HashMap<Int, Twig>()
                repeat(split) { val n = d.readInt(); val s = d.readInt(); if (n !in 0 until triangles || whole[n].toInt() != PARTS || s !in 1..4_000_000) return null; parts[n] = Twig.of(String(ByteArray(s).also(d::readFully), Charsets.ISO_8859_1), most)?.takeIf { !it.whole } ?: return null }
                if (parts.size != split) null else Marks(whole, parts).takeIf { !it.none }
            }
        } catch (e: java.io.IOException) { null } catch (e: IllegalArgumentException) { null }

        /** The two halves of a triangle, as [Twig] has them. */
        fun halves(t: DoubleArray, from: Int): Pair<DoubleArray, DoubleArray> {
            val a = 3 * from; val b = 3 * ((from + 1) % 3); val e = 3 * ((from + 2) % 3); val x = (t[b] + t[e]) / 2; val y = (t[b + 1] + t[e + 1]) / 2; val z = (t[b + 2] + t[e + 2]) / 2
            return doubleArrayOf(t[a], t[a + 1], t[a + 2], t[b], t[b + 1], t[b + 2], x, y, z) to doubleArrayOf(x, y, z, t[e], t[e + 1], t[e + 2], t[a], t[a + 1], t[a + 2])
        }
    }
}

/** A model made ready to paint on: which triangles touch along a side, and a tree of boxes that finds what is under a finger without trying them all. */
class Surface(val mesh: Mesh) {
    private val v = mesh.xyz; private val n = mesh.triangles
    /** For each side of each triangle, the same side of its neighbour, or -1. Side k goes from corner k to the next. */
    private val near = IntArray(3 * n) { -1 }
    private val order = IntArray(n) { it }
    private var box = FloatArray(6 * 64); private var kids = IntArray(2 * 64); private var boxes = 0

    init { join(); if (n > 0) grow(0, n) }

    private fun p(corner: Int, axis: Int) = v.get(3 * corner + axis)
    private fun next(side: Int) = if (side % 3 == 2) side - 2 else side + 1
    private fun same(a: Int, b: Int) = p(a, 0) == p(b, 0) && p(a, 1) == p(b, 1) && p(a, 2) == p(b, 2)
    private fun hash(c: Int) = (p(c, 0) + 0f).toRawBits() * 73856093 xor (p(c, 1) + 0f).toRawBits() * 19349663 xor (p(c, 2) + 0f).toRawBits() * 83492791

    private fun join() {
        val size = Integer.highestOneBit(max(16, n * 3)) * 2; val table = IntArray(size) { -1 }
        for (s in 0 until 3 * n) {
            val e = next(s); if (same(s, e)) continue
            var h = hash(s) + hash(e); h = (h xor (h ushr 15)) and size - 1
            while (true) {
                val o = table[h]; if (o < 0) { table[h] = s; break }
                if (same(o, s) && same(next(o), e) || same(o, e) && same(next(o), s)) { if (near[o] < 0 && o / 3 != s / 3) { near[o] = s; near[s] = o } else table[h] = s; break }
                h = h + 1 and size - 1
            }
        }
    }

    private fun mid(t: Int, axis: Int) = v.get(9 * t + axis) + v.get(9 * t + 3 + axis) + v.get(9 * t + 6 + axis)
    /** Puts these triangles in a box, and that one's halves in smaller ones. A box without halves has its triangles from kids[0], this many. */
    private fun grow(from: Int, to: Int): Int {
        val b = boxes++; if (6 * boxes > box.size) { box = box.copyOf(box.size * 2); kids = kids.copyOf(kids.size * 2) }
        val low = FloatArray(3) { Float.MAX_VALUE }; val high = FloatArray(3) { -Float.MAX_VALUE }; val l = FloatArray(3) { Float.MAX_VALUE }; val h = FloatArray(3) { -Float.MAX_VALUE }
        for (i in from until to) { val t = order[i]; for (a in 0..2) { for (c in 0..2) { val x = v.get(9 * t + 3 * c + a); if (x < low[a]) low[a] = x; if (x > high[a]) high[a] = x }; val m = mid(t, a); if (m < l[a]) l[a] = m; if (m > h[a]) h[a] = m } }
        for (a in 0..2) { box[6 * b + a] = low[a]; box[6 * b + 3 + a] = high[a] }
        if (to - from <= 8) { kids[2 * b] = from; kids[2 * b + 1] = -(to - from); return b }
        val axis = (0..2).maxBy { h[it] - l[it] }; val cut = (h[axis] + l[axis]) / 2; var i = from; var j = to - 1
        while (i <= j) if (mid(order[i], axis) < cut) i++ else { val t = order[i]; order[i] = order[j]; order[j] = t; j-- }
        val m = if (i - from < (to - from) / 64 || to - i < (to - from) / 64) (from + to) / 2 else i
        val one = grow(from, m); val two = grow(m, to); kids[2 * b] = one; kids[2 * b + 1] = two; return b
    }

    /** As [Mesh.hit]: the first triangle on a line of sight and how far along, in the model file's own coordinates. */
    fun hit(o: DoubleArray, d: DoubleArray): Pair<Int, Double>? {
        if (n == 0) return null
        var best = -1; var far = Double.MAX_VALUE; val todo = IntArray(256); var left = 1; todo[0] = 0
        while (left > 0) {
            val b = todo[--left]; var t0 = 0.0; var t1 = far
            for (a in 0..2) {
                val lo = box[6 * b + a] - 1e-4; val hi = box[6 * b + 3 + a] + 1e-4
                if (abs(d[a]) < 1e-12) { if (o[a] < lo || o[a] > hi) t1 = -1.0 } else { val x = (lo - o[a]) / d[a]; val y = (hi - o[a]) / d[a]; t0 = max(t0, min(x, y)); t1 = min(t1, max(x, y)) }
            }
            if (t0 > t1) continue
            val many = -kids[2 * b + 1]
            if (many > 0) for (i in kids[2 * b] until kids[2 * b] + many) { val t = mesh.hit(order[i], o, d); if (t < far) { far = t; best = order[i] } }
            else if (left + 2 <= todo.size) { todo[left++] = kids[2 * b]; todo[left++] = kids[2 * b + 1] }
        }
        return if (best < 0) null else best to far
    }

    private fun corners(t: Int) = DoubleArray(9) { v.get(9 * t + it).toDouble() }
    /** Which way it faces, or null for one without a surface. */
    private fun faces(t: Int): DoubleArray? = facing(FloatArray(9) { v.get(9 * t + it) }).let { f -> if (f.all { it == 0f }) null else DoubleArray(3) { f[it].toDouble() } }

    /** Paints on marks that are its own to change. */
    inner class Hand(start: Marks?) {
        private val whole = start?.whole?.copyOf() ?: ByteArray(n); private val parts = HashMap(start?.parts.orEmpty())
        fun marks() = Marks(whole.copyOf(), HashMap(parts))
        private fun set(t: Int, w: Twig) { if (w.whole) { whole[t] = w.mark.toByte(); parts.remove(t) } else { whole[t] = Marks.PARTS.toByte(); parts[t] = w } }

        /** Marks everything within [r] of [at] that is joined to triangle [first] and seen from the same side of [d], down to pieces of [fine]. */
        fun dab(first: Int, at: DoubleArray, d: DoubleArray, r: Double, fine: Double, mark: Int) {
            fun towards(t: Int) = faces(t)?.let { it[0] * d[0] + it[1] * d[1] + it[2] * d[2] }
            val side = towards(first) ?: return; val seen = hashSetOf(first); val todo = ArrayDeque<Int>().apply { add(first) }
            while (todo.isNotEmpty()) {
                val t = todo.removeFirst(); val c = corners(t); if (away(c, at) > r * r) continue
                val f = towards(t); if (f != null) { if (f * side <= 0) continue; val now = if (whole[t].toInt() == Marks.PARTS) parts.getValue(t) else Twig.leaf(whole[t].toInt()); val to = stamp(now, c, at, r * r, fine * fine, mark); if (to !== now) set(t, to) }
                for (k in 0..2) { val o = near[3 * t + k]; if (o >= 0 && seen.add(o / 3)) todo.add(o / 3) }
            }
        }

        /** Marks the face that [first] is part of: whatever goes on from it without an edge sharper than [degrees]. */
        fun fill(first: Int, degrees: Double, mark: Int) {
            val least = cos(Math.toRadians(degrees)) - 1e-6; val seen = java.util.BitSet(n); val todo = ArrayDeque<Pair<Int, DoubleArray>>(); todo.add(first to (faces(first) ?: return)); seen.set(first)
            while (todo.isNotEmpty()) {
                val (t, f) = todo.removeFirst(); whole[t] = mark.toByte(); if (parts.isNotEmpty()) parts.remove(t)
                for (k in 0..2) {
                    val s = 3 * t + k; val o = near[s]; if (o < 0 || seen.get(o / 3)) continue
                    // Two that are listed the same way around run along their side in opposite directions. In some files a few are inside out.
                    val turned = same(s, o); val g = faces(o / 3)?.let { if (turned) DoubleArray(3) { i -> -it[i] } else it }
                    if (g != null && g[0] * f[0] + g[1] * f[1] + g[2] * f[2] < least) continue
                    // What comes next is judged the way this one is listed.
                    val on = g ?: f; seen.set(o / 3); todo.add(o / 3 to if (turned) DoubleArray(3) { -on[it] } else on)
                }
            }
        }
    }

    private companion object {
        private fun square(t: DoubleArray, i: Int, j: Int): Double { val x = t[3 * i] - t[3 * j]; val y = t[3 * i + 1] - t[3 * j + 1]; val z = t[3 * i + 2] - t[3 * j + 2]; return x * x + y * y + z * z }

        fun stamp(w: Twig, t: DoubleArray, at: DoubleArray, r2: Double, fine2: Double, mark: Int): Twig {
            if (w.whole && w.mark == mark) return w
            fun from(i: Int): Double { val x = t[3 * i] - at[0]; val y = t[3 * i + 1] - at[1]; val z = t[3 * i + 2] - at[2]; return x * x + y * y + z * z }
            if (from(0) <= r2 && from(1) <= r2 && from(2) <= r2) return Twig.leaf(mark)
            if (away(t, at) > r2) return w
            // The side across from each corner. The longest is halved, which keeps the pieces from getting thin.
            val s = doubleArrayOf(square(t, 1, 2), square(t, 2, 0), square(t, 0, 1)); val c = if (s[0] >= s[1] && s[0] >= s[2]) 0 else if (s[1] >= s[2]) 1 else 2
            if (w.whole && s[c] <= fine2) { var d = 0.0; for (a in 0..2) { val m = (t[a] + t[3 + a] + t[6 + a]) / 3 - at[a]; d += m * m }; return if (d <= r2) Twig.leaf(mark) else w }
            if (!w.whole) { var other = false; val kids = Twig.parts(t, w).mapIndexed { i, q -> stamp(w.kids[i], q, at, r2, fine2, mark).also { if (it !== w.kids[i]) other = true } }; return if (other) w.with(kids) else w }
            val (one, two) = Marks.halves(t, c); val x = stamp(w, one, at, r2, fine2, mark); val y = stamp(w, two, at, r2, fine2, mark)
            return if (x === w && y === w) w else Twig.half(c, x, y)
        }

        /** The square of how far a point is from a triangle. After Ericson, Real-Time Collision Detection, 5.1.5. */
        fun away(t: DoubleArray, p: DoubleArray): Double {
            val ux = t[3] - t[0]; val uy = t[4] - t[1]; val uz = t[5] - t[2]; val vx = t[6] - t[0]; val vy = t[7] - t[1]; val vz = t[8] - t[2]
            fun off(s: Double, u: Double): Double { val x = t[0] + ux * s + vx * u - p[0]; val y = t[1] + uy * s + vy * u - p[1]; val z = t[2] + uz * s + vz * u - p[2]; return x * x + y * y + z * z }
            val ax = p[0] - t[0]; val ay = p[1] - t[1]; val az = p[2] - t[2]; val d1 = ux * ax + uy * ay + uz * az; val d2 = vx * ax + vy * ay + vz * az; if (d1 <= 0 && d2 <= 0) return off(0.0, 0.0)
            val bx = p[0] - t[3]; val by = p[1] - t[4]; val bz = p[2] - t[5]; val d3 = ux * bx + uy * by + uz * bz; val d4 = vx * bx + vy * by + vz * bz; if (d3 >= 0 && d4 <= d3) return off(1.0, 0.0)
            val vc = d1 * d4 - d3 * d2; if (vc <= 0 && d1 >= 0 && d3 <= 0) return off(if (d1 == d3) 0.0 else d1 / (d1 - d3), 0.0)
            val cx = p[0] - t[6]; val cy = p[1] - t[7]; val cz = p[2] - t[8]; val d5 = ux * cx + uy * cy + uz * cz; val d6 = vx * cx + vy * cy + vz * cz; if (d6 >= 0 && d5 <= d6) return off(0.0, 1.0)
            val vb = d5 * d2 - d1 * d6; if (vb <= 0 && d2 >= 0 && d6 <= 0) return off(0.0, if (d2 == d6) 0.0 else d2 / (d2 - d6))
            val va = d3 * d6 - d5 * d4; if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) { val s = d4 - d3 + (d5 - d6); val w = if (s == 0.0) 0.0 else (d4 - d3) / s; return off(1 - w, w) }
            val all = va + vb + vc; return if (all == 0.0) off(0.0, 0.0) else off(vb / all, vc / all)
        }
    }
}
