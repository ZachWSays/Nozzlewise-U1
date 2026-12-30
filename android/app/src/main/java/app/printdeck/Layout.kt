package app.printdeck

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot

/** What a model takes up on the bed, in mm. The [outline] is seen from above, from its own lower corner. */
class Foot(val name: String, val wide: Double, val deep: Double, val tall: Double, val outline: List<Pair<Double, Double>>) {
    companion object {
        fun of(name: String, t: Turned, percent: Double): Foot { val k = percent / 100
            return Foot(name.substringBeforeLast('.'), (t.high[0] - t.low[0]) * k, (t.high[1] - t.low[1]) * k, (t.high[2] - t.low[2]) * k, t.outline.map { (it.first - t.low[0]) * k to (it.second - t.low[1]) * k }) }
        fun of(x: Item) = of(x.model.name, x.turned, x.pose.percent)
    }
}

/**
 * Where everything stands once the owner has moved something by hand. [spots] are the lower corners of every copy of every model, in the printer's own millimetres,
 * and [wrong] are those that can't stay there, as the model and the copy. [full] when there was no free spot for one that nobody has put anywhere yet.
 */
class Layout(val spots: List<List<Spot>>, val wrong: Set<Pair<Int, Int>>, val trouble: String?, val full: Boolean) {
    companion object {
        /** How close two models may come: enough that they, and what is printed around them, don't touch. */
        fun near(p: JSONObject): Double = (2 + (if (p.optString("enable_support") == "1") 2.0 else 0.0) +
            (if (p.optString("brim_type") in listOf("outer_only", "outer_and_inner")) (p.optJSONArray("brim_width")?.optString(0) ?: p.optString("brim_width")).toDoubleOrNull() ?: 0.0 else 0.0)).coerceAtMost(Placed.GAP - 0.1)
        const val NEAR = 2.0

        /** [by] are the middles the owner chose, from the middle of the bed. Copies without one get the free spot nearest to the middle. */
        fun of(feet: List<Foot>, by: List<List<Spot>?>, copies: List<Int>, bed: Bed, apart: Apart? = null, near: Double = NEAR): Layout {
            val mx = (bed.left + bed.right) / 2; val my = (bed.front + bed.back) / 2
            val spots = feet.mapIndexed { i, f -> by[i].orEmpty().take(copies[i]).mapTo(ArrayList()) { Spot(mx + it.x - f.wide / 2, my + it.y - f.deep / 2) } }
            var out: String? = null; val behind = apart != null && behind(feet, copies, apart)
            for (i in feet.indices) while (spots[i].size < copies[i]) {
                val f = feet[i]; val s = if (out == f.name) null else free(f, feet, spots, bed, apart?.gap ?: Placed.GAP, behind)
                if (s == null) out = f.name; spots[i] += s ?: Spot(mx - f.wide / 2, my - f.deep / 2)
            }
            return check(feet, spots, bed, apart, near).let { if (out == null) it else Layout(spots, it.wrong, "There's no free spot on the bed for $out. Tap Arrange, print fewer copies, or take something off.", true) }
        }

        /** Whether the head can only pass when everything is behind one another. */
        private fun behind(feet: List<Foot>, copies: List<Int>, a: Apart) = (feet.flatMapIndexed { i, f -> List(copies[i]) { f.tall } }.sorted().dropLast(1).maxOrNull() ?: 0.0) > a.rod - 3

        /** What is wrong with standing like this, if anything. */
        fun check(feet: List<Foot>, spots: List<List<Spot>>, bed: Bed, apart: Apart? = null, near: Double = NEAR): Layout {
            class One(val i: Int, val c: Int, val at: Spot, val f: Foot)
            val all = spots.flatMapIndexed { i, l -> l.mapIndexed { c, s -> One(i, c, s, feet[i]) } }; val wrong = LinkedHashSet<Pair<Int, Int>>(); var why: String? = null
            val behind = apart != null && behind(feet, spots.map { it.size }, apart)
            for (o in all) {
                val said = when {
                    o.f.tall > bed.height -> "${o.f.name} is %.0f mm tall, and this printer can do %.0f mm.".format(o.f.tall, bed.height)
                    o.f.wide > bed.wide + EDGE || o.f.deep > bed.deep + EDGE -> "${o.f.name} is too big for this printer's bed, which is %.0f x %.0f mm.".format(bed.wide, bed.deep)
                    o.at.x < bed.left - EDGE || o.at.y < bed.front - EDGE || o.at.x + o.f.wide > bed.right + EDGE || o.at.y + o.f.deep > bed.back + EDGE -> "${o.f.name} hangs over the edge of the bed. Move it, or tap Arrange."
                    else -> continue
                }
                wrong += o.i to o.c; why = why ?: said
            }
            // From left to right, each only has to look at those that begin before it ends.
            val row = all.sortedBy { it.at.x }; val reach = apart?.let { it.gap - EDGE } ?: near
            for ((n, a) in row.withIndex()) for (k in n + 1 until row.size) {
                val b = row[k]; val dx = b.at.x - a.at.x - a.f.wide; if (dx >= reach && !behind) break
                val dy = maxOf(b.at.y - a.at.y - a.f.deep, a.at.y - b.at.y - b.f.deep, 0.0)
                val close = if (behind) dy < reach else hypot(maxOf(dx, 0.0), dy) < reach && (apart != null || between(a.f.outline, a.at, b.f.outline, b.at) < near)
                if (!close) continue
                wrong += a.i to a.c; wrong += b.i to b.c
                val (p, q) = if (a.i <= b.i) a to b else b to a; val who = if (p.i == q.i) "Two copies of ${p.f.name}" else if (p.f.name == q.f.name) "Two models named ${p.f.name}" else "${p.f.name} and ${q.f.name}"
                why = why ?: if (apart == null) "$who are too close together. Move one away, or tap Arrange." else if (behind) "$who can't stand side by side: one after another, tall models have to be %.0f mm behind one another. Tap Arrange, or print them layer by layer.".format(apart.gap)
                    else "$who are too close together: one after another, the print head needs %.0f mm between them. Move one away, or tap Arrange.".format(apart.gap)
            }
            return Layout(spots, wrong, why, false)
        }

        private fun free(f: Foot, feet: List<Foot>, spots: List<List<Spot>>, bed: Bed, gap: Double, behind: Boolean): Spot? {
            val right = bed.right - f.wide; val back = bed.back - f.deep; if (right < bed.left || back < bed.front) return null
            val there = spots.flatMapIndexed { i, l -> l.map { it to feet[i] } }; val few = there.size <= 30
            fun steps(a: Double, b: Double, also: List<Double>) = (generateSequence((a + b) / 2) { it + 5 }.takeWhile { it < b } + generateSequence((a + b) / 2) { it - 5 }.takeWhile { it > a } + a + b + if (few) also.filter { it in a..b } else emptyList()).toList()
            val xs = steps(bed.left, right, there.flatMap { (s, o) -> listOf(s.x + o.wide + gap, s.x - f.wide - gap) }); val ys = steps(bed.front, back, there.flatMap { (s, o) -> listOf(s.y + o.deep + gap, s.y - f.deep - gap) })
            var best: Spot? = null; var least = Double.MAX_VALUE
            for (x in xs) for (y in ys) {
                val far = hypot(x - (bed.left + right) / 2, y - (bed.front + back) / 2); if (far >= least) continue
                if (there.all { (s, o) -> val dy = maxOf(s.y - y - f.deep, y - s.y - o.deep); dy >= gap - 1e-6 || !behind && maxOf(s.x - x - f.wide, x - s.x - o.wide) >= gap - 1e-6 }) { best = Spot(x, y); least = far }
            }
            return best
        }

        /** How far two outlines are from each other, zero when they meet. */
        private fun between(a: List<Pair<Double, Double>>, at: Spot, b: List<Pair<Double, Double>>, bt: Spot): Double {
            val p = a.map { it.first + at.x to it.second + at.y }; val q = b.map { it.first + bt.x to it.second + bt.y }
            fun parts(o: List<Pair<Double, Double>>) = o.indices.any { i -> val s = o[i]; val e = o[(i + 1) % o.size]; val nx = e.second - s.second; val ny = s.first - e.first
                if (abs(nx) + abs(ny) < 1e-9) return@any false; val u = p.map { it.first * nx + it.second * ny }; val v = q.map { it.first * nx + it.second * ny }; u.max() <= v.min() || v.max() <= u.min() }
            if (!parts(p) && !parts(q)) return 0.0
            var least = Double.MAX_VALUE
            fun near(o: List<Pair<Double, Double>>, r: List<Pair<Double, Double>>) { for ((x, y) in o) for (i in r.indices) { val s = r[i]; val e = r[(i + 1) % r.size]
                val ex = e.first - s.first; val ey = e.second - s.second; val l = ex * ex + ey * ey; val t = if (l < 1e-12) 0.0 else (((x - s.first) * ex + (y - s.second) * ey) / l).coerceIn(0.0, 1.0)
                least = minOf(least, hypot(x - s.first - t * ex, y - s.second - t * ey)) } }
            near(p, q); near(q, p); return least
        }

        /** The copy a line of sight meets first, as the model and the copy. Each counts as its outline, as tall as it is. */
        fun under(feet: List<Foot>, spots: List<List<Spot>>, o: DoubleArray, d: DoubleArray): Pair<Int, Int>? {
            var best: Pair<Int, Int>? = null; var first = Double.MAX_VALUE
            for ((i, l) in spots.withIndex()) for ((c, s) in l.withIndex()) {
                val f = feet[i]; var from = 0.0; var to = first
                fun side(over: Double, slope: Double) { if (abs(slope) < 1e-12) { if (over > 0) to = -1.0 } else { val t = -over / slope; if (slope > 0) to = minOf(to, t) else from = maxOf(from, t) } }
                side(-o[2], -d[2]); side(o[2] - f.tall, d[2])
                // The outline goes left around, so outside is to the right of every edge.
                for (k in f.outline.indices) { val a = f.outline[k]; val b = f.outline[(k + 1) % f.outline.size]; val nx = b.second - a.second; val ny = a.first - b.first; if (abs(nx) + abs(ny) > 1e-9) side((o[0] - s.x - a.first) * nx + (o[1] - s.y - a.second) * ny, d[0] * nx + d[1] * ny) }
                if (from < to) { best = i to c; first = from }
            }
            return best
        }
        private const val EDGE = 1e-3
    }
}

/**
 * Everything placed neatly by the app. [turned] are the models the way they should lie; without [by] they stand in rows as usual, [x] and [y] from the middle of the bed,
 * and with it every copy has a place of its own.
 */
class Arranged(val turned: List<Turned>, val by: List<List<Spot>>?, val x: Double, val y: Double) {
    companion object {
        /**
         * The simplest way that fits: in rows in the middle, then to one side, then with models turned flat on the bed, then packed closer. [room] says whether the
         * rest, such as the tower, still finds a place. When nothing leaves room for that, the first way that fits is taken. Null when nothing fits at all.
         */
        fun of(items: List<Item>, bed: Bed, apart: Apart? = null, room: (Placed, List<Copy>) -> Boolean = { _, _ -> true }): Arranged? {
            val copies = items.map { it.pose.copies }; var second: Arranged? = null; val done = HashSet<List<Int>>()
            if (apart != null && (items.flatMap { x -> List(x.pose.copies) { x.size[2] } }.sorted().dropLast(1).maxOrNull() ?: 0.0) > apart.lid - 3) return null
            val behind = apart != null && (items.flatMap { x -> List(x.pose.copies) { x.size[2] } }.sorted().dropLast(1).maxOrNull() ?: 0.0) > apart.rod - 3
            val known = items.map { HashMap<Int, Turned>() }; fun turned(i: Int, by: Int) = known[i].getOrPut(by) { items[i].turned.about(by) }

            /** Tries this layout in the middle, and then against each side and corner. */
            fun tried(angles: List<Int>, spots: List<List<Spot>>, loose: Boolean): Arranged? {
                val t = angles.mapIndexed(::turned); val feet = items.indices.map { Foot.of(items[it].model.name, t[it], items[it].pose.percent) }
                val w = spots.indices.maxOf { i -> spots[i].maxOf { it.x } + feet[i].wide }; val d = spots.indices.maxOf { i -> spots[i].maxOf { it.y } + feet[i].deep }; val sx = (bed.wide - w) / 2; val sy = (bed.deep - d) / 2; if (sx < -1e-6 || sy < -1e-6) return null
                for ((a, b) in SIDES) {
                    val x = a * sx.coerceAtLeast(0.0); val y = b * sy.coerceAtLeast(0.0); val left = (bed.left + bed.right - w) / 2 + x; val front = (bed.front + bed.back - d) / 2 + y
                    val now by lazy { Arranged(t, if (!loose) null else spots.mapIndexed { i, l -> l.map { Spot(it.x + feet[i].wide / 2 - w / 2 + x, it.y + feet[i].deep / 2 - d / 2 + y) } }, if (loose) 0.0 else x, if (loose) 0.0 else y) }
                    val all = spots.map { l -> l.map { Spot(it.x + left, it.y + front) } }
                    if (room(Placed(doubleArrayOf(w, d, feet.maxOf { it.tall }), listOf(Spot(left, front)), x, y, null), items.indices.flatMap { i -> Copy.all(items[i].model.name, t[i], items[i].pose.percent, all[i], i, null) })) return now
                    if (second == null) second = now
                }
                return null
            }
            fun sizes(angles: List<Int>) = angles.mapIndexed { i, by -> val t = turned(i, by); val k = items[i].pose.percent / 100; val more = if (by % 90 == 0) 0.0 else 0.3; Triple((t.high[0] - t.low[0]) * k + more, (t.high[1] - t.low[1]) * k + more, copies[i]) }

            val none = items.map { 0 }; val square = items.map { x -> x.turned.squarest() }
            fun lying(from: List<Int>, wide: Boolean) = from.mapIndexed { i, by -> turned(i, by).let { t -> val w = t.high[0] - t.low[0]; val d = t.high[1] - t.low[1]; if (wide == w >= d - 1e-6) by else (by + 90) % 180 } }
            val some = if (items.size > 6) emptyList() else (1 until (1 shl items.size)).sortedBy(Integer::bitCount).map { bits -> items.indices.map { if (bits shr it and 1 == 1) 90 else 0 } }
            val ways = (listOf(none) + some + listOf(lying(none, true), lying(none, false), square, lying(square, true), lying(square, false))).filter(done::add)
            for (w in ways) {
                val s = sizes(w)
                // One model on its own is laid out by [Placed], in its own grid.
                val spots = if (items.size == 1) Placed.of(turned(0, w[0]), items[0].pose.copy(turn = Turn(), x = 0.0, y = 0.0, by = null), bed).takeIf { it.trouble == null }?.let { p -> val x = p.spots.minOf { it.x }; val y = p.spots.minOf { it.y }; listOf(p.spots.map { Spot(it.x - x, it.y - y) }) }
                    else Plate.arrange(s, bed, apart?.gap ?: Placed.GAP, behind)
                if (spots != null && s.all { it.first <= bed.wide && it.second <= bed.deep }) tried(w, spots, false)?.let { return it }
            }
            if (!behind && copies.sum() in 2..30) for (w in ways) pack(sizes(w), bed, apart?.gap ?: Placed.GAP)?.let { tried(w, it, true) }?.let { return it }
            return second
        }
        private val SIDES = listOf(0 to 0, 0 to 1, 1 to 0, -1 to 0, 0 to -1, 1 to 1, -1 to 1, 1 to -1, -1 to -1)

        /** Fills the gaps between larger ones with smaller ones, which rows can't. The lower corner of the group is at zero. */
        fun pack(sizes: List<Triple<Double, Double, Int>>, bed: Bed, gap: Double): List<List<Spot>>? {
            class One(val i: Int, val w: Double, val d: Double, var x: Double = 0.0, var y: Double = 0.0)
            var best: List<One>? = null; var least = Double.MAX_VALUE
            for (order in listOf<(One) -> Double>({ -it.d }, { -it.w * it.d }, { -maxOf(it.w, it.d) })) for (step in 5..10) {
                val room = bed.wide * step / 10; val on = ArrayList<One>()
                val ok = sizes.flatMapIndexed { i, (w, d, n) -> List(n) { One(i, w, d) } }.sortedBy(order).all { o ->
                    val spot = (listOf(0.0) + on.map { it.y + it.d + gap }).sorted().firstNotNullOfOrNull { y -> if (y + o.d > bed.deep + 1e-6) null else (listOf(0.0) + on.map { it.x + it.w + gap }).sorted().find { x ->
                        x + o.w <= room + 1e-6 && on.all { maxOf(it.x - x - o.w, x - it.x - it.w, it.y - y - o.d, y - it.y - it.d) >= gap - 1e-6 } }?.let { it to y } }
                    if (spot != null) { o.x = spot.first; o.y = spot.second; on += o }; spot != null
                }
                val size = if (ok) maxOf(on.maxOf { it.x + it.w } / bed.wide, on.maxOf { it.y + it.d } / bed.deep) else continue
                if (size < least - 1e-9) { least = size; best = on }
            }
            return best?.let { b -> sizes.indices.map { i -> b.filter { it.i == i }.map { Spot(it.x, it.y) } } }
        }
    }
}

/** This model turned flat on the bed. Its measures come from its outline, which is exact for quarter turns and close enough to plan with for others. */
private fun Turned.about(degrees: Int): Turned {
    if (degrees == 0) return this
    val a = Turn.about(2, degrees); val o = outline.map { (x, y) -> a.x(x, y, 0.0) to a.y(x, y, 0.0) }
    return Turned(turn.then(a), doubleArrayOf(o.minOf { it.first }, o.minOf { it.second }, low[2]), doubleArrayOf(o.maxOf { it.first }, o.maxOf { it.second }, high[2]), o)
}
/** The angle at which it takes up the smallest rectangle, or none when that hardly helps. */
private fun Turned.squarest(): Int {
    fun area(by: Int): Double { val t = about(by); return (t.high[0] - t.low[0]) * (t.high[1] - t.low[1]) }
    val now = area(0)
    return (1..89).minBy(::area).takeIf { area(it) < now * 0.95 } ?: 0
}
