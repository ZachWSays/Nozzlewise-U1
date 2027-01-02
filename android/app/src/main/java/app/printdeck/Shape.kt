package app.printdeck

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where a model is cut: straight across the bed's [axis] (0 left to right, 1 front to back, 2 up), [at] mm from its lower side as it stands. */
data class Slash(val axis: Int, val at: Double) {
    /** The two directions that lie in the cut, so that seen from its upper, right or back side they go left around. */
    val across get() = when (axis) { 0 -> 1 to 2; 1 -> 2 to 0; else -> 0 to 1 }
}

/**
 * What puts two halves back together, in mm. [at] are the middles, in the directions of [Slash.across] from the model's lower corner. Pins go [deep] into a half and
 * their holes are [gap] wider all around. A [loose] one goes into both halves; otherwise it is part of the lower one and points up, so that it prints without supports.
 */
data class Pins(val at: List<Pair<Double, Double>>, val wide: Double, val deep: Double, val gap: Double, val loose: Boolean) {
    /** One loose pin, standing. It is a little shorter than the two holes. */
    fun one(): Mesh { val out = ArrayList<FloatArray>(); val r = wide / 2; val h = 2 * deep; val c = min(r / 3, 0.6); rod(listOf(0.0 to r - c, c to r, h - c to r, h to r - c), true) { a, h2 -> doubleArrayOf(a.first, a.second, h2) }.let { out += it }; return Mesh(Mesh.room(out.size * 9).apply { out.forEach { put(it) }; rewind() }) }
    companion object {
        const val SIDES = 40
        fun circle(r: Double, i: Int) = (i * 2 * Math.PI / SIDES).let { r * Math.cos(it) to r * Math.sin(it) }
        /** A round shape through these heights and radii, closed at its end, and at its beginning too when [shut]. [to] puts it in place. */
        fun rod(rings: List<Pair<Double, Double>>, shut: Boolean, to: (Pair<Double, Double>, Double) -> DoubleArray): List<FloatArray> {
            val out = ArrayList<FloatArray>(); val p = rings.map { (h, r) -> Array(SIDES) { i -> to(circle(r, i), h).let { d -> FloatArray(3) { d[it].toFloat() + 0f } } } }
            fun put(a: FloatArray, b: FloatArray, c: FloatArray) { out += a + b + c }
            for (k in 0 until p.size - 1) for (i in 0 until SIDES) { val j = (i + 1) % SIDES; put(p[k][i], p[k][j], p[k + 1][j]); put(p[k][i], p[k + 1][j], p[k + 1][i]) }
            for (i in 1 until SIDES - 1) { put(p.last()[0], p.last()[i], p.last()[i + 1]); if (shut) put(p[0][0], p[0][i + 1], p[0][i]) }
            return out
        }
    }
}

/** Cuts a model in two along a plane and closes both halves. What is painted on it stays where it was. */
class Cutter private constructor(private val low: Boolean, private val high: Boolean, private val pins: Pins?) {
    /** Corners as numbers in a list that grows, three for each. */
    private class Points { var n = 0; var v = FloatArray(3072); fun add(x: Float, y: Float, z: Float) { if (n + 3 > v.size) v = v.copyOf(v.size * 2); v[n++] = x; v[n++] = y; v[n++] = z } }
    /** Triangles of one half. [from] is the triangle each was part of, or -1 for those that close the cut, and [part] which part of it, if not all. */
    private class Side { val p = Points(); private var f = IntArray(1024); var count = 0; private set; fun from(i: Int) = f[i]; fun add(n: Int) { if (count == f.size) f = f.copyOf(count * 2); f[count++] = n }; val part = HashMap<Int, DoubleArray>(); }
    private var seen: Seam? = null
    private class Two(val low: Side, val high: Side)

    /** Cuts triangles, whose corners [xyz] gives, where [g] times a point is [w]. */
    private fun split(count: Int, corner: (Int) -> Int, xyz: (Int, Int) -> Float, g: DoubleArray, w: Double, place: ((Double, Double, Double) -> DoubleArray)? = null, first: (List<Boolean>) -> List<Boolean> = { it }): Two {
        val two = Two(Side(), Side()); val seam = Seam(g); val t = FloatArray(9); val d = DoubleArray(3); var volume = 0.0; val o = DoubleArray(3)
        for (f in 0 until count) {
            for (c in 0..2) { val i = corner(3 * f + c); for (a in 0..2) t[3 * c + a] = xyz(i, a); d[c] = g[0] * t[3 * c] + g[1] * t[3 * c + 1] + g[2] * t[3 * c + 2] - w }
            if (f == 0) for (a in 0..2) o[a] = t[a].toDouble()
            volume += (t[0] - o[0]) * ((t[4] - o[1]) * (t[8] - o[2]) - (t[5] - o[2]) * (t[7] - o[1])) - (t[1] - o[1]) * ((t[3] - o[0]) * (t[8] - o[2]) - (t[5] - o[2]) * (t[6] - o[0])) + (t[2] - o[2]) * ((t[3] - o[0]) * (t[7] - o[1]) - (t[4] - o[1]) * (t[6] - o[0]))
            // What lies exactly in the cut belongs to the upper half, everywhere, so nothing is left open or counted twice.
            val up = (0..2).count { d[it] >= 0 }
            if (up == 0 || up == 3) { val s = if (up == 3) two.high else two.low; if (if (up == 3) high else low) { for (c in 0..2) s.p.add(t[3 * c], t[3 * c + 1], t[3 * c + 2]); s.add(f) }; continue }
            val one = (0..2).first { (d[it] >= 0) == (up == 1) }; val b = (one + 1) % 3; val e = (one + 2) % 3
            val p = meet(t, d, one, b); val q = meet(t, d, one, e); val kp = d[one] / (d[one] - d[b]); val kq = d[one] / (d[one] - d[e])
            fun v(c: Int) = floatArrayOf(t[3 * c], t[3 * c + 1], t[3 * c + 2])
                fun own(c: Int) = doubleArrayOf(if (c == 1) 1.0 else 0.0, if (c == 2) 1.0 else 0.0)
            fun on(k: Double, c: Int) = DoubleArray(2) { own(one)[it] + (own(c)[it] - own(one)[it]) * k }
            val alone = if (up == 1) two.high else two.low; val rest = if (up == 1) two.low else two.high
            fun put(s: Side, x: FloatArray, y: FloatArray, z: FloatArray, px: DoubleArray, py: DoubleArray, pz: DoubleArray) {
                if (!(if (s === two.high) high else low) || x.contentEquals(y) || y.contentEquals(z) || x.contentEquals(z)) return
                for (c in listOf(x, y, z)) s.p.add(c[0], c[1], c[2]); s.part[s.count] = px + py + pz; s.add(f)
            }
            val pp = on(kp, b); val pq = on(kq, e)
            put(alone, v(one), p, q, own(one), pp, pq); put(rest, p, v(b), v(e), pp, own(b), own(e)); put(rest, p, v(e), q, pp, own(e), pq)
            if (up == 1) seam.add(p, q) else seam.add(q, p)
        }
        val over = volume < 0; seam.join(over); seen = seam; if (!low && !high) return two; val n = pins
        fun put(s: Side, c: FloatArray, back: Boolean) { for (k in if (back) BACK else ON) s.p.add(c[3 * k], c[3 * k + 1], c[3 * k + 2]); s.add(-1) }
        if (n == null || place == null) { for (c in seam.close(over)) { if (low) put(two.low, c, false); if (high) put(two.high, c, true) }; return two }
        // Where pins are, both halves are closed around them, and their sides and ends are put in.
        val inside = n.at.map { (a, b) -> place(a, b, 0.0).let { seam.holds(it[0], it[1], it[2]) } }; val mine = first(inside)
        fun half(s: Side, up: Boolean) {
            val hole = up || n.loose; val r = n.wide / 2 + if (hole) n.gap else 0.0; val h = (n.deep + if (hole) 0.4 else 0.0) * if (hole && !up) -1 else 1; val c = min(r / 3, 0.6) * if (h < 0) -1 else 1
            val on = n.at.indices.filter { if (hole) inside[it] else mine[it] }; val turned = place(0.0, 0.0, 0.0).let { z -> fun d(p: DoubleArray) = DoubleArray(3) { p[it] - z[it] }
                val a = d(place(1.0, 0.0, 0.0)); val b = d(place(0.0, 1.0, 0.0)); val e = d(place(0.0, 0.0, 1.0)); e[0] * (a[1] * b[2] - a[2] * b[1]) + e[1] * (a[2] * b[0] - a[0] * b[2]) + e[2] * (a[0] * b[1] - a[1] * b[0]) < 0 }
            for (t2 in seam.close(over, on.map { i -> List(Pins.SIDES) { k -> val (x, y) = Pins.circle(r, k); place(n.at[i].first + x, n.at[i].second + y, 0.0).let { p -> FloatArray(3) { p[it].toFloat() + 0f } } } })) put(s, t2, up)
            // Seen from inside the half, a hole's sides face into it, as a pin's face out.
            for (i in on) for (t2 in Pins.rod(listOf(0.0 to r, h - c to r, h to r - abs(c)), false) { (x, y), z -> place(n.at[i].first + x, n.at[i].second + y, z) }) put(s, t2, over != turned != up)
        }
        if (low) half(two.low, false); if (high) half(two.high, true)
        return two
    }
    /** Where a side crosses the cut. Both triangles along that side have to get the very same point. */
    private fun meet(t: FloatArray, d: DoubleArray, i: Int, j: Int): FloatArray {
        var a = i; var b = j; for (k in 0..2) { val c = t[3 * i + k].compareTo(t[3 * j + k]); if (c != 0) { if (c > 0) { a = j; b = i }; break } }
        if (d[a] == 0.0) return FloatArray(3) { t[3 * a + it] + 0f }; if (d[b] == 0.0) return FloatArray(3) { t[3 * b + it] + 0f }
        val k = d[a] / (d[a] - d[b]); return FloatArray(3) { (t[3 * a + it] + (t[3 * b + it].toDouble() - t[3 * a + it]) * k).toFloat() + 0f }
    }

    companion object {
        private val ON = intArrayOf(0, 1, 2); private val BACK = intArrayOf(0, 2, 1)
        /** Both halves of a model that stands as [t] at its own size, the lower or left or front one first. [at] is counted in that size. A half that isn't wanted, or has nothing in it, is null. */
        fun cut(m: Mesh, marks: Marks?, t: Turned, axis: Int, at: Double, low: Boolean = true, high: Boolean = true, pins: Pins? = null, percent: Double = 100.0): Pair<Mesh?, Mesh?> {
            val k = percent / 100; val c = Cutter(low, high, pins?.takeIf { it.at.isNotEmpty() }); val back = t.turn.back(); val (ax, ay) = Slash(axis, at).across
            /** From millimetres in the cut, and out of it, to the model file's own coordinates. */
            val file = { a: Double, b: Double, h: Double -> val s = DoubleArray(3); s[ax] = t.low[ax] + a / k; s[ay] = t.low[ay] + b / k; s[axis] = t.low[axis] + at + h / k; doubleArrayOf(back.x(s[0], s[1], s[2]), back.y(s[0], s[1], s[2]), back.z(s[0], s[1], s[2])) }
            val g = DoubleArray(3) { t.turn.m[3 * axis + it] }; val w = t.low[axis] + at; val make = m.make?.takeIf { it.pieces.isNotEmpty() }
            fun said(half: Side, n: Int, old: (Int) -> Twig?) = if (marks == null) emptyList() else List(half.count) { i -> half.from(i).let { f -> if (f < 0) null else old(f)?.let { twig -> half.part[i]?.let { Regrow.marks(twig, it, size(half.p.v, i)) } ?: twig } } }
            fun twig(n: Int) = marks!!.whole[n].toInt().let { if (it == 0) null else if (it == Marks.PARTS) marks.parts.getValue(n) else Twig.leaf(it) }
            if (make == null) {
                val v = m.xyz; val s = c.split(m.triangles, { it }, { i, a -> v.get(3 * i + a) }, g, w, file)
                fun half(h: Side) = if (h.count == 0) null else { if (h.count > Mesh.MOST) throw Mesh.TooDetailed(); Mesh(Mesh.room(h.p.n).apply { put(h.p.v, 0, h.p.n); rewind() }, null, if (marks == null) null else Marks.of(said(h, 0, ::twig))) }
                return half(s.low) to half(s.high)
            }
            var before = 0; val pieces = Pair(ArrayList<Piece>(), ArrayList<Piece>()); val twigs = Pair(ArrayList<Twig?>(), ArrayList<Twig?>())
            // Overlapping shapes each get the hole, and only the first of them the pin.
            val taken = BooleanArray(pins?.at?.size ?: 0)
            for (p in make.pieces) {
                val un = Turn(DoubleArray(9) { p.at[it % 3 * 3 + it / 3] }).back(); val place = { a: Double, b: Double, h: Double -> file(a, b, h).let { q -> val x = q[0] - p.at[9]; val y = q[1] - p.at[10]; val z = q[2] - p.at[11]; doubleArrayOf(un.x(x, y, z), un.y(x, y, z), un.z(x, y, z)) } }
                val q = DoubleArray(3) { a -> g[0] * p.at[3 * a] + g[1] * p.at[3 * a + 1] + g[2] * p.at[3 * a + 2] }; val s = c.split(p.corners.size / 3, { p.corners[it] }, { i, a -> p.xyz[3 * i + a] }, q, w - (g[0] * p.at[9] + g[1] * p.at[10] + g[2] * p.at[11]), place.takeIf { p.role == Role.Solid }) { l -> l.mapIndexed { i, it -> it && !taken[i] }.also { l2 -> l2.forEachIndexed { i, x -> if (x) taken[i] = true } } }; val start = before
                for ((h, to, into) in listOf(Triple(s.low, pieces.first, twigs.first), Triple(s.high, pieces.second, twigs.second))) {
                    if (h.count == 0) continue
                    val paint = p.paint?.let { all -> Array(h.count) { i -> h.from(i).let { f -> if (f < 0) null else all[f]?.let { old -> h.part[i]?.let { Regrow.paint(old, it, size(h.p.v, i)) } ?: old } } } }
                    to += Piece(p.role, p.filament, h.p.v.copyOf(h.p.n), IntArray(h.count * 3) { it }, paint, p.at, p.set)
                    if (p.role == Role.Solid) into += if (marks == null) emptyList() else said(h, 0) { f -> twig(start + f)?.let { if (p.mirrored) it.turnedOver() else it } }.map { if (p.mirrored) it?.turnedOver() else it }
                }
                if (p.role == Role.Solid) before += p.corners.size / 3
            }
            fun half(l: List<Piece>, said: List<Twig?>): Mesh? = if (l.none { it.role == Role.Solid }) null else whole(l, make, if (marks == null) null else Marks.of(said))
            return half(pieces.first, twigs.first) to half(pieces.second, twigs.second)
        }

        /** The same shapes as one mesh to draw and measure, the way [Arrivals] puts them together. */
        private fun whole(pieces: List<Piece>, from: Make, marks: Marks?): Mesh {
            val solid = pieces.filter { it.role == Role.Solid }; val n = solid.sumOf { it.corners.size / 3 }; if (n > Mesh.MOST) throw Mesh.TooDetailed(); val out = Mesh.room(n * 9)
            for (p in solid) { val over = p.mirrored; for (t in 0 until p.corners.size / 3) for (k in 0..2) p.point(p.corners[3 * t + if (over && k > 0) 3 - k else k]).let { (x, y, z) -> out.put(x.toFloat()); out.put(y.toFloat()); out.put(z.toFloat()) } }
            return Mesh(out.apply { rewind() }, from.of(pieces).takeIf { it.cuts || it.filaments.size > 1 }, marks)
        }
        /** Only what the cut looks like: outlines, each with its holes, in the coordinates of [xyz]. */
        fun outlines(count: Int, corner: (Int) -> Int, xyz: (Int, Int) -> Float, g: DoubleArray, w: Double): List<List<List<FloatArray>>> = Cutter(false, false, null).run { split(count, corner, xyz, g, w); seen!!.shapes() }
        /** The longest side of a triangle. */
        private fun size(v: FloatArray, n: Int): Double { fun far(a: Int, b: Int): Double { var s = 0.0; for (k in 0..2) { val d = (v[9 * n + 3 * a + k] - v[9 * n + 3 * b + k]).toDouble(); s += d * d }; return sqrt(s) }; return max(far(0, 1), max(far(1, 2), far(2, 0))) }
    }

    /** The edge that a cut leaves: every crossed triangle adds a bit of it. */
    private class Seam(g: DoubleArray) {
        private val place = HashMap<Triple<Float, Float, Float>, Int>(); private val points = ArrayList<FloatArray>(); private val next = ArrayList<ArrayList<Int>>()
        private val u: DoubleArray; private val v: DoubleArray
        init {
            val l = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).coerceAtLeast(1e-30); val n = DoubleArray(3) { g[it] / l }
            val a = if (abs(n[0]) < 0.6) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0); val r = a[0] * n[0] + a[1] * n[1] + a[2] * n[2]
            val b = DoubleArray(3) { a[it] - r * n[it] }; val k = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]); u = DoubleArray(3) { b[it] / k }
            v = doubleArrayOf(n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0])
        }
        private fun id(p: FloatArray) = place.getOrPut(Triple(p[0], p[1], p[2])) { points += p; next += ArrayList<Int>(1); points.size - 1 }
        fun add(p: FloatArray, q: FloatArray) { val a = id(p); val b = id(q); if (a != b) next[a] += b }

        private var loops = ArrayList<IntArray>(); private var outer = emptyList<IntArray>(); private var holes = emptyList<List<IntArray>>(); private var x = DoubleArray(0); private var y = DoubleArray(0)
        private fun flat(p: FloatArray) = p[0] * u[0] + p[1] * u[1] + p[2] * u[2] to p[0] * v[0] + p[1] * v[1] + p[2] * v[2]
        private fun within(l: IntArray, px: Double, py: Double): Boolean { var c = false; var j = l.size - 1; for (i in l.indices) { val a = l[i]; val b = l[j]; if ((y[a] > py) != (y[b] > py) && px < (x[b] - x[a]) * (py - y[a]) / (y[b] - y[a]) + x[a]) c = !c; j = i }; return c }
        /** The smallest outline around this place, unless that is in a hole of it. */
        private fun around(px: Double, py: Double) = outer.indices.firstOrNull { within(outer[it], px, py) && holes[it].none { h -> within(h, px, py) } }
        fun holds(a: Double, b: Double, c: Double) = around(a * u[0] + b * u[1] + c * u[2], a * v[0] + b * v[1] + c * v[2]) != null

        /** Joins the bits to whole outlines. They go left around, and the holes in them right around, however the model's triangles are listed. */
        fun join(over: Boolean) {
            // Two bits that run back along each other enclose nothing.
            for (a in next.indices) for (i in next[a].indices.reversed()) { val b = next[a][i]; if (next[b].remove(a as Any)) next[a].removeAt(i) }
            x = DoubleArray(points.size) { flat(points[it]).first }; y = DoubleArray(points.size) { flat(points[it]).second }
            val step = IntArray(points.size) { -1 }; val open = ArrayList<ArrayList<Int>>()
            for (s in next.indices) while (next[s].isNotEmpty()) {
                val way = ArrayList<Int>(); var at = s
                while (true) {
                    // A place it has been before closes a loop, so no loop ever touches itself.
                    if (step[at] >= 0) { val from = step[at]; val loop = way.subList(from, way.size); loop.forEach { step[it] = -1 }; if (loop.size > 2) loops += loop.toIntArray(); while (way.size > from) way.removeAt(way.lastIndex) }
                    step[at] = way.size; way += at; if (next[at].isEmpty()) break; at = next[at].removeAt(next[at].lastIndex)
                }
                way.forEach { step[it] = -1 }; if (way.size > 1) open += way
            }
            // A model with holes in its surface leaves loose ends. Each is joined to the nearest beginning.
            while (open.isNotEmpty()) {
                val a = open.removeAt(open.lastIndex); fun far(p: Int, q: Int) = (x[p] - x[q]).let { it * it } + (y[p] - y[q]).let { it * it }
                val b = open.minByOrNull { far(a.last(), it[0]) }; if (b != null && far(a.last(), b[0]) < far(a.last(), a[0])) { open.remove(b); open += ArrayList(a + b) } else if (a.toSet().size > 2) loops += a.distinct().toIntArray()
            }
            fun area(l: IntArray): Double { var s = 0.0; for (i in l.indices) { val p = l[i]; val q = l[(i + 1) % l.size]; s += (x[p] - x[l[0]]) * (y[q] - y[l[0]]) - (x[q] - x[l[0]]) * (y[p] - y[l[0]]) }; return s / 2 }
            val sized = loops.map { if (over) it.reversedArray() else it }.map { it to area(it) }.filter { it.second != 0.0 }; outer = sized.filter { it.second > 0 }.sortedBy { it.second }.map { it.first }; val into = outer.map { ArrayList<IntArray>() }
            for ((l, _) in sized.filter { it.second < 0 }) {
                // The middle of a side is never a corner that both share.
                val px = (x[l[0]] + x[l[1]]) / 2; val py = (y[l[0]] + y[l[1]]) / 2; val o = outer.indices.firstOrNull { within(outer[it], px, py) } ?: continue; into[o] += l
            }
            holes = into
        }
        /** Every outline with its holes, as places in the cut. */
        fun shapes() = outer.mapIndexed { i, l -> (listOf(l) + holes[i]).map { r -> r.map { points[it] } } }

        /** Triangles, nine numbers each, that fill the cut around these [rings]. They face the way the cut does, or against it when the model is inside out. */
        fun close(over: Boolean, rings: List<List<FloatArray>> = emptyList()): List<FloatArray> {
            val all = points + rings.flatten(); val more = rings.flatten().map(::flat); val fx = if (more.isEmpty()) x else x + more.map { it.first }; val fy = if (more.isEmpty()) y else y + more.map { it.second }; var n = points.size
            val also = outer.map { ArrayList<IntArray>() }; for (r in rings) { val l = IntArray(r.size) { n + it }; n += r.size; var a = 0.0; for (i in l.indices) { val p = l[i]; val q = l[(i + 1) % l.size]; a += (fx[p] - fx[l[0]]) * (fy[q] - fy[l[0]]) - (fx[q] - fx[l[0]]) * (fy[p] - fy[l[0]]) }; around(fx[l[0]], fy[l[0]])?.let { also[it] += if (a > 0) l.reversedArray() else l } }
            val out = ArrayList<FloatArray>()
            outer.forEachIndexed { i, l -> Fill(fx, fy).run(l, holes[i] + also[i]) { a, b, c -> val t = if (over) intArrayOf(a, c, b) else intArrayOf(a, b, c); out += FloatArray(9) { all[t[it / 3]][it % 3] } } }
            return out
        }
    }
}

/** What a cut through a model looks like, in mm from the model's lower corner, in the directions of [Slash.across]. [shapes] are outlines, each followed by its holes. */
class Across private constructor(val shapes: List<List<List<Pair<Double, Double>>>>, private val out: List<List<List<Pair<Double, Double>>>>) {
    private fun within(l: List<Pair<Double, Double>>, x: Double, y: Double): Boolean { var c = false; var j = l.size - 1; for (i in l.indices) { val a = l[i]; val b = l[j]; if ((a.second > y) != (b.second > y) && x < (b.first - a.first) * (y - a.second) / (b.second - a.second) + a.first) c = !c; j = i }; return c }
    private fun holds(s: List<List<List<Pair<Double, Double>>>>, x: Double, y: Double) = s.any { l -> within(l[0], x, y) && (1 until l.size).none { within(l[it], x, y) } }
    /** How far it is to the nearest edge, or less than nothing outside the model. */
    fun room(x: Double, y: Double): Double {
        if (!holds(shapes, x, y) || holds(out, x, y)) return -1.0
        var least = Double.MAX_VALUE
        for (s in shapes + out) for (l in s) for (i in l.indices) { val a = l[i]; val b = l[(i + 1) % l.size]; val ex = b.first - a.first; val ey = b.second - a.second; val q = ex * ex + ey * ey; val k = if (q < 1e-12) 0.0 else (((x - a.first) * ex + (y - a.second) * ey) / q).coerceIn(0.0, 1.0); val dx = x - a.first - k * ex; val dy = y - a.second - k * ey; val d = dx * dx + dy * dy; if (d < least) least = d }
        return sqrt(least)
    }

    companion object {
        fun of(m: Mesh, t: Turned, percent: Double, s: Slash): Across {
            val k = percent / 100; val g = DoubleArray(3) { t.turn.m[3 * s.axis + it] }; val w = t.low[s.axis] + s.at / k; val (a, b) = s.across
            fun flat(p: FloatArray, at: DoubleArray): Pair<Double, Double> { val x = p[0] * at[0] + p[1] * at[3] + p[2] * at[6] + at[9]; val y = p[0] * at[1] + p[1] * at[4] + p[2] * at[7] + at[10]; val z = p[0] * at[2] + p[1] * at[5] + p[2] * at[8] + at[11]; val v = doubleArrayOf(t.turn.x(x, y, z), t.turn.y(x, y, z), t.turn.z(x, y, z)); return (v[a] - t.low[a]) * k to (v[b] - t.low[b]) * k }
            val make = m.make?.takeIf { it.pieces.isNotEmpty() }; val v = m.xyz
            if (make == null) return Across(Cutter.outlines(m.triangles, { it }, { i, c -> v.get(3 * i + c) }, g, w).map { l -> l.map { r -> r.map { flat(it, Piece.HERE) } } }, emptyList())
            fun of(role: Role) = make.pieces.filter { it.role == role }.flatMap { p -> val q = DoubleArray(3) { c -> g[0] * p.at[3 * c] + g[1] * p.at[3 * c + 1] + g[2] * p.at[3 * c + 2] }; Cutter.outlines(p.corners.size / 3, { p.corners[it] }, { i, c -> p.xyz[3 * i + c] }, q, w - (g[0] * p.at[9] + g[1] * p.at[10] + g[2] * p.at[11])).map { l -> l.map { r -> r.map { flat(it, p.at) } } } }
            return Across(of(Role.Solid), of(Role.Cut))
        }
    }
}

/** Where pins can go: only where the model is thick enough all along them, so none ever comes out of its side. */
class Pinning(m: Mesh, t: Turned, percent: Double, private val s: Slash, wide: Double, private val deep: Double, gap: Double, loose: Boolean) {
    val section = Across.of(m, t, percent, s); private val size = (t.high[s.axis] - t.low[s.axis]) * percent / 100
    private val around = wide / 2 + gap + WALL; private val apart = wide + 2 * gap + 2 * WALL
    /** The cut, and the model at some steps to either side. The end of a hole needs something behind it as well. */
    private val all: List<Across> = listOf(section) + ((if (loose) listOf(-1, 1) else listOf(1)).flatMap { side -> listOf(0.34, 0.67, 1.0).map { side * (deep + 0.4 + WALL) * it } } + if (loose) emptyList() else listOf(-0.4)).map { s.copy(at = s.at + it) }.filter { it.at > 0 && it.at < size }.map { Across.of(m, t, percent, it) }
    /** Whether the halves aren't thick enough for pins this long. */
    val short = loose && s.at < deep + 0.4 + WALL || size - s.at < deep + 0.4 + WALL
    fun fits(x: Double, y: Double) = !short && all.all { it.room(x, y) >= around - 1e-6 }
    fun fits(p: Pair<Double, Double>, others: List<Pair<Double, Double>>) = fits(p.first, p.second) && others.none { hypot(it.first - p.first, it.second - p.second) < apart }

    /** As many as [n], as far from each other as the model allows, or fewer when there's no room for more. */
    fun best(n: Int): List<Pair<Double, Double>> {
        if (short || n < 1 || section.shapes.isEmpty()) return emptyList()
        val p = section.shapes.flatMap { it[0] }; val x0 = p.minOf { it.first }; val x1 = p.maxOf { it.first }; val y0 = p.minOf { it.second }; val y1 = p.maxOf { it.second }; val step = max(max(x1 - x0, y1 - y0) / 44, 0.4)
        val can = ArrayList<Pair<Double, Double>>(); var y = y0 + step / 2; while (y < y1) { var x = x0 + step / 2; while (x < x1) { if (fits(x, y)) can += x to y; x += step }; y += step }
        if (can.isEmpty()) return emptyList()
        val mx = can.sumOf { it.first } / can.size; val my = can.sumOf { it.second } / can.size; fun far(a: Pair<Double, Double>, b: Pair<Double, Double>) = hypot(a.first - b.first, a.second - b.second)
        if (n == 1) return listOf(can.minBy { far(it, mx to my) - min(section.room(it.first, it.second), 10.0) * 0.5 })
        val out = arrayListOf(can.maxBy { far(it, mx to my) }); while (out.size < n) { val next = can.maxBy { c -> out.minOf { far(it, c) } }; if (out.minOf { far(it, next) } < apart) break; out += next }
        return out
    }
    companion object { /** What stays between a hole and the outside. */ const val WALL = 1.2 }
}

/**
 * Fills a flat shape with triangles by cutting off one corner after another. Every point stays a corner of some triangle, also those halfway along a straight
 * side, so what is filled in joins the surface around it without gaps.
 */
class Fill(private val x: DoubleArray, private val y: DoubleArray) {
    private fun turn(a: Int, b: Int, c: Int) = (x[b] - x[a]) * (y[c] - y[a]) - (x[c] - x[a]) * (y[b] - y[a])

    /** [shape] goes left around, [holes] go right around. */
    fun run(shape: IntArray, holes: List<IntArray>, out: (Int, Int, Int) -> Unit) {
        var ring = shape.toList()
        if (holes.isNotEmpty()) for (h in holes.sortedByDescending { l -> l.maxOf { x[it] } }) ring = bridged(ring, h)
        val n = ring.size; if (n < 3) return
        val at = ring.toIntArray(); val next = IntArray(n) { (it + 1) % n }; val prev = IntArray(n) { (it + n - 1) % n }; val gone = BooleanArray(n)
        // Only corners that point inwards can be in the way.
        val x0 = at.minOf { x[it] }; val y0 = at.minOf { y[it] }; val side = max(at.maxOf { x[it] } - x0, at.maxOf { y[it] } - y0).coerceAtLeast(1e-12); val cells = sqrt(n.toDouble()).toInt().coerceIn(1, 256); val grid = HashMap<Int, ArrayList<Int>>()
        fun cell(v: Double, from: Double) = ((v - from) / side * cells).toInt().coerceIn(0, cells - 1)
        for (i in 0 until n) if (turn(at[prev[i]], at[i], at[next[i]]) <= 0) grid.getOrPut(cell(y[at[i]], y0) * cells + cell(x[at[i]], x0)) { ArrayList() } += i
        fun ear(i: Int): Boolean {
            val a = at[prev[i]]; val b = at[i]; val c = at[next[i]]; if (turn(a, b, c) <= 0) return false
            for (r in cell(min(y[a], min(y[b], y[c])), y0)..cell(max(y[a], max(y[b], y[c])), y0)) for (q in cell(min(x[a], min(x[b], x[c])), x0)..cell(max(x[a], max(x[b], x[c])), x0)) for (j in grid[r * cells + q] ?: continue) {
                val p = at[j]; if (gone[j] || p == a || p == b || p == c) continue
                if (turn(a, b, p) >= 0 && turn(b, c, p) >= 0 && turn(c, a, p) >= 0) return false
            }
            return true
        }
        /** How far from being a sliver. The best corners go first, which keeps the triangles sturdy. */
        fun shape(i: Int): Double { val a = at[prev[i]]; val b = at[i]; val c = at[next[i]]; fun d(p: Int, q: Int) = (x[p] - x[q]).let { it * it } + (y[p] - y[q]).let { it * it }
                return turn(a, b, c) / (d(a, b) + d(b, c) + d(c, a)).coerceAtLeast(1e-300) }
        class Turnout(val i: Int, val worth: Double, val when_: Int)
        val stamp = IntArray(n); val queue = PriorityQueue<Turnout>(n) { p, q -> q.worth.compareTo(p.worth) }; fun offer(i: Int) { stamp[i]++; if (ear(i)) queue += Turnout(i, shape(i), stamp[i]) }
        for (i in 0 until n) offer(i)
        var left = n; var start = 0
        while (left > 3) {
            var i = -1; while (queue.isNotEmpty()) { val t = queue.poll()!!; if (!gone[t.i] && stamp[t.i] == t.when_ && ear(t.i)) { i = t.i; break } }
            if (i < 0) {
                // Nothing is free of others: what was cut crosses itself, or a corner became an ear when another one left.
                while (gone[start]) start++; var j = start; var best = -1; do { if (ear(j)) { i = j; break }; if (best < 0 && turn(at[prev[j]], at[j], at[next[j]]) > 0) best = j; j = next[j] } while (j != start)
                if (i < 0) i = if (best >= 0) best else start
            }
            out(at[prev[i]], at[i], at[next[i]]); gone[i] = true; left--; val p = prev[i]; val q = next[i]; next[p] = q; prev[q] = p; offer(p); offer(q)
        }
        while (gone[start]) start++; out(at[prev[start]], at[start], at[next[start]])
    }

    /** One ring out of the ring and a hole in it, joined by a line there and back. */
    private fun bridged(ring: List<Int>, hole: IntArray): List<Int> {
        val h = hole.indices.maxBy { x[hole[it]] }; val hx = x[hole[h]]; val hy = y[hole[h]]
        // To the right of the hole's last point, the nearest side of the ring, and from there the corner that can be seen.
        var best = -1; var near = Double.MAX_VALUE
        for (i in ring.indices) { val a = ring[i]; val b = ring[(i + 1) % ring.size]
            if (y[a] <= hy && y[b] >= hy && y[a] != y[b]) { val at = x[a] + (hy - y[a]) / (y[b] - y[a]) * (x[b] - x[a]); if (at >= hx - 1e-12 && at < near) { near = at; best = if (x[a] > x[b]) i else (i + 1) % ring.size } } }
        if (best < 0) best = ring.indices.minBy { (x[ring[it]] - hx).let { d -> d * d } + (y[ring[it]] - hy).let { d -> d * d } }
        else {
            val m = ring[best]; val mx = x[m]; val my = y[m]; var least = Double.MAX_VALUE; val first = best
            fun inside(px: Double, py: Double): Boolean { fun s(ax: Double, ay: Double, bx: Double, by: Double) = (bx - ax) * (py - ay) - (by - ay) * (px - ax)
                val a = s(hx, hy, near, hy); val b = s(near, hy, mx, my); val c = s(mx, my, hx, hy); return a >= 0 && b >= 0 && c >= 0 || a <= 0 && b <= 0 && c <= 0 }
            for (i in ring.indices) { val p = ring[i]; if (i == first || x[p] < hx || !inside(x[p], y[p]) || x[p] == mx && y[p] == my && !sees(ring, i, hx, hy)) continue
                if (turn(ring[(i + ring.size - 1) % ring.size], p, ring[(i + 1) % ring.size]) > 0) continue
                val slope = abs(y[p] - hy) / (x[p] - hx).coerceAtLeast(1e-12); if (sees(ring, i, hx, hy) && (slope < least || slope == least && x[p] < x[ring[best]])) { least = slope; best = i } }
            // Where two corners are in one place, only one of them may look at the hole.
            if (!sees(ring, best, hx, hy)) ring.indices.firstOrNull { ring[it] == ring[best] && sees(ring, it, hx, hy) }?.let { best = it }
        }
        return ring.subList(0, best + 1) + List(hole.size + 1) { hole[(h + it) % hole.size] } + ring.subList(best, ring.size)
    }
    /** Whether a point lies in the corner that ring point [i] makes. */
    private fun sees(ring: List<Int>, i: Int, px: Double, py: Double): Boolean {
        val a = ring[(i + ring.size - 1) % ring.size]; val b = ring[i]; val c = ring[(i + 1) % ring.size]
        fun s(p: Int, q: Int) = (x[q] - x[p]) * (py - y[p]) - (y[q] - y[p]) * (px - x[p])
        return if (turn(a, b, c) > 0) s(a, b) >= 0 && s(b, c) >= 0 else s(a, b) >= 0 || s(b, c) >= 0
    }
}

/** Paint for a triangle that is part of a painted one. It is halved again and again until every piece is one color, or too small to matter. */
object Regrow {
    private class Leaf(val t: DoubleArray, val mark: Int)
    private const val FINE = 0.25
    /** [part] is where the new triangle's corners are in the old one, as how far along its two sides. [size] is its longest side. */
    fun marks(old: Twig, part: DoubleArray, size: Double): Twig {
        if (old.whole) return old
        val all = ArrayList<Leaf>(); fun go(w: Twig, t: DoubleArray) { if (w.whole) all += Leaf(flat(t), w.mark) else Twig.parts(t, w).forEachIndexed { i, q -> go(w.kids[i], q) } }; go(old, FULL)
        return grow(part, all, size, { Twig.leaf(it) }) { from, a, b -> Twig.half(from, a, b) }
    }
    fun paint(old: String, part: DoubleArray, size: Double): String? {
        val all = ArrayList<Leaf>(); Paint.split(old, FULL) { t, f -> all += Leaf(flat(t), f) }; if (all.isEmpty()) return null
        fun leaf(f: Int) = if (f < 3) "${DIGITS[f shl 2]}" else if (f < 18) "${DIGITS[f - 3]}C" else "${DIGITS[(f - 18).coerceAtMost(15)]}FC"
        // A tree is written from its end, so the last of the smaller triangles is the nearest to it.
        return grow(part, all, size, ::leaf) { from, a, b -> if (a == b && a.length <= 3 && a.last() in "048C") a else a.reversed().let { x -> ("${DIGITS[1 or (from shl 2)]}" + b.reversed() + x).reversed() } }.let { s -> if (s == leaf(0)) null else s }
    }
    private const val DIGITS = "0123456789ABCDEF"
    private val FULL = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0)
    private fun flat(t: DoubleArray) = doubleArrayOf(t[0], t[1], t[3], t[4], t[6], t[7])

    private fun <T> grow(t: DoubleArray, all: List<Leaf>, size: Double, leaf: (Int) -> T, half: (Int, T, T) -> T): T {
        val here = all.filter { meet(it.t, t) }; val first = here.firstOrNull() ?: return leaf(all.minBy { l -> val x = (t[0] + t[2] + t[4]) - (l.t[0] + l.t[2] + l.t[4]); val y = (t[1] + t[3] + t[5]) - (l.t[1] + l.t[3] + l.t[5]); x * x + y * y }.mark)
        if (here.all { it.mark == first.mark }) return leaf(first.mark)
        if (size <= FINE) { val x = (t[0] + t[2] + t[4]) / 3; val y = (t[1] + t[3] + t[5]) / 3; return leaf((here.find { holds(it.t, x, y) } ?: first).mark) }
        fun long(i: Int, j: Int) = (t[2 * i] - t[2 * j]).let { it * it } + (t[2 * i + 1] - t[2 * j + 1]).let { it * it }
        val s = doubleArrayOf(long(1, 2), long(2, 0), long(0, 1)); val c = if (s[0] >= s[1] && s[0] >= s[2]) 0 else if (s[1] >= s[2]) 1 else 2; val b = (c + 1) % 3; val e = (c + 2) % 3
        val mx = (t[2 * b] + t[2 * e]) / 2; val my = (t[2 * b + 1] + t[2 * e + 1]) / 2; val on = size * 0.7071
        return half(c, grow(doubleArrayOf(t[2 * c], t[2 * c + 1], t[2 * b], t[2 * b + 1], mx, my), here, on, leaf, half), grow(doubleArrayOf(mx, my, t[2 * e], t[2 * e + 1], t[2 * c], t[2 * c + 1]), here, on, leaf, half))
    }
    private fun holds(t: DoubleArray, x: Double, y: Double): Boolean { fun s(i: Int, j: Int) = (t[2 * j] - t[2 * i]) * (y - t[2 * i + 1]) - (t[2 * j + 1] - t[2 * i + 1]) * (x - t[2 * i])
                val a = s(0, 1); val b = s(1, 2); val c = s(2, 0); return a >= 0 && b >= 0 && c >= 0 || a <= 0 && b <= 0 && c <= 0 }
    /** Whether two triangles overlap by more than an edge. */
    private fun meet(p: DoubleArray, q: DoubleArray): Boolean {
        for (r in listOf(p, q)) for (i in 0..2) { val j = (i + 1) % 3; val nx = r[2 * j + 1] - r[2 * i + 1]; val ny = r[2 * i] - r[2 * j]
            var a = Double.MAX_VALUE; var b = -Double.MAX_VALUE; var c = Double.MAX_VALUE; var d = -Double.MAX_VALUE
            for (k in 0..2) { val u = p[2 * k] * nx + p[2 * k + 1] * ny; a = min(a, u); b = max(b, u); val v = q[2 * k] * nx + q[2 * k + 1] * ny; c = min(c, v); d = max(d, v) }
            if (b <= c + 1e-12 || d <= a + 1e-12) return false }
        return true
    }
}

/** Finds the side a model prints best on: a good hold on the bed, little to support, and not too tall. */
object LayFlat {
    /** The turn that lays it down, or null when it already lies as well as it can. */
    fun of(m: Mesh, now: Turn): Turn? {
        val n = m.triangles; if (n == 0) return null
        val p = FloatArray(n * 9); val v = m.xyz; for (i in 0 until n * 3) { val x = v.get(3 * i).toDouble(); val y = v.get(3 * i + 1).toDouble(); val z = v.get(3 * i + 2).toDouble(); p[3 * i] = now.x(x, y, z).toFloat(); p[3 * i + 1] = now.y(x, y, z).toFloat(); p[3 * i + 2] = now.z(x, y, z).toFloat() }
        // How each triangle faces and how big it is.
        val f = FloatArray(n * 4); var volume = 0.0; var all = 0.0; val mid = DoubleArray(3); val t = FloatArray(9)
        for (i in 0 until n) {
            p.copyInto(t, 0, 9 * i, 9 * i + 9); val g = facing(t); val ux = (t[3] - t[0]).toDouble(); val uy = (t[4] - t[1]).toDouble(); val uz = (t[5] - t[2]).toDouble(); val wx = (t[6] - t[0]).toDouble(); val wy = (t[7] - t[1]).toDouble(); val wz = (t[8] - t[2]).toDouble()
            val a = sqrt((uy * wz - uz * wy).let { it * it } + (uz * wx - ux * wz).let { it * it } + (ux * wy - uy * wx).let { it * it }) / 2
            for (k in 0..2) f[4 * i + k] = g[k]; f[4 * i + 3] = a.toFloat(); all += a
            val c = (t[0].toDouble() * (t[4].toDouble() * t[8] - t[5].toDouble() * t[7]) - t[1].toDouble() * (t[3].toDouble() * t[8] - t[5].toDouble() * t[6]) + t[2].toDouble() * (t[3].toDouble() * t[7] - t[4].toDouble() * t[6])) / 6
            volume += c; for (k in 0..2) mid[k] += c * (t[k] + t[3 + k] + t[6 + k]) / 4
        }
        if (all <= 0) return null; val sign = if (volume < 0) -1 else 1; if (abs(volume) > 1e-9) for (k in 0..2) mid[k] /= volume
        // Sides that face the same way count as one. The largest are worth trying.
        val ways = HashMap<Int, DoubleArray>()
        for (i in 0 until n) { val a = f[4 * i + 3].toDouble(); if (a <= 0) continue; fun q(k: Int) = ((f[4 * i + k] + 1) * 24).toInt()
                val w = ways.getOrPut(q(0) * 10000 + q(1) * 100 + q(2)) { DoubleArray(4) }; for (k in 0..2) w[k] += f[4 * i + k] * a * sign; w[3] += a }
        fun unit(d: DoubleArray): DoubleArray? { val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); return if (l < 1e-9) null else doubleArrayOf(d[0] / l, d[1] / l, d[2] / l) }
        val down = doubleArrayOf(0.0, 0.0, -1.0); val tries = arrayListOf(down)
        for (d in ways.values.sortedByDescending { it[3] }.take(40).mapNotNull(::unit) + (0..2).flatMap { k -> listOf(-1.0, 1.0).map { s -> DoubleArray(3) { if (it == k) s else 0.0 } } }) if (tries.none { it[0] * d[0] + it[1] * d[1] + it[2] * d[2] > 0.9999 }) tries += d
        val box = DoubleArray(3) { k -> var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE; for (i in 0 until n * 3) { lo = min(lo, p[3 * i + k]); hi = max(hi, p[3 * i + k]) }; (hi - lo).toDouble() }; val size = cbrt(box[0].coerceAtLeast(0.1) * box[1].coerceAtLeast(0.1) * box[2].coerceAtLeast(0.1)); val skip = max(1, n / 200_000)

        fun cost(d: DoubleArray): Double {
            var low = Double.MAX_VALUE; var high = -Double.MAX_VALUE; for (i in 0 until n * 3) { val h = -(p[3 * i] * d[0] + p[3 * i + 1] * d[1] + p[3 * i + 2] * d[2]); if (h < low) low = h; if (h > high) high = h }
            var hold = 0.0; var under = 0.0; val touch = ArrayList<Pair<Double, Double>>(); val a = if (abs(d[0]) < 0.6) doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 1.0, 0.0)
            val u = doubleArrayOf(a[1] * d[2] - a[2] * d[1], a[2] * d[0] - a[0] * d[2], a[0] * d[1] - a[1] * d[0]); val w = doubleArrayOf(d[1] * u[2] - d[2] * u[1], d[2] * u[0] - d[0] * u[2], d[0] * u[1] - d[1] * u[0])
            for (i in 0 until n) {
                val c = (f[4 * i] * d[0] + f[4 * i + 1] * d[1] + f[4 * i + 2] * d[2]) * sign; if (c < 0.72) continue
                fun h(k: Int) = -(p[9 * i + 3 * k] * d[0] + p[9 * i + 3 * k + 1] * d[1] + p[9 * i + 3 * k + 2] * d[2]) - low
                val x = h(0); val y = h(1); val z = h(2)
                if (c > 0.998 && max(x, max(y, z)) < 0.1) { hold += f[4 * i + 3]; if (touch.size < 60_000) for (k in 0..2) touch += (p[9 * i + 3 * k] * u[0] + p[9 * i + 3 * k + 1] * u[1] + p[9 * i + 3 * k + 2] * u[2]) to (p[9 * i + 3 * k] * w[0] + p[9 * i + 3 * k + 1] * w[1] + p[9 * i + 3 * k + 2] * w[2]) }
                else if (i % skip == 0) under += f[4 * i + 3] * c * ((x + y + z) / 3 + 0.05 * size) * skip
            }
            // It falls over when its middle isn't above what it stands on.
            val hull = Turned.hull(touch); val mx = mid[0] * u[0] + mid[1] * u[1] + mid[2] * u[2]; val my = mid[0] * w[0] + mid[1] * w[1] + mid[2] * w[2]
            val stands = hull.size > 2 && hull.indices.all { i -> val s = hull[i]; val e = hull[(i + 1) % hull.size]; (e.first - s.first) * (my - s.second) - (e.second - s.second) * (mx - s.first) >= -1e-6 }
            return 3 * under / (size * size * size) + 0.35 * (high - low) / size - 0.6 * min(hold / (size * size), 1.0) + (if (stands) 0.0 else 0.6) + if (hold < 0.01 * size * size) 0.6 else 0.0
        }
        val here = cost(down); val best = tries.drop(1).minByOrNull(::cost) ?: return null
        return if (cost(best) < here - 0.03) Turn.down(best[0], best[1], best[2]) else null
    }
}
