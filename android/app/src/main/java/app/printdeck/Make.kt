package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.nio.FloatBuffer
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/** What a shape in a model is for, with the word Bambu Studio and Orca have for it. Only solid ones are printed: a zone gives what is inside it another color or other settings, and the last two keep supports away or have them put there. */
enum class Role(val word: String) { Solid("normal_part"), Cut("negative_part"), Zone("modifier_part"), Block("support_blocker"), Hold("support_enforcer") }

/** One shape as its file has it, placed by [at]: three rows of a turn, then the shift. [filament] counts from 1, as files do. [paint] is for each triangle, see [Paint].
 * With a [filament] of 0 it prints in whatever the model does there, or with nozzle [tool], from 0. [set] are settings of its own, in Orca's words. */
class Piece(val role: Role, val filament: Int, val xyz: FloatArray, val corners: IntArray, val paint: Array<String?>?, val at: DoubleArray, val set: Map<String, String> = emptyMap(), val tool: Int? = null) {
    val mirrored get() = at.let { m -> m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]) < 0 }
    companion object { /** As the file has it. */ val HERE = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0) }
}

/** What a model is made of, when that is more than one plain shape in one color. [named] holds the colors the file gives its filaments. */
class Make(val pieces: List<Piece>, private val named: List<Int?>, given: Drawn? = null) {
    val cuts = pieces.any { it.role == Role.Cut }
    /** The filaments the model uses, by their number in the file. */
    val filaments: List<Int> = if (given != null) (1..given.tone.max() + 1).toList() else pieces.filter { it.role == Role.Solid || it.role == Role.Zone && it.filament > 0 }.flatMap { p -> p.paint?.toSet()?.filterNotNull()?.flatMap(Paint::filaments)?.filter { it > 0 }.orEmpty() + p.filament }.distinct().sorted()
    /** The same colors for other shapes. */
    fun of(pieces: List<Piece>) = Make(pieces, named)
    /** Other shapes, and colors for filaments that had none. */
    fun of(pieces: List<Piece>, more: Map<Int, Int>) = Make(pieces, List(max(named.size, more.keys.maxOrNull() ?: 0)) { more[it + 1] ?: named.getOrNull(it) })
    fun colour(filament: Int) = named.getOrNull(filament - 1)
    /** The model to draw in its colors. */
    val drawn: Drawn by lazy { given ?: Drawn.of(this) }

    /** Writes the model as the pose wants it, with its lower corner at zero, and [nozzles] (from 0) in place of the file's filaments. Nothing else from the file goes along. */
    fun write(to: File, t: Turned, percent: Double, nozzles: Map<Int, Int>, marks: Marks? = null, more: List<Piece> = emptyList()) = write(to, listOf(Put("model", pieces + more, t, percent / 100, listOf(Spot(0.0, 0.0)), marks) { nozzles[it] ?: 0 }))

    /** One object in the engine's file: its pieces, turned and scaled, once at each of [spots]. [marks] are for the triangles of its solid pieces, one after another, and [set] are settings for all of it. */
    class Put(val name: String, val pieces: List<Piece>, val turned: Turned, val scale: Double, val spots: List<Spot>, val marks: Marks? = null, val set: Map<String, String> = emptyMap(), val tool: (Int) -> Int)

    companion object {
        fun write(to: File, puts: List<Put>) {
        val first = IntArray(puts.size); var n = 1; puts.forEachIndexed { i, p -> first[i] = n; n += p.pieces.size + 1 }
        fun whole(i: Int) = first[i] + puts[i].pieces.size
        ZipOutputStream(to.outputStream().buffered(1 shl 16)).use { z ->
            z.setLevel(Deflater.BEST_SPEED)
            fun file(name: String, f: BufferedWriter.() -> Unit) { z.putNextEntry(ZipEntry(name)); BufferedWriter(OutputStreamWriter(z, Charsets.UTF_8), 1 shl 16).apply { f(); flush() }; z.closeEntry() }
            file("[Content_Types].xml") { write("""<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/></Types>""") }
            file("_rels/.rels") { write("""<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Target="/3D/3dmodel.model" Id="rel-1" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/></Relationships>""") }
            file("3D/3dmodel.model") {
                // The engine only reads parts and paint from files that say they come from Bambu Studio.
                write("""<?xml version="1.0" encoding="UTF-8"?><model unit="millimeter" xml:lang="en-US" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:BambuStudio="http://schemas.bambulab.com/package/2021"><metadata name="Application">BambuStudio-01.10.00.00</metadata><metadata name="BambuStudio:3mfVersion">1</metadata><resources>""")
                puts.forEachIndexed { o, u -> val pieces = u.pieces; val whole = whole(o); var before = 0
                pieces.forEachIndexed { i, p -> shape(first[o] + i, p, u.turned, u.scale, u.marks.takeIf { p.role == Role.Solid }, before) { u.tool(it) + 1 }; if (p.role == Role.Solid) before += p.corners.size / 3 }
                write("<object id=\"$whole\" type=\"model\"><components>")
                pieces.forEachIndexed { i, p -> write("<component objectid=\"${first[o] + i}\" transform=\"${if (p.mirrored != u.turned.turn.mirrored) "-1" else "1"} 0 0 0 1 0 0 0 1 0 0 0\"/>") }
                write("</components></object>") }
                write("</resources><build>")
                puts.forEachIndexed { o, u -> u.spots.forEach { s -> write("<item objectid=\"${whole(o)}\" transform=\"1 0 0 0 1 0 0 0 1 ${Labels.num(s.x)} ${Labels.num(s.y)} 0\" printable=\"1\"/>") } }
                write("</build></model>")
            }
            file("Metadata/model_settings.config") {
                write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><config>"); puts.forEachIndexed { o, u -> val pieces = u.pieces; fun nozzle(f: Int) = u.tool(f) + 1
                fun said(m: Map<String, String>) = m.entries.joinToString("") { (k, v) -> "<metadata key=\"$k\" value=\"$v\"/>" }
                write("<object id=\"${whole(o)}\"><metadata key=\"name\" value=\"${u.name}\"/><metadata key=\"extruder\" value=\"${nozzle(pieces.first { it.role == Role.Solid }.filament)}\"/>${said(u.set)}")
                pieces.forEachIndexed { i, p -> write("<part id=\"${first[o] + i}\" subtype=\"${p.role.word}\"><metadata key=\"name\" value=\"part\"/><metadata key=\"matrix\" value=\"${if (p.mirrored != u.turned.turn.mirrored) "-1" else "1"} 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1\"/>${(p.tool?.plus(1) ?: if (p.filament > 0) nozzle(p.filament) else null)?.let { "<metadata key=\"extruder\" value=\"$it\"/>" }.orEmpty()}${said(p.set)}</part>") }
                write("</object>") }
                write("<plate><metadata key=\"plater_id\" value=\"1\"/>")
                puts.forEachIndexed { o, u -> u.spots.indices.forEach { write("<model_instance><metadata key=\"object_id\" value=\"${whole(o)}\"/><metadata key=\"instance_id\" value=\"$it\"/></model_instance>") } }
                write("</plate></config>")
            }
        }
    }

    /** Points in the same place become one: the engine follows a surface from triangle to triangle by the points they share. */
    private fun BufferedWriter.shape(id: Int, p: Piece, t: Turned, k: Double, marks: Marks?, before: Int, nozzle: (Int) -> Int) {
        val n = p.xyz.size / 3; val v = FloatArray(n * 3); val over = p.mirrored != t.turn.mirrored; val flip = if (over) -1f else 1f // turned back by the component, so that paint still fits its triangles
        for (i in 0 until n) {
            val (x, y, z) = p.point(i); val m = t.turn
            v[3 * i] = ((m.x(x, y, z) - t.low[0]) * k).toFloat() * flip + 0f; v[3 * i + 1] = ((m.y(x, y, z) - t.low[1]) * k).toFloat() + 0f; v[3 * i + 2] = ((m.z(x, y, z) - t.low[2]) * k).toFloat() + 0f
        }
        val size = Integer.highestOneBit(max(16, n * 2)) * 2; val table = IntArray(size) { -1 }; val same = IntArray(n); val number = IntArray(n); var kept = 0
        write("<object id=\"$id\" type=\"model\"><mesh><vertices>")
        for (i in 0 until n) {
            var h = v[3 * i].toRawBits() * 73856093 xor v[3 * i + 1].toRawBits() * 19349663 xor v[3 * i + 2].toRawBits() * 83492791; h = (h xor (h ushr 15)) and size - 1
            while (table[h].let { it >= 0 && (v[3 * it] != v[3 * i] || v[3 * it + 1] != v[3 * i + 1] || v[3 * it + 2] != v[3 * i + 2]) }) h = h + 1 and size - 1
            if (table[h] < 0) { table[h] = i; number[i] = kept++; write("<vertex x=\"${v[3 * i]}\" y=\"${v[3 * i + 1]}\" z=\"${v[3 * i + 2]}\"/>") }
            same[i] = number[table[h]]
        }
        write("</vertices><triangles>")
        val painted = HashMap<String, String>()
        for (f in 0 until p.corners.size / 3) {
            val a = same[p.corners[3 * f]]; val b = same[p.corners[3 * f + 1]]; val c = same[p.corners[3 * f + 2]]; if (a == b || b == c || a == c) continue
            write("<triangle v1=\"$a\" v2=\"$b\" v3=\"$c\"")
            p.paint?.get(f)?.let { s -> painted.getOrPut(s) { Paint.mapped(s) { if (it == 0) 0 else nozzle(it) } } }?.takeIf { it.isNotEmpty() }?.let { write(" paint_color=\"$it\"") }
            marks?.text(before + f, p.mirrored)?.let { write(" paint_supports=\"$it\"") }
            write("/>")
        }
        write("</triangles></mesh></object>")
    }
    }
}

fun Piece.point(i: Int): Triple<Double, Double, Double> {
    val x = xyz[3 * i]; val y = xyz[3 * i + 1]; val z = xyz[3 * i + 2]
    return Triple(x * at[0] + y * at[3] + z * at[6] + at[9], x * at[1] + y * at[4] + z * at[7] + at[10], x * at[2] + y * at[5] + z * at[8] + at[11])
}

/**
 * What was painted on one triangle, as Orca, Bambu Studio and PrusaSlicer write it: a tree in hexadecimal digits, read from the end. The low two bits of
 * a digit say how many sides are halved. With none, the high two bits are the filament, 0 for the part's own, and 3 means the next digit has it, less 3.
 * Otherwise they are the side to start from, and the smaller triangles follow, the last first. See TriangleSelector.cpp in OrcaSlicer.
 */
object Paint {
    private class Bad : Exception()
    private class Digits(val s: String) {
        var i = s.length; fun next() = if (i == 0) throw Bad() else Character.digit(s[--i], 16).also { if (it < 0) throw Bad() }
        fun leaf(code: Int) = if (code shr 2 < 3) code shr 2 else next().let { if (it == 15) next() + 18 else it + 3 }
    }
    /** Every filament in [s], with 0 for the part's own. Paint that can't be read counts as none. */
    fun filaments(s: String): Set<Int> = try { val d = Digits(s); val out = HashSet<Int>(); var left = 1; while (left > 0) { val c = d.next(); left--; if (c and 3 == 0) out += d.leaf(c) else left += (c and 3) + 1 }; out } catch (e: Bad) { emptySet() }

    /** The same paint with other filaments. */
    fun mapped(s: String, to: (Int) -> Int): String = try {
        val d = Digits(s); val out = StringBuilder(); var left = 1
        while (left > 0) { val c = d.next(); left--; if (c and 3 != 0) { left += (c and 3) + 1; out.append(DIGITS[c]) } else { val f = to(d.leaf(c)); if (f < 3) out.append(DIGITS[f shl 2]) else out.append('C').append(DIGITS[f - 3]) } }
        out.reverse().toString()
    } catch (e: Bad) { "" }
    private const val DIGITS = "0123456789ABCDEF"

    /** Calls [leaf] with each small triangle, nine numbers, and its filament. */
    fun split(s: String, triangle: DoubleArray, leaf: (DoubleArray, Int) -> Unit) {
        val d = Digits(s); var steps = 0
        fun go(t: DoubleArray) {
            val c = d.next(); val sides = c and 3; if (sides == 0) return leaf(t, d.leaf(c)); if (++steps > 100_000) throw Bad()
            val from = if (sides == 3) 0 else c shr 2; if (from > 2) throw Bad()
            fun corner(i: Int) = DoubleArray(3) { t[3 * ((from + i) % 3) + it] }
            fun half(p: DoubleArray, q: DoubleArray) = DoubleArray(3) { (p[it] + q[it]) / 2 }
            val a = corner(0); val b = corner(1); val e = corner(2)
            val parts = when (sides) {
                1 -> half(b, e).let { m -> listOf(a + b + m, m + e + a) }
                2 -> { val m = half(a, b); val n = half(e, a); listOf(a + m + n, m + b + n, b + e + n) }
                else -> { val m = half(a, b); val n = half(b, e); val o = half(e, a); listOf(a + m + o, m + b + n, n + e + o, m + n + o) }
            }
            for (i in parts.indices.reversed()) go(parts[i])
        }
        try { go(triangle) } catch (e: Bad) { }
    }
}

/** Triangles to draw, with the place in [Make.filaments] of each one's color. Painted ones are cut up as the paint is, so there can be more of them than in the model. */
class Drawn(val xyz: FloatBuffer, val tone: ByteArray) {
    companion object {
        private const val MOST = 1_500_000
        fun of(m: Make): Drawn {
            val place = m.filaments.withIndex().associate { (i, f) -> f to i.toByte() }; val solid = m.pieces.filter { it.role == Role.Solid }; val counts = HashMap<String, Int>()
            // Paint so fine that there would be too much to draw is shown by its triangle's first color.
            fun leaves(s: String) = counts.getOrPut(s) { var n = 0; Paint.split(s, DoubleArray(9)) { _, _ -> n++ }; n }
            var all = 0L; for (p in solid) for (f in 0 until p.corners.size / 3) all += p.paint?.get(f)?.let { max(1, leaves(it)) } ?: 1
            val plain = solid.sumOf { it.corners.size / 3 }; val fine = all <= max(MOST, plain); val n = if (fine) all.toInt() else plain
            val xyz = Mesh.room(n * 9); val tone = ByteArray(n); var at = 0; val t = DoubleArray(9)
            for (p in solid) for (f in 0 until p.corners.size / 3) {
                for (c in 0..2) p.point(p.corners[3 * f + c]).let { (x, y, z) -> t[3 * c] = x; t[3 * c + 1] = y; t[3 * c + 2] = z }
                fun put(q: DoubleArray, filament: Int) { for (v in q) xyz.put(v.toFloat()); tone[at++] = place[if (filament == 0) p.filament else filament] ?: 0 }
                val s = p.paint?.get(f)
                if (s == null || leaves(s) == 0) put(t, 0) else if (fine) Paint.split(s, t, ::put) else put(t, Paint.filaments(s).firstOrNull { it > 0 } ?: 0)
            }
            return Drawn(xyz.apply { rewind() }, tone)
        }
    }
}

/** What the owner wants for the tower with this model. Null means that the app or the process decides. [wall] is the nozzle, from 0, that prints its outside, and [x] and [y] are its middle on the bed. */
data class TowerWish(val on: Boolean = true, val kind: String? = null, val wall: Int? = null, val x: Double? = null, val y: Double? = null) {
    val moved get() = x != null && y != null
}

/**
 * The block printed beside a model in several colors, where each nozzle gets its filament flowing before it goes to the model. [x] and [y] are where the
 * engine puts it, in the printer's own millimetres, and [room] is what is kept free for it with its brim: from x, y, to x, y. [trouble] says why it can't stand there.
 */
class Tower(val x: Double, val y: Double, val room: DoubleArray, private val wish: TowerWish = TowerWish(), val trouble: String? = null) {
    /** Tells the engine about it. [at] is the same place in the engine's coordinates. */
    fun into(p: JSONObject, nozzles: Int, at: FloatArray): JSONObject = dressed(p, wish).put("enable_prime_tower", "1").put("wipe_tower_rotation_angle", "0").put("print_sequence", "by layer")
        .put("wipe_tower_filament", if (wish.wall != null && wish.wall < nozzles) "${wish.wall + 1}" else "0")
        .put("wipe_tower_x", JSONArray(List(nozzles) { "${at[0]}" })).put("wipe_tower_y", JSONArray(List(nozzles) { "${at[1]}" }))

    companion object {
        const val NO_ROOM = "There's no room beside the model for the tower that gets each nozzle flowing. Drag the tower to a free place, move the model towards a corner, make it smaller, print fewer copies, or print it in one color."
        const val CLOSE = "The tower is too close to the model. Drag it further away, or let the app place it."
        const val TOUCH = "The tower and the model, or something printed around it such as supports or a brim, would touch. Move the tower further away and slice again."
        /** Orca's own names. */
        val KINDS = listOf("rectangle" to "Rectangle", "cone" to "Cone", "rib" to "Ribbed")
        private const val APART = 8.0
        private fun JSONObject.first(k: String, other: Double) = (optJSONArray(k)?.optString(0) ?: optString(k)).trimEnd('%').toDoubleOrNull() ?: other
        private fun JSONObject.most(k: String, other: Double) = (optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } } ?: listOf(optString(k))).map { it.trimEnd('%').toDoubleOrNull() ?: other }.max()

        /** The kind that is printed. Newer presets ask for ribs. Those get a cone, which also keeps a tall tower steady, unless the owner chose ribs here. */
        fun kind(p: JSONObject, w: TowerWish) = w.kind ?: p.optString("wipe_tower_wall_type").let { if (it == "rib") "cone" else it.ifEmpty { "rectangle" } }
        private fun dressed(p: JSONObject, w: TowerWish): JSONObject {
            val k = kind(p, w); val said = p.optString("wipe_tower_wall_type"); if (w.kind == null && (k == said || said.isEmpty())) return p
            p.put("wipe_tower_wall_type", k)
            return if (k != "cone") p.put("wipe_tower_cone_angle", "0") else if (p.first("wipe_tower_cone_angle", 0.0) <= 0) p.put("wipe_tower_cone_angle", "15") else p
        }

        /** How wide and deep it gets, without its brim, and how far its cone or ribs reach over the left and front edge of the block that the engine puts in its place. */
        class Size(val wide: Double, val deep: Double, val left: Double, val front: Double)
        /** Worked out as the engine's WipeTower2.cpp does. */
        fun size(p: JSONObject, colours: Int, height: Double): Size {
            val wide = p.first("prime_tower_width", 60.0); val line = p.first("nozzle_diameter", 0.4) * 1.25; val layer = min(p.first("layer_height", 0.2), p.first("initial_layer_print_height", 0.2))
            val apart = p.first("wipe_tower_extra_spacing", 100.0) / 100; val flow = p.first("wipe_tower_extra_flow", 100.0) / 100
            /** The lines it takes to put down this much, in lines this thick. */
            fun lines(volume: Double, thick: Double, long: Double) = (volume / (layer * (thick - layer * (1 - Math.PI / 4))) / long).toInt() + 1
            // Some filaments are also pushed out quickly before their nozzle is put away, in lines twice as thick.
            val pushed = if ((p.optJSONArray("filament_multitool_ramming")?.let { a -> List(a.length()) { a.optString(it) } } ?: listOf(p.optString("filament_multitool_ramming"))).any { it == "1" }) p.most("filament_multitool_ramming_volume", 10.0) else 0.0
            fun deep(wide: Double, colours: Int): Double {
                val inner = wide - 3 * line; val each = (lines(p.first("prime_volume", 45.0) / flow, line, inner) + 1) * line * apart * flow + if (pushed > 0) lines(pushed, 2 * line, inner) * 2 * line * apart else 0.0
                return (colours - 1) * each + 2 * line
            }
            val deep = deep(wide, colours)
            if (p.optString("wipe_tower_wall_type") == "rib") {
                // As wide as it is deep, with ribs that stick out at its corners.
                val side = ceil(sqrt(deep * wide) / line - 1e-9) * line; val d = deep(side, colours); val across = hypot(side, d); val least = steady(height)
                val rib = max(across, max(across, if (d < least) least * sqrt(2.0) else 0.0) + p.first("wipe_tower_extra_rib_length", 0.0)); val thick = min(p.first("wipe_tower_rib_width", 8.0), min(side, d) / 2)
                val out = (rib - across + thick) / 2 / sqrt(2.0); return Size(max(side, d) + 2 * out, max(side, d) + 2 * out, out, out)
            }
            // It stands on a cone that is wider the taller it gets.
            val r = tan(Math.toRadians(p.first("wipe_tower_cone_angle", 0.0) / 2)) * height; val w = 0.66 * wide; val across = hypot(w / 2, deep / 2)
            val stretch = if (r > across) { val s = (r - across) * 0.5 * deep / across; (w / 2 + s * w / deep + s * deep / w) / (w / 2) } else 1.0
            // The cone is around the middle of the block, which is less deep when no layer has all the changes.
            val front = max(0.0, r + 2 - deep(wide, 2) / 2); return Size(max(wide, 2 * r * stretch), front + max(deep, deep / 2 + r), max(0.0, r * stretch - wide / 2), front)
        }
        /** How deep a tower with ribs has to reach for its height. */
        private fun steady(height: Double): Double {
            val t = listOf(5.0 to 5.0, 100.0 to 20.0, 250.0 to 40.0, 350.0 to 60.0); if (height <= t[0].first) return t[0].second
            for ((a, b) in t.zipWithNext()) if (height <= b.first) return a.second + (height - a.first) / (b.first - a.first) * (b.second - a.second)
            return t.last().second
        }

        /**
         * Where the owner wants it, or else the nearest free place to the model. Without a free place it stands in a corner and says so. Null when the bed is too small for it.
         * [copies] are the outlines of what is printed. Without them the whole group counts as one block.
         */
        fun of(p: JSONObject, at: Placed, bed: Bed, colours: Int, supports: Boolean, wish: TowerWish = TowerWish(), copies: List<Copy> = emptyList()): Tower? {
            val o = dressed(JSONObject(p.toString()), wish); val size = size(o, colours, at.size[2]); val brim = o.first("prime_tower_brim_width", 3.0).let { if (it < 0) 8.0 else it } + 1
            val rw = size.wide + 2 * brim; val rd = size.deep + 2 * brim; val more = (if (supports) 6 else 0) + if (o.optString("brim_type").let { it == "no_brim" || it.isEmpty() }) 0.0 else o.first("brim_width", 0.0)
            val x0 = at.spots.minOf { it.x }; val x1 = at.spots.maxOf { it.x } + at.size[0]; val y0 = at.spots.minOf { it.y }; val y1 = at.spots.maxOf { it.y } + at.size[1]; val side = APART + more
            // The start code cleans the nozzle along the front edge.
            val left = bed.left + 2; val right = bed.right - 2 - rw; val front = bed.front + 12; val back = bed.back - 2 - rd; if (right < left || back < front) return null
            fun tower(x: Double, y: Double, trouble: String?) = Tower(x + brim + size.left, y + brim + size.front, doubleArrayOf(x, y, x + rw, y + rd), wish, trouble)
            if (wish.moved) {
                val x = (wish.x!! - rw / 2).coerceIn(left, right); val y = (wish.y!! - rd / 2).coerceIn(front, back); val gap = 2 + more
                val outlines = copies.map { it.outline }.ifEmpty { listOf(listOf(x0 to y0, x1 to y0, x1 to y1, x0 to y1)) }
                return tower(x, y, CLOSE.takeIf { outlines.any { meets(it, x - gap, y - gap, x + rw + gap, y + rd + gap) } })
            }
            fun steps(a: Double, b: Double, also: List<Double>) = generateSequence(a) { it + 5 }.takeWhile { it < b }.toList() + b + also.filter { it in a..b }
            val spot = steps(left, right, listOf(x0 - side - rw, x1 + side)).flatMap { x -> steps(front, back, listOf(y0 - side - rd, y1 + side)).map { y -> x to y } }
                .filter { (x, y) -> x + rw <= x0 - side + 1e-6 || x >= x1 + side - 1e-6 || y + rd <= y0 - side + 1e-6 || y >= y1 + side - 1e-6 }
                .minByOrNull { (x, y) -> hypot(x + rw / 2 - (x0 + x1) / 2, y + rd / 2 - (y0 + y1) / 2) } ?: return tower(right, back, NO_ROOM)
            return tower(spot.first, spot.second, null)
        }
        /** Whether this outline, which has no hollows, reaches into the rectangle: there is no line between the two. */
        private fun meets(o: List<Pair<Double, Double>>, x0: Double, y0: Double, x1: Double, y1: Double): Boolean {
            val r = listOf(x0 to y0, x1 to y0, x1 to y1, x0 to y1)
            fun between(a: Double, b: Double): Boolean { val p = o.map { it.first * a + it.second * b }; val q = r.map { it.first * a + it.second * b }; return p.max() <= q.min() || q.max() <= p.min() }
            return !between(1.0, 0.0) && !between(0.0, 1.0) && o.indices.none { i -> val a = o[i]; val b = o[(i + 1) % o.size]; (a != b) && between(b.second - a.second, a.first - b.first) }
        }
    }
}
