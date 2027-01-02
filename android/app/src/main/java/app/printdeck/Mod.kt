package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The shapes to put over a model. [File] is one that its file came with. Each fills a box from -0.5 to 0.5 in every direction. */
enum class Form(val label: String) {
    Box("Box"), Cylinder("Cylinder"), Ball("Ball"), Cone("Cone"), File("From the file");
    val body: Hull? by lazy { when (this) { Box -> Hull.round(4, listOf(-0.5 to 0.5, 0.5 to 0.5), true); Cylinder -> Hull.round(64, listOf(-0.5 to 0.5, 0.5 to 0.5)); Cone -> Hull.round(64, listOf(-0.5 to 0.5, 0.5 to 0.0))
        Ball -> Hull.round(48, (0..24).map { i -> (i * Math.PI / 24).let { -cos(it) / 2 to if (i == 0 || i == 24) 0.0 else sin(it) / 2 } }); File -> null } }
}

/** The triangles of a shape, facing outwards. */
class Hull(val xyz: FloatArray, val corners: IntArray) {
    /** Every corner of every triangle, to draw. */
    val drawn: FloatArray by lazy { FloatArray(corners.size * 3) { xyz[3 * corners[it / 3] + it % 3] } }
    companion object {
        /** A shape that is round from above, through these heights and radii. A [square] one is a box. */
        fun round(sides: Int, rings: List<Pair<Double, Double>>, square: Boolean = false): Hull {
            val v = ArrayList<Float>(); val f = ArrayList<Int>(); fun point(x: Double, y: Double, z: Double): Int { v += x.toFloat() + 0f; v += y.toFloat() + 0f; v += z.toFloat() + 0f; return v.size / 3 - 1 }
            val rows = rings.map { (h, r) -> if (r == 0.0) listOf(point(0.0, 0.0, h)) else List(sides) { i -> val a = (if (square) 0.25 else 0.0) * Math.PI + i * 2 * Math.PI / sides; val k = if (square) r * sqrt(2.0) else r; point(k * cos(a), k * sin(a), h) } }
            fun put(a: Int, b: Int, c: Int) { f += a; f += b; f += c }
            for ((low, high) in rows.zipWithNext()) for (i in 0 until sides) { val j = (i + 1) % sides
                if (low.size > 1) put(low[i], low[j], high.getOrElse(j) { high[0] }); if (high.size > 1) put(low.getOrElse(i) { low[0] }, high[j], high[i]) }
            if (rows[0].size > 1) for (i in 1 until sides - 1) put(rows[0][0], rows[0][i + 1], rows[0][i]); if (rows.last().size > 1) for (i in 1 until sides - 1) put(rows.last()[0], rows.last()[i], rows.last()[i + 1])
            return Hull(v.toFloatArray(), f.toIntArray())
        }
    }
}

/** What is different inside a shape. Null is as the rest of the model. [nozzle] counts from 0, and [speed] is in percent. [own] are Orca's settings that came with a file and have no row of their own. */
data class Extra(val infill: Int? = null, val walls: Int? = null, val nozzle: Int? = null, val speed: Int? = null, val own: Map<String, String> = emptyMap()) {
    val none get() = infill == null && walls == null && nozzle == null && (speed == null || speed == 100) && own.isEmpty()
    /** For the engines, in Orca's words. [p] is the profile, whose speeds these go by. */
    fun settings(p: JSONObject): Map<String, String> = own + listOfNotNull(infill?.let { "sparse_infill_density" to "$it%" }, walls?.let { "wall_loops" to "$it" }) + speed?.takeIf { it != 100 }?.let { by ->
        SPEEDS.mapNotNull { k -> (p.optJSONArray(k)?.optString(0) ?: p.optString(k)).toDoubleOrNull()?.takeIf { it > 0 }?.let { k to Inside.trim(it * by / 100) } } }.orEmpty()
    companion object {
        private val SPEEDS = listOf("outer_wall_speed", "inner_wall_speed", "sparse_infill_speed", "internal_solid_infill_speed", "top_surface_speed", "gap_infill_speed")
        /** What is taken over from a file: how it is filled, but no speeds or temperatures, as those are for somebody else's printer. */
        private val TAKEN = setOf("top_shell_layers", "bottom_shell_layers")
        /** From what a file says about one of its parts. */
        fun of(said: Map<String, String>): Extra {
            fun n(k: String, r: IntRange) = said[k]?.trimEnd('%')?.toDoubleOrNull()?.toInt()?.takeIf { it in r }
            return Extra(n("sparse_infill_density", 0..100), n("wall_loops", 0..50), own = said.filter { (k, v) -> k in TAKEN && v.toIntOrNull()?.let { it in 0..1000 } == true || k == "sparse_infill_pattern" && Inside.patterns.any { it.first == v } })
        }
    }
}

/**
 * A shape over a model that changes what is inside it. [role] says how: [Role.Zone] prints it with other settings, [Role.Cut] leaves it out, [Role.Block] keeps supports away and
 * [Role.Hold] has supports put there. [at] puts it in the model file's own coordinates, as for a [Piece], so it stays where it is when the model is turned or made larger.
 * For one from the file [nth] is which of them it is, and [shape] what it looks like.
 */
data class Mod(val form: Form, val role: Role, val at: List<Double>, val extra: Extra = Extra(), val nth: Int = 0, val shape: Hull? = null) {
    val body: Hull? get() = shape ?: form.body
    /** Whether the print would be any different without it. */
    val idle get() = role == Role.Zone && extra.none
    /** For the engine's file. [nozzles] is how many there are to choose from. */
    fun piece(p: JSONObject, nozzles: Int): Piece? = body?.takeIf { !idle }?.let { b -> Piece(role, 0, b.xyz, b.corners, null, at.toDoubleArray(), if (role == Role.Zone) extra.settings(p) else emptyMap(), extra.nozzle?.takeIf { role == Role.Zone && nozzles > 1 && it < nozzles }) }

    /** Its place on a model that stands as [t] at [percent], in mm from the lower corner: what becomes of its three sides, then its middle. */
    fun stands(t: Turned, percent: Double): DoubleArray = DoubleArray(12).also { o -> val k = percent / 100
        for (r in 0..3) { val x = at[3 * r]; val y = at[3 * r + 1]; val z = at[3 * r + 2]; val s = if (r == 3) 1 else 0
            o[3 * r] = (t.turn.x(x, y, z) - s * t.low[0]) * k; o[3 * r + 1] = (t.turn.y(x, y, z) - s * t.low[1]) * k; o[3 * r + 2] = (t.turn.z(x, y, z) - s * t.low[2]) * k } }
    /** The same shape at another place, given as [stands] does. */
    fun put(s: DoubleArray, t: Turned, percent: Double): Mod { val k = percent / 100; val back = t.turn.back()
        return copy(at = (0..3).flatMap { r -> val l = if (r == 3) 1 else 0; val x = s[3 * r] / k + l * t.low[0]; val y = s[3 * r + 1] / k + l * t.low[1]; val z = s[3 * r + 2] / k + l * t.low[2]; listOf(back.x(x, y, z), back.y(x, y, z), back.z(x, y, z)) }) }

    fun toJson(): JSONObject = JSONObject().put("form", form.name).put("role", role.word).put("at", JSONArray(at)).apply {
        if (form == Form.File) put("nth", nth); extra.infill?.let { put("infill", it) }; extra.walls?.let { put("walls", it) }; extra.nozzle?.let { put("nozzle", it) }; extra.speed?.let { put("speed", it) }; if (extra.own.isNotEmpty()) put("own", JSONObject(extra.own)) }

    companion object {
        /** How long each side of it is. */
        fun size(s: DoubleArray) = DoubleArray(3) { r -> sqrt(s[3 * r] * s[3 * r] + s[3 * r + 1] * s[3 * r + 1] + s[3 * r + 2] * s[3 * r + 2]) }
        /** What the print head has to do with it: its corners' lowest and highest places from left to right, front to back and up. */
        fun box(s: DoubleArray) = DoubleArray(6).also { b -> for (a in 0..2) { val half = (0..2).sumOf { kotlin.math.abs(s[3 * it + a]) } / 2; b[a] = s[9 + a] - half; b[3 + a] = s[9 + a] + half } }
        /** The line from [o] along [d] meets the box that holds the shape this far away, or null. */
        fun hit(s: DoubleArray, o: DoubleArray, d: DoubleArray): Double? {
            val m = Turn(DoubleArray(9) { s[it % 3 * 3 + it / 3] }).back(); val x = o[0] - s[9]; val y = o[1] - s[10]; val z = o[2] - s[11]
            val p = doubleArrayOf(m.x(x, y, z), m.y(x, y, z), m.z(x, y, z)); val q = doubleArrayOf(m.x(d[0], d[1], d[2]), m.y(d[0], d[1], d[2]), m.z(d[0], d[1], d[2])); var near = -Double.MAX_VALUE; var far = Double.MAX_VALUE
            for (a in 0..2) { if (kotlin.math.abs(q[a]) < 1e-12) { if (kotlin.math.abs(p[a]) > 0.5) return null else continue }; val u = (-0.5 - p[a]) / q[a]; val v = (0.5 - p[a]) / q[a]; near = max(near, min(u, v)); far = min(far, max(u, v)) }
            return near.takeIf { it <= far }
        }
        /** One from a file, which lies anywhere, as a shape around its own middle. */
        fun of(role: Role, xyz: FloatArray, corners: IntArray, at: DoubleArray, said: Map<String, String>, nth: Int): Mod? {
            val used = corners.toSet(); if (used.isEmpty()) return null; val low = DoubleArray(3) { a -> used.minOf { xyz[3 * it + a] }.toDouble() }; val size = DoubleArray(3) { a -> (used.maxOf { xyz[3 * it + a] } - low[a]).coerceAtLeast(1e-6) }
            val v = FloatArray(xyz.size) { i -> val a = i % 3; ((xyz[i] - low[a]) / size[a] - 0.5).toFloat() }; val mid = DoubleArray(3) { low[it] + size[it] / 2 }
            val to = List(12) { i -> val r = i / 3; val c = i % 3; if (r < 3) at[i] * size[r] else at[9 + c] + (0..2).sumOf { at[3 * it + c] * mid[it] } }
            return Mod(Form.File, role, to, if (role == Role.Zone) Extra.of(said) else Extra(), nth, Hull(v, corners))
        }
        /** What was kept of them. [file] are those the model's file has. */
        fun from(a: JSONArray, file: List<Mod> = emptyList()): List<Mod> = (0 until min(a.length(), MOST)).mapNotNull { i -> val o = a.optJSONObject(i) ?: return@mapNotNull null
            val form = Form.entries.find { it.name == o.optString("form") }; val role = Role.entries.find { it.word == o.optString("role") && it != Role.Solid }; val at = o.optJSONArray("at").doubles(); if (form == null || role == null || at.size != 12 || at.any { !it.isFinite() }) return@mapNotNull null
            val nth = o.optInt("nth"); val own = if (form == Form.File) file.find { it.nth == nth }?.shape ?: return@mapNotNull null else null; fun n(k: String, r: IntRange) = if (o.has(k)) o.optInt(k).takeIf { it in r } else null
            Mod(form, role, at, Extra(n("infill", 0..100), n("walls", 0..50), n("nozzle", 0..31), n("speed", 10..300), o.optJSONObject("own")?.let { w -> w.keys().asSequence().associateWith { w.optString(it) } }.orEmpty()), nth, own) }
        /** More than this on one model is surely a mistake. */
        const val MOST = 200
        /** Gives every one of these its nozzle, for the tower and for what has to be loaded. */
        fun nozzles(all: List<Mod>, count: Int) = if (count < 2) emptySet() else all.filter { it.role == Role.Zone }.mapNotNull { m -> m.extra.nozzle?.takeIf { it < count } }.toSet()
    }
}

/** A see-through shape in the 3D view: [xyz] has three numbers for each corner of its triangles. The one being changed is [strong]. */
class Ghost(val xyz: FloatArray, val place: FloatArray, val color: Int, val strong: Boolean = false) {
    companion object {
        fun color(r: Role) = when (r) { Role.Cut -> 0xE5484D; Role.Block -> 0xE63A34; Role.Hold -> 0x2390F5; else -> 0xF2913D }
        /** [s] is what [Mod.stands] says. */
        fun of(m: Mod, s: DoubleArray, spot: Spot, strong: Boolean = false): Ghost? = m.body?.let { b -> Ghost(b.drawn, FloatArray(16) { i -> val c = i / 4; val r = i % 4; if (r == 3) (if (c == 3) 1f else 0f) else (s[3 * c + r] + if (c < 3) 0.0 else if (r == 0) spot.x else if (r == 1) spot.y else 0.0).toFloat() }, color(m.role), strong) }
    }
}
