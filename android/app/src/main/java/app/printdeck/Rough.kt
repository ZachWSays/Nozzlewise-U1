package app.printdeck

import org.json.JSONObject
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Fuzzy skin for the phone's engine, which knows the setting but was built without what it does. The walls are made rough in the finished file, the way OrcaSlicer does it:
 * points at uneven distances, each a little inwards or outwards. Everything else in the file stays as it is.
 */
class Rough private constructor(private val holes: Boolean, private val all: Boolean, private val thick: Double, private val apart: Double, private val from: Double) {
    /** How much further it prints now, in mm of filament, and how much longer that takes. */
    var fed = 0.0; private set
    var seconds = 0.0; private set
    private val random = Random(7); private val flat = Regex("([XYZEF])(-?\\d*\\.?\\d+)")
    private var x = 0.0; private var y = 0.0; private var z = 0.0; private var speed = 0.0; private var kind = ""; private var own = false; private var able = true; private var height = 0.0

    /** A bit of wall. [wall] is null where it hangs over: that stays smooth. */
    private class Bit(val at: Int, val x0: Double, val y0: Double, val z0: Double, val x: Double, val y: Double, val z: Double, val e: Double, val rises: Boolean, val f: String?, val speed: Double, val wall: String?) { val long get() = hypot(x - x0, y - y0) }

    /** The file's lines with rough walls. It holds one layer at a time. */
    fun lines(all: Sequence<String>) = sequence {
        val layer = ArrayList<String>()
        for (l in all) { if (l.startsWith(";LAYER_CHANGE")) { yieldAll(work(layer)); layer.clear() }; layer += l }
        yieldAll(work(layer))
    }

    private fun work(layer: List<String>): List<String> {
        val loops = ArrayList<ArrayList<Bit>>(); var now: ArrayList<Bit>? = null
        for ((i, l) in layer.withIndex()) {
            if (l.startsWith("; PRINTER'S OWN CODE")) own = true else if (l.startsWith("; END OF PRINTER'S OWN CODE")) own = false
            if (l.startsWith("M82")) able = false else if (l.startsWith("M83")) able = true
            if (l.startsWith(";TYPE:")) { val k = l.substring(6).trim(); if (k != kind && !(k == HANGING || kind == HANGING)) now = null; kind = k }
            if (l.startsWith(";Z:")) height = l.substring(3).toDoubleOrNull() ?: height
            if (l.length < 4 || l[0] != 'G' || l[1] !in '0'..'3' || l[2] != ' ') continue
            var a = x; var b = y; var c = z; var e = 0.0; var f: String? = null; var goes = false; var rises = false
            flat.findAll(l.substringBefore(';')).forEach { m -> val v = m.groupValues[2].toDoubleOrNull() ?: return@forEach; when (m.groupValues[1]) { "X" -> { a = v; goes = true }; "Y" -> { b = v; goes = true }; "Z" -> { c = v; rises = true }; "E" -> e = v; else -> { f = m.groupValues[2]; speed = v / 60 } } }
            if (goes && e > 0 && l[1] == '1' && !own && (kind == OUTER || kind == INNER || kind == HANGING)) (now ?: ArrayList<Bit>().also { now = it; loops += it }).add(Bit(i, x, y, z, a, b, c, e, rises, f, speed, kind.takeIf { it != HANGING })) else if (goes || rises || e < 0) now = null
            x = a; y = b; z = c
        }
        if (!able || height < from || loops.isEmpty()) return layer
        // A wall with another one of its kind around it is that of a hole, one more around that and it is an island again.
        val outer = loops.filter { l -> l.any { it.wall == OUTER } }; val boxes = outer.map { l -> doubleArrayOf(l.minOf { it.x }, l.minOf { it.y }, l.maxOf { it.x }, l.maxOf { it.y }) }
        fun hole(l: List<Bit>): Boolean { val p = l[0]; return outer.indices.count { i -> val o = outer[i]; val q = boxes[i]; o !== l && p.x0 > q[0] && p.x0 < q[2] && p.y0 > q[1] && p.y0 < q[3] && within(o, p.x0, p.y0) } % 2 == 1 }
        val new = HashMap<Int, List<String>>()
        for (l in loops) { if (if (all) false else l.none { it.wall == OUTER } || !holes && hole(l)) continue
            var i = 0; while (i < l.size) { if (l[i].wall == null) { i++; continue }; var j = i; while (j < l.size && l[j].wall != null) j++; rough(l.subList(i, j), new); i = j } }
        if (new.isEmpty()) return layer
        return layer.flatMapIndexed { i, l -> new[i] ?: listOf(l) }
    }

    private fun rough(l: List<Bit>, out: HashMap<Int, List<String>>) {
        if (l.sumOf { it.long } < apart * 3) return
        var next = random.nextDouble() * apart / 2; var px = l[0].x0; var py = l[0].y0 // where it is, and how far it is to the next point
        for ((n, b) in l.withIndex()) {
            val said = ArrayList<String>(); val long = b.long; val flow = if (long > 1e-9) b.e / long else 0.0; var f = b.f; var made = 0.0
            fun go(a: Double, c: Double, at: Double) { val d = hypot(a - px, c - py); if (d < 1e-6) return; made += d * flow
                said += "G1 X${num(a, 3)} Y${num(c, 3)}" + (if (b.rises) " Z${num(b.z0 + (b.z - b.z0) * at, 3)}" else "") + " E${num(d * flow, 5)}" + (f?.let { " F$it" } ?: ""); f = null; px = a; py = c }
            if (long > 1e-9) { val ux = (b.x - b.x0) / long; val uy = (b.y - b.y0) / long
                while (next < long) { val off = (random.nextDouble() * 2 - 1) * thick; go(b.x0 + ux * next - uy * off, b.y0 + uy * next + ux * off, next / long); next += apart * (0.75 + random.nextDouble() / 2) }
                next -= long }
            // The last point is where it was, so the wall closes and what comes next begins at the right place.
            if (n == l.size - 1) go(b.x, b.y, 1.0)
            f?.let { said += "G1 F$it" }
            out[b.at] = said; fed += made - b.e; if (flow > 0 && b.speed > 0) seconds += (made / flow - long) / b.speed
        }
    }
    private fun within(l: List<Bit>, px: Double, py: Double): Boolean { var c = false; for (b in l) if ((b.y0 > py) != (b.y > py) && px < (b.x - b.x0) * (py - b.y0) / (b.y - b.y0) + b.x0) c = !c; return c }
    private fun num(v: Double, places: Int) = String.format(Locale.ROOT, "%.${places}f", if (abs(v) < 1e-9) 0.0 else v).trimEnd('0').trimEnd('.').ifEmpty { "0" }

    companion object {
        private const val OUTER = "Outer wall"; private const val INNER = "Inner wall"; private const val HANGING = "Overhang wall"
        /** Whether the engine leaves this to the app. */
        const val NEEDED = true
        fun of(p: JSONObject): Rough? {
            val kind = p.optString("fuzzy_skin"); if (!NEEDED || kind !in listOf("external", "all", "allwalls")) return null
            fun mm(k: String, or: Double) = p.optString(k).toDoubleOrNull()?.takeIf { it > 0 } ?: or
            val first = if (p.optString("fuzzy_skin_first_layer") == "1") 0.0 else mm("initial_layer_print_height", 0.2) + 0.01
            return Rough(kind != "external", kind == "allwalls", mm("fuzzy_skin_thickness", 0.3).coerceAtMost(1.0), mm("fuzzy_skin_point_distance", 0.8).coerceAtLeast(0.2), first)
        }
        /** Curves and counted extrusion can't be made rough, so the engine is told to leave those out. */
        fun ready(p: JSONObject) { if (of(p) != null) p.put("enable_arc_fitting", "0").put("use_relative_e_distances", "1") }
    }
}
