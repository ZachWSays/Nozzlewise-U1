package app.printdeck

import org.json.JSONObject
import java.util.BitSet
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Solid floors for filaments that don't stick to each other, such as PETG on PLA. The slicers put the first PETG over whatever is there: a tower that is hollow
 * between nozzle changes, and the tips of tree supports. Over those gaps it sags, stays on the nozzle and clumps. So the layers under it, [LEAST_DEEP] or more until they are [THICK] together, are filled up in the
 * finished file, with the filament that prints the tower or the supports there. What is already solid stays as it is, and so does every line the slicer made.
 */
class Floors private constructor(private val types: List<String>, private val made: List<Boolean>, private val flow: List<Double>, private val wide: Double, private val thick: Double, private val aside: Double, private val back: List<Double>, private val heavy: List<Double>, private val most: List<Double>) {
    /** How much more it prints, in mm of filament, by nozzle too, and how much longer that takes. */
    var fed = 0.0; private set
    val each = DoubleArray(types.size)
    var seconds = 0.0; private set
    fun grams(tool: Int) = each.getOrElse(tool) { 0.0 } * PI * thick * thick / 4 * heavy.getOrElse(tool) { 0.0 } / 1000

    /** A line that is printed. */
    private class Bit(val x0: Double, val y0: Double, val x: Double, val y: Double, val tool: Int, val kind: Int, val whose: String)
    /** Where a floor may go in: after the line [at], with the nozzle at [x], [y] and [z]. */
    private class Gap(var at: Int, val tool: Int, val kind: Int, val whose: String, var x: Double, var y: Double, var z: Double, var f: Double, var height: Double, var width: String?)
    private class Layer(val lines: List<String>, val bits: MutableList<Bit>, val gaps: List<Gap>) { val more = java.util.TreeMap<Int, MutableList<String>>() }
    /** A stretch of floor, in turned coordinates. */
    private class Run(val x0: Double, val y0: Double, val x: Double, val y: Double)

    private var x = 0.0; private var y = 0.0; private var z = 0.0; private var f = 0.0; private var tool = 0; private var kind = NONE; private var own = false; private var able = true; private var height = 0.2; private var width: String? = null; private var whose = ""
    private fun apart(a: Int, b: Int) = a != b && (Supports.parts(types[a], types[b], made[a]) || Supports.parts(types[b], types[a], made[b]))

    /** The file's lines with the floors in it. It holds a few layers at a time. */
    fun lines(all: Sequence<String>) = sequence {
        val held = ArrayDeque<Layer>(); val now = ArrayList<String>()
        suspend fun SequenceScope<String>.next(last: Boolean) {
            if (now.isNotEmpty()) { held.addLast(read(ArrayList(now))); now.clear(); if (able) lay(held) }
            while (held.size > if (last) 0 else MOST_DEEP + 1) give(held.removeFirst())
        }
        for (l in all) { if (l.startsWith(";LAYER_CHANGE")) next(false); now += l }
        next(true)
    }
    private suspend fun SequenceScope<String>.give(l: Layer) { if (l.more.isEmpty()) yieldAll(l.lines) else l.lines.forEachIndexed { i, s -> yield(s); l.more[i]?.let { yieldAll(it) } } }

    private fun read(lines: List<String>): Layer {
        val bits = ArrayList<Bit>(); val gaps = ArrayList<Gap>(); var gap: Gap? = null
        for ((i, l) in lines.withIndex()) {
            if (l.isEmpty()) continue
            if (l[0] == ';') {
                if (l.startsWith("; PRINTER'S OWN CODE")) own = true else if (l.startsWith("; END OF PRINTER'S OWN CODE")) own = false
                else if (l.startsWith(";TYPE:")) { kind = when (l.substring(6).trim()) { "Prime tower", "Wipe tower" -> TOWER; "Support", "Support transition" -> SUPPORT; "Support interface" -> FACE; "Skirt", "Custom" -> NONE; else -> MODEL }; gap = null }
                else if (l.startsWith("; printing object ")) { whose = l; gap = null } else if (l.startsWith("; stop printing object ")) { whose = ""; gap = null }
                else if (l.startsWith(";HEIGHT:")) height = l.substring(8).trim().toDoubleOrNull() ?: height else if (l.startsWith(";WIDTH:")) width = l
                continue
            }
            if (l.startsWith("M82")) able = false else if (l.startsWith("M83")) able = true
            if (l[0] == 'T' && l.length > 1 && l[1] in '0'..'9') { tool = l.drop(1).takeWhile { it in '0'..'9' }.toInt().coerceAtMost(types.size - 1); gap = null; continue }
            if (own || l.length < 4 || l[0] != 'G' || l[1] !in '0'..'3' || l[2] != ' ') continue
            var a = x; var b = y; var e = 0.0; var ci = 0.0; var cj = 0.0; var p = 2; val end = l.indexOf(';').let { if (it < 0) l.length else it }
            while (p < end) {
                val c = l[p]; if (c !in "XYZEFIJ") { p++; continue }
                var q = p + 1; while (q < end && (l[q] == '-' || l[q] == '.' || l[q] in '0'..'9')) q++
                l.substring(p + 1, q).toDoubleOrNull()?.let { v -> when (c) { 'X' -> a = v; 'Y' -> b = v; 'Z' -> z = v; 'E' -> e = v; 'F' -> f = v; 'I' -> ci = v; else -> cj = v } }; p = q
            }
            if (e > 0 && (a != x || b != y) && kind != NONE) {
                if (l[1] == '1' || l[1] == '0') bits += Bit(x, y, a, b, tool, kind, whose) else {
                    // A curve, as short straight bits.
                    val mx = x + ci; val my = y + cj; val r = hypot(ci, cj); val from = atan2(y - my, x - mx); var turn = atan2(b - my, a - mx) - from
                    if (l[1] == '2') { while (turn >= 0) turn -= 2 * PI } else while (turn <= 0) turn += 2 * PI
                    val n = ceil(abs(turn) * r / 0.5).toInt().coerceIn(1, 720); var px = x; var py = y
                    for (k in 1..n) { val nx = mx + r * cos(from + turn * k / n); val ny = my + r * sin(from + turn * k / n); bits += Bit(px, py, nx, ny, tool, kind, whose); px = nx; py = ny }
                }
                if (kind == TOWER || kind == SUPPORT) { val g = gap ?: Gap(i, tool, kind, whose, a, b, z, f, height, width).also { gap = it; gaps += it }; g.at = i; g.x = a; g.y = b; g.z = z; g.f = f }
            }
            x = a; y = b
        }
        return Layer(lines, bits, gaps)
    }

    /** The newest layer in [held] may need a floor in the ones before it. */
    private fun lay(held: List<Layer>) {
        val top = held.last(); val under = held.getOrNull(held.size - 2) ?: return
        for ((what, ofTop) in listOf(TOWER to TOWER, SUPPORT to FACE)) for ((n, of) in top.bits.filter { it.kind == ofTop }.groupBy { it.tool to it.whose }) {
            val (tool, whose) = n; if (types.indices.none { apart(tool, it) }) continue
            // What prints there now must be something else that this doesn't stick to.
            fun gap(l: Layer) = l.gaps.lastOrNull { it.kind == what && it.whose == whose && apart(tool, it.tool) }
            if (gap(under) == null) continue
            val room = Room(of, if (what == TOWER) FURTHER + 1 else 1.0); if (!room.fits) continue
            of.forEach { room.draw(room.goal, it, 0.32) }
            // It has the same below it already.
            under.bits.forEach { if ((it.kind == TOWER) == (what == TOWER) && it.kind != MODEL && !apart(tool, it.tool)) room.wipe(room.goal, it, 0.4) }
            if (room.goal.isEmpty) continue
            // Across the lines that come on it, and the layer below that across again.
            var sx = 0.0; var sy = 0.0; of.forEach { val d = 2 * atan2(it.y - it.y0, it.x - it.x0); val long = hypot(it.x - it.x0, it.y - it.y0); sx += long * cos(d); sy += long * sin(d) }
            val way = atan2(sy, sx) / 2 + PI / 2; val deeper = ArrayList<Pair<Layer, Gap>>()
            for (deep in 0 until MOST_DEEP) { if (deep >= LEAST_DEEP && deeper.sumOf { it.second.height } > THICK - 0.01) break; val l = held.getOrNull(held.size - 2 - deep) ?: break; deeper += l to (gap(l) ?: break) }
            // Each one is only as large as what is above it, so it never ends up inside the model where that is wider further down.
            val goals = deeper.map { (l, _) -> l.bits.forEach { if (it.kind == MODEL) room.wipe(room.goal, it, aside + wide) }; BitSet().apply { or(room.goal) } }
            var below: List<Run> = emptyList()
            for (deep in deeper.indices.reversed()) {
                val (l, g) = deeper[deep]; val goal = goals[deep]; val free = BitSet().apply { or(goal) }; val base = held.getOrNull(held.size - 3 - deep)?.bits.orEmpty()
                l.bits.forEach { if (it.kind != MODEL) room.wipe(free, it, wide * 0.72) }
                // Never right on top of the model: it would stick to that.
                if (what == SUPPORT) base.forEach { if (it.kind == MODEL) room.wipe(free, it, wide * 0.72) }
                var runs = room.fill(free, way + deep * PI / 2, step(g.height))
                // A line needs something that holds it at both ends: below it, or beside it. On the bed there always is.
                if (base.isNotEmpty()) {
                    val firm = BitSet(); base.forEach { room.draw(firm, it, wide / 2) }; below.forEach { room.draw(firm, Bit(it.x0, it.y0, it.x, it.y, 0, what, ""), wide / 2) }; l.bits.forEach { if (it.kind == what) room.draw(firm, it, wide * 0.72 + 0.2) }
                    runs = runs.mapNotNull { room.held(firm, it, if (what == TOWER) FURTHER else 0.0) }
                }
                if (runs.isNotEmpty()) l.more.getOrPut(g.at) { ArrayList() } += print(runs, g, if (deep == deeper.size - 1) SLOW else FAST) { a, b, c, d -> room.within(goal, a, b, c, d) }
                // The next floor in this layer goes by this one too, so that nothing is filled twice.
                below = runs; runs.forEach { l.bits += Bit(it.x0, it.y0, it.x, it.y, g.tool, what, g.whose) }
            }
        }
    }

    /** From one line to the next where they fill a layer of this [height]. */
    private fun step(height: Double) = wide - height * (1 - PI / 4)

    /** The part of the bed that [of] is on, in small squares. */
    private inner class Room(of: List<Bit>, room: Double) {
        val left = of.minOf { min(it.x0, it.x) } - room; val front = of.minOf { min(it.y0, it.y) } - room; private val w = ((of.maxOf { max(it.x0, it.x) } + room - left) / CELL).toInt() + 1; private val h = ((of.maxOf { max(it.y0, it.y) } + room - front) / CELL).toInt() + 1
        val fits = w.toLong() * h < 16_000_000; val goal = BitSet()
        fun draw(on: BitSet, b: Bit, r: Double) = near(b, r) { row, from, to -> on.set(row + from, row + to + 1) }
        fun wipe(on: BitSet, b: Bit, r: Double) = near(b, r) { row, from, to -> on.clear(row + from, row + to + 1) }
        /** Every row of squares, from where to where their middles are within [r] of [b]. */
        private fun near(b: Bit, r: Double, f: (Int, Int, Int) -> Unit) {
            val ax = b.x0 - left; val ay = b.y0 - front; val bx = b.x - left; val by = b.y - front; val dx = bx - ax; val dy = by - ay; val long = hypot(dx, dy)
            val low = ceil((min(ay, by) - r) / CELL - 0.5).toInt().coerceAtLeast(0); val high = ((max(ay, by) + r) / CELL - 0.5).toInt().coerceAtMost(h - 1)
            for (j in low..high) {
                val v = (j + 0.5) * CELL; var from = 1e9; var to = -1e9
                fun end(cx: Double, cy: Double) { val d = r * r - (v - cy) * (v - cy); if (d >= 0) { val s = kotlin.math.sqrt(d); from = min(from, cx - s); to = max(to, cx + s) } }
                end(ax, ay); end(bx, by)
                if (long > 1e-9) {
                    // The straight sides of it, cut off where they end.
                    val nx = -dy / long * r; val ny = dx / long * r
                    fun side(cx: Double, cy: Double) { if (abs(dy) < 1e-9) { if (abs(cy - v) < 1e-9) { from = min(from, min(cx, cx + dx)); to = max(to, max(cx, cx + dx)) } } else { val t = (v - cy) / dy; if (t in 0.0..1.0) { from = min(from, cx + dx * t); to = max(to, cx + dx * t) } } }
                    side(ax + nx, ay + ny); side(ax - nx, ay - ny)
                    // A row between two level sides meets neither, only the ends.
                }
                if (to < from) continue
                val p = ceil(from / CELL - 0.5).toInt().coerceAtLeast(0); val q = kotlin.math.floor(to / CELL - 0.5).toInt().coerceAtMost(w - 1); if (q >= p) f(j * w, p, q)
            }
        }
        private fun has(on: BitSet, px: Double, py: Double): Boolean { val i = ((px - left) / CELL).toInt(); val j = ((py - front) / CELL).toInt(); return px >= left && py >= front && i < w && j < h && on[j * w + i] }
        /** The piece of [r] from the first place that holds it to the last, and a little further. An end in the air goes on for up to [further] if there is something to reach. Null where nothing holds it. */
        fun held(firm: BitSet, r: Run, further: Double): Run? {
            val long = hypot(r.x - r.x0, r.y - r.y0); val ux = (r.x - r.x0) / long; val uy = (r.y - r.y0) / long; fun on(d: Double) = has(firm, r.x0 + ux * d, r.y0 + uy * d)
            // Outwards first, then inwards.
            fun end(at: Double, out: Double): Double? { var d = 0.0; while (d <= further) { if (on(at + out * d)) return at + out * d; d += CELL }; d = 0.0; while (d <= long) { if (on(at - out * d)) return at - out * d; d += CELL }; return null }
            val a = end(0.0, -1.0) ?: return null; val b = end(long, 1.0) ?: return null; val from = min(a, max(0.0, a - OVER)); val to = max(b, min(long, b + OVER))
            return if (to - from < LEAST) null else Run(r.x0 + ux * from, r.y0 + uy * from, r.x0 + ux * to, r.y0 + uy * to)
        }
        /** Whether the way from one place to another stays in [on]. */
        fun within(on: BitSet, ax: Double, ay: Double, bx: Double, by: Double): Boolean { val n = (hypot(bx - ax, by - ay) / 0.2).toInt() + 1; return (0..n).all { has(on, ax + (bx - ax) * it / n, ay + (by - ay) * it / n) } }
        /** Lines [apart] from each other in the direction [way], wherever [on] has room for them. */
        fun fill(on: BitSet, way: Double, apart: Double): List<Run> {
            if (on.isEmpty) return emptyList(); val c = cos(way); val s = sin(way)
            // Only as far as there is something to fill.
            var x0 = Int.MAX_VALUE; var x1 = 0; var y1 = 0; val y0 = on.nextSetBit(0) / w; var i = on.nextSetBit(0)
            while (i >= 0) { val e = on.nextClearBit(i) - 1; x0 = min(x0, i % w); x1 = max(x1, e % w); if (e / w > i / w) { x0 = 0; x1 = w - 1 }; y1 = e / w; i = on.nextSetBit(e + 1) }
            val at = listOf(x0 to y0, x1 + 1 to y0, x0 to y1 + 1, x1 + 1 to y1 + 1).map { (a, b) -> left + a * CELL to front + b * CELL }
            val u = at.map { it.first * c + it.second * s }; val v = at.map { it.second * c - it.first * s }; val out = ArrayList<Run>(); val from = u.min(); val long = u.max() - from
            // The same lines wherever the piece begins, so that neighbours meet.
            var k = ceil(v.min() / apart).toInt(); while (k * apart <= v.max()) {
                val o = k++ * apart; var begin = Double.NaN; var t = 0.0
                while (true) {
                    val p = from + t; val full = t <= long && has(on, p * c - o * s, p * s + o * c)
                    if (full && begin.isNaN()) begin = p
                    if (!full && !begin.isNaN()) { val end = p - CELL / 2; if (end - begin >= LEAST) out += Run(begin * c - o * s, begin * s + o * c, end * c - o * s, end * s + o * c); begin = Double.NaN }
                    if (t > long) break; t += CELL / 2
                }
            }
            return out
        }
    }

    /** The lines of G-code for [runs], from where the nozzle is and back again. */
    private fun print(runs: List<Run>, g: Gap, wish: Double, clear: (Double, Double, Double, Double) -> Boolean): List<String> {
        val out = ArrayList<String>(); var px = g.x; var py = g.y; val pull = back[g.tool]; val rate = g.height * step(g.height) / (PI * thick * thick / 4) * flow[g.tool]; val speed = min(wish, most[g.tool] * 0.8 / (g.height * step(g.height)))
        fun go(a: Double, b: Double) {
            val d = hypot(a - px, b - py); if (d < 0.02) return
            // Within what is being filled it may stay down: it drips onto that anyway.
            val lift = d > NEAR || !clear(px, py, a, b); if (lift) { if (pull > 0) out += "G1 E-${num(pull)} F2400"; out += "G1 Z${num(g.z + LIFT)} F1200" }
            out += "G1 X${num(a)} Y${num(b)} F12000"; if (lift) { out += "G1 Z${num(g.z)} F1200"; if (pull > 0) out += "G1 E${num(pull)} F1800"; seconds += 0.3 }
            px = a; py = b; seconds += d / 200
        }
        out += NOTE; out += ";WIDTH:${num(wide)}"
        val left = ArrayList(runs)
        while (left.isNotEmpty()) {
            // The nearest end of those that come next. They are in order already, so only some of them have to be looked at.
            var best = 0; var far = 1e18; var turned = false
            for (i in 0 until min(left.size, LOOK)) { val r = left[i]; val a = hypot(r.x0 - px, r.y0 - py); val b = hypot(r.x - px, r.y - py); if (a < far) { far = a; best = i; turned = false }; if (b < far) { far = b; best = i; turned = true } }
            val r = left.removeAt(best); val fx = if (turned) r.x else r.x0; val fy = if (turned) r.y else r.y0; val tx = if (turned) r.x0 else r.x; val ty = if (turned) r.y0 else r.y; go(fx, fy)
            val long = hypot(tx - fx, ty - fy); val e = long * rate; out += "G1 X${num(tx)} Y${num(ty)} E${"%.5f".format(Locale.ROOT, e)}" + " F${num(speed * 60)}"; px = tx; py = ty
            fed += e; each[g.tool] += e; seconds += long / speed
        }
        go(g.x, g.y); g.width?.let { out += it }; out += "G1 F${num(g.f)}"
        return out
    }
    private fun num(v: Double) = String.format(Locale.ROOT, "%.3f", if (abs(v) < 1e-9) 0.0 else v).trimEnd('0').trimEnd('.').ifEmpty { "0" }

    companion object {
        private const val NONE = 0; private const val MODEL = 1; private const val SUPPORT = 2; private const val FACE = 3; private const val TOWER = 4
        private const val LEAST_DEEP = 2; private const val MOST_DEEP = 6; private const val THICK = 0.36; const val NOTE = "; floor for a filament that doesn't stick to this one"
        private const val CELL = 0.1; private const val LEAST = 0.8; private const val NEAR = 4.0; private const val OVER = 0.5; private const val FURTHER = 20.0; private const val LIFT = 0.4; private const val FAST = 50.0; private const val SLOW = 30.0; private const val LOOK = 400
        /** Null where every filament on the printer sticks to the others, or there is only one. */
        fun of(p: JSONObject): Floors? {
            val n = p.optJSONArray("nozzle_diameter")?.length() ?: 1; if (n < 2) return null
            fun all(k: String) = p.optJSONArray(k).strings().ifEmpty { listOf(p.optString(k)) }.let { l -> List(n) { l.getOrElse(it) { l[0] } } }
            val types = all("filament_type"); val made = all("filament_is_support").zip(all("filament_soluble")) { a, b -> a == "1" || b == "1" }
            if (types.indices.none { a -> types.indices.any { b -> a != b && Supports.parts(types[a], types[b], made[a]) } }) return null
            fun mm(k: String, or: Double) = p.optString(k).toDoubleOrNull()?.takeIf { it > 0 } ?: or
            val size = all("nozzle_diameter")[0].toDoubleOrNull() ?: 0.4; val own = all("filament_retraction_length"); val usual = all("retraction_length")
            return Floors(types, made, all("filament_flow_ratio").map { it.toDoubleOrNull()?.takeIf { f -> f > 0 } ?: 1.0 }, mm("support_line_width", size * 1.05).coerceIn(size * 0.9, size * 1.5), all("filament_diameter")[0].toDoubleOrNull()?.takeIf { it > 0 } ?: 1.75, mm("support_object_xy_distance", 0.35),
                own.zip(usual) { a, b -> (a.toDoubleOrNull() ?: b.toDoubleOrNull() ?: 0.8).coerceIn(0.0, 5.0) }, all("filament_density").map { it.toDoubleOrNull() ?: 1.24 }, all("filament_max_volumetric_speed").map { it.toDoubleOrNull()?.takeIf { v -> v > 0 } ?: 10.0 })
        }
    }
}
