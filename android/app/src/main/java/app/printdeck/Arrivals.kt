package app.printdeck

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.IOException
import app.printdeck.PresetBundle.Companion.readNBytesUpTo
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

/** One model that a file offers. [note] says what is lost by printing it from here. */
class Offer(val name: String, val about: String, val note: String? = null, val read: () -> Mesh)

/** A file Nozzlewise can't use. The message is for the owner. */
class NoModel(message: String) : Exception(message)

/** Works out which models are in a file that arrived: an STL, a 3MF, or a ZIP with some of those. Goes by what is in it, as names are often wrong. */
object Arrivals {
    private const val MOST_MODELS = 200
    const val MOST_BYTES = 600_000_000L

    /** [room] is an empty folder for what comes out of a ZIP. */
    fun look(f: File, name: String, room: File): List<Offer> {
        val head = f.inputStream().use { s -> ByteArray(4).let { b -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
        if (head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) return try { packed(f, name, room) } catch (e: ZipException) { throw NoModel("This file is damaged, or only part of it arrived. Try downloading it again.") }
        val whole = ByteArray(1024).let { b -> f.inputStream().use { s -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
        if (Stl.looksRight(whole, f.length())) return listOf(Offer(name, "") { Mesh.read(f) ?: throw NoModel("This STL file is damaged.") })
        throw NoModel(refuse(name, String(whole, Charsets.ISO_8859_1)))
    }

    private fun refuse(name: String, start: String) = when {
        start.trimStart().startsWith("<") && "html" in start.take(600).lowercase() -> "The site sent a web page instead of a model. You may need to sign in there first."
        start.startsWith("ISO-10303") || name.endsWith(".step", true) || name.endsWith(".stp", true) -> "This is a STEP file. Nozzlewise opens STL and 3MF. See if the site offers one of those too."
        name.endsWith(".obj", true) -> "This is an OBJ file. Nozzlewise opens STL and 3MF. See if the site offers one of those too."
        name.endsWith(".gcode", true) || start.startsWith("; HEADER") -> "This file is already sliced, for whatever printer its maker had. Look for the STL or 3MF instead."
        start.startsWith("Rar!") || start.startsWith("7z") -> "Nozzlewise can't unpack this kind of archive. Unpack it on a computer, then open the STL or 3MF."
        else -> "This isn't an STL or 3MF file, or it's damaged."
    }

    private fun packed(f: File, name: String, room: File): List<Offer> = ZipFile(f).use { z ->
        val all = z.entries().asSequence().filter { !it.isDirectory }.toList()
        if (all.any { it.name.endsWith(".model", true) }) return@use ThreeMf.read(z, name).offers()
        val found = all.filter { e -> (e.name.endsWith(".stl", true) || e.name.endsWith(".3mf", true)) && !e.name.startsWith("__MACOSX") && !e.name.substringAfterLast('/').startsWith("._") }
        if (found.isEmpty()) throw NoModel(if (all.any { it.name.endsWith(".gcode", true) }) refuse("x.gcode", "") else "There's no STL or 3MF in this ZIP.")
        // Unpacked now, as the ZIP itself may be gone by the time one is chosen. The names inside are never used as paths.
        var left = MOST_BYTES
        found.take(MOST_MODELS).flatMapIndexed { i, e ->
            val to = File(room, "$i"); left -= z.getInputStream(e).use { copy(it, to, left) }
            val own = e.name.replace('\\', '/').substringAfterLast('/')
            if (own.endsWith(".3mf", true)) try { ZipFile(to).use { ThreeMf.read(it, own).offers() }.let { o -> if (o.size == 1) o else o.map { Offer(it.name, "$own. ${it.about}", it.note, it.read) } } } catch (e: ZipException) { emptyList() } catch (e: NoModel) { emptyList() }
            else listOf(Offer(own, size(to.length())) { Mesh.read(to) ?: throw NoModel("$own is damaged.") })
        }.ifEmpty { throw NoModel("The models in this ZIP are damaged.") }
    }

    fun size(b: Long) = if (b < 1_000_000) "${(b + 999) / 1000} KB" else "%.1f MB".format(b / 1e6)

    /** Copies at most [most] bytes and says how many it was. */
    fun copy(from: InputStream, to: File, most: Long, each: (Long) -> Unit = {}): Long {
        var n = 0L; val b = ByteArray(65536)
        to.outputStream().use { o -> while (true) { val r = from.read(b); if (r < 0) break; n += r; if (n > most) throw NoModel("This file is too big for Nozzlewise."); o.write(b, 0, r); each(n) } }
        return n
    }
}

/**
 * The shapes in a 3MF file, and nothing else. Most come from Bambu Studio and are set up for a printer the owner doesn't have, with that
 * printer's settings, speeds and start code; none of it is read, so every model is sliced with the owner's own presets.
 */
class ThreeMf private constructor(private val title: String, private val main: String, private val shapes: Map<String, Map<Int, Shape>>, private val build: List<Item>, private val settings: Settings) {
    private class Part(val path: String?, val id: Int, val at: DoubleArray)
    private class Shape(val name: String) { var xyz = FloatArray(0); var corners = IntArray(0); val parts = ArrayList<Part>(); var paint: Array<String?>? = null; var supports: Array<Twig?>? = null }
    private class Item(val id: Int, val path: String?, val at: DoubleArray, val printed: Boolean)
    private class Plate(var name: String = "", val models: ArrayList<Pair<Int, Int>> = ArrayList())
    private class Settings { val names = HashMap<Int, String>(); val kinds = HashMap<Pair<Int, Int>, String>(); val plates = ArrayList<Plate>()
        /** The filament each model is set to, and each of its parts that has its own, by model and part. */
        val filament = HashMap<Int, Int>(); val own = HashMap<Pair<Int, Int>, Int>()
        /** What is said about a part that changes what is inside it. */
        val said = HashMap<Pair<Int, Int>, HashMap<String, String>>()
        /** The colors of the filaments, and for each plate whether its maker set a color change or a pause at some height. */
        var colours: List<Int?> = emptyList(); val changes = HashSet<Int>(); val pauses = HashSet<Int>() }

    private fun shape(path: String?, id: Int) = shapes[path ?: main]?.get(id)
    private fun name(i: Item) = settings.names[i.id]?.ifBlank { null } ?: shape(i.path, i.id)?.name?.ifBlank { null } ?: title

    /** Every plate, and where a plate holds several models, each of those too: one alone may fit a bed that the plate doesn't. */
    fun offers(): List<Offer> {
        val base = title.substringBeforeLast('.'); val there = build.filter { it.printed }
        val nth = HashMap<Int, Int>(); val numbered = build.map { (it.id to (nth.merge(it.id, 1, Int::plus)!! - 1)) to it }
        val plates = settings.plates.map { p -> p to p.models.mapNotNull { m -> numbered.find { it.first == m }?.second?.takeIf { it.printed } } }.filter { it.second.isNotEmpty() }.ifEmpty { listOf(Plate() to there) }
        fun stops(i: Int) = listOfNotNull("changes color".takeIf { i + 1 in settings.changes }, "pauses".takeIf { i + 1 in settings.pauses }).joinToString(" and ").ifEmpty { null }
        val out = ArrayList<Offer>()
        plates.forEachIndexed { i, (p, items) ->
            val label = p.name.ifBlank { if (plates.size > 1) "Plate ${i + 1}" else "" }
            val whole = if (plates.size == 1 && items.size == 1) base else listOf(base, label).filter { it.isNotEmpty() }.joinToString(", ")
            offer(whole, if (items.size == 1) name(items[0]) else "All ${items.size} models${if (plates.size > 1) " of ${label}" else ""}, as laid out in the file", items, stops(i))?.let { out += it }
        }
        if (plates.any { it.second.size > 1 }) there.distinctBy { it.path to it.id }.forEach { i ->
            val n = there.count { it.id == i.id && it.path == i.path }; offer(name(i), if (n > 1) "One of $n" else "On its own", listOf(i), (plates.indexOfFirst { i in it.second }).let(::stops))?.let { out += it }
        }
        if (out.isEmpty()) throw NoModel("There's nothing to print in this 3MF file.")
        return out.take(300)
    }

    private fun offer(name: String, about: String, items: List<Item>, stops: String?): Offer? {
        var n = 0L; for (i in items) walk(i) { s, _, kind, _, _ -> if (kind == NORMAL) n += s.corners.size / 3 }
        if (n == 0L) return null
        return Offer(name, about, stops?.let { "Its maker made it so that the print $it at a certain height. Nozzlewise leaves that out." }) { mesh(items, n) }
    }

    private fun mesh(items: List<Item>, n: Long): Mesh {
        if (n > Mesh.MOST) throw Mesh.TooDetailed()
        val out = Mesh.room(n.toInt() * 9); val pieces = ArrayList<Piece>(); val cuts = ArrayList<Pair<Item, DoubleArray>>(); val solids = ArrayList<Pair<Item, DoubleArray>>(); val said = ArrayList<Twig?>(); var some = false
        val mods = ArrayList<Mod>(); var nth = 0
        for (i in items) walk(i) { s, m, kind, filament, part ->
            val role = Role.entries.find { it.word == kind } ?: return@walk; val set = settings.said[i.id to part].orEmpty()
            // Shapes that only change settings or supports can be changed in the app, like those put there by hand.
            if (role == Role.Block || role == Role.Hold || role == Role.Zone && (filament == null || filament == (settings.filament[i.id] ?: 1))) { nth++; if (mods.size < Mod.MOST) Mod.of(role, s.xyz, s.corners, m, set, nth)?.takeIf { !it.idle }?.let { mods += it }; return@walk }
            val p = Piece(role, filament ?: settings.filament[i.id] ?: 1, s.xyz, s.corners, s.paint.takeIf { role == Role.Solid }, m, if (role == Role.Zone) Extra.of(set).settings(org.json.JSONObject()) else emptyMap()); pieces += p
            if (items.size > 1 && role != Role.Zone) (if (role == Role.Cut) cuts else solids) += i to box(p)
            if (role != Role.Solid) return@walk
            val flipped = p.mirrored; if (s.supports != null) some = true
            if (some) { while (said.size < out.position() / 9) said += null; s.supports?.forEach { said += if (flipped) it?.turnedOver() else it } }
            for (t in 0 until s.corners.size / 3) for (k in 0..2) p.point(s.corners[3 * t + if (flipped && k > 0) 3 - k else k]).let { (x, y, z) -> out.put(x.toFloat()); out.put(y.toFloat()); out.put(z.toFloat()) }
        }
        // For the engine the models of a plate are one, so a shape that cuts would cut its neighbours as well.
        if (cuts.any { (i, c) -> solids.any { (j, s) -> i !== j && (0..2).all { c[it] < s[3 + it] && s[it] < c[3 + it] } } }) throw NoModel("A shape that cuts a hole in one of these models also reaches into another. Open the models one at a time.")
        val make = Make(pieces, settings.colours).takeIf { it.cuts || it.filaments.size > 1 }
        if (some) while (said.size < n) said += null
        return Mesh(out.apply { rewind() }, make, if (some) Marks.of(said) else null, mods).checked() ?: throw NoModel("This 3MF file is damaged.")
    }
    private fun box(p: Piece): DoubleArray {
        val b = DoubleArray(6) { if (it < 3) Double.MAX_VALUE else -Double.MAX_VALUE }
        for (i in 0 until p.xyz.size / 3) p.point(i).toList().forEachIndexed { a, v -> if (v < b[a]) b[a] = v; if (v > b[3 + a]) b[3 + a] = v }
        return b
    }

    /** Visits the shapes an item is made of, each with its place, what it's for, its filament if it has one of its own, and which part it is or belongs to. */
    private fun walk(i: Item, visit: (Shape, DoubleArray, String, Int?, Int) -> Unit) {
        var steps = 0
        fun go(path: String?, id: Int, at: DoubleArray, kind: String, filament: Int?, depth: Int, top: Int) {
            val s = shape(path, id) ?: return
            if (depth > 16 || steps++ > 20_000) throw NoModel("This 3MF file is put together in a way Nozzlewise can't follow.")
            if (s.corners.isNotEmpty()) visit(s, at, kind, filament, top)
            for (p in s.parts) { val part = i.id to p.id; go(p.path ?: path, p.id, then(p.at, at), settings.kinds[part]?.takeIf { depth == 0 } ?: kind, settings.own[part]?.takeIf { depth == 0 } ?: filament, depth + 1, if (depth == 0) p.id else top) }
        }
        go(i.path, i.id, i.at, settings.kinds[i.id to i.id] ?: NORMAL, settings.own[i.id to i.id], 0, i.id)
    }

    companion object {
        private const val NORMAL = "normal_part"
        private const val PLAIN = "http://schemas.microsoft.com/3dmanufacturing/core/2015/02"
        private val SAME = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)
        private val UNITS = mapOf("micron" to 0.001, "millimeter" to 1.0, "centimeter" to 10.0, "inch" to 25.4, "foot" to 304.8, "meter" to 1000.0)

        /** The place [a], then [b]. Twelve numbers: three rows of a turn, then the shift. */
        private fun then(a: DoubleArray, b: DoubleArray) = DoubleArray(12) { i -> val r = i / 3; val c = i % 3; (0..2).sumOf { a[r * 3 + it] * b[it * 3 + c] } + if (r == 3) b[9 + c] else 0.0 }
        private fun place(s: String?): DoubleArray {
            val n = s?.trim()?.split(Regex("\\s+"))?.map { it.toDoubleOrNull() ?: Double.NaN } ?: return SAME
            if (n.size != 12 || n.any { !it.isFinite() }) throw NoModel("This 3MF file is damaged."); return n.toDoubleArray()
        }

        fun read(z: ZipFile, name: String): ThreeMf {
            val files = z.entries().asSequence().filter { !it.isDirectory }.associateBy { "/" + it.name.replace('\\', '/').trimStart('/') }
            var main: String? = null
            files["/_rels/.rels"]?.let { e -> parse(z.getInputStream(e)) { _, tag, a -> if (tag == "Relationship" && a.getValue("Type").orEmpty().endsWith("/3dmodel")) main = "/" + a.getValue("Target").orEmpty().trimStart('/') } }
            val first = main?.takeIf { it in files } ?: files.keys.find { it.equals("/3D/3dmodel.model", true) } ?: files.keys.filter { it.endsWith(".model", true) }.minByOrNull { it.length } ?: throw NoModel("There's no model in this 3MF file.")
            val shapes = HashMap<String, Map<Int, Shape>>(); val build = ArrayList<Item>(); var room = 12_000_000L // points and triangles, so a file that unpacks without end stops here
            val todo = ArrayDeque(listOf(first))
            while (todo.isNotEmpty()) {
                val path = todo.removeFirst(); if (path in shapes) continue
                val r = Reader(room); parse(z.getInputStream(files[path] ?: continue), r); room = r.room
                shapes[path] = r.shapes; if (path == first) build += r.build
                r.shapes.values.forEach { s -> s.parts.forEach { p -> p.path?.let(todo::add) } }; if (path == first) r.build.forEach { i -> i.path?.let(todo::add) }
            }
            val settings = Settings(); files["/Metadata/model_settings.config"]?.let { e -> runCatching { parse(z.getInputStream(e), SettingsReader(settings)) }.onFailure { if (it is OutOfMemoryError) throw it } }
            // Of all the settings in here, only the colors are for Nozzlewise.
            files["/Metadata/project_settings.config"]?.let { e -> runCatching { settings.colours = org.json.JSONObject(z.getInputStream(e).use { String(it.readNBytesUpTo(8 shl 20)) }).optJSONArray("filament_colour").strings().map { Tint.parse(it.trim().trimStart('#').take(6)) } }.onFailure { if (it is OutOfMemoryError) throw it } }
            files["/Metadata/custom_gcode_per_layer.xml"]?.let { e -> runCatching { var plate = 1; parse(z.getInputStream(e)) { _, tag, a -> if (tag == "plate_info") plate = a.getValue("id")?.toIntOrNull() ?: plate; if (tag == "layer") when (a.getValue("type")) { "0", "2" -> settings.changes += plate; "1" -> settings.pauses += plate } } } }
            return ThreeMf(name, first, shapes, build, settings)
        }

        private fun parse(s: InputStream, start: (String, String, Attributes) -> Unit) = parse(s, object : DefaultHandler() { override fun startElement(u: String, l: String, q: String, a: Attributes) = start(u, l.ifEmpty { q }, a) })
        private fun parse(s: InputStream, h: DefaultHandler) = try {
            s.use { SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().xmlReader.run { contentHandler = h; errorHandler = h; setEntityResolver { _, _ -> throw NoOutside() }; parse(InputSource(it)) } }
        } catch (e: NoOutside) { throw NoModel("This 3MF file is damaged.") } catch (e: SAXException) { (e.exception as? NoModel)?.let { throw it }; throw NoModel("This 3MF file is damaged.") }
        /** A file may not pull in others from outside itself. */
        private class NoOutside : IOException()

        private class Reader(var room: Long) : DefaultHandler() {
            val shapes = HashMap<Int, Shape>(); val build = ArrayList<Item>()
            private var now: Shape? = null; private var paint: Array<String?>? = null; private var supports: Array<Twig?>? = null; private var v = FloatArray(0); private var nv = 0; private var c = IntArray(0); private var nc = 0; private var unit = 1.0
            /** The same few patterns come back all the time. */
            private val words = HashMap<String, String>(); private val twigs = HashMap<String, Twig?>()
            private fun Attributes.said(bambu: String, prusa: String) = (0 until length).find { val n = getLocalName(it).ifEmpty { getQName(it) }; n == bambu || n.endsWith(prusa) }?.let(::getValue)?.trim()?.ifEmpty { null }
            private fun bad(): Nothing = throw SAXException(NoModel("This 3MF file is damaged."))
            private fun Attributes.int(n: String) = getValue(n)?.trim()?.toIntOrNull() ?: bad()
            private fun Attributes.float(n: String) = getValue(n)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() } ?: bad()
            private fun Attributes.path() = (0 until length).find { getLocalName(it) == "path" && getURI(it) != "" }?.let { "/" + getValue(it).trimStart('/') }
            private fun Attributes.place() = try { ThreeMf.place(getValue("transform")) } catch (e: NoModel) { throw SAXException(e) }

            override fun startElement(uri: String, tag: String, q: String, a: Attributes) {
                when (tag) {
                    "vertex" -> { if (nv + 3 > v.size) v = v.copyOf(maxOf(3072, v.size * 2)); v[nv++] = a.float("x"); v[nv++] = a.float("y"); v[nv++] = a.float("z"); if (--room < 0) throw SAXException(NoModel("This model is too detailed for a phone. Try a simpler version of it.")) }
                    "triangle" -> {
                        if (uri != PLAIN && uri != "") return
                        if (nc + 3 > c.size) c = c.copyOf(maxOf(3072, c.size * 2)); c[nc++] = a.int("v1"); c[nc++] = a.int("v2"); c[nc++] = a.int("v3")
                        if (--room < 0 || nc > Mesh.MOST * 3) throw SAXException(NoModel("This model is too detailed for a phone. Try a simpler version of it."))
                        val s = a.said("paint_color", "mmu_segmentation")
                        a.said("paint_supports", "custom_supports")?.let { t -> twigs.getOrPut(t) { Twig.of(t)?.takeIf { it !== Twig.leaf(0) } } }?.let { t -> val f = nc / 3 - 1; val p = supports; supports = (if (p == null) arrayOfNulls(c.size / 3) else if (p.size <= f) p.copyOf(c.size / 3) else p).also { it[f] = t } }
                        if (s != null) { val f = nc / 3 - 1; val p = paint; paint = (if (p == null) arrayOfNulls(c.size / 3) else if (p.size <= f) p.copyOf(c.size / 3) else p).also { it[f] = words.getOrPut(s) { s } } }
                    }
                    "model" -> unit = UNITS[a.getValue("unit") ?: "millimeter"] ?: 1.0
                    "object" -> { now = Shape(a.getValue("name").orEmpty()).also { shapes[a.int("id")] = it }; nv = 0; nc = 0; paint = null; supports = null }
                    "component" -> now?.parts?.add(Part(a.path(), a.int("objectid"), a.place()))
                    "item" -> build += Item(a.int("objectid"), a.path(), a.place(), a.getValue("printable") != "0") // the plates count those that aren't printed too
                }
            }
            override fun endElement(uri: String, tag: String, q: String) {
                if (tag == "object") { now?.let { s -> s.xyz = v.copyOf(nv); s.corners = c.copyOf(nc); s.paint = paint?.copyOf(nc / 3); s.supports = supports?.copyOf(nc / 3); if (s.corners.any { it < 0 || it >= nv / 3 }) bad() }; now = null; nv = 0; nc = 0; paint = null; supports = null }
                if (tag == "model" && unit != 1.0) {
                    fun DoubleArray.scaled() { for (i in 9..11) this[i] *= unit }
                    shapes.values.forEach { s -> for (i in s.xyz.indices) s.xyz[i] = (s.xyz[i] * unit).toFloat(); s.parts.forEach { if (it.at !== SAME) it.at.scaled() } }; build.forEach { if (it.at !== SAME) it.at.scaled() }
                }
            }
        }

        /** Bambu Studio's and Orca's own list of names, plates, and parts that aren't printed as they are. */
        private class SettingsReader(private val to: Settings) : DefaultHandler() {
            private var model = -1; private var part = -1; private var plate: Plate? = null; private var inModel = false; private var id = -1; private var nth = 0
            override fun startElement(uri: String, l: String, q: String, a: Attributes) {
                when (l.ifEmpty { q }) {
                    "object" -> { model = a.getValue("id")?.toIntOrNull() ?: -1; part = -1 }
                    "part" -> { part = a.getValue("id")?.toIntOrNull() ?: -1; to.kinds[model to part] = a.getValue("subtype") ?: NORMAL }
                    "plate" -> plate = Plate().also { to.plates += it }
                    "model_instance" -> { inModel = true; id = -1; nth = 0 }
                    "metadata" -> { val v = a.getValue("value").orEmpty(); when (a.getValue("key")) {
                        "name" -> if (plate == null && part < 0) to.names[model] = v
                        "extruder" -> v.toIntOrNull()?.takeIf { plate == null && it in 1..32 }?.let { if (part < 0) to.filament[model] = it else to.own[model to part] = it }
                        "plater_name" -> plate?.name = v
                        "object_id" -> if (inModel) id = v.toIntOrNull() ?: -1
                        "instance_id" -> if (inModel) nth = v.toIntOrNull() ?: 0
                        else -> if (plate == null && part >= 0 && to.kinds[model to part] == Role.Zone.word) to.said.getOrPut(model to part) { HashMap() }[a.getValue("key").orEmpty()] = v
                    } }
                }
            }
            override fun endElement(uri: String, l: String, q: String) { when (l.ifEmpty { q }) { "model_instance" -> { inModel = false; plate?.models?.add(id to nth) }; "plate" -> plate = null; "part" -> part = -1; "object" -> model = -1 } }
        }
    }
}
