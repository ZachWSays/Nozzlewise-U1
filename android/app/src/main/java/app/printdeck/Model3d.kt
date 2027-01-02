package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Triangles, nine numbers each, kept outside the Java heap because a model can be large. [make] is there when it is more than that. */
/** [painted] is where its file says that supports go, and where not. */
class Mesh(val xyz: FloatBuffer, val make: Make? = null, val painted: Marks? = null, val mods: List<Mod> = emptyList()) {
    val triangles = xyz.capacity() / 9

    companion object {
        const val MOST = 3_000_000
        fun room(floats: Int): FloatBuffer = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        /** Reads an STL of either kind, or returns null when it isn't one. */
        fun read(f: File): Mesh? {
            val size = f.length()
            val head = f.inputStream().use { s -> ByteArray(1024).let { b -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
            if (!Stl.looksRight(head, size)) return null
            val n = if (head.size >= 84) (0..3).sumOf { (head[80 + it].toLong() and 0xFF) shl (8 * it) } else 0
            return if (n > 0 && abs(size - (84 + n * 50)) <= 512) binary(f, minOf(n, (size - 84) / 50)) else text(f)
        }

        private fun binary(f: File, n: Long): Mesh? {
            if (n > MOST) throw TooDetailed()
            val out = room(n.toInt() * 9)
            RandomAccessFile(f, "r").use { r ->
                val b = r.channel.map(FileChannel.MapMode.READ_ONLY, 0, 84 + n * 50).order(ByteOrder.LITTLE_ENDIAN)
                for (t in 0 until n.toInt()) { val at = 84 + t * 50 + 12; for (k in 0 until 9) out.put(b.getFloat(at + 4 * k)) }
            }
            return Mesh(out.apply { rewind() }).checked()
        }

        private fun text(f: File): Mesh? {
            var all = FloatArray(1 shl 16); var n = 0
            f.bufferedReader().useLines { lines ->
                for (l in lines) {
                    val s = l.trim(); if (!s.startsWith("vertex", true)) continue
                    val p = s.split(' ', '\t').filter { it.isNotEmpty() }; if (p.size < 4) return null
                    if (n + 3 > all.size) all = all.copyOf(all.size * 2)
                    for (k in 1..3) all[n++] = p[k].toFloatOrNull() ?: return null
                    if (n > MOST * 9) throw TooDetailed()
                }
            }
            if (n == 0 || n % 9 != 0) return null
            return Mesh(room(n).apply { put(all, 0, n); rewind() }).checked()
        }
    }
    fun checked(): Mesh? { for (i in 0 until xyz.capacity()) if (!xyz.get(i).isFinite()) return null; return this }
    class TooDetailed : Exception()
}

/** A turn, as a 3 by 3 matrix written row by row. It can stretch and mirror as well. */
class Turn(val m: DoubleArray = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)) {
    /** Turned inside out as well: what was right is left. */
    val mirrored = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]) < 0
    /** Whether it only turns and mirrors, and leaves every side as long as it was. */
    val rigid = (0..2).all { a -> (0..a).all { b -> abs(m[a] * m[b] + m[3 + a] * m[3 + b] + m[6 + a] * m[6 + b] - if (a == b) 1.0 else 0.0) < 1e-6 } }
    /** Whether the model lies the way it came, apart from being stretched or mirrored. */
    val upright = m.indices.all { it % 4 == 0 || abs(m[it]) < 1e-9 }
    /** What takes it back again. */
    fun back(): Turn {
        val d = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
        return Turn(doubleArrayOf(m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4], m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5], m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3]).also { a -> for (i in a.indices) a[i] /= d })
    }
    val none get() = m.indices.all { abs(m[it] - if (it % 4 == 0) 1.0 else 0.0) < 1e-9 }
    fun x(x: Double, y: Double, z: Double) = m[0] * x + m[1] * y + m[2] * z
    fun y(x: Double, y: Double, z: Double) = m[3] * x + m[4] * y + m[5] * z
    fun z(x: Double, y: Double, z: Double) = m[6] * x + m[7] * y + m[8] * z
    /** This turn, then [next]. */
    fun then(next: Turn) = Turn(DoubleArray(9) { i -> (0..2).sumOf { k -> next.m[i / 3 * 3 + k] * m[k * 3 + i % 3] } })

    companion object {
        /** Makes everything this many times as long, from left to right, front to back and upwards. Less than nothing mirrors it. */
        fun stretch(x: Double, y: Double, z: Double) = Turn(doubleArrayOf(x, 0.0, 0.0, 0.0, y, 0.0, 0.0, 0.0, z))
        /** Around X (0), Y (1) or Z (2). Quarter turns are exact. */
        fun about(axis: Int, degrees: Int): Turn {
            val d = Math.floorMod(degrees, 360)
            val c = when (d) { 0 -> 1.0; 90, 270 -> 0.0; 180 -> -1.0; else -> Math.cos(Math.toRadians(d.toDouble())) }
            val s = when (d) { 0, 180 -> 0.0; 90 -> 1.0; 270 -> -1.0; else -> Math.sin(Math.toRadians(d.toDouble())) }
            return Turn(when (axis) { 0 -> doubleArrayOf(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c); 1 -> doubleArrayOf(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c); else -> doubleArrayOf(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0) })
        }
        /** The shortest turn that makes something facing [x], [y], [z] face straight down. */
        fun down(x: Double, y: Double, z: Double): Turn {
            val l = sqrt(x * x + y * y + z * z); if (l < 1e-12) return Turn()
            val a = x / l; val b = y / l; val c = z / l
            if (c > 1 - 1e-9) return about(0, 180)
            if (c < -1 + 1e-9) return Turn()
            // Rodrigues, with the axis n x (0,0,-1) = (-b, a, 0) and cosine -c
            val k = 1 / (1 - c)
            return Turn(doubleArrayOf(-c + k * b * b, -k * a * b, a, -k * a * b, -c + k * a * a, b, -a, -b, -c))
        }
    }
}

/** What a turned model measures at its own size, and its outline seen from above. */
class Turned(val turn: Turn, val low: DoubleArray, val high: DoubleArray, val outline: List<Pair<Double, Double>>) {
    companion object {
        fun of(mesh: Mesh, t: Turn): Turned {
            val v = mesh.xyz; val low = DoubleArray(3) { Double.MAX_VALUE }; val high = DoubleArray(3) { -Double.MAX_VALUE }
            fun each(f: (Double, Double, Double) -> Unit) { for (i in 0 until mesh.triangles * 3) { val a = v.get(3 * i).toDouble(); val b = v.get(3 * i + 1).toDouble(); val c = v.get(3 * i + 2).toDouble(); f(t.x(a, b, c), t.y(a, b, c), t.z(a, b, c)) } }
            each { x, y, z -> if (x < low[0]) low[0] = x; if (x > high[0]) high[0] = x; if (y < low[1]) low[1] = y; if (y > high[1]) high[1] = y; if (z < low[2]) low[2] = z; if (z > high[2]) high[2] = z }
            // Millions of points don't need sorting: only the nearest and farthest in each narrow strip can be on the outline.
            val n = 2048; val wide = (high[0] - low[0]).coerceAtLeast(1e-9); val near = arrayOfNulls<Pair<Double, Double>>(n); val far = arrayOfNulls<Pair<Double, Double>>(n)
            val ends = arrayOfNulls<Pair<Double, Double>>(4) // the lowest and highest y at the very left and right
            each { x, y, _ ->
                val s = ((x - low[0]) / wide * (n - 1)).toInt()
                if (near[s].let { it == null || y < it.second }) near[s] = x to y
                if (far[s].let { it == null || y > it.second }) far[s] = x to y
                val e = if (x == low[0]) 0 else if (x == high[0]) 2 else -1
                if (e >= 0) { if (ends[e].let { it == null || y < it.second }) ends[e] = x to y; if (ends[e + 1].let { it == null || y > it.second }) ends[e + 1] = x to y }
            }
            return Turned(t, low, high, hull((near.toList() + far + ends).filterNotNull()))
        }

        /** The smallest shape without dents around some points, going left around. */
        fun hull(points: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
            val p = points.distinct().sortedWith(compareBy({ it.first }, { it.second })); if (p.size < 3) return p
            fun half(q: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
                val h = ArrayList<Pair<Double, Double>>()
                for (c in q) { while (h.size > 1 && h[h.size - 2].let { a -> h.last().let { b -> (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first) } } <= 1e-9) h.removeAt(h.size - 1); h += c }
                return h.dropLast(1)
            }
            return half(p) + half(p.asReversed())
        }
    }
}

/**
 * How the owner wants the model printed. [x] and [y] are how far the whole group is from the middle of the bed. Once copies have been moved one by one,
 * [by] has the middle of each instead, from the middle of the bed. It may have fewer than there are copies, or more: see [Layout].
 */
data class Pose(val turn: Turn = Turn(), val percent: Double = 100.0, val copies: Int = 1, val x: Double = 0.0, val y: Double = 0.0, val by: List<Spot>? = null)

/** One place on the bed for a copy: its lower left corner, in the printer's own millimetres. */
data class Spot(val x: Double, val y: Double)

/** A pose worked out for one printer. [wrong] are the copies that can't stay where they were put. */
class Placed(val size: DoubleArray, val spots: List<Spot>, val x: Double, val y: Double, val trouble: String?, val wrong: Set<Int> = emptySet()) {
    val words get() = "%.1f x %.1f x %.1f mm".format(size[0], size[1], size[2])

    companion object {
        /** Between copies, enough for a brim each. */
        const val GAP = 10.0
        /** [near] is how close copies may come that were moved by hand. */
        fun of(t: Turned, p: Pose, bed: Bed, near: Double = Layout.NEAR): Placed {
            if (p.by != null) return byHand(t, p, bed, near)
            val k = p.percent / 100.0
            val size = DoubleArray(3) { (t.high[it] - t.low[it]) * k }
            fun across(n: Int, d: Int) = n * size[d] + (n - 1) * GAP
            fun columns(n: Int) = (1..n).minBy { c -> maxOf(across(c, 0) / bed.wide, across((n + c - 1) / c, 1) / bed.deep) }
            fun fits(n: Int) = columns(n).let { c -> across(c, 0) <= bed.wide + 1e-6 && across((n + c - 1) / c, 1) <= bed.deep + 1e-6 }
            val c = columns(p.copies); val rows = (p.copies + c - 1) / c; val w = across(c, 0); val d = across(rows, 1)
            // Dragging stops at the edge of the bed.
            val spareX = ((bed.wide - w) / 2).coerceAtLeast(0.0); val spareY = ((bed.deep - d) / 2).coerceAtLeast(0.0)
            val x = p.x.coerceIn(-spareX, spareX); val y = p.y.coerceIn(-spareY, spareY)
            val left = (bed.left + bed.right - w) / 2 + x; val front = (bed.front + bed.back - d) / 2 + y
            val spots = List(p.copies) { i -> Spot(left + i % c * (size[0] + GAP), front + i / c * (size[1] + GAP)) }
            val trouble = when {
                size[2] > bed.height -> "It's %.0f mm tall, and this printer can do %.0f mm.".format(size[2], bed.height)
                !fits(1) -> "It's too big for this printer's bed, which is %.0f x %.0f mm.".format(bed.wide, bed.deep)
                !fits(p.copies) -> "Only ${(p.copies downTo 1).first(::fits)} of these fit on the bed."
                size.all { it < 2 } -> "It's only %.2f mm across. It may have been made in inches or metres. Try a larger size.".format(size.max())
                else -> null
            }
            return Placed(size, spots, x, y, trouble)
        }
        private fun byHand(t: Turned, p: Pose, bed: Bed, near: Double): Placed {
            val f = Foot.of("It", t, p.percent); val l = Layout.of(listOf(f), listOf(p.by), listOf(p.copies), bed, null, near); val s = l.spots[0]
            val plain = of(t, p.copy(copies = 1, by = null), bed).trouble
            return Placed(doubleArrayOf(f.wide, f.deep, f.tall), s, (s.minOf { it.x } + s.maxOf { it.x } + f.wide - bed.left - bed.right) / 2, (s.minOf { it.y } + s.maxOf { it.y } + f.deep - bed.front - bed.back) / 2, plain ?: l.trouble?.replace("Two copies of It", "Two copies")?.replace("for It.", "for all of them."), l.wrong.map { it.second }.toSet())
        }
    }
}

data class Bed(val left: Double, val front: Double, val right: Double, val back: Double, val height: Double) { val wide get() = right - left; val deep get() = back - front }

/** One copy as the finished G-code names it. [thing] is what the engine calls its object, where there are several. The outline is on the bed, in the printer's own millimetres. */
class Copy(val name: String, val outline: List<Pair<Double, Double>>, val thing: String? = null) {
    val left = outline.minOf { it.first }; val right = outline.maxOf { it.first }; val front = outline.minOf { it.second }; val back = outline.maxOf { it.second }
    fun toJson(): JSONObject = JSONObject().put("name", name).put("thing", thing).put("outline", JSONArray(outline.map { JSONArray(listOf(it.first, it.second)) }))
    companion object {
        fun from(o: JSONObject) = Copy(o.getString("name"), o.getJSONArray("outline").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.getDouble(0) to it.getDouble(1) } } }, o.str("thing").ifEmpty { null })
        fun all(file: String, t: Turned, p: Pose, at: Placed) = all(file, t, p.percent, at.spots, 0, null)
        /** [n] keeps the names of different models apart, as Klipper takes "Box" and "box" for the same. */
        fun all(file: String, t: Turned, percent: Double, spots: List<Spot>, n: Int, thing: String?): List<Copy> {
            val k = percent / 100.0; val name = file.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9-]+"), "_").trim('_').take(60).ifEmpty { "model" }
            val o = t.outline.map { (it.first - t.low[0]) * k to (it.second - t.low[1]) * k }
            return spots.mapIndexed { i, s -> Copy("$name.stl_id_${n}_copy_$i", o.map { it.first + s.x to it.second + s.y }, thing) }
        }
    }
}

/** Writes the model as the pose wants it, with its lower corner at zero. */
fun Mesh.write(to: File, t: Turned, percent: Double) {
    val k = percent / 100.0; val b = ByteBuffer.allocate(50 * 4096).order(ByteOrder.LITTLE_ENDIAN); val p = FloatArray(9); val over = t.turn.mirrored // or its outside would be its inside
    BufferedOutputStream(to.outputStream()).use { out ->
        out.write(ByteArray(80)); out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(triangles).array())
        for (i in 0 until triangles) {
            for (v in 0..2) {
                val o = 9 * i + 3 * if (over && v > 0) 3 - v else v; val x = xyz.get(o).toDouble(); val y = xyz.get(o + 1).toDouble(); val z = xyz.get(o + 2).toDouble()
                p[3 * v] = ((t.turn.x(x, y, z) - t.low[0]) * k).toFloat(); p[3 * v + 1] = ((t.turn.y(x, y, z) - t.low[1]) * k).toFloat(); p[3 * v + 2] = ((t.turn.z(x, y, z) - t.low[2]) * k).toFloat()
            }
            val n = facing(p); for (c in n) b.putFloat(c); for (c in p) b.putFloat(c); b.putShort(0)
            if (!b.hasRemaining()) { out.write(b.array()); b.clear() }
        }
        out.write(b.array(), 0, b.position())
    }
}

/** The model as it stands, as a model of its own. What is painted on its triangles still fits. */
fun Mesh.standing(t: Turned, percent: Double): Mesh {
    val k = percent / 100; val out = Mesh.room(triangles * 9)
    for (i in 0 until triangles * 3) { val x = xyz.get(3 * i).toDouble(); val y = xyz.get(3 * i + 1).toDouble(); val z = xyz.get(3 * i + 2).toDouble(); out.put(((t.turn.x(x, y, z) - t.low[0]) * k).toFloat()); out.put(((t.turn.y(x, y, z) - t.low[1]) * k).toFloat()); out.put(((t.turn.z(x, y, z) - t.low[2]) * k).toFloat()) }
    return Mesh(out.apply { rewind() })
}

/** Which way a triangle faces, or zeros for one without a surface. */
fun facing(p: FloatArray): FloatArray {
    val ax = p[3] - p[0]; val ay = p[4] - p[1]; val az = p[5] - p[2]; val bx = p[6] - p[0]; val by = p[7] - p[1]; val bz = p[8] - p[2]
    val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx; val l = sqrt(x * x + y * y + z * z)
    return if (l > 0) floatArrayOf(x / l, y / l, z / l) else FloatArray(3)
}

/** Where a line of sight first meets the model, as (triangle, distance), or null. Both are in the model file's own coordinates. */
fun Mesh.hit(o: DoubleArray, d: DoubleArray): Pair<Int, Double>? {
    var best = -1; var near = Double.MAX_VALUE
    for (i in 0 until triangles) { val t = hit(i, o, d); if (t < near) { near = t; best = i } }
    return if (best < 0) null else best to near
}
/** How far along the line of sight triangle [i] is, or endlessly far. */
fun Mesh.hit(i: Int, o: DoubleArray, d: DoubleArray): Double {
    val a = 9 * i; val miss = Double.MAX_VALUE
    val x = xyz.get(a).toDouble(); val y = xyz.get(a + 1).toDouble(); val z = xyz.get(a + 2).toDouble()
    val ux = xyz.get(a + 3) - x; val uy = xyz.get(a + 4) - y; val uz = xyz.get(a + 5) - z
    val vx = xyz.get(a + 6) - x; val vy = xyz.get(a + 7) - y; val vz = xyz.get(a + 8) - z
    val px = d[1] * vz - d[2] * vy; val py = d[2] * vx - d[0] * vz; val pz = d[0] * vy - d[1] * vx
    val det = ux * px + uy * py + uz * pz; if (abs(det) < 1e-14) return miss
    val sx = o[0] - x; val sy = o[1] - y; val sz = o[2] - z
    val u = (sx * px + sy * py + sz * pz) / det; if (u < 0 || u > 1) return miss
    val qx = sy * uz - sz * uy; val qy = sz * ux - sx * uz; val qz = sx * uy - sy * ux
    val v = (d[0] * qx + d[1] * qy + d[2] * qz) / det; if (v < 0 || u + v > 1) return miss
    val t = (vx * qx + vy * qy + vz * qz) / det
    return if (t > 0) t else miss
}

/**
 * Names each copy in the finished G-code, so one can be skipped and the printer can probe only where it prints.
 *
 * The engine only leaves "; printing object" comments, and calls every copy "copy 0". Which copy a stretch belongs to is told
 * from where it prints. The labels go where desktop Orca puts them: once the nozzle has let go of one copy, and just before it
 * travels to the next. Klipper drops the moves between a skipped copy's labels, so a label too early or late leaves stray moves.
 */
class Labels(private val copies: List<Copy>, private val out: (String) -> Unit) {
    private var held: ArrayList<String>? = null
    private var start: String? = null; private var end: String? = null; private var wiping = false

    fun line(l: String) {
        val h = held
        when {
            l.startsWith("; printing object ") -> { h?.forEach(::pass); held = arrayListOf(l) }
            h == null -> pass(l)
            l.startsWith("; stop printing object ") -> { h += l; held = null; start = owner(h); h.forEach(::pass); if (start != null) start = null else end = last }
            else -> h += l
        }
    }
    private var last = ""

    private fun pass(l: String) {
        when {
            l == "; EXECUTABLE_BLOCK_START" -> { out(l); copies.forEach { c -> out("EXCLUDE_OBJECT_DEFINE NAME=${c.name} CENTER=${num((c.left + c.right) / 2)},${num((c.front + c.back) / 2)} POLYGON=[${(c.outline + c.outline.first()).joinToString(",") { "[${num(it.first)},${num(it.second)}]" }}]") } }
            l == ";WIPE_START" -> { wiping = true; out(l) }
            l == ";WIPE_END" -> { wiping = false; out(l); finish() }
            l == ";AFTER_LAYER_CHANGE" && !wiping || l.startsWith("; filament end gcode") || l == "; EXECUTABLE_BLOCK_END" -> { finish(); out(l) }
            else -> { if (!wiping && (start != null || end != null) && MOVE.containsMatchIn(l)) { finish(); start?.let { out("EXCLUDE_OBJECT_START NAME=$it"); last = it; start = null } }; out(l) }
        }
    }
    fun finish() { end?.let { out("EXCLUDE_OBJECT_END NAME=$it"); end = null } }

    private fun owner(block: List<String>): String {
        val said = block[0].removePrefix("; printing object "); val copies = this.copies.filter { it.thing == null || said.startsWith("${it.thing} ") }.ifEmpty { this.copies }
        if (copies.size == 1) return copies[0].name
        // All the copies' brims are printed at the start of the first copy's stretch, as in desktop Orca, so they say nothing about whose it is.
        var x = 0.0; var y = 0.0; var sx = 0.0; var sy = 0.0; var n = 0; var brim = false
        for (l in block) {
            if (l.startsWith(";TYPE:")) brim = l == ";TYPE:Brim"
            if (!l.startsWith("G1 ") && !l.startsWith("G2 ") && !l.startsWith("G3 ")) continue
            X.find(l)?.let { x = it.groupValues[1].toDouble() }; val moved = Y.find(l)?.let { y = it.groupValues[1].toDouble() } != null
            if (moved && !brim && E.containsMatchIn(l)) { sx += x; sy += y; n++ }
        }
        if (n == 0) return copies[0].name
        // A stretch may be all at one end of a big object, and then nearer to the middle of a small one beside it.
        fun beside(v: Double, a: Double, b: Double) = maxOf(a - v, v - b, 0.0)
        return copies.minWith(compareBy({ (hypot(beside(sx / n, it.left, it.right), beside(sy / n, it.front, it.back)) * 10).toInt() }, { hypot((it.left + it.right) / 2 - sx / n, (it.front + it.back) / 2 - sy / n) })).name
    }

    companion object {
        private val MOVE = Regex("^G[0-3] [^;]*[XYZ]"); private val X = Regex(" X(-?[\\d.]+)"); private val Y = Regex(" Y(-?[\\d.]+)"); private val E = Regex(" E\\d*\\.?\\d")
        fun num(v: Double) = String.format(java.util.Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
    }
}
