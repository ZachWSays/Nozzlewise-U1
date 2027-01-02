package app.printdeck

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Stands in for the slicer, which a browser can't run. It really cuts the models into layers and draws walls, infill, supports and the tower with
 * the chosen settings, so what is shown belongs to what is on the bed. But it is a simple one: what it makes is only to look at, and its times and
 * weights are about right at best. Distances from the outline are worked out on a fine grid, and every wall is where that distance is just so.
 */
class Pretended(private val puts: List<Make.Put>, private val at: List<Spot>, private val p: JSONObject, private val count: Int, private val mixes: List<Mix>, private val tower: Tower?, val copies: List<Copy>, private val bed: Bed) {
    class Out(val seconds: Double, val grams: Double, val metres: Double, val layers: Int, val took: Double, val each: List<Double>, val block: Double, val tools: Set<Int>, val path: Toolpath?)
    private class Stroke(val kind: Int, val tool: Int, val xy: FloatArray, val n: Int)

    private fun num(k: String, or: Double): Double = (p.optJSONArray(k)?.optString(0) ?: p.optString(k)).trim().removeSuffix("%").toDoubleOrNull() ?: or
    private fun on(k: String) = p.optString(k).let { it == "1" || it == "true" }
    private val high = num("layer_height", 0.2).coerceIn(0.04, 1.0); private val first = num("initial_layer_print_height", high).coerceIn(0.05, 1.0)
    private val wide = num("line_width", 0.42).let { if (it < 0.1 || it > 2) 0.42 else it }
    private val vase = on("spiral_mode"); private val loops = if (vase) 1 else num("wall_loops", 2.0).toInt().coerceIn(1, 20)
    private val lids = if (vase) 0 else num("top_shell_layers", 4.0).toInt(); private val floor = num("bottom_shell_layers", 3.0).toInt(); private val dense = if (vase) 0.0 else num("sparse_infill_density", 15.0) / 100
    private val pattern = p.optString("sparse_infill_pattern"); private val turns = p.optString("print_sequence") == "by object"
    private val brim = if (p.optString("brim_type") in listOf("outer_only", "outer_and_inner", "brim_ears")) num("brim_width", 5.0) else 0.0
    private val rough = p.optString("fuzzy_skin").let { it.isNotEmpty() && it != "none" }; private val iron = p.optString("ironing_type").let { it.isNotEmpty() && it != "no ironing" }
    private val held = on("enable_support"); private val kind = p.optString("support_type"); private val tree = kind.startsWith("tree"); private val asked = "manual" in kind; private val bedOnly = on("support_on_build_plate_only")
    private val steep = num("support_threshold_angle", 30.0).let { if (it < 5) 30.0 else min(it, 80.0) }; private val apart = if (num("support_top_z_distance", 0.2) > 0.05) 1 else 0; private val facing = num("support_interface_top_layers", 2.0).toInt().coerceIn(0, 6)
    private val base = num("support_filament", 0.0).toInt() - 1; private val face = num("support_interface_filament", 0.0).toInt() - 1
    private val rounds = mixes.map { m -> m.order.map { m.parts[it].first } }
    /** The nozzle for filament [t] on layer [l]: one that is mixed changes with the layers. */
    private fun nozzle(t: Int, l: Int) = if (t < count) t else rounds[t - count].let { it[l % it.size] }

    private var paused = 0L
    /** Lets the page draw now and then. */
    private suspend fun breathe() { if (System.nanoTime() - paused > 30_000_000) { delay(1); paused = System.nanoTime() } }

    suspend fun run(tell: (Int, String) -> Unit): Out {
        val began = System.nanoTime(); paused = began; val all = ArrayList<List<List<Stroke>>>()
        puts.forEachIndexed { i, u -> all += Cutting(u) { part, what -> tell(((i + part) / puts.size * 90).toInt(), what) }.layers() }
        tell(92, "Writing it all down"); breathe(); return write(all, began)
    }

    /** One model of the plate, in layers. */
    private inner class Cutting(private val u: Make.Put, private val tell: (Double, String) -> Unit) {
        private val size = DoubleArray(3) { (u.turned.high[it] - u.turned.low[it]) * u.scale }
        private val n = max(1, ((size[2] - first) / high).roundToInt() + 1)
        private val room = max(3.0, if (brim > 0) brim + 1.5 else 3.0) + if (held) 3 else 0
        private val step = max(0.3, sqrt((size[0] + 2 * room) * (size[1] + 2 * room) / 170_000)).toFloat()
        private val w = ceil((size[0] + 2 * room) / step).toInt() + 1; private val h = ceil((size[1] + 2 * room) / step).toInt() + 1
        private fun mid(l: Int) = if (l == 0) first / 2 else first + (l - 0.5) * high
        /** The layer that something this high is in. */
        private fun layer(z: Double) = if (z < first) 0 else ((z - first) / high).toInt() + 1

        private inner class Part(val xyz: FloatArray, val tone: IntArray, val main: Int, val cut: Boolean) {
            val count = tone.size; val many = tone.any { it != main }; val from = IntArray(count); val to = IntArray(count)
            val byStart: IntArray
            init {
                for (t in 0 until count) { val a = xyz[9 * t + 2]; val b = xyz[9 * t + 5]; val c = xyz[9 * t + 8]; from[t] = (layerAbove(min(a, min(b, c))) - 1).coerceAtLeast(0); to[t] = layerAbove(max(a, max(b, c))) } // one more each way, for those that end just where a layer is cut
                val many = IntArray(n + 2); for (t in 0 until count) many[from[t].coerceIn(0, n) + 1]++; for (i in 0..n) many[i + 1] += many[i]; byStart = IntArray(count); for (t in 0 until count) byStart[many[from[t].coerceIn(0, n)]++] = t
            }
            var next = 0; var live = IntArray(256); var alive = 0
            fun begin() { next = 0; alive = 0 }
            fun upTo(l: Int) { var k = 0; for (i in 0 until alive) if (to[live[i]] >= l) live[k++] = live[i]; alive = k; while (next < count && from[byStart[next]] <= l) { val t = byStart[next++]; if (to[t] >= l) { if (alive == live.size) live = live.copyOf(alive * 2); live[alive++] = t } } }
        }
        /** The first layer whose middle is at or above this. */
        private fun layerAbove(z: Float): Int = if (z <= first / 2) 0 else ceil((z - first) / high + 0.5 - 1e-6).toInt().coerceAtLeast(1)

        private fun of(q: Piece): Part {
            val solid = Piece(Role.Solid, max(1, q.filament), q.xyz, q.corners, q.paint, q.at); val m = Make(listOf(solid), emptyList()); val d = Drawn.of(m); val all = d.tone.size; val t = u.turned
            val v = FloatArray(all * 9); for (i in 0 until all * 3) { val a = d.xyz.get(3 * i).toDouble(); val b = d.xyz.get(3 * i + 1).toDouble(); val c = d.xyz.get(3 * i + 2).toDouble()
                v[3 * i] = ((t.turn.x(a, b, c) - t.low[0]) * u.scale + room).toFloat(); v[3 * i + 1] = ((t.turn.y(a, b, c) - t.low[1]) * u.scale + room).toFloat(); v[3 * i + 2] = ((t.turn.z(a, b, c) - t.low[2]) * u.scale).toFloat() }
            val to = IntArray(m.filaments.size) { u.tool(m.filaments[it]) }; return Part(v, IntArray(all) { to[d.tone[it].toInt()] }, u.tool(max(1, q.filament)), q.role == Role.Cut)
        }
        private val parts: List<Part> = u.pieces.filter { it.role == Role.Solid || it.role == Role.Cut }.map(::of)
        /** A shape with settings of its own for what is inside it. */
        private inner class Zone(val part: Part, q: Piece) { val tool = q.tool ?: if (q.filament > 0) u.tool(q.filament) else null; val loops = q.set["wall_loops"]?.toIntOrNull()?.coerceIn(0, 20) ?: this@Pretended.loops; val dense = q.set["sparse_infill_density"]?.trimEnd('%')?.toDoubleOrNull()?.div(100) ?: this@Pretended.dense }
        private val zones = if (vase) emptyList() else u.pieces.filter { it.role == Role.Zone }.map { Zone(of(it), it) }
        /** Where supports are wanted (true) and where they aren't. */
        private val limits = if (held) u.pieces.filter { it.role == Role.Hold || it.role == Role.Block }.map { of(it) to (it.role == Role.Hold) } else emptyList(); private val limit = HashMap<Int, ByteArray>()
        /** Which zone each point of the grid is in on this layer, from 1. */
        private val spot = ByteArray(w * h); private val most = maxOf(loops, zones.maxOfOrNull { it.loops } ?: 0)
        private fun zone(i: Int) = spot[i].toInt().let { if (it == 0) null else zones[it - 1] }; private fun loops(i: Int) = zone(i)?.loops ?: loops

        private var ax = FloatArray(1024); private var ay = FloatArray(1024); private var bx = FloatArray(1024); private var by = FloatArray(1024); private var of = IntArray(1024); private var cuts = 0; private var segs = 0
        private fun section(q: Part, l: Int) {
            val z = mid(l).toFloat(); val v = q.xyz
            for (i in 0 until q.alive) {
                val t = q.live[i]; val o = 9 * t; var k = 0; var x0 = 0f; var y0 = 0f; var x1 = 0f; var y1 = 0f; var up = false
                // Always from the lower end, so that both triangles on an edge get the very same point. A hair between them would let a row of the grid through.
                for (e in 0..2) { val i0 = o + 3 * e; val i1 = o + 3 * ((e + 1) % 3); val rises = v[i1 + 2] - z >= 0; if ((v[i0 + 2] - z >= 0) == rises) continue
                    val a = if (rises) i0 else i1; val b = if (rises) i1 else i0; val za = v[a + 2] - z; val zb = v[b + 2] - z; val s = za / (za - zb); val x = v[a] + (v[b] - v[a]) * s; val y = v[a + 1] + (v[b + 1] - v[a + 1]) * s; if (k++ == 0) { x0 = x; y0 = y; up = rises } else { x1 = x; y1 = y } }
                if (k < 2) continue
                // Long ones in pieces, as each looks at a whole box of the grid.
                val many = max(1, ceil(max(abs(x1 - x0), abs(y1 - y0)) / 6).toInt()); if (segs + many > ax.size) { val s = max(ax.size * 2, segs + many); ax = ax.copyOf(s); ay = ay.copyOf(s); bx = bx.copyOf(s); by = by.copyOf(s); of = of.copyOf(s) }
                for (m in 0 until many) { val a = m.toFloat() / many; val b = (m + 1f) / many; val j = segs++; val px = x0 + (x1 - x0) * a; val py = y0 + (y1 - y0) * a; val qx = if (m == many - 1) x1 else x0 + (x1 - x0) * b; val qy = if (m == many - 1) y1 else y0 + (y1 - y0) * b
                    if (up) { ax[j] = px; ay[j] = py; bx[j] = qx; by[j] = qy } else { ax[j] = qx; ay[j] = qy; bx[j] = px; by[j] = py }; of[j] = q.tone[t] }
            }
        }
        /** Which points of the grid are inside what was just cut. */
        private val turnsAt = Array(h) { FloatArray(16) }; private val turnsBy = Array(h) { ByteArray(16) }; private val turnsN = IntArray(h)
        private fun fill(into: ByteArray, from: Int, until: Int, value: Byte) {
            turnsN.fill(0)
            for (i in from until until) { if (ay[i] == by[i]) continue; val down = ay[i] > by[i]; val y0 = min(ay[i], by[i]); val y1 = max(ay[i], by[i]); var r = ceil(y0 / step).toInt().coerceAtLeast(0); if (r > 0 && (r - 1) * step >= y0) r-- else if (r * step < y0) r++ // as exact as the end below, so no row falls between two lines
                val s = (bx[i] - ax[i]) / (by[i] - ay[i])
                while (r < h && r * step < y1) { val k = turnsN[r]; if (k == turnsAt[r].size) { turnsAt[r] = turnsAt[r].copyOf(2 * k); turnsBy[r] = turnsBy[r].copyOf(2 * k) }; val x = ax[i] + (r * step - ay[i]) * s; val a = turnsAt[r]; val b = turnsBy[r]; var j = k
                    while (j > 0 && a[j - 1] > x) { a[j] = a[j - 1]; b[j] = b[j - 1]; j-- }; a[j] = x; b[j] = if (down) -1 else 1; turnsN[r] = k + 1; r++ } }
            for (r in 0 until h) { var wind = 0; val a = turnsAt[r]; val b = turnsBy[r]; for (k in 0 until turnsN[r] - 1) { wind += b[k]; if (wind == 0) continue; val x0 = ceil(a[k] / step).toInt().coerceAtLeast(0); val x1 = min(w - 1, floor(a[k + 1] / step).toInt()); for (c in x0..x1) into[r * w + c] = value } }
        }

        private val reach = (most * wide + wide).toFloat()
        private var far = FloatArray(w * h); private val near = IntArray(w * h)
        /** How far each point of the grid is from the outline, below zero outside it. Only near it; elsewhere it is [r]. */
        private fun measure(inside: ByteArray, r: Float) {
            far.fill(r * r)
            for (i in 0 until segs) {
                val x0 = ((min(ax[i], bx[i]) - r) / step).toInt().coerceAtLeast(0); val x1 = min(w - 1, ((max(ax[i], bx[i]) + r) / step).toInt() + 1); val y0 = ((min(ay[i], by[i]) - r) / step).toInt().coerceAtLeast(0); val y1 = min(h - 1, ((max(ay[i], by[i]) + r) / step).toInt() + 1)
                val dx = bx[i] - ax[i]; val dy = by[i] - ay[i]; val l = dx * dx + dy * dy; val t = of[i]
                for (y in y0..y1) { val py = y * step - ay[i]; for (x in x0..x1) { val px = x * step - ax[i]; val s = if (l == 0f) 0f else ((px * dx + py * dy) / l).coerceIn(0f, 1f); val qx = px - s * dx; val qy = py - s * dy; val d = qx * qx + qy * qy; val k = y * w + x; if (d < far[k]) { far[k] = d; near[k] = t } } }
            }
            val most = r * r; for (k in far.indices) { val d = if (far[k] >= most) r else sqrt(far[k]); far[k] = if (inside[k].toInt() != 0) d else -d }
        }

        private val goes = IntArray(2 * w * h)
        /** The lines along which [f] is [level], with more of it on the left. */
        private fun contours(f: FloatArray, level: Float, each: (FloatArray, Int) -> Unit) {
            val starts = ArrayList<Int>()
            for (y in 0 until h - 1) { val r = y * w; for (x in 0 until w - 1) {
                val k = r + x; val a = f[k] > level; val b = f[k + 1] > level; val c = f[k + w + 1] > level; val d = f[k + w] > level; if (a == b && b == c && c == d) continue
                val down = 2 * k; val right = 2 * (k + 1) + 1; val up = 2 * (k + w); val left = 2 * k + 1; fun go(p: Int, q: Int) { goes[p] = q + 1; starts += p }
                when ((if (a) 1 else 0) + (if (b) 2 else 0) + (if (c) 4 else 0) + if (d) 8 else 0) {
                    1 -> go(down, left); 2 -> go(right, down); 3 -> go(right, left); 4 -> go(up, right); 6 -> go(up, down); 7 -> go(up, left); 8 -> go(left, up); 9 -> go(down, up); 11 -> go(right, up); 12 -> go(left, right); 13 -> go(down, right); 14 -> go(left, down)
                    5 -> { go(down, left); go(up, right) }; 10 -> { go(right, down); go(left, up) }
                }
            } }
            var pts = FloatArray(512)
            for (s in starts) { if (goes[s] == 0) continue; var e = s; var m = 0
                while (goes[e] != 0) { if (2 * m + 4 > pts.size) pts = pts.copyOf(pts.size * 2); val k = e / 2; val o = if (e % 2 == 0) k + 1 else k + w; val g = (level - f[k]) / (f[o] - f[k]); pts[2 * m] = (k % w + if (e % 2 == 0) g else 0f) * step; pts[2 * m + 1] = (k / w + if (e % 2 == 0) 0f else g) * step; m++; val q = goes[e] - 1; goes[e] = 0; e = q }
                if (m < 4) continue; pts[2 * m] = pts[0]; pts[2 * m + 1] = pts[1]; m++; val k = plain(pts, m); each(pts, k) }
        }
        /** Leaves out the points that lie on the way anyhow. */
        private fun plain(p: FloatArray, n: Int): Int {
            var k = 1; var from = 0; var i = 2
            while (i < n) { val x0 = p[2 * from]; val y0 = p[2 * from + 1]; val dx = p[2 * i] - x0; val dy = p[2 * i + 1] - y0; val l = hypot(dx, dy); var ok = i - from < 40 && l > 0
                if (ok) for (j in from + 1 until i) if (abs((p[2 * j] - x0) * dy - (p[2 * j + 1] - y0) * dx) > 0.035f * l) { ok = false; break }
                if (!ok) { p[2 * k] = p[2 * i - 2]; p[2 * k + 1] = p[2 * i - 1]; k++; from = i - 1; /* what was read stays ahead of what is written */ }; i++ }
            p[2 * k] = p[2 * n - 2]; p[2 * k + 1] = p[2 * n - 1]; return k + 1
        }

        private val inside = Array(n) { ByteArray(w * h) }
        private fun grown(a: ByteArray, r: Int): ByteArray { if (r <= 0) return a
            val b = ByteArray(w * h); for (y in 0 until h) { var last = -1000; for (x in 0 until w) { if (a[y * w + x].toInt() != 0) last = x; if (x - last <= r) b[y * w + x] = 1 }; last = 100000; for (x in w - 1 downTo 0) { if (a[y * w + x].toInt() != 0) last = x; if (last - x <= r) b[y * w + x] = 1 } }
            val c = ByteArray(w * h); for (x in 0 until w) { var last = -1000; for (y in 0 until h) { if (b[y * w + x].toInt() != 0) last = y; if (y - last <= r) c[y * w + x] = 1 }; last = 100000; for (y in h - 1 downTo 0) { if (b[y * w + x].toInt() != 0) last = y; if (last - y <= r) c[y * w + x] = 1 } }; return c }

        /** Calls [f] with every point of the grid under this triangle, and how high the triangle is there. */
        private inline fun over(v: FloatArray, o: Int, f: (Int, Float) -> Unit) {
            val x0 = v[o]; val y0 = v[o + 1]; val ux = v[o + 3] - x0; val uy = v[o + 4] - y0; val vx = v[o + 6] - x0; val vy = v[o + 7] - y0; val d = ux * vy - uy * vx; if (abs(d) < 1e-9f) return
            for (y in ceil(min(y0, min(v[o + 4], v[o + 7])) / step).toInt().coerceAtLeast(0)..min(h - 1, floor(max(y0, max(v[o + 4], v[o + 7])) / step).toInt())) for (x in ceil(min(x0, min(v[o + 3], v[o + 6])) / step).toInt().coerceAtLeast(0)..min(w - 1, floor(max(x0, max(v[o + 3], v[o + 6])) / step).toInt())) {
                val px = x * step - x0; val py = y * step - y0; val a = (px * vy - py * vx) / d; val b = (ux * py - uy * px) / d; if (a >= -1e-4f && b >= -1e-4f && a + b <= 1.0002f) f(y * w + x, v[o + 2] + a * (v[o + 5] - v[o + 2]) + b * (v[o + 8] - v[o + 2])) }
        }
        private fun tilt(v: FloatArray, o: Int): Float { val ax = v[o + 3] - v[o]; val ay = v[o + 4] - v[o + 1]; val az = v[o + 5] - v[o + 2]; val bx = v[o + 6] - v[o]; val by = v[o + 7] - v[o + 1]; val bz = v[o + 8] - v[o + 2]; val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx; val l = sqrt(x * x + y * y + z * z); return if (l == 0f) 0f else (if (u.turned.turn.mirrored) -z else z) / l }

        /** Where supports stand on each layer: 1 is support and 2 what touches the model. */
        private suspend fun supports(): Array<ByteArray>? {
            if (!held) return null
            // What the owner painted: 1 for supports, 2 for none.
            val wishes = HashMap<Int, ByteArray>(); u.marks?.takeIf { !it.none }?.let { m -> val s = u.pieces.filter { it.role == Role.Solid }; val n = s.sumOf { it.corners.size / 3 }; val xyz = Mesh.room(n * 9); for (q in s) for (c in q.corners) q.point(c).let { (x, y, z) -> xyz.put(x.toFloat()); xyz.put(y.toFloat()); xyz.put(z.toFloat()) }; xyz.rewind()
                m.drawn(Mesh(xyz))?.let { d -> val v = FloatArray(9); val t = u.turned
                    for (i in d.tone.indices) { for (c in 0..2) { val a = d.xyz.get(9 * i + 3 * c).toDouble(); val b = d.xyz.get(9 * i + 3 * c + 1).toDouble(); val e = d.xyz.get(9 * i + 3 * c + 2).toDouble(); v[3 * c] = ((t.turn.x(a, b, e) - t.low[0]) * u.scale + room).toFloat(); v[3 * c + 1] = ((t.turn.y(a, b, e) - t.low[1]) * u.scale + room).toFloat(); v[3 * c + 2] = ((t.turn.z(a, b, e) - t.low[2]) * u.scale).toFloat() }
                        if (tilt(v, 0) < -0.05f) over(v, 0) { k, z -> for (l in layer(z.toDouble()) - 1..layer(z.toDouble()) + 1) wishes.getOrPut(l) { ByteArray(w * h) }[k] = (d.tone[i] + 1).toByte() } } } }
            val t = tan(steep * PI / 180); val many = ceil(3 * step * t / high).toInt().coerceIn(1, 12); val out = Array(n) { ByteArray(w * h) }; val now = ByteArray(w * h); val gap = ceil(0.5 / step).toInt(); var any = false; val waiting = ArrayDeque<ByteArray?>()
            for (l in n - 1 downTo 0) {
                breathe(); if (l % 8 == 0) tell(0.25 + 0.15 * (n - l) / n, "Working out the supports")
                val needs = if (l == 0) null else { val a = inside[l]; val b = inside[l - 1]; val k = min(many, l); val safe = if (asked) null else grown(inside[l - k], max(1, (k * high / t / step).roundToInt())); val wish = wishes[l]; val bound = limit[l]; var some = false; val o = ByteArray(w * h)
                    for (i in a.indices) if (a[i].toInt() != 0 && b[i].toInt() == 0) { val s = (wish?.get(i)?.toInt() ?: 0).let { s -> if (s == 0 && bound != null) bound[i].toInt() else s }; if (s == 1 || s == 0 && safe != null && safe[i].toInt() == 0) { o[i] = 1; some = true } }; if (some) grown(o, 1) else null }
                waiting.addLast(needs); if (waiting.size <= apart + 1) continue
                waiting.removeFirst()?.let { for (i in now.indices) if (it[i].toInt() != 0) now[i] = 1 }; if (waiting.size > apart + 1) continue
                stand(l, now, out, gap).let { any = any || it }
            }
            if (!any) return null
            if (bedOnly) { var below = out[0]; for (l in 1 until n) { val g = grown(below, 1); val o = out[l]; for (i in o.indices) if (g[i].toInt() == 0) o[i] = 0; below = o } }
            if (facing > 0) for (l in 0 until n) { val o = out[l]; for (i in o.indices) if (o[i].toInt() != 0) { for (k in 1..facing) if (l + k >= n || out[l + k][i].toInt() == 0) { o[i] = 2; break } } }
            return out
        }
        private fun stand(l: Int, now: ByteArray, out: Array<ByteArray>, gap: Int): Boolean { var any = false; val g = grown(inside[l], gap); val a = inside[l]; val o = out[l]; for (i in now.indices) if (now[i].toInt() != 0) { if (a[i].toInt() != 0) now[i] = 0 else if (g[i].toInt() == 0) { o[i] = 1; any = true } }; return any }

        private val made = Array(n) { ArrayList<Stroke>() }
        private var line = FloatArray(4096)
        /** Lines at [turn] degrees, [gap] apart, wherever [what] says so with the same answer all along. Zero is nowhere. */
        private fun hatch(l: Int, turn: Double, gap: Double, shift: Double, x0: Int, y0: Int, x1: Int, y1: Int, what: (Int) -> Int, say: (Int) -> Pair<Int, Int>) {
            val a = turn * PI / 180; val c = cos(a); val s = sin(a); val mx = (x0 + x1) / 2.0 * step; val my = (y0 + y1) / 2.0 * step; val r = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()) * step / 2 + step; val from = ceil((-r + mx * -s + my * c - shift) / gap).toInt(); val to = floor((r + mx * -s + my * c - shift) / gap).toInt(); val mid = mx * c + my * s; val q = step * 0.5
            for (k in from..to) { val o = k * gap + shift; var was = 0; var start = 0.0; val back = k and 1 != 0; val steps = (2 * r / q).toInt(); var i = 0
                while (i <= steps + 1) { val t = mid - r + i * q; val x = ((t * c - o * s) / step).roundToInt(); val y = ((t * s + o * c) / step).roundToInt(); val v = if (i > steps || x < x0 || y < y0 || x > x1 || y > y1) 0 else what(y * w + x)
                    if (v != was) { if (was != 0 && t - start > 0.5) { val (kind, tool) = say(was); val e = t - q / 2; val p = start; made[l] += Stroke(kind, tool, if (back) floatArrayOf((e * c - o * s).toFloat(), (e * s + o * c).toFloat(), (p * c - o * s).toFloat(), (p * s + o * c).toFloat()) else floatArrayOf((p * c - o * s).toFloat(), (p * s + o * c).toFloat(), (e * c - o * s).toFloat(), (e * s + o * c).toFloat()), 2) }; was = v; start = t - q / 2 }
                    i++ } }
        }
        private fun walls(l: Int, level: Float, kind: Int, q: Part, nth: Int = 0) = contours(far, level) { p, k ->
            // A wall changes filament where what is painted does.
            fun tone(i: Int): Int { if (!q.many && zones.isEmpty()) return q.main; val x = ((p[2 * i] + p[2 * i + 2]) / 2 / step).roundToInt(); val y = ((p[2 * i + 1] + p[2 * i + 3]) / 2 / step).roundToInt(); val j = y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1); val z = zone(j); return if ((z?.loops ?: loops) <= nth) -2 else z?.tool ?: if (q.many) near[j] else q.main }
            var from = 0; var t = tone(0); for (i in 1 until k) { val now = if (i == k - 1) -1 else tone(i); if (now != t) { val a = p.copyOfRange(2 * from, 2 * i + 2); if (t >= 0) made[l] += (if (rough && kind == 0 && l > 0) fuzzy(a) else a).let { Stroke(kind, t, it, it.size / 2) }; from = i; t = now } }
        }
        private val dice = kotlin.random.Random(7)
        private fun fuzzy(a: FloatArray): FloatArray { val o = ArrayList<Float>(); for (i in 0 until a.size / 2 - 1) { val dx = a[2 * i + 2] - a[2 * i]; val dy = a[2 * i + 3] - a[2 * i + 1]; val l = hypot(dx, dy).coerceAtLeast(1e-4f); val k = max(1, (l / 0.8f).toInt()); for (j in 0 until k) { val r = (dice.nextFloat() - 0.5f) * 0.3f; o += a[2 * i] + dx * j / k - dy / l * r; o += a[2 * i + 1] + dy * j / k + dx / l * r } }; o += a[a.size - 2]; o += a[a.size - 1]; return o.toFloatArray() }

        suspend fun layers(): List<List<Stroke>> {
            val bodies = parts.filter { !it.cut }; val cut = parts.filter { it.cut }
            for (q in parts) q.begin()
            for (l in 0 until n) { breathe(); if (l % 8 == 0) tell(0.25 * l / n, "Cutting it into layers"); for (q in parts) { q.upTo(l); segs = 0; section(q, l); fill(inside[l], 0, segs, if (q.cut) 0 else 1) }; if (vase) closed(inside[l]) }
            if (inside[0].none { it.toInt() != 0 } && !held) throw NoModel("Almost nothing of this model touches the bed, so the first layer would be empty. Lay it on a flat face, turn it, or turn supports on.")
            for ((q, hold) in limits) { q.begin(); for (l in 0 until n) { q.upTo(l); segs = 0; section(q, l); if (segs > 0) fill(limit.getOrPut(l) { ByteArray(w * h) }, 0, segs, if (hold) 1 else 2) }; breathe() }
            val props = supports()
            // What is painted on flat tops and bottoms, for the layers just under or over it.
            val caps = HashMap<Int, IntArray>(); for (q in bodies) if (q.many) for (t in 0 until q.count) { val s = tilt(q.xyz, 9 * t); if (abs(s) < 0.35f) continue; over(q.xyz, 9 * t) { k, z -> val a = layer(z.toDouble() - if (s > 0) 1e-3 else 0.0); for (l in if (s > 0) a - lids + 1..a else a until a + floor) if (l in 0 until n) caps.getOrPut(l) { IntArray(w * h) }[k] = q.tone[t] + 1 }; breathe() }
            for (q in parts) q.begin(); for (o in zones) o.part.begin(); val kinds = ByteArray(w * h); val own = ByteArray(w * h); val field = FloatArray(w * h)
            val flow = 42 * wide / 0.42; val lw = flow / 100
            for (l in 0 until n) {
                breathe(); if (l % 4 == 0) tell(0.4 + 0.6 * l / n, if (l < n / 2) "Drawing the walls" else "Filling the layers"); val z = mid(l)
                for (q in cut) q.upTo(l)
                if (zones.isNotEmpty()) { spot.fill(0); zones.forEachIndexed { i, o -> o.part.upTo(l); segs = 0; section(o.part, l); fill(spot, 0, segs, (i + 1).toByte()) } }
                for ((b, q) in bodies.withIndex()) {
                    q.upTo(l); segs = 0; own.fill(0); section(q, l); if (segs == 0) continue; fill(own, 0, segs, 1); for (c in cut) { val s = segs; section(c, l); for (i in s until segs) of[i] = q.main; fill(own, s, segs, 0) }
                    if (vase) { closed(own); outline(own) }
                    val outer = l == 0 && brim > 0 && b == bodies.size - 1 && bodies.size == 1; measure(own, if (outer) max(reach, brim.toFloat() + 1) else reach)
                    if (outer) for (k in (brim / lw).toInt() - 1 downTo 0) walls(0, (-(k + 0.5) * lw).toFloat(), 13, q)
                    for (k in most - 1 downTo 0) walls(l, ((k + 0.5) * lw).toFloat(), if (k == 0) 0 else 1, q, k)
                    // What is inside the walls: nothing, sparse, solid, a top, a bottom or a bridge.
                    var x0 = w; var x1 = -1; var y0 = h; var y1 = -1; var solid = false; var sparse = false; val cap = caps[l]
                    for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; if (far[i] < (loops(i) * lw).toFloat()) { kinds[i] = 0; continue }
                        var k = 1; if (l == 0 && floor > 0) k = 4 else if (lids > 0 && (l + 1 >= n || inside[l + 1][i].toInt() == 0)) k = 3 else if (floor > 0 && l > 0 && inside[l - 1][i].toInt() == 0) k = 5 else { for (j in 2..lids) if (l + j >= n || inside[l + j][i].toInt() == 0) { k = 2; break }; if (k == 1) for (j in 2..floor) if (l - j < 0 || inside[l - j][i].toInt() == 0) { k = 2; break } }
                        if (k == 1 && (zone(i)?.dense ?: dense) >= 0.99) k = 2; if (k == 1) sparse = true else solid = true; kinds[i] = k.toByte(); if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
                    if (x1 < 0) continue
                    // Solid floors reach a little under what stands beside them, or a wall there would start on thin air.
                    if (solid && sparse) { for (i in own.indices) own[i] = if (kinds[i] > 1) 1 else 0; val g = grown(own, ceil(1.3 / step).toInt()); for (i in kinds.indices) if (kinds[i].toInt() == 1 && g[i].toInt() != 0) kinds[i] = 2 }
                    val toned = cap != null && q.many; fun tone(i: Int) = zone(i)?.tool ?: if (toned) cap!![i].let { if (it == 0) q.main else it - 1 } else q.main
                    if (solid) hatch(l, if (l % 2 == 0) 45.0 else 135.0, lw, 0.0, x0, y0, x1, y1, { i -> val k = kinds[i].toInt(); if (k < 2) 0 else k + 8 * tone(i) }) { v -> (when (v % 8) { 2 -> 3; 3 -> 4; 4 -> 5; else -> 7 }) to v / 8 }
                    if (sparse) for (o in 0..zones.size) { val much = if (o == 0) dense else zones[o - 1].dense; if (much > 0.005) inner(l, z, lw, kinds, field, x0, y0, x1, y1, if (o == 0) q.main else zones[o - 1].tool ?: q.main, much, o) }
                    if (iron && solid) hatch(l, if (l % 2 == 0) 135.0 else 45.0, 0.3, 0.0, x0, y0, x1, y1, { i -> if (kinds[i].toInt() == 3) 1 + tone(i) else 0 }) { v -> 14 to v - 1 }
                }
                props?.get(l)?.let { s -> var x0 = w; var x1 = -1; var y0 = h; var y1 = -1; for (y in 0 until h) for (x in 0 until w) { val v = s[y * w + x]; field[y * w + x] = if (v.toInt() == 0) 0f else 1f; if (v.toInt() != 0) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y } }
                    if (x1 >= 0) { val main = bodies.firstOrNull()?.main ?: 0; val t = if (base >= 0) base else main; val f = if (face >= 0) face else t; val was = made[l].toList(); made[l].clear()
                        contours(field, 0.5f) { p, k -> val y = (p[1] / step).roundToInt(); val x = (p[0] / step).roundToInt(); val top = (-1..1).any { a -> (-1..1).any { b -> s.getOrElse((y + a) * w + x + b) { 0 }.toInt() == 2 } }; made[l] += Stroke(if (top) 11 else 10, if (top) f else t, p.copyOf(2 * k), k) }
                        if (!tree || l == 0) hatch(l, 0.0, if (l == 0) 1.0 else 2.5, 0.0, x0, y0, x1, y1, { if (s[it].toInt() == 1) 1 else 0 }) { 10 to t }
                        hatch(l, 90.0, if (apart == 0) lw else 0.7, 0.0, x0, y0, x1, y1, { if (s[it].toInt() == 2) 1 else 0 }) { 11 to f }; made[l].addAll(was) } }
            }
            val s = room.toFloat(); return made.map { l -> l.map { k -> for (i in k.xy.indices) k.xy[i] -= s; k } }
        }
        /** In vase mode only the outline is drawn, so whatever the outside doesn't reach counts as inside. */
        private fun closed(a: ByteArray) {
            val open = BooleanArray(w * h); val next = IntArray(w * h); var size = 0; fun go(i: Int) { if (a[i].toInt() == 0 && !open[i]) { open[i] = true; next[size++] = i } }
            for (x in 0 until w) { go(x); go((h - 1) * w + x) }; for (y in 0 until h) { go(y * w); go(y * w + w - 1) }
            while (size > 0) { val i = next[--size]; val x = i % w; if (x > 0) go(i - 1); if (x < w - 1) go(i + 1); if (i >= w) go(i - w); if (i < w * (h - 1)) go(i + w) }
            for (i in a.indices) if (!open[i] && a[i].toInt() == 0) a[i] = 1
        }
        /** Leaves out the pieces of line whose outer side is in [a]: those around a hollow. */
        private fun outline(a: ByteArray) {
            var area = 0.0; for (i in 0 until segs) area += ax[i].toDouble() * by[i] - bx[i].toDouble() * ay[i]
            val turn = if (area > 0) 1.3f else -1.3f; var k = 0
            for (i in 0 until segs) { val dx = bx[i] - ax[i]; val dy = by[i] - ay[i]; val long = hypot(dx, dy); if (long == 0f) continue
                val x = ((ax[i] + bx[i]) / 2 / step + turn * dy / long).roundToInt(); val y = ((ay[i] + by[i]) / 2 / step - turn * dx / long).roundToInt()
                if (x !in 0 until w || y !in 0 until h || a[y * w + x].toInt() == 0) { ax[k] = ax[i]; ay[k] = ay[i]; bx[k] = bx[i]; by[k] = by[i]; of[k] = of[i]; k++ } }
            segs = k
        }
        private fun inner(l: Int, z: Double, lw: Double, kinds: ByteArray, field: FloatArray, x0: Int, y0: Int, x1: Int, y1: Int, tool: Int, dense: Double, zone: Int) {
            val say = { _: Int -> 2 to tool }; val where = { i: Int -> if (kinds[i].toInt() == 1 && spot[i].toInt() == zone) 1 else 0 }; val gap = lw / dense; fun hatch(turn: Double, many: Int, shift: Double = 0.0) = hatch(l, turn, gap * many, shift, x0, y0, x1, y1, where, say)
            fun field(f: (Double, Double) -> Double) {
                for (y in y0..y1) for (x in x0..x1) field[y * w + x] = f(x * step.toDouble(), y * step.toDouble()).toFloat()
                // Without the grid's edge, lines end where the infill does.
                for (y in y0 until y1) for (x in x0 until x1) { val k = y * w + x; if (where(k) + where(k + 1) + where(k + w) + where(k + w + 1) < 4) continue; val a = field[k]; val b = field[k + 1]; val c = field[k + w + 1]; val d = field[k + w]; val p = FloatArray(4); var n = 0
                    fun cross(u: Float, v: Float, px: Float, py: Float, dx: Float, dy: Float) { if ((u > 0) != (v > 0) && n < 2) { val g = u / (u - v); p[2 * n] = (px + dx * g) * step; p[2 * n + 1] = (py + dy * g) * step; n++ } }
                    cross(a, b, x.toFloat(), y.toFloat(), 1f, 0f); cross(b, c, x + 1f, y.toFloat(), 0f, 1f); cross(d, c, x.toFloat(), y + 1f, 1f, 0f); cross(a, d, x.toFloat(), y.toFloat(), 0f, 1f); if (n == 2) bits += p }
                join(l, tool)
            }
            when (pattern) {
                "gyroid" -> { val k = 2 * PI / (gap * 2.44); val a = sin(k * z); val b = cos(k * z); field { x, y -> sin(k * x) * cos(k * y) + sin(k * y) * b + a * cos(k * x) } }
                "honeycomb", "3dhoneycomb" -> { val k = 2 * PI / (gap * 3.0); val s = if (pattern == "honeycomb") 0.0 else cos(k * z) * 0.5; field { x, y -> val a = k * x; val b = k * (x * 0.5 + y * 0.866); val c = k * (x * 0.5 - y * 0.866); cos(a) + cos(b) + cos(c) + 0.72 + s } }
                "crosshatch" -> if ((z / 4).toInt() % 2 == 0) hatch(45.0, 1) else hatch(135.0, 1)
                "triangles" -> for (a in 0..2) hatch(60.0 * a, 3)
                "tri-hexagon" -> for (a in 0..2) hatch(60.0 * a, 3, gap * 3 * if (a == 1) 0.5 else 0.0)
                "cubic", "adaptivecubic", "quartercubic", "supportcubic" -> for (a in 0..2) hatch(60.0 * a, 3, z * 0.7071)
                "grid" -> { hatch(45.0, 2); hatch(135.0, 2) }
                "concentric" -> { for (y in y0..y1) for (x in x0..x1) field[y * w + x] = 0f; hatch(if (l % 2 == 0) 0.0 else 90.0, 1) }
                else -> hatch(if (l % 2 == 0) 45.0 else 135.0, 1)
            }
        }
        private val bits = ArrayList<FloatArray>()
        /** Makes long lines of the short pieces. */
        private fun join(l: Int, tool: Int) {
            val ends = HashMap<Long, IntArray>(); fun key(x: Float, y: Float) = ((x * 200).roundToInt().toLong() shl 32) or ((y * 200).roundToInt().toLong() and 0xFFFFFFFFL)
            bits.forEachIndexed { i, b -> for (e in 0..1) { val k = key(b[2 * e], b[2 * e + 1]); val a = ends.getOrPut(k) { intArrayOf(-1, -1) }; if (a[0] < 0) a[0] = i else a[1] = i } }; val done = BooleanArray(bits.size)
            fun follow(start: Int, from: Int) { var i = start; var e = from; var m = 0; fun put(x: Float, y: Float) { if (2 * m + 2 > line.size) line = line.copyOf(2 * line.size); line[2 * m] = x; line[2 * m + 1] = y; m++ }
                put(bits[i][2 * e], bits[i][2 * e + 1]); while (true) { done[i] = true; val b = bits[i]; val x = b[2 - 2 * e]; val y = b[3 - 2 * e]; put(x, y); val a = ends[key(x, y)]!!; val j = if (a[0] == i) a[1] else a[0]; if (j < 0 || done[j]) break; e = if (key(bits[j][0], bits[j][1]) == key(x, y)) 0 else 1; i = j }
                val k = plain(line, m); var long = 0f; for (q in 1 until k) long += hypot(line[2 * q] - line[2 * q - 2], line[2 * q + 1] - line[2 * q - 1]); if (long > 0.6f) made[l] += Stroke(2, tool, line.copyOf(2 * k), k) }
            for (i in bits.indices) if (!done[i]) for (e in 0..1) if (!done[i] && ends[key(bits[i][2 * e], bits[i][2 * e + 1])]!![1] < 0) follow(i, e)
            for (i in bits.indices) if (!done[i]) follow(i, 0); bits.clear()
        }
    }

    private val speeds = DoubleArray(16) { k -> num(when (k) { 0 -> "outer_wall_speed"; 1 -> "inner_wall_speed"; 2 -> "sparse_infill_speed"; 3 -> "internal_solid_infill_speed"; 4 -> "top_surface_speed"; 5 -> "internal_solid_infill_speed"; 7 -> "bridge_speed"; 10 -> "support_speed"; 11 -> "support_interface_speed"; 14 -> "ironing_speed"; else -> "initial_layer_speed" }, 80.0).let { if (it < 2) 80.0 else it } }
    private val slow = num("initial_layer_speed", 50.0).coerceAtLeast(5.0)

    private suspend fun write(all: List<List<List<Stroke>>>, began: Long): Out {
        val gauge = app.printdeck.Gauge(); val heat = List(16) { i -> p.optJSONArray("nozzle_temperature")?.let { a -> a.optString(minOf(i, a.length() - 1)).toDoubleOrNull() } ?: 210.0 }; val breeze = num("fan_max_speed", 100.0); val rush = num("default_acceleration", 5000.0); val calm = num("initial_layer_acceleration", 500.0); val press = num("pressure_advance", 0.02); var told = -1
        val chunks = ArrayList<ByteBuffer>(); var total = 0; val starts = ArrayList<Int>(); val heights = ArrayList<Float>(); val kinds = HashSet<Int>(); val used = HashSet<Int>(); val volume = DoubleArray(count); var block = 0.0; var seconds = 0.0; var now = -1; var x = 0f; var y = 0f; var lastX = 0f; var lastY = 0f
        fun layer(z: Double) { if (starts.isNotEmpty() && starts.last() == total) { starts.removeAt(starts.lastIndex); heights.removeAt(heights.lastIndex) }; starts += total; heights += z.toFloat(); seconds += 0.6; gauge.layer(heights.size); told = -1 }
        fun tool(t: Int) { if (t != now) { if (now >= 0) seconds += 6.0; now = t; used += t; told = -1 } }
        fun short(v: Double) = (v / Toolpath.STEP).roundToInt().coerceIn(0, 65535).toShort()
        fun move(ax: Float, ay: Float, bx: Float, by: Float, z: Double, tall: Double, kind: Int, part: Int) {
            if (total == 2_500_000) throw NoModel("This would be more lines than a web page can draw. Make it smaller, or print fewer of them. The app on a phone has room for more.")
            if (total % Toolpath.CHUNK == 0) chunks += ByteBuffer.allocateDirect(Toolpath.CHUNK * Toolpath.EACH).order(ByteOrder.nativeOrder())
            if (bx < bed.left - 0.05 || bx > bed.right + 0.05 || by < bed.front - 0.05 || by > bed.back + 0.05) throw NoModel("Something would be printed over the edge of the bed, probably the brim, skirt or supports around the model. Move the model further in, or make it smaller.")
            val w = if (kind == 14) 0.3 else wide; chunks.last().putFloat(ax).putFloat(ay).putFloat(bx).putFloat(by).putShort(short(z)).putShort(short(w)).putShort(short(tall)).putShort((kind + 16 * now + 256 * part).toShort()); total++; kinds += kind
            val l = hypot(bx - ax, by - ay).toDouble(); val v = if (starts.size == 1) min(slow, speeds[kind]) else speeds[kind]; seconds += l / v + 0.012; if (told < 0) { told = now; gauge.tool(now); gauge.set(heat[now.coerceIn(0, 15)], if (starts.size == 1) 0.0 else breeze, if (starts.size == 1) calm else rush, press) }; gauge.line(v, v * w * tall); gauge.took(l / v + 0.012); val q = l * w * tall * if (kind == 14) 0.1 else 1.0; volume[now] += q; if (kind == 15) block += q; lastX = bx; lastY = by
        }
        fun draw(s: Stroke, dx: Float, dy: Float, z: Double, tall: Double, part: Int) { seconds += hypot(s.xy[0] + dx - lastX, s.xy[1] + dy - lastY) / 300.0 + 0.05; for (i in 1 until s.n) { x = s.xy[2 * i - 2] + dx; y = s.xy[2 * i - 1] + dy; move(x, y, s.xy[2 * i] + dx, s.xy[2 * i + 1] + dy, z, tall, s.kind, part) } }
        // Every copy of every model, in the order of their names.
        class One(val put: Int, val dx: Float, val dy: Float, val part: Int)
        val ones = ArrayList<One>(); for (a in at) puts.forEachIndexed { i, u -> u.spots.forEach { s -> ones += One(i, (a.x + s.x).toFloat(), (a.y + s.y).toFloat(), ones.size + 1) } }
        fun z(l: Int) = first + l * high
        fun tall(l: Int) = if (l == 0) first else high
        if (turns) for (o in ones) for ((l, s) in all[o.put].withIndex()) { breathe(); layer(z(l)); val t = s.map { nozzle(it.tool, l) }; for (n in t.distinct().sortedBy { it != now }) { tool(n); s.forEachIndexed { i, k -> if (t[i] == n) draw(k, o.dx, o.dy, z(l), tall(l), o.part) } } }
        else {
            val most = all.maxOf { it.size }; val need = List(most) { l -> all.flatMapTo(HashSet()) { a -> a.getOrNull(l).orEmpty().map { nozzle(it.tool, l) } } }; val every = need.flatten().toSet(); val last = if (tower == null || every.size < 2) -1 else need.indices.last { l -> need[l].size > 1 || l > 0 && need[l] != need[l - 1] }
            for (l in 0 until most) {
                breathe(); layer(z(l)); val order = need[l].sortedBy { it != now }; val r = tower?.room
                for ((i, n) in order.withIndex()) {
                    tool(n); if (r != null && l <= last) tower(l, i, order.size, r) { a, b, c, d -> move(a, b, c, d, z(l), tall(l), 15, 0) }
                    for (o in ones) all[o.put].getOrNull(l)?.forEach { if (nozzle(it.tool, l) == n) draw(it, o.dx, o.dy, z(l), tall(l), o.part) }
                }
            }
        }
        if (total == 0) throw NoModel("There's nothing to print here.")
        if (starts.last() == total) { starts.removeAt(starts.lastIndex); heights.removeAt(heights.lastIndex) }; starts += total; chunks.forEach { it.rewind() }
        val solid = p.optJSONArray("filament_density"); val each = volume.mapIndexed { i, v -> v / 1000 * (solid?.optString(i)?.toDoubleOrNull() ?: 1.24) }; val round = PI * 0.875 * 0.875 * 1000
        val path = Toolpath(chunks, starts.toIntArray(), heights.toFloatArray(), kinds, used, IntArray(total) { 30 * (it + 1) }, copies.map { it.name }, gauge.done(heights.size))
        return Out(seconds + 60, each.sum(), volume.sum() / round, heights.size, (System.nanoTime() - began) / 1e9, each, block / round, used, path)
    }
    /** What nozzle number [i] of [many] puts on the tower on this layer: a ring and its part of the lines inside. */
    private fun tower(l: Int, i: Int, many: Int, room: DoubleArray, line: (Float, Float, Float, Float) -> Unit) {
        val x0 = (room[0] + 3).toFloat(); val x1 = (room[2] - 3).toFloat(); val y0 = (room[1] + 3).toFloat(); val y1 = (room[3] - 3).toFloat(); if (x1 - x0 < 4 || y1 - y0 < 4) return
        if (i == 0) for (k in 0..if (l == 0) 4 else 1) { val o = if (l == 0) -k * 0.45f else k * 0.45f; val a = x0 + o; val b = x1 - o; val c = y0 + o; val d = y1 - o; line(a, c, b, c); line(b, c, b, d); line(b, d, a, d); line(a, d, a, c) }
        val a = y0 + 1 + (y1 - y0 - 2) * i / many; val b = y0 + 1 + (y1 - y0 - 2) * (i + 1) / many; val gap = if (l == 0) 0.45f else 1f; var y = a + gap / 2; var right = (l + i) % 2 == 0
        while (y < b) { if (right) line(x0 + 1, y, x1 - 1, y) else line(x1 - 1, y, x0 + 1, y); if (y + gap < b) { val x = if (right) x1 - 1 else x0 + 1; line(x, y, x, y + gap) }; right = !right; y += gap }
    }
}
