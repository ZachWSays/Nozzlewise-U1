package app.printdeck

import org.json.JSONObject
import java.io.File
import kotlin.math.hypot

/** One of several models on the bed. Where each goes is worked out, unless its [pose] says where the owner put it. */
data class Item(val model: Model, val kept: Kept?, val turned: Turned, val pose: Pose, val marks: Marks? = null, val mods: List<Mod> = emptyList()) {
    val size get() = DoubleArray(3) { (turned.high[it] - turned.low[it]) * pose.percent / 100 }
}

/**
 * Different models printed together. [mesh] is all of them as one, the way they will stand, with the lower corner of the group at zero.
 * To the rest of the app it is one model that is already turned and sized; only the file for the engine and the names of the objects tell them apart.
 */
class Plate private constructor(val items: List<Item>, val spots: List<List<Spot>>, val mesh: Mesh, private val ends: IntArray, val apart: Apart?, private val at: Placed?, val layout: Layout?, val near: Double) {
    val turned = Turned.of(mesh, Turn())
    /** The whole group on the bed: where the owner put everything, or else [p] from the middle. */
    fun placed(p: Pose, bed: Bed) = at ?: Placed.of(turned, Pose(x = p.x, y = p.y), bed)
    val title get() = items[0].model.name.substringBeforeLast('.') + " and ${items.size - 1} more"
    val model by lazy { Model("$title.stl", mesh) }
    /** Which item triangle [n] belongs to. */
    fun owner(n: Int) = ends.indexOfFirst { n < it }

    /** The order to print in, one after another: what shares a nozzle together, and the tallest last, so nothing has to pass over it. */
    fun order(tools: List<Int>): List<Int> { val top = items.indices.maxBy { items[it].size[2] }; return items.indices.sortedWith(compareBy({ tools[it] == tools[top] }, { tools[it] }, { it == top }, { it })) }

    /** For the engine: every item is an object of its own, printed with its nozzle of [tools], counted from 0. [marks] are what is painted on each, and [more] the shapes put over it. */
    fun write(to: File, tools: List<Int>, marks: List<Marks?> = emptyList(), more: List<List<Piece>> = emptyList()) = Make.write(to, (if (apart == null) items.indices.toList() else order(tools)).map { i -> val x = items[i]
        val make = x.model.mesh.make?.takeIf { it.cuts }
        Make.Put(thing(i), (make?.pieces ?: listOf(Piece(Role.Solid, 1, x.model.mesh.xyz.let { b -> FloatArray(b.capacity()) { b.get(it) } }, IntArray(x.model.mesh.triangles * 3) { it }, null, Piece.HERE))) + more.getOrNull(i).orEmpty(), x.turned, x.pose.percent / 100, spots[i], marks.getOrNull(i)) { tools[i] }
    })

    /** Every copy of every item with its outline, for a group whose lower corner is at [at]. */
    fun copies(at: Spot): List<Copy> = items.flatMapIndexed { i, x -> Copy.all(x.model.name, x.turned, x.pose.percent, spots[i].map { Spot(it.x + at.x, it.y + at.y) }, i, thing(i)) }

    companion object {
        class Full(why: String = "These don't all fit on the bed together. Tap Arrange to try turning them, make some smaller, print fewer copies, or take one off.") : Exception(why)
        /** The most models on one plate. The picture has this many colors. */
        const val MOST = 32
        private fun thing(i: Int) = "thing$i"

        /** Whether [of] would find room for these. */
        fun fits(items: List<Item>, bed: Bed, apart: Apart? = null): Boolean {
            if (items.any { it.pose.by != null }) return !Layout.of(items.map(Foot::of), items.map { it.pose.by }, items.map { it.pose.copies }, bed, apart).full
            val sizes = items.map { Triple(it.size[0], it.size[1], it.pose.copies) }; if (apart == null) return arrange(sizes, bed) != null
            val before = items.flatMap { x -> List(x.pose.copies) { x.size[2] } }.sorted().dropLast(1).maxOrNull() ?: 0.0
            return before <= apart.lid - 3 && arrange(sizes, bed, apart.gap, before > apart.rod - 3) != null
        }

        /** With [apart] there is room to print them one after another. [near] is how close they may come when the owner has moved them. */
        fun of(items: List<Item>, bed: Bed, apart: Apart? = null, near: Double = Layout.NEAR): Plate {
            val sizes = items.map { Triple(it.size[0], it.size[1], it.pose.copies) }
            // The tallest comes last. What is finished before it must stay below the rail, unless everything is behind one another.
            val before = items.flatMap { x -> List(x.pose.copies) { x.size[2] } }.sorted().dropLast(1).maxOrNull() ?: 0.0
            if (apart != null && before > apart.lid - 3) throw Full("One after another, only the last one can be taller than %.0f mm. Print these layer by layer.".format(apart.lid - 3))
            val hand = if (items.none { it.pose.by != null }) null else Layout.of(items.map(Foot::of), items.map { it.pose.by }, items.map { it.pose.copies }, bed, apart, near)
            val spots = if (hand != null) { val x = hand.spots.minOf { l -> l.minOf { it.x } }; val y = hand.spots.minOf { l -> l.minOf { it.y } }; hand.spots.map { l -> l.map { Spot(it.x - x, it.y - y) } } } else if (apart == null) arrange(sizes, bed) ?: throw Full() else arrange(sizes, bed, apart.gap, before > apart.rod - 3)
                ?: throw Full("One after another, the print head needs %.0f mm between models".format(apart.gap) + (if (before > apart.rod - 3) ", and ones over %.0f mm tall can't stand side by side".format(apart.rod - 3) else "") + ". These don't fit that way. Print them layer by layer, or take one off.")
            val floats = items.sumOf { it.model.mesh.triangles.toLong() * 9 * it.pose.copies }; if (floats > Mesh.MOST * 9L) throw Mesh.TooDetailed()
            val all = Mesh.room(floats.toInt()); var n = 0
            val ends = IntArray(items.size) { i ->
                val x = items[i]; val v = x.model.mesh.xyz; val t = x.turned; val k = x.pose.percent / 100
                for (s in spots[i]) for (p in 0 until x.model.mesh.triangles * 3) {
                    val a = v.get(3 * p).toDouble(); val b = v.get(3 * p + 1).toDouble(); val c = v.get(3 * p + 2).toDouble()
                    all.put(((t.turn.x(a, b, c) - t.low[0]) * k + s.x).toFloat()); all.put(((t.turn.y(a, b, c) - t.low[1]) * k + s.y).toFloat()); all.put(((t.turn.z(a, b, c) - t.low[2]) * k).toFloat())
                }
                n += x.model.mesh.triangles * x.pose.copies; n
            }
            all.rewind(); val tone = ByteArray(n); for (i in items.indices) tone.fill(i.toByte(), if (i == 0) 0 else ends[i - 1], ends[i])
            // To the screen, each item is a color of its own.
            val at = hand?.let { h -> val x = h.spots.minOf { l -> l.minOf { it.x } }; val y = h.spots.minOf { l -> l.minOf { it.y } }; val w = items.indices.maxOf { i -> h.spots[i].maxOf { it.x } + items[i].size[0] } - x; val d = items.indices.maxOf { i -> h.spots[i].maxOf { it.y } + items[i].size[1] } - y
                Placed(doubleArrayOf(w, d, items.maxOf { it.size[2] }), listOf(Spot(x, y)), x + w / 2 - (bed.left + bed.right) / 2, y + d / 2 - (bed.front + bed.back) / 2, h.trouble) }
            return Plate(items, spots, Mesh(all, Make(emptyList(), emptyList(), Drawn(all, tone))), ends, apart, at, hand, near)
        }

        /** Lays rectangles (width, depth, how many) out in rows, the deepest first, as compactly as the bed's shape allows. Null when they don't fit. [behind] puts each in a row of its own. The lower corner of the group is at zero. */
        fun arrange(sizes: List<Triple<Double, Double, Int>>, bed: Bed, gap: Double = Placed.GAP, behind: Boolean = false): List<List<Spot>>? {
            class One(val item: Int, val w: Double, val d: Double)
            val all = sizes.flatMapIndexed { i, (w, d, n) -> List(n) { One(i, w, d) } }.sortedWith(compareByDescending<One> { it.d }.thenBy { it.item })
            var best: List<List<Spot>>? = null; var least = Double.MAX_VALUE
            for (step in 1..40) {
                val room = bed.wide * step / 40; val spots = List(sizes.size) { ArrayList<Spot>() }; var x = 0.0; var y = 0.0; var deep = 0.0; var wide = 0.0
                for (o in all) {
                    if (x > 0 && (behind || x + o.w > room + 1e-6)) { y += deep + gap; x = 0.0; deep = 0.0 }
                    spots[o.item] += Spot(x, y); wide = maxOf(wide, x + o.w); deep = maxOf(deep, o.d); x += o.w + gap
                }
                val across = wide / bed.wide; val back = (y + deep) / bed.deep
                if (across <= 1 + 1e-9 && back <= 1 + 1e-9 && maxOf(across, back) < least - 1e-9) { least = maxOf(across, back); best = spots }
            }
            return best
        }
    }
}

/**
 * What the print head needs around it to print one model after another, in mm: [radius] to every side of the nozzle, and above the nozzle
 * [rod] to the rail and [lid] to whatever is over that. [more] is for what is printed around a model.
 */
class Apart(val radius: Double, val rod: Double, val lid: Double, private val more: Double) {
    val gap get() = radius + more + 2
    override fun equals(other: Any?) = other is Apart && radius == other.radius && rod == other.rod && lid == other.lid && more == other.more
    override fun hashCode() = gap.hashCode()

    companion object {
        /** Null for a printer whose own code isn't written for it. Snapmaker's lifts the head over everything that is finished before it changes the nozzle, and at the end. */
        fun of(p: JSONObject): Apart? {
            if ((p.optJSONArray("nozzle_diameter")?.length() ?: 0) < 2 || listOf("change_filament_gcode", "machine_end_gcode").any { k -> !p.optString(k).let { "print_sequence" in it && "by object" in it && "max_layer_z" in it } }) return null
            fun num(k: String) = (p.optJSONArray(k)?.optString(0) ?: p.optString(k)).toDoubleOrNull() ?: 0.0
            val radius = num("extruder_clearance_radius"); val rod = num("extruder_clearance_height_to_rod"); val lid = num("extruder_clearance_height_to_lid"); if (radius < 20 || rod < 5 || lid < rod) return null
            return Apart(radius, rod, lid, (if (p.optString("brim_type").let { it == "no_brim" || it == "" }) 0.0 else num("brim_width")) + if (p.optString("enable_support") == "1") 6 else 0)
        }
    }
}

/** Follows the finished G-code of models printed one after another, and finds any move that would bring the head into one that is already there. */
class Sweep(private val copies: List<Copy>, private val radius: Double, private val rod: Double) {
    private val tops = DoubleArray(copies.size); private val closed = BooleanArray(copies.size); private var now = -1
    private var x = 0.0; private var y = 0.0; private var z = 0.0; private var known = false; private var far = true
    /** Where it went since it last printed, as from, to and height: only the next print tells whether it was leaving. */
    private val since = ArrayList<DoubleArray>()
    var hit = false; private set

    private fun off(c: Copy, px: Double, py: Double) = Pair(maxOf(c.left - px, px - c.right, 0.0), maxOf(c.front - py, py - c.back, 0.0))

    fun line(l: String) {
        if (l.startsWith("G90")) far = true else if (l.startsWith("G91")) far = false
        if (l.length > 1 && l[0] == 'T' && l[1] in '0'..'9') { if (z < tops.max() - 0.02) hit = true; return }
        if (l.length < 4 || l[0] != 'G' || l[1] !in '0'..'3' || l[2] != ' ') return
        if (!far) { hit = true; return } // the engine never does this, so it couldn't be followed
        var bx = x; var by = y; var bz = z; var e = false; var flat = false
        AXIS.findAll(l.substringBefore(';')).forEach { m -> val v = m.groupValues[2].toDoubleOrNull() ?: return@forEach; when (m.groupValues[1]) { "X" -> { bx = v; flat = true }; "Y" -> { by = v; flat = true }; "Z" -> bz = v; else -> e = v > 0 } }
        if (e && flat) {
            val c = copies.indices.minBy { off(copies[it], bx, by).let { (a, b) -> hypot(a, b) } }
            if (c != now) { if (now >= 0) { closed[now] = true; since.forEach { passes(now, it) } }; now = c }
            if (closed[c]) hit = true
            since.clear()
            tops[c] = maxOf(tops[c], bz)
        }
        if (known) { val m = doubleArrayOf(x, y, bx, by, minOf(z, bz)); for (c in copies.indices) if (closed[c]) passes(c, m); if (!(e && flat)) since += m }
        x = bx; y = by; z = bz; if (flat) known = true
    }
    private fun passes(c: Int, m: DoubleArray) {
        if (m[4] < tops[c] - 0.02) for (s in 0..STEPS) {
            val (a, b) = off(copies[c], m[0] + (m[2] - m[0]) * s / STEPS, m[1] + (m[3] - m[1]) * s / STEPS)
            if (hypot(a, b) < radius - 1 || m[4] + rod < tops[c] && b < radius - 1) hit = true
        }
    }

    /** Whether they really came one after another, all of them. */
    val whole get() = now >= 0 && tops.all { it > 0 }
    private companion object { const val STEPS = 12; val AXIS = Regex("(?<= )([XYZE])(-?\\d*\\.?\\d+)") }
}
