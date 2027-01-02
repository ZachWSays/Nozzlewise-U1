package app.printdeck

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Something in an export the owner can act on. */
class PresetTrouble(message: String) : Exception(message)

/** One printer with its processes and filaments, as Orca's "Export preset bundle" writes them: only what differs from a built-in preset. */
/**
 * [more] are filaments to offer besides those in the export. They are never saved with it. [size] is that of the nozzles these were made over for by
 * [PresetResolver.resize], or null as they came, and [start] the process to begin with there. [mine] are the copies that calibration prints made ([Findings]).
 */
class PresetBundle(private val all: JSONObject, more: List<JSONObject> = emptyList(), val size: Double? = null, val start: String? = null, private val mine: List<JSONObject> = emptyList()) {
    val printer: JSONObject = all.getJSONObject("machine")
    val name: String = printer.getString("name")
    private val processes = all.getJSONArray("process").objects()
    private val filaments = all.getJSONArray("filament").objects().let { l -> mine + l.filter { f -> mine.none { it.getString("name") == f.getString("name") } } }
    private val more = filaments.map { it.getString("name") }.toSet().let { mine -> more.filter { it.getString("name") !in mine } }
    /** What to start with, in the printers that come with the app. */
    val first: JSONObject? = all.optJSONObject("first")
    val processNames get() = processes.map { it.getString("name") }.sorted()
    /** The person's own filaments first. */
    val filamentNames get() = filaments.map { it.getString("name") }.sorted() + more.map { it.getString("name") }.sorted()
    /** Filaments out of the person's own export. A printer that came with the app has none. */
    val custom: Set<String> get() = (if (first != null) mine else filaments).map { it.getString("name") }.toSet()
    fun with(mine: List<JSONObject>) = PresetBundle(all, more, size, start, mine)
    fun find(kind: String, name: String) = exported(kind, name) ?: more.takeIf { kind == "filament" }?.find { it.getString("name") == name }
    fun exported(kind: String, name: String) = when (kind) { "machine" -> listOf(printer); "process" -> processes; else -> filaments }.find { it.getString("name") == name }
    override fun toString() = all.toString()
    /** These with another printer preset and other processes. The person's own filaments stay. */
    fun over(machine: JSONObject, process: List<JSONObject>, more: List<JSONObject>, size: Double, start: String?) =
        PresetBundle(JSONObject().put("machine", machine).put("process", JSONArray(process)).put("filament", all.getJSONArray("filament")), more, size, start, mine)

    companion object {
        private const val MOST = 4 shl 20 // a preset is a few KB
        /** Reads an .orca_printer file, which is a zip of presets. */
        fun read(from: InputStream): PresetBundle {
            val found = mapOf("machine" to JSONArray(), "process" to JSONArray(), "filament" to JSONArray())
            var left = MOST
            ZipInputStream(from).use { zip ->
                generateSequence { zip.nextEntry }.filter { !it.isDirectory && it.name.endsWith(".json") }.forEach { _ ->
                    val bytes = zip.readNBytesUpTo(left + 1); left -= bytes.size
                    if (left < 0) throw PresetTrouble("This file is far too big to be an Orca export.")
                    val o = runCatching { JSONObject(String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")) }.getOrNull() ?: return@forEach
                    if (!o.has("name")) return@forEach
                    val kind = when { o.has("printer_settings_id") -> "machine"; o.has("print_settings_id") -> "process"; o.has("filament_settings_id") -> "filament"; else -> return@forEach }
                    found.getValue(kind).put(o)
                }
            }
            val machines = found.getValue("machine")
            if (machines.length() == 0) throw PresetTrouble("There's no printer in this file. In Orca, export a \"Printer config bundle\" and choose the .orca_printer file it makes.")
            if (found.getValue("process").length() == 0 || found.getValue("filament").length() == 0) throw PresetTrouble("This file has a printer but no process or no filament presets. Export the printer again as a \"Printer config bundle\".")
            return PresetBundle(JSONObject().put("machine", machines.getJSONObject(0)).put("process", found["process"]).put("filament", found["filament"]))
        }
        fun InputStream.readNBytesUpTo(n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192)
            while (out.size() < n) { val r = read(b, 0, minOf(b.size, n - out.size())); if (r < 0) break; out.write(b, 0, r) }
            return out.toByteArray()
        }
    }
}

/** The settings the engine knows. It is older than the desktop slicers, and refuses a whole profile over one choice it doesn't know. */
class EngineSettings(text: String) {
    class Setting(val list: Boolean, val choices: Set<String>)
    private val all = text.lineSequence().filter { it.isNotBlank() }.associate { l ->
        val (left, choices) = l.split(" = ", limit = 2).let { it[0] to it.getOrNull(1) }
        left.removeSuffix(" list") to Setting(left.endsWith(" list"), choices?.split('|')?.toSet().orEmpty())
    }
    operator fun get(key: String) = all[key]
}

/** What a calibration print found for a filament. */
object Findings {
    /** In a filament preset: settings that only count for one size of nozzle, by that size. */
    const val SIZES = "nozzlewise_sizes"
    /** The calibrations that were saved into it, by [Trial]'s own names, with the size of the nozzle where it counts. */
    const val DONE = "nozzlewise_done"
    private val LEFT = mapOf("filament_flow_ratio" to Trial.Flow, "pressure_advance" to Trial.Advance, "filament_retraction_length" to Trial.Retract, "filament_max_volumetric_speed" to Trial.Fastest)
    private fun word(t: Trial, size: String) = if (t == Trial.Heat) t.name else "${t.name} $size"
    fun add(o: JSONObject, t: Trial, size: String) { val l = o.optJSONArray(DONE)?.strings().orEmpty(); o.put(DONE, JSONArray((l + word(t, size)).distinct())) }
    /** What has been calibrated in the filament preset [o] for nozzles of this [size]. What was saved before this was kept shows in what it left. */
    fun done(o: JSONObject, size: String): Set<Trial> { val l = o.optJSONArray(DONE)?.strings().orEmpty(); val at = o.optJSONObject(SIZES)?.optJSONObject(size)
        return Trial.entries.filter { it.filament && word(it, size) in l }.toSet() + LEFT.filterKeys { at?.has(it) == true }.values }
}

/** The nozzles that are really fitted, in order: which are high flow, and which of them this print uses. */
data class Heads(val high: List<Boolean>, val used: Set<Int> = setOf(0))

/** A complete profile, and what had to be left out of it. */
class Flat(val json: JSONObject, val left: List<String>)

/** Turns a bundle's printer, process and filament into the one complete profile the engine wants. [builtIn] reads "orca", "snapmaker" or "spool", the engine's values for what a filament may leave out. */
class PresetResolver(private val engine: EngineSettings, private val builtIn: (String) -> JSONObject) {
    private val SOFT = Regex("\\bmin_vitrification_temperature\\b"); private val FLOW = Regex("nozzle_volume_type\\[filament_map\\[(\\d)]-1]")
    private val read = HashMap<String, JSONObject>()
    private fun set(name: String) = read.getOrPut(name) { builtIn(name) }

    /** With a filament of its own for each nozzle. */
    fun flatten(b: PresetBundle, process: String, filaments: List<String>, heads: Heads? = null) = together(b, process, filaments, heads).also { newer(it.json, heads); warm(it.json) }
    fun flatten(b: PresetBundle, process: String, filament: String, heads: Heads? = null) = flatten(b, process, listOf(filament), heads)

    /** Fills in what newer slicers work out for the printer's own G-code and this engine doesn't know: the lowest softening temperature of the filaments in use, and which nozzles are high flow. */
    private fun newer(o: JSONObject, heads: Heads?) {
        val soft = o.optJSONArray("temperature_vitrification").strings().filterIndexed { n, _ -> heads == null || heads.used.isEmpty() || n in heads.used }.mapNotNull { it.toDoubleOrNull() }.minOrNull() ?: 100.0
        for (k in SliceProfile.GCODE) (o.opt(k) as? String)?.let { g -> o.put(k, g.replace(SOFT, "${soft.toInt()}").replace(FLOW) { if (heads?.high?.getOrNull(it.groupValues[1].toInt()) == true) "1" else "0" }) }
    }

    /** Many presets, Snapmaker's own among them, say nothing (0 degrees) for the printer's usual plate, which would leave the bed cold. The filament's usual bed temperature is used there. */
    private fun warm(o: JSONObject) {
        val plate = PresetStore.PLATES[o.optString("curr_bed_type")] ?: return
        for (end in listOf("", "_initial_layer")) {
            val here = o.optJSONArray(plate + end).strings(); val usual = o.optJSONArray("hot_plate_temp$end").strings()
            if (here.any { (it.toDoubleOrNull() ?: 0.0) <= 0 } && here.size == usual.size) o.put(plate + end, JSONArray(here.mapIndexed { n, t -> if ((t.toDoubleOrNull() ?: 0.0) > 0) t else usual[n] }))
        }
    }

    private fun together(b: PresetBundle, process: String, filaments: List<String>, heads: Heads?): Flat {
        val each = filaments.distinct().associateWith { one(b, process, it, heads) }; val first = each.getValue(filaments[0]); if (each.size == 1) return first
        val nozzles = first.json.getJSONArray("nozzle_diameter").length(); val all = List(nozzles) { each.getValue(filaments[minOf(it, filaments.lastIndex)]).json }
        val out = JSONObject(first.json.toString())
        for (k in all.flatMap { it.keys().asSequence() }.distinct()) {
            val values = all.map { it.opt(k) }; if (values.all { "$it" == "${values[0]}" }) continue
            // What only some of the presets mention is left to the printer for the others.
            val lists = values.map { v -> (v as? JSONArray)?.takeIf { it.length() == nozzles } ?: if (v == null) null else { out.put(k, v); continue } }
            out.put(k, JSONArray(lists.mapIndexed { n, l -> l?.get(n) ?: if (k.startsWith("filament_") && engine[k]?.list == true) "nil" else lists.first { it != null }!!.get(n) }))
        }
        return Flat(out, each.values.flatMap { it.left }.distinct().sorted())
    }

    private fun one(b: PresetBundle, process: String, filament: String, heads: Heads?): Flat {
        // Two slicers use the same names for different presets, so the printer decides whose are meant.
        val from = source(b) ?: throw missing(b.name, b.printer.optString("inherits"))
        val left = ArrayList<String>()

        val machine = HashMap<String, Any>()
        val layers = chain(b, from, "machine", b.name)
        // Without word from the printer itself, the export may say which nozzles are high flow.
        val stated = layers.lastOrNull { it.has("nozzle_volume_type") }?.optJSONArray("nozzle_volume_type").strings().takeIf { it.size > 1 }?.let { v -> Heads(v.map { it.lowercase().replace(' ', '_') == Fitted.HIGH }) }
        val variants = Variants("printer", heads = heads ?: stated)
        for (layer in layers) { variants.see(layer); layer.each { k, v -> pick(k, v, variants)?.let { machine[k] = it } } }
        val nozzles = (machine["nozzle_diameter"] as? List<*>)?.size ?: throw PresetTrouble("The printer preset \"${b.name}\" doesn't say what nozzle it has.")

        val print = HashMap<String, Any>()
        val printVariants = Variants("print", variants)
        for (layer in chain(b, from, "process", process)) { printVariants.see(layer); layer.each { k, v -> pick(k, v, printVariants)?.let { print[k] = it } } }

        val spool = HashMap<String, Any>()
        val spoolVariants = Variants("filament", variants)
        for (layer in chain(b, from, "filament", filament)) { spoolVariants.see(layer); layer.each { k, v -> pick(k, v, spoolVariants)?.let { spool[k] = it } } }
        // A preset made for a wider nozzle would ask far too much of a 0.2 mm one.
        if (b.size != null && b.size < 0.3 && filament in b.custom) (spool[FLOWS] as? List<*>)?.let { l -> spool[FLOWS] = l.map { v -> "$v".toDoubleOrNull()?.takeIf { it > NARROW }?.let { Inside.trim(NARROW) } ?: v } }

        val out = JSONObject()
        fun add(all: Map<String, Any>, own: JSONObject?, copies: Int) = all.forEach { (k, said) ->
            val s = engine[k]
            // What was once on or off has become a choice in newer slicers.
            val v = if (s != null && "disabled" in s.choices && "enabled" in s.choices) when (said) { "0" -> "disabled"; "1" -> "enabled"; else -> said } else said
            val changed = own != null && own.has(k) && own.optString("inherits").isNotEmpty()
            if (s == null) { if (changed && k !in ABOUT && v != "" && v != "0") left += k.words(); return@forEach }
            val values = v as? List<*>
            if (s.choices.isNotEmpty() && (values ?: listOf(v)).any { it != "nil" && it !in s.choices }) { left += "${k.words()} (${(values?.firstOrNull() ?: v)})"; return@forEach }
            out.put(k, when {
                values == null -> v
                !s.list -> values.firstOrNull() ?: return@forEach
                values.size == 1 && copies > 1 -> JSONArray(List(copies) { values[0] })
                else -> JSONArray(values)
            })
        }
        add(machine, null, 1); add(print, b.find("process", process), 1)
        add(spool, b.find("filament", filament), nozzles) // the same spool in every nozzle: the engine reads these by nozzle number

        fun each(v: String) = JSONArray(List(nozzles) { v })
        // A preset that stands on its own may leave settings out. The engine then knows one value where it needs one for each nozzle, and with
        // one filament diameter it knows one filament, which it prints with the first nozzle whatever was asked for. These are its own values.
        if (nozzles > 1) set("spool").let { d -> d.keys().forEach { if (!out.has(it)) out.put(it, each(d.getString(it))) } }
        out.put("printer_settings_id", b.name).put("print_settings_id", process).put("filament_settings_id", each(filament))
        out.put("filament_colour", each("#FFFFFF"))
        // As in Orca: the printer's default plate, or the "High Temp Plate" (which then holds the bed temperatures) when it names none.
        out.put("curr_bed_type", (machine["default_bed_type"] as? String)?.takeIf { engine["curr_bed_type"]?.choices?.contains(it) == true } ?: "High Temp Plate")
        out.put("flush_volumes_matrix", JSONArray(List(nozzles * nozzles) { if (it / nozzles == it % nozzles) "0" else "140" })).put("flush_volumes_vector", JSONArray(List(2 * nozzles) { "140" }))
        if (out.optJSONArray("bed_exclude_area")?.length().let { it != null && it < 3 }) out.put("bed_exclude_area", JSONArray()) // "0x0" means none
        out.put("enable_prime_tower", "0").put("single_extruder_multi_material", "0") // the engine's general route has neither, and one filament needs neither
        if (out.optString("skirt_loops") == "0") out.put("skirt_height", "0") // or the engine reserves room for a skirt it won't draw
        return Flat(out, left.distinct().sorted())
    }

    /** What a filament preset is for: "PLA", "PETG-CF"... or empty when it doesn't say. */
    fun material(b: PresetBundle, filament: String): String = runCatching {
        val from = source(b) ?: return ""
        chain(b, from, "filament", filament).lastOrNull { it.has("filament_type") }?.let { o -> o.optJSONArray("filament_type")?.strings()?.firstOrNull() ?: o.optString("filament_type") }.orEmpty()
    }.getOrDefault("")

    /** Two slicers use the same names for different presets, so the printer decides whose are meant. */
    private fun source(b: PresetBundle) = b.printer.optString("inherits").let { p -> listOf("snapmaker", "orca").map(::set).find { p.isEmpty() || it.named("machine", p) != null } }

    /** The nozzle these presets were made for, in mm. */
    fun size(b: PresetBundle): Double? = b.size ?: b.printer.optJSONArray("nozzle_diameter").doubles().firstOrNull() ?: SIZED.find(b.printer.optString("inherits"))?.let { it.groupValues[1].toDoubleOrNull() }
        ?: source(b)?.let { from -> runCatching { chain(b, from, "machine", b.name).lastOrNull { it.has("nozzle_diameter") }?.optJSONArray("nozzle_diameter").doubles().firstOrNull() }.getOrNull() }

    /**
     * [b] for nozzles of another [size]. The slicers have presets of their own for each size, so those take the place of the ones [b] builds on, and what the
     * person changed stays, except where the two sizes need something different anyway. [like] is the process whose changes go along. [more] gives the extra
     * filaments by printer preset.
     */
    fun resize(b: PresetBundle, size: Double, like: String?, more: (String) -> List<JSONObject>): PresetBundle {
        val from = source(b) ?: return b; val word = Inside.trim(size); val at = "$word nozzle"
        val here = from.key("machine", b.printer.optString("inherits")); val there = here?.let { SIZED.replace(it, at) }?.takeIf { from.getJSONObject("machine").has(it) }
        val machine = JSONObject(b.printer.toString()); val count = chain(b, from, "machine", b.name).lastOrNull { it.has("nozzle_diameter") }?.optJSONArray("nozzle_diameter")?.length() ?: 1
        if (there != null) { unlike(from, "machine", here, there).forEach(machine::remove); machine.put("inherits", there) }
        else { machine.put("nozzle_diameter", JSONArray(List(count) { word })).put("printer_variant", word); machine.put("min_layer_height", JSONArray(List(count) { Inside.trim(size * 0.2) })).put("max_layer_height", JSONArray(List(count) { Inside.trim(size * 0.75) })) }

        // What the person changed in their process, and the built-in one it started from.
        var base: String? = null; val own = JSONObject()
        run { val steps = ArrayList<JSONObject>(); var p = b.exported("process", like ?: b.processNames.first()) ?: b.exported("process", b.processNames.first())
            while (p != null && steps.size < 20) { steps.add(0, p); val up = p.optString("inherits"); val next = b.exported("process", up)?.takeIf { n -> steps.none { it === n } }; if (next == null) base = from.key("process", up); p = next }
            steps.forEach { s -> s.each { k, v -> if (k !in ABOUT) own.put(k, v) } } }
        val all = from.getJSONObject("process"); val kind = base?.substringAfter(" @", "").orEmpty(); val low = size * 0.2 - 0.001; val high = size * 0.75 + 0.001
        fun layer(n: String) = built(from, "process", n)["layer_height"]?.toDoubleOrNull() ?: 0.0
        val fits = if (kind.isEmpty()) emptyList() else if (SIZED.containsMatchIn(kind)) SIZED.replace(kind, at).let { k -> all.keys().asSequence().filter { it.endsWith(" @$k") }.toList() }
            else all.keys().asSequence().filter { it.endsWith(" @$kind") && layer(it) in low..high }.toList()
        val processes = if (fits.isEmpty()) b.processNames.map { n -> JSONObject(b.exported("process", n)!!.toString()).apply { // nothing to go by: as thick as half the nozzle, and lines as wide as the slicer thinks best
            put("layer_height", Inside.trim(size / 2)).put("initial_layer_print_height", Inside.trim(size / 2)); WIDTHS.forEach { put(it, "0") } } }
        else fits.map { n -> JSONObject(own.toString()).apply { unlike(from, "process", base!!, n).forEach(::remove); SHAPED.forEach(::remove); keys().asSequence().filter { it.endsWith("line_width") && !"${opt(it)}".endsWith("%") }.toList().forEach(::remove)
            n.substringBefore(" @").let { put("name", it).put("print_settings_id", it) }; put("inherits", n).put("from", "User") } }
        val start = if (fits.isEmpty()) null else (there?.let { from.key("process", built(from, "machine", it)["default_print_profile"].orEmpty()) }?.takeIf { it in fits && layer(it) > size * 0.4 } ?: fits.minBy { kotlin.math.abs(layer(it) - size / 2) }).substringBefore(" @")
        return b.over(machine, processes, there?.let(more).orEmpty(), size, start)
    }
    /** A built-in preset with all it builds on, for comparing. */
    private fun built(from: JSONObject, kind: String, name: String): Map<String, String> = HashMap<String, String>().also { out ->
        var at: String? = from.key(kind, name); var n = 0
        while (at != null && n++ < 20) { val o = from.getJSONObject(kind).getJSONObject(at); o.each { k, v -> if (k !in out) out[k] = "$v" }; at = from.key(kind, o.optString("inherits")) }
    }
    /** The settings in which two built-in presets differ. */
    private fun unlike(from: JSONObject, kind: String, a: String, b: String): Set<String> { val x = built(from, kind, a); val y = built(from, kind, b); return (x.keys + y.keys).filter { x[it] != y[it] }.toSet() }

    /** The preset and everything it builds on, the furthest first. The owner's own presets go before built-in ones of the same name. */
    private fun chain(b: PresetBundle, from: JSONObject, kind: String, name: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var at = b.find(kind, name) ?: throw PresetTrouble("\"$name\" isn't in this export any more.")
        val set = at.optString("set"); val base = if (set.isEmpty()) from else set(set) // one of the extra filaments builds only on what came with it
        while (true) {
            out.add(0, at)
            val parent = at.optString("inherits"); if (parent.isEmpty()) return if (kind == "filament") tuned(b, out) else out
            if (out.size > 20) throw PresetTrouble("\"$name\" builds on itself.")
            at = (if (set.isEmpty()) b.exported(kind, parent) else null)?.takeIf { p -> out.none { it === p } } ?: base.named(kind, sized(b, base, kind, parent)) ?: throw missing(name, parent)
        }
    }
    /** The same built-in filament for the nozzle in use, where there is one. */
    private fun sized(b: PresetBundle, base: JSONObject, kind: String, name: String): String =
        if (kind != "filament") name else base.key(kind, name)?.takeIf(SIZED::containsMatchIn)?.let { k -> size(b)?.let { SIZED.replace(k, "${Inside.trim(it)} nozzle") } }?.takeIf { base.getJSONObject(kind).has(it) } ?: name
    /**
     * A filament goes with the size of the nozzle in two ways: [Findings.SIZES] holds what a calibration print found for each, and how much the flow runs ahead
     * ("pressure advance") is never right for another size.
     */
    private fun tuned(b: PresetBundle, layers: List<JSONObject>): List<JSONObject> {
        if (layers.none { it.has(Findings.SIZES) } && b.size == null) return layers
        val word = size(b)?.let(Inside::trim)
        return layers.flatMap { l -> if (b.exported("filament", l.optString("name")) !== l || l.getString("name") !in b.custom) listOf(l) else {
            val plain = if (b.size == null || !l.has("pressure_advance") && !l.has("enable_pressure_advance")) l else JSONObject(l.toString()).apply { remove("pressure_advance"); remove("enable_pressure_advance") }
            listOfNotNull(plain, word?.let { l.optJSONObject(Findings.SIZES)?.optJSONObject(it) }) } }
    }
    private fun missing(name: String, parent: String) = PresetTrouble("\"$name\" builds on \"$parent\", which Nozzlewise doesn't have. In Orca, save it under a new name from one of the printer's own presets and export again.")

    private fun JSONObject.named(kind: String, name: String): JSONObject? {
        val all = getJSONObject(kind)
        return key(kind, name)?.let(all::optJSONObject)
    }
    /** What the built-in preset [name] is called now. */
    private fun JSONObject.key(kind: String, name: String): String? { val all = getJSONObject(kind)
        return sequenceOf(name, optJSONObject("renamed")?.optJSONObject(kind)?.optString(name).orEmpty(), "$name @System").find { it.isNotEmpty() && all.has(it) } } // the last is what "Generic PLA" became

    /**
     * Newer Orca keeps a value for each kind of hotend ("Direct Drive Standard", "Direct Drive High Flow"...) where the engine
     * wants one for each nozzle. Snapmaker does the same with its own names, "standard" and "high_flow", in processes and
     * filaments. This knows which ones belong to the nozzles fitted.
     */
    private inner class Variants(private val what: String, private val printer: Variants? = null, private val heads: Heads? = null) {
        private var names = listOf<String>(); private var ids = listOf<String>()
        private var drive = listOf<String>(); private var volume = listOf<String>()
        private var flows = listOf("standard", "high_flow"); private var fittedFlows = listOf("standard")
        fun see(o: JSONObject) {
            o.optJSONArray("${what}_extruder_variant")?.let { names = it.strings() }
            o.optJSONArray("${what}_extruder_id")?.let { ids = it.strings() }
            o.optJSONArray("${if (what == "print") "process" else what}_flow_support")?.let { flows = it.strings() }
            if (heads != null) fittedFlows = heads.high.map { if (it) "high_flow" else "standard" } else o.optJSONArray("nozzle_volume_type")?.let { v -> fittedFlows = v.strings().map { it.lowercase().replace(' ', '_') } }
            o.optJSONArray("extruder_type")?.let { drive = it.strings() }
            if (heads != null) volume = heads.high.map { if (it) "High Flow" else "Standard" } else o.optJSONArray("default_nozzle_volume_type")?.let { volume = it.strings() }
        }
        private fun fitted(n: Int): String = printer?.fitted(n) ?: "${drive.getOrNull(n) ?: "Direct Drive"} ${volume.getOrNull(n) ?: "Standard"}"
        private val nozzles: Int get() = printer?.nozzles ?: maxOf(drive.size, heads?.high?.size ?: 0, 1)
        /** A process has one speed for the whole print, so where nozzles that differ print together it's the one that suits them all. */
        private val slowest: Int get() = printer!!.heads?.let { h -> (h.used.ifEmpty { setOf(0) }).let { u -> u.find { h.high.getOrNull(it) != true } ?: u.first() } } ?: 0
        val single get() = what != "printer"
        val count: Int get() = names.size.takeIf { it > 0 } ?: printer?.count ?: 0
        /** Snapmaker's way: one value, or one for each nozzle where they differ. */
        fun byFlow(all: List<String>) = (if (what == "print") listOf(printer!!.fittedFlows.getOrElse(slowest) { "standard" }) else printer!!.fittedFlows).map { all.getOrNull(flows.indexOf(it)) ?: all[0] }.let { if (it.toSet().size == 1) it.take(1) else it }
        val snapmaker get() = printer != null && printer.names.isEmpty()
        /** Where to look in a list with [count] values. A filament has the same set for every nozzle, so its ids aren't there. */
        fun places(): List<Int> {
            val named = names.ifEmpty { return listOf(0) }
            return (when (what) { "printer" -> 0 until nozzles; "filament" -> 0 until if (printer!!.heads == null) 1 else nozzles; else -> slowest..slowest }).map { n ->
                val mine = named.indices.filter { ids.isEmpty() || ids.getOrNull(it) == "${n + 1}" }
                // a filament's list goes by kind of hotend alone
                mine.find { named[it] == fitted(n) } ?: mine.firstOrNull() ?: 0
            }
        }
    }

    /** One preset's value as text or a list of texts, or null where it says to keep what it builds on. */
    private fun pick(key: String, v: Any, variants: Variants): Any? {
        if (v !is JSONArray) return v.toString()
        val all = v.strings()
        val kept = when {
            key in WHOLE || all.size < 2 -> all
            variants.snapmaker -> variants.byFlow(all)
            variants.count < 2 -> all
            key.startsWith("machine_max_") && all.size == 2 * variants.count -> variants.places().flatMap { listOf(all[2 * it], all[2 * it + 1]) } // normal and silent mode
            all.size == variants.count -> variants.places().map { all[it] }.let { if (it.toSet().size == 1 && variants.single) it.take(1) else it }
            else -> all
        }
        return if (!key.startsWith("filament_") && kept.any { it == "nil" }) null else kept // in a filament, "nil" itself means "as the printer says"
    }

    private fun JSONObject.each(f: (String, Any) -> Unit) { for (k in keys()) if (!isNull(k)) f(k, get(k)) }
    private fun String.words() = replace('_', ' ')

    private companion object {
        private val SIZED = Regex("(\\d\\.\\d+) nozzle"); private const val FLOWS = "filament_max_volumetric_speed"; private const val NARROW = 2.0
        private val WIDTHS = listOf("line_width", "outer_wall_line_width", "inner_wall_line_width", "sparse_infill_line_width", "internal_solid_infill_line_width", "top_surface_line_width", "support_line_width", "initial_layer_line_width")
        /** What goes with the size of the nozzle in a process, whoever set it. */
        private val SHAPED = listOf("layer_height", "initial_layer_print_height", "support_top_z_distance", "support_bottom_z_distance", "prime_volume")
        /** Lists that are not one value per nozzle. */
        val WHOLE = setOf("printable_area", "bed_exclude_area", "head_wrap_detect_zone", "nozzle_diameter", "upward_compatible_machine", "compatible_printers", "compatible_prints", "extruder_variant_list", "printer_flow_support", "process_flow_support", "filament_flow_support")
        /** About the preset itself, or about features this engine never had and the G-code doesn't show. */
        val ABOUT = setOf("name", "set", Findings.SIZES, Findings.DONE, "print_settings_id", "from", "inherits", "version", "is_custom_defined", "compatible_printers", "compatible_printers_condition", "compatible_prints", "compatible_prints_condition",
            "print_extruder_id", "print_extruder_variant", "filament_extruder_variant", "process_flow_support", "filament_flow_support", "wipe_tower_wall_type")
    }
}

/**
 * What the owner wants for supports with this model. Null means "as the process says", and a profile stays exactly as it was
 * until something here differs from it. [base] and [face] are the nozzles, from 0, for the supports and for their layers that touch the model;
 * null prints them with what the model is printed with. [only] leaves out all but what is painted, see [Marks], and [bore] is how holes that get
 * narrower further up are closed, by Orca's own name. [gentle] prints a last layer of another filament the careful way, see [ease].
 */
data class Supports(val on: Boolean? = null, val tree: Boolean? = null, val bedOnly: Boolean? = null, val angle: Int? = null, val base: Int? = null, val face: Int? = null, val only: Boolean = false, val bore: String? = null, val gentle: Boolean = true) {
    /** With the process's own values filled in. */
    fun with(p: JSONObject): Supports = Supports(on ?: (p.optString("enable_support") == "1"), tree ?: p.optString("support_type").startsWith("tree"), bedOnly ?: (p.optString("support_on_build_plate_only") == "1"), angle ?: p.optString("support_threshold_angle").toDoubleOrNull()?.toInt() ?: 30, base, face, only, bore ?: p.optString(BORE).ifEmpty { "none" }, gentle)
    /** Where nothing is painted to be supported, "only what is painted" would leave out everything. */
    fun on(marks: List<Marks?>, mods: List<Mod> = emptyList()) = if (only && marks.none { it?.wanted == true } && mods.none { it.role == Role.Hold }) copy(only = false) else this
    /** The nozzles that print supports, on a printer with [count] of them. */
    fun nozzles(p: JSONObject, count: Int) = if (with(p).on == true && count > 1) setOfNotNull(base, face).filter { it < count }.toSet() else emptySet()
    fun into(p: JSONObject): JSONObject {
        val o = JSONObject(p.toString()); val all = with(p); bore?.let { o.put(BORE, it) }
        if (all.on != true) return o.put("enable_support", "0")
        o.put("enable_support", "1").put("support_on_build_plate_only", if (all.bedOnly == true) "1" else "0").put("support_threshold_angle", "${all.angle}")
        // 0 is whatever is being printed with, not the nozzle a process may name.
        val count = p.optJSONArray("nozzle_diameter")?.length() ?: 1; fun of(n: Int?) = if (n != null && count > 1 && n < count) "${n + 1}" else "0"
        o.put("support_filament", of(base)).put("support_interface_filament", of(face)); if (!gentle && face != null) o.put(PLAIN, "1")
        val type = (if (all.tree == true) "tree" else "normal") + if (only) "(manual)" else "(auto)"
        // A style belongs to its own type.
        if (p.optString("support_type") != type) { if (p.optString("support_type").startsWith("tree") != all.tree) o.put("support_style", "default"); o.put("support_type", type) }
        return o
    }
    companion object {
        private const val BORE = "counterbore_hole_bridging"
        /** A note from [into] to [close], which takes it out again. No slicer gets to see it. */
        private const val PLAIN = "nozzlewise_plain_supports"
        val bores = listOf("none" to "Leave it as it is", "partiallybridge" to "Partly bridged", "sacrificiallayer" to "Sacrificial layer")
        /** The nozzles that this profile prints supports with, besides those of the model. */
        fun named(p: JSONObject) = if (p.optString("enable_support") != "1") emptySet() else listOf("support_filament", "support_interface_filament").mapNotNull { p.optString(it).toIntOrNull()?.minus(1)?.takeIf { n -> n >= 0 && n < (p.optJSONArray("nozzle_diameter")?.length() ?: 1) } }.toSet()
        private val PETG = setOf("PETG", "PCTG", "PET")
        /** Whether these two come apart by themselves, so that no gap is needed between them. [made] says that the first was made for supports. */
        fun parts(face: String, model: String, made: Boolean = false): Boolean { val a = FilamentCheck.family(face); val b = FilamentCheck.family(model); return a != b && (made || a == "PLA" && b in PETG || a in PETG && b == "PLA") }
        /** Closes the gap under the model where the supports' last layers don't stick to it, for a smooth underside. [model] are the nozzles that print the model. */
        fun close(p: JSONObject, model: Set<Int>): Boolean {
            val gentle = p.remove(PLAIN) == null; if (p.optString("enable_support") != "1") return false; val n = (p.optString("support_interface_filament").toIntOrNull() ?: 0) - 1; if (n < 0 || n in model) return false
            fun of(k: String, i: Int): String = p.optJSONArray(k)?.let { a -> a.optString(if (i < a.length()) i else 0) } ?: p.optString(k)
            val made = of("filament_is_support", n) == "1" || of("filament_soluble", n) == "1"
            if (model.any { !parts(of("filament_type", n), of("filament_type", it), made) }) return false
            p.put("support_top_z_distance", "0").put("support_interface_spacing", "0").put("support_interface_pattern", "rectilinear_interlaced")
            // [Floors] go by whole layers.
            p.put("independent_support_layer_height", "0")
            if ((p.optString("support_interface_top_layers").toIntOrNull() ?: 0) < 2) p.put("support_interface_top_layers", "2")
            if (gentle && p.optString("support_filament") != "${n + 1}") ease(p, n, made)
            return true
        }
        private const val SLOW = 30.0
        private const val COOL = 40
        /**
         * What doesn't stick to the model doesn't stick well to the supports and the tower below it either, and then clumps on the nozzle.
         * Printed slowly, somewhat hotter, with less wind it has a better chance. A third layer would not help: which filament goes first alternates, so it takes two more nozzle changes. Nozzle [n] prints nothing else, so the model stays as it was.
         * A filament [made] for supports knows its own temperature and wind.
         */
        private fun ease(p: JSONObject, n: Int, made: Boolean) {
            val count = p.optJSONArray("nozzle_diameter")?.length() ?: 1
            fun at(k: String): Double? = (p.optJSONArray(k)?.let { a -> a.optString(if (n < a.length()) n else 0) } ?: p.optString(k)).toDoubleOrNull()
            fun put(k: String, v: Double) { val a = p.optJSONArray(k); val was = a.strings().ifEmpty { listOf(p.optString(k)) }; p.put(k, JSONArray(List(maxOf(was.size, count)) { if (it == n) Inside.trim(v) else was.getOrElse(it) { was[0] } })) }
            val speed = p.optString("support_interface_speed").toDoubleOrNull(); if (speed == null || speed <= 0 || speed > SLOW) p.put("support_interface_speed", Inside.trim(SLOW))
            // The tower has no speed of its own for one filament, but keeps to how much of it may flow. Its lines are 1.25 nozzles wide.
            val flow = SLOW * 1.25 * (at("nozzle_diameter") ?: 0.4) * (p.optString("layer_height").toDoubleOrNull() ?: 0.2); at("filament_max_volumetric_speed").let { if (it == null || it <= 0 || it > flow) put("filament_max_volumetric_speed", flow) }
            // What it presses out on the tower before the next nozzle has a flow of its own. The engine forgets that one after the first line, so it has to fit in there.
            at("filament_multitool_ramming_flow")?.let { if (it > flow) put("filament_multitool_ramming_flow", flow) }
            (20 * (p.optString("layer_height").toDoubleOrNull() ?: 0.2)).let { one -> at("filament_multitool_ramming_volume")?.let { if (it > one) put("filament_multitool_ramming_volume", one) } }
            if (made) return
            val now = at("nozzle_temperature"); val low = at("nozzle_temperature_range_low") ?: 0.0; val high = at("nozzle_temperature_range_high") ?: 0.0
            if (now != null && now > 0 && high > low && low > 0) put("nozzle_temperature", minOf(now + 10, high - 5).coerceAtLeast(low).coerceAtLeast(now))
            if (FilamentCheck.family(p.optJSONArray("filament_type").strings().getOrNull(n).orEmpty()) in PETG) for (k in listOf("fan_min_speed", "fan_max_speed")) at(k)?.let { if (it > COOL) put(k, COOL.toDouble()) }
        }
    }
}

/** Settings of the process for this model alone. Null means "as the process says", as in [Supports]. [brimWidth] only counts for a brim that isn't "auto". [top] and [bottom] count solid layers. [seam] is by Orca's own name. */
data class Inside(val walls: Int? = null, val infill: Int? = null, val pattern: String? = null, val layer: Double? = null, val brim: String? = null, val brimWidth: Double? = null, val top: Int? = null, val bottom: Int? = null, val seam: String? = null, val more: Finer = Finer()) {
    fun with(p: JSONObject) = Inside(walls ?: p.optString("wall_loops").toIntOrNull() ?: 2, infill ?: p.optString("sparse_infill_density").removeSuffix("%").toDoubleOrNull()?.roundToInt() ?: 15, pattern ?: p.optString("sparse_infill_pattern").ifEmpty { "crosshatch" },
        own(p) ?: p.optString("layer_height").toDoubleOrNull() ?: 0.2, brim ?: p.optString("brim_type").ifEmpty { "auto_brim" }, brimWidth ?: p.optString("brim_width").toDoubleOrNull() ?: 0.0, top ?: solid(p, "top"), bottom ?: solid(p, "bottom"), seam ?: p.optString("seam_position").ifEmpty { "aligned" }, more)
    /** What the process really comes to: it also names a least thickness, and prints more layers until that is reached. */
    private fun solid(p: JSONObject, side: String): Int {
        val n = p.optString("${side}_shell_layers").toIntOrNull() ?: 3; val thick = p.optString("${side}_shell_thickness").toDoubleOrNull() ?: 0.0; val h = own(p) ?: p.optString("layer_height").toDoubleOrNull() ?: 0.2
        return if (n < 1 || h <= 0) n else maxOf(n, kotlin.math.ceil(thick / h - 1e-4).toInt())
    }
    /** The chosen layer height, unless this printer can't do it: it may have been chosen for another one. */
    private fun own(p: JSONObject) = layer?.takeIf { l -> layers(p).any { kotlin.math.abs(it - l) < 1e-6 } }
    fun into(p: JSONObject): JSONObject {
        val o = JSONObject(p.toString()); more.into(o); seam?.let { o.put("seam_position", it) }
        own(p)?.let { o.put("layer_height", trim(it)) }; brim?.let { o.put("brim_type", it) }; brimWidth?.let { o.put("brim_width", trim(it)) }
        // The number chosen is the number printed, so the least thickness has to go.
        bottom?.let { o.put("bottom_shell_layers", "$it").put("bottom_shell_thickness", "0") }
        if (vase(o)) return o
        top?.let { o.put("top_shell_layers", "$it").put("top_shell_thickness", "0") }
        walls?.let { o.put("wall_loops", "$it") }; infill?.let { o.put("sparse_infill_density", "$it%") }; pattern?.let { o.put("sparse_infill_pattern", it) }
        return o
    }
    companion object {
        /** Prints one endless wall and nothing inside. Any other number makes the engine refuse. */
        fun vase(p: JSONObject) = p.optString("spiral_mode") == "1"
        val seams = listOf("nearest" to "Nearest", "aligned" to "Lined up", "aligned_back" to "Lined up at the back", "back" to "Back", "random" to "Random")
        /** Orca's own names. The process may use one that isn't here; that one is then offered too. */
        val patterns = listOf("grid" to "Grid", "gyroid" to "Gyroid", "cubic" to "Cubic", "adaptivecubic" to "Adaptive Cubic", "supportcubic" to "Support Cubic", "quartercubic" to "Quarter Cubic", "crosshatch" to "Cross Hatch", "honeycomb" to "Honeycomb", "3dhoneycomb" to "3D Honeycomb",
            "lightning" to "Lightning", "triangles" to "Triangles", "tri-hexagon" to "Tri-hexagon", "line" to "Line", "rectilinear" to "Rectilinear", "concentric" to "Concentric")
        val brims = listOf("no_brim" to "None", "auto_brim" to "Automatic", "outer_only" to "Around the outside", "outer_and_inner" to "Outside and in holes", "inner_only" to "Only in holes", "brim_ears" to "Mouse ears", "painted" to "Painted")
        fun trim(d: Double) = "%.3f".format(java.util.Locale.ROOT, d).trimEnd('0').trimEnd('.')
        /** The layer heights that make sense for this printer: tenths of the nozzle's width, within what the printer's preset allows. */
        fun layers(p: JSONObject): List<Double> {
            fun all(k: String) = (p.optJSONArray(k)?.strings() ?: listOf(p.optString(k))).mapNotNull { it.toDoubleOrNull() }.filter { it > 0 }
            val nozzle = all("nozzle_diameter").minOrNull() ?: 0.4; val least = all("min_layer_height").maxOrNull() ?: (nozzle * 0.2); val most = minOf(all("max_layer_height").minOrNull() ?: (nozzle * 0.75), nozzle * 0.8)
            return (1..8).map { (nozzle * it / 10 * 1000).roundToInt() / 1000.0 }.filter { it > least - 1e-6 && it < most + 1e-6 }
        }
        fun name(pattern: String) = patterns.find { it.first == pattern }?.second ?: pattern.replaceFirstChar { it.uppercase() }
    }
}

/**
 * What few prints need, for this model alone. Null means "as the presets say". [speed] is in percent, not counting the first layer, bridges and travel. [nozzles], by nozzle from 0, and [bed] are
 * how many degrees more than the filament's preset, so that they still make sense with another filament. [holes] and [foot] are in mm.
 */
data class Finer(val speed: Int? = null, val nozzles: Map<Int, Int> = emptyMap(), val bed: Int? = null, val iron: String? = null, val fuzzy: String? = null, val vase: Boolean = false, val holes: Double? = null, val foot: Double? = null) {
    val none get() = this == Finer()
    fun into(o: JSONObject) {
        speed?.takeIf { it != 100 }?.let { by -> for (k in SPEEDS) scale(o, k, by) }
        val count = o.optJSONArray("nozzle_diameter")?.length() ?: 1
        for (k in listOf("nozzle_temperature", "nozzle_temperature_initial_layer")) { val l = degrees(o, k); if (l.isEmpty() || nozzles.values.all { it == 0 }) continue
            o.put(k, JSONArray(List(maxOf(l.size, count)) { n -> val t = l[minOf(n, l.lastIndex)]; "${if (t <= 0) t else (t + (nozzles[n] ?: 0)).coerceIn(COOL, HOT)}" })) }
        bed?.takeIf { it != 0 }?.let { by -> PresetStore.PLATES[o.optString("curr_bed_type")]?.let { plate -> for (k in listOf(plate, plate + "_initial_layer")) degrees(o, k).takeIf { it.isNotEmpty() }?.let { l -> o.put(k, JSONArray(l.map { "${(it + by).coerceIn(0, WARM)}" })) } } }
        iron?.let { o.put("ironing_type", it) }; fuzzy?.let { o.put("fuzzy_skin", it) }
        holes?.let { o.put("xy_hole_compensation", Inside.trim(it)) }; foot?.let { o.put("elefant_foot_compensation", Inside.trim(it)) }
        // What Orca itself changes for a vase, as the engines refuse anything else.
        if (vase && !Inside.vase(o)) { o.put("spiral_mode", "1").put("wall_loops", "1").put("top_shell_layers", "0").put("sparse_infill_density", "0%").put("enable_support", "0").put("enforce_support_layers", "0").put("detect_thin_wall", "0").put("ensure_vertical_shell_thickness", "none").put("timelapse_type", "0")
            for (k in listOf("alternate_extra_wall", "overhang_reverse")) if (o.has(k)) o.put(k, "0") }
    }

    companion object {
        /** No filament is printed colder or hotter than this, nor a bed made warmer. */
        const val COOL = 150; const val HOT = 300; const val WARM = 110
        private val SPEEDS = listOf("outer_wall_speed", "inner_wall_speed", "sparse_infill_speed", "internal_solid_infill_speed", "top_surface_speed", "gap_infill_speed", "support_speed", "support_interface_speed")
        private fun JSONObject.all(k: String): List<String> = optJSONArray(k)?.strings() ?: listOfNotNull(optString(k).ifEmpty { null })
        private fun degrees(o: JSONObject, k: String) = o.all(k).map { it.toDoubleOrNull()?.roundToInt() ?: 0 }
        /** A speed of nothing, or in percent of another one, is left as it is. */
        private fun scale(o: JSONObject, k: String, by: Int) { fun one(v: String) = v.toDoubleOrNull()?.takeIf { it > 0 }?.let { Inside.trim(it * by / 100) } ?: v
            val l = o.optJSONArray(k); if (l != null) o.put(k, JSONArray(l.strings().map(::one))) else if (o.has(k)) o.put(k, one(o.optString(k))) }

        /** What the presets [p] have for nozzle [n] and for the bed, once warmed up. */
        fun nozzle(p: JSONObject, n: Int) = degrees(p, "nozzle_temperature").let { l -> l.getOrNull(minOf(n, l.lastIndex)) }
        fun bed(p: JSONObject, n: Int) = PresetStore.PLATES[p.optString("curr_bed_type")]?.let { degrees(p, it) }?.let { l -> l.getOrNull(minOf(n, l.lastIndex)) }
        /** The temperatures this filament is made for, where its preset says. */
        fun range(p: JSONObject, n: Int): IntRange? { fun of(k: String) = degrees(p, k).let { l -> l.getOrNull(minOf(n, l.lastIndex)) } ?: 0
            val a = of("nozzle_temperature_range_low"); val b = of("nozzle_temperature_range_high"); return if (a > 0 && b > a) a..b else null }
        val irons = listOf("no ironing" to "Off", "top" to "Every top surface", "topmost" to "Only the highest one", "solid" to "All solid layers")
        val fuzz = listOf("none" to "Off", "external" to "Outside", "all" to "Outside and in holes", "allwalls" to "Every wall")
        const val LONE = "Vase mode prints one model, in one color. Take the others off, print one copy, or turn vase mode off."
        const val HELD = "Vase mode prints no supports. Turn supports off, or vase mode."
    }
}

/** The owner's imported printers, kept on the phone, and which of their presets was used last. */
class PresetStore(private val ctx: Context) {
    /** [plate] is null for the printer's own default. */
    data class Choice(val printer: String, val process: String, val filament: String, val plate: String? = null)
    /** What each filament preset of a printer is for. */
    fun materials(printer: String): Map<String, String> = bundles.value.find { it.name == printer }?.let { b -> b.filamentNames.associateWith { resolver.material(b, it) } }.orEmpty()
    fun usedWith(printer: String, s: Slot) = SpoolMatch.keys(s).let { (same, any) ->
        // What was used with another color of it still says something, unless that preset is named after the other color.
        prefs.getString("spool of $printer $same", null) ?: prefs.getString("spool of $printer $any", null)?.takeIf { SpoolMatch.colour(it, s.color) >= 0 }
    }
    /** The preset the person chose for what is loaded at a nozzle, by "printer|nozzle". It goes with the spool it was chosen for: once the printer tells of another, it no longer counts. */
    /** An empty [filament] is a name that was taken away at [at], which the other phones have to hear too. */
    class Named(val filament: String, val spool: String, val at: Long = 0) { fun fits(s: Slot) = s.present && filament.isNotEmpty() && spool == mark(s) }
    val named by lazy { MutableStateFlow(readNamed()) }
    private fun readNamed() = prefs.all.filterKeys { it.startsWith(AT) }.mapNotNull { (k, v) -> runCatching { JSONObject(v as String).let { k.removePrefix(AT) to Named(it.getString("filament"), it.getString("spool"), it.optLong(Shared.AT)) } }.getOrNull() }.toMap()
    fun nameOf(id: String, n: Int, s: Slot?, all: Map<String, Named> = named.value) = s?.let { x -> all["$id|$n"]?.takeIf { it.fits(x) }?.filament }
    fun name(id: String, n: Int, s: Slot, filament: String?) {
        val was = named.value["$id|$n"]; if (was?.filament.orEmpty() == filament.orEmpty() && (filament == null || was?.spool == mark(s))) return
        put(id, n, Named(filament.orEmpty(), mark(s), Shared.now(was?.at ?: 0))); changes.value++
    }
    private fun put(id: String, n: Int, x: Named) {
        prefs.edit().putString("$AT$id|$n", JSONObject().put("filament", x.filament).put("spool", x.spool).put(Shared.AT, x.at).toString()).apply()
        named.value = named.value + ("$id|$n" to x)
    }
    /** Counts what [Shared] should hear of. */
    val changes = MutableStateFlow(0)

    /** The presets for the printer [id]: those linked to it, and any for a U1 that aren't linked yet. */
    private fun of(id: String, u1: Boolean, from: List<PresetBundle>) = from.filter { b -> printerOf(b.name)?.let { it == id } ?: (u1 && b.printer.optString("inherits").startsWith("Snapmaker U1 (")) }
    private fun text(b: PresetBundle) = Backup.clean(JSONObject(b.toString())).toString()
    /** When these presets were imported and what they were, kept so that they needn't be read each time. */
    private fun export(b: PresetBundle): JSONObject = prefs.getString("export of ${b.name}", null)?.let { runCatching { JSONObject(it) }.getOrNull() } // From before this was kept, the fuller of two exports counts: its number of filaments stands in for the time.
        ?: JSONObject().put("hash", Shared.hash(text(b))).put(Shared.AT, b.custom.size).also { exported(b.name, it) }
    private fun exported(name: String, x: JSONObject) = prefs.edit().putString("export of $name", x.toString()).apply()
    /** The presets [name] as the other phones get them, without anything Orca kept to sign in with. */
    fun body(name: String) = own().find { it.name == name }?.let(::text)

    /** This phone's part of [Shared] for the printer [id]. */
    fun shared(id: String, u1: Boolean): JSONObject {
        val o = JSONObject()
        if (u1) o.put("nozzles", JSONObject().apply { named.value.forEach { (k, x) -> if (k.substringBeforeLast('|') == id) put(k.substringAfterLast('|'), JSONObject().put("filament", x.filament).put("spool", x.spool).put(Shared.AT, x.at)) } })
        val mine = of(id, u1, bundles.value).map { it.name }; val names = bundles.value.map { it.name }.sortedByDescending { it.length }; val spools = mine.associateWith { JSONObject() }; val all = prefs.all
        for ((k, v) in all) if (k.startsWith(SPOOL) && v is String) { val rest = k.removePrefix(SPOOL); val b = names.find { rest.startsWith("$it ") } ?: continue; spools[b]?.put(rest.removePrefix("$b "), JSONObject().put("filament", v).put(Shared.AT, (all["when $k"] as? String)?.toLongOrNull() ?: 0)) }
        return o.put("spools", JSONObject().apply { spools.forEach { (b, x) -> if (x.length() > 0) put(b, x) } }).put("exports", JSONObject().apply { of(id, u1, own()).forEach { put(it.name, export(it)) } })
            .put("mine", JSONObject().apply { mine.forEach { b -> stamps(b).let { if (it.length() > 0) put(b, it) } } })
    }
    /** When each filament that was added or tuned in the app last changed and what it was, or that it is gone. One from before this was kept gives way to nothing and replaces nothing. */
    private fun stamps(name: String): JSONObject { val o = prefs.getString("$STAMPS$name", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        mine(name).forEach { f -> val t = f.getString("name"); if (o.optJSONObject(t)?.has("hash") != true) o.put(t, JSONObject().put("hash", Shared.hash(Shared.plain(Backup.clean(f)))).put(Shared.AT, 1)) }; return o }
    /** The filament [title] as the other devices get it. */
    fun mineBody(name: String, title: String) = mine(name).find { it.getString("name") == title }?.let { Shared.plain(Backup.clean(it)) }
    /** Keeps the filament [title] that another device changed last, or takes it away when [text] is null. */
    @Synchronized fun receiveMine(name: String, title: String, text: String?, x: JSONObject): Boolean {
        val at = x.optLong(Shared.AT); if (at <= (stamps(name).optJSONObject(title)?.optLong(Shared.AT) ?: 0)) return false
        val o = if (text == null) null else { if (Shared.hash(text) != x.str("hash")) return false; runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.str("name") == title } ?: return false }
        write(name, mine(name).filter { it.getString("name") != title } + listOfNotNull(o), mapOf(title to x)); choice.value = last(choice.value?.printer)
        return true
    }
    private fun write(name: String, l: List<JSONObject>, changed: Map<String, JSONObject>) { val s = stamps(name); changed.forEach { (t, x) -> s.put(t, x) }
        prefs.edit().putString("$TUNED$name", JSONArray(l).toString()).putString("$STAMPS$name", s.toString()).apply(); bundles.value = load() }
    /** Keeps [l] as the person's own filaments, with the ones in [titles] changed here and now. */
    private fun change(name: String, l: List<JSONObject>, vararg titles: String) { val s = stamps(name)
        write(name, l, titles.associateWith { t -> val o = JSONObject().put(Shared.AT, Shared.now(s.optJSONObject(t)?.optLong(Shared.AT) ?: 0)); l.find { it.getString("name") == t }?.let { o.put("hash", Shared.hash(Shared.plain(Backup.clean(it)))) } ?: o.put("gone", true) }); changes.value++ }
    /** Takes over what is newer in [all]. Something changed here in the meantime stays. */
    fun take(id: String, u1: Boolean, all: JSONObject) {
        if (u1) all.optJSONObject("nozzles")?.let { o -> for (k in o.keys()) { val n = k.toIntOrNull() ?: continue; val x = o.optJSONObject(k) ?: continue; val was = named.value["$id|$n"]
            if (was == null || x.optLong(Shared.AT) >= was.at && (x.str("filament") != was.filament || x.str("spool") != was.spool || x.optLong(Shared.AT) != was.at)) put(id, n, Named(x.str("filament"), x.str("spool"), x.optLong(Shared.AT))) } }
        val mine = of(id, u1, bundles.value).map { it.name }.toSet(); val edit = prefs.edit(); var any = false
        all.optJSONObject("spools")?.let { o -> for (b in o.keys()) if (b in mine) { val l = o.optJSONObject(b) ?: continue
            for (k in l.keys()) { val x = l.optJSONObject(k) ?: continue; val key = "$SPOOL$b $k"; val at = x.optLong(Shared.AT); val f = x.str("filament"); val was = prefs.getString("when $key", null)?.toLongOrNull() ?: 0
                if (f.isNotEmpty() && at >= was && (at != was || prefs.getString(key, null) != f)) { edit.putString(key, f).putString("when $key", "$at"); any = true } } } }
        if (any) edit.apply()
    }
    private val refused = java.util.Collections.synchronizedSet(HashSet<String>())
    /** Keeps the presets [name] that another phone imported for the printer [id]. False when they are no good, or there is something of that name for another printer. */
    fun receive(id: String, name: String, text: String, x: JSONObject): Boolean {
        if (Shared.hash(text) != x.str("hash") || x.str("hash") in refused || printerOf(name).let { it != null && it != id }) return false
        val b = runCatching { PresetBundle(JSONObject(text)).also { check(it.name == name); check(SliceProfile(resolver.flatten(it, it.processNames.first(), it.filamentNames.first()).json.toString()).trouble == null) } }.getOrNull() ?: return false.also { refused += x.str("hash") }
        if ((prefs.getString("export of $name", null)?.let { runCatching { JSONObject(it).optLong(Shared.AT) }.getOrNull() } ?: 0) > x.optLong(Shared.AT)) return false
        val file = File(dir, Uri.encode(name) + ".json"); runCatching { if (file.exists()) file.copyTo(File(dir, file.name + ".old"), true) }
        val new = File(dir, "new"); if (!runCatching { new.writeText(text); new.renameTo(file) }.getOrDefault(false)) return false
        exported(b.name, x); link(name, id); bundles.value = load(); choice.value = last(choice.value?.printer ?: prefs.getString("printer", null))
        return true
    }
    /** The presets whose filaments go with a U1's nozzle of this [size], the ones in use first. Null when there are none for a U1. */
    fun forU1(id: String, size: Double?): PresetBundle? = raw().filter { it.printer.optString("inherits").startsWith("Snapmaker U1 (") }.let { all ->
        val fit = all.filter { size != null && size > 0 && "(${Inside.trim(size)} nozzle)" in it.printer.optString("inherits") }.ifEmpty { all }
        (fit.find { it.name == choice.value?.printer } ?: fit.find { printerOf(it.name) == id } ?: fit.firstOrNull())?.let { sized(it, size?.takeIf { s -> s > 0 }) }
    }
    private fun mine(name: String) = prefs.getString("$TUNED$name", null)?.let { runCatching { JSONArray(it).objects() }.getOrNull() }.orEmpty()
    /**
     * Keeps what a calibration print found for [filament] of the printer [name], as the person's own copy of it, and says what that is called. The preset it came from
     * stays as it was. What depends on the nozzle counts for nozzles of this [size] only; a temperature is good for all.
     */
    @Synchronized fun tune(name: String, filament: String, size: Double, found: Map<String, String>, trial: Trial? = null): String {
        val b = bundles.value.find { it.name == name } ?: return filament; val all = mine(name); val was = all.find { it.getString("name") == filament }; val from = b.find("filament", filament) ?: return filament
        val title = if (was != null) filament else generateSequence(1) { it + 1 }.map { "${filament.substringBefore(" @")} tuned" + if (it > 1) " $it" else "" }.first { t -> b.find("filament", t) == null }
        val o = JSONObject(from.toString()).put("name", title).put("filament_settings_id", JSONArray(listOf(title)))
        val word = Inside.trim(size); val at = o.optJSONObject(Findings.SIZES) ?: JSONObject().also { o.put(Findings.SIZES, it) }; val here = at.optJSONObject(word) ?: JSONObject().also { at.put(word, it) }
        found.forEach { (k, v) -> (if (k.startsWith("nozzle_temperature")) o else here).put(k, JSONArray(listOf(v))) }; trial?.let { Findings.add(o, it, word) }
        change(name, all.filter { it !== was } + o, title)
        return title
    }
    /** The filaments that were added or tuned in the app. These can be renamed and taken away. */
    fun added(name: String): Set<String> = mine(name).map { it.getString("name") }.toSet()
    /** What has been calibrated for [filament] with nozzles of this [size]. */
    fun done(name: String, filament: String, size: Double): Set<Trial> = mine(name).find { it.getString("name") == filament }?.let { Findings.done(it, Inside.trim(size)) }.orEmpty()
    /** Why a filament can't be called [title], or null. */
    fun taken(name: String, title: String): String? { val t = title.trim(); return if (t.isEmpty()) "Give it a name." else if (t.length > 80) "That name is too long." else if (bundles.value.find { it.name == name }?.filamentNames.orEmpty().any { it.equals(t, true) }) "There is already a filament with that name." else null }
    /** Adds a filament of the person's own, named [title], which starts out like [base]. Answers with its name, or null when that can't be. */
    @Synchronized fun add(name: String, title: String, base: String): String? { val t = title.trim(); if (taken(name, t) != null) return null
        val from = bundles.value.find { it.name == name }?.find("filament", base) ?: return null
        val o = JSONObject(from.toString()).put("name", t).put("filament_settings_id", JSONArray(listOf(t))).apply { remove(Findings.DONE) }
        change(name, mine(name) + o, t); return t }
    /** Gives one of the person's own filaments another name, everywhere it is used. */
    @Synchronized fun rename(name: String, old: String, title: String): String? { val t = title.trim(); if (t == old) return old; if (!t.equals(old, true) && taken(name, t) != null || t.isEmpty() || t.length > 80) return null
        val all = mine(name); val was = all.find { it.getString("name") == old } ?: return null; val mine = choice.value
        change(name, all.filter { it !== was } + JSONObject(was.toString()).put("name", t).put("filament_settings_id", JSONArray(listOf(t))), old, t)
        val e = prefs.edit(); for ((k, v) in prefs.all) if (k.startsWith("$SPOOL$name ") && v == old) e.putString(k, t).putString("when $k", "${Shared.now(prefs.getString("when $k", null)?.toLongOrNull() ?: 0)}")
        if (prefs.getString("filament of $name", null) == old) e.putString("filament of $name", t); e.apply()
        named.value.forEach { (k, x) -> if (x.filament == old && printerOf(name).let { it == null || it == k.substringBeforeLast('|') }) put(k.substringBeforeLast('|'), k.substringAfterLast('|').toInt(), Named(t, x.spool, Shared.now(x.at))) }
        choice.value = if (mine?.printer == name && mine.filament == old) mine.copy(filament = t) else last(mine?.printer); changes.value++; return t }
    /** Takes one of them away. */
    @Synchronized fun forget(name: String, filament: String) { change(name, mine(name).filter { it.getString("name") != filament }, filament); choice.value = last(choice.value?.printer) }
    @Volatile private var sizes = emptyMap<String, Double>()
    /** Has the presets [name] follow nozzles of this [size], or the ones they were made for when that isn't known. This may take a moment. */
    @Synchronized fun fit(name: String, size: Double?) {
        if (sizes[name] == size) return
        sizes = if (size == null) sizes - name else sizes + (name to size)
        val was = bundles.value.find { it.name == name }?.size; val now = load(); if (now.find { it.name == name }?.size == was) return
        bundles.value = now; if (choice.value?.printer == name) choice.value = last(name)
    }
    /** The sizes that differ from what the presets [b] are for. */
    private fun sized(b: PresetBundle, size: Double?): PresetBundle {
        if (size == null || resolver.size(b)?.let { kotlin.math.abs(it - size) < 0.01 } != false) return b
        ready[b.name]?.takeIf { b.first != null }?.let { all -> return all[Inside.trim(size)]?.with(mine(b.name)) ?: b }
        return runCatching { resolver.resize(b, size, prefs.getString("process of ${b.name}", null)) { more[it].orEmpty() } }.getOrDefault(b)
    }
    /** Which of the printers in [Repo] these presets are for, once that is known. */
    fun printerOf(preset: String) = prefs.getString("printer of $preset", null)
    fun link(preset: String, id: String) { if (printerOf(preset) != id) { prefs.edit().putString("printer of $preset", id).apply(); changes.value++ } }
    fun remember(printer: String, s: Slot, filament: String) = prefs.edit().apply { SpoolMatch.keys(s).forEach { val k = "$SPOOL$printer $it"; if (prefs.getString(k, null) != filament) { putString(k, filament); putString("when $k", "${Shared.now(prefs.getString("when $k", null)?.toLongOrNull() ?: 0)}"); changes.value++ } } }.apply()
    private val dir = File(ctx.filesDir, "slicing").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("slicing", Context.MODE_PRIVATE)
    private val resolver by lazy {
        fun asset(name: String) = ctx.assets.open("slicing/$name").bufferedReader().use { it.readText() }
        PresetResolver(EngineSettings(asset("settings.txt"))) { JSONObject(asset("$it.json")) }
    }
    /** The printers that come with the U1 edition, ready to use, by name and then by the size of the nozzles. The owner's own app has none: its presets are imported. */
    private val ready: Map<String, Map<String, PresetBundle>> by lazy { if (!BuildConfig.U1) emptyMap() else runCatching { org.json.JSONArray(ctx.assets.open("slicing/ready.json").bufferedReader().use { it.readText() }).objects().groupBy { it.getJSONObject("machine").getString("name").replace(SIZE, "") }.mapValues { (name, all) ->
        all.associate { o -> val size = Regex("\\((\\S+) nozzle").find(o.getJSONObject("machine").optString("inherits"))!!.groupValues[1]; o.getJSONObject("machine").put("name", name); size to PresetBundle(o, size = size.toDouble().takeIf { size != USUAL }) } } }.getOrDefault(emptyMap()) }
    /** For the owner's own app: the filaments offered besides those in an export, by the printer preset it builds on. */
    private val more by lazy { if (BuildConfig.U1) emptyMap() else runCatching { JSONObject(ctx.assets.open("slicing/more.json").bufferedReader().use { it.readText() }).getJSONObject("lists").let { l -> l.keys().asSequence().associateWith { l.getJSONArray(it).objects() } } }.getOrDefault(emptyMap()) }
    val bundles = MutableStateFlow(load()); val choice = MutableStateFlow(last(prefs.getString("printer", null)))

    private fun raw() = own().let { l -> l + ready.filterKeys { r -> l.none { it.name == r } }.mapNotNull { it.value[USUAL] } }.map { it.with(mine(it.name)) }
    private fun load() = raw().map { sized(it, sizes[it.name]) }
    private fun own() = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f -> runCatching { JSONObject(f.readText()).let { PresetBundle(it, more[it.getJSONObject("machine").optString("inherits")].orEmpty()) } }.getOrNull() }.sortedBy { it.name }

    /** Reads an export and keeps it, in place of an earlier one of the same printer. Throws [PresetTrouble]. */
    fun import(uri: Uri): String {
        val b = (ctx.contentResolver.openInputStream(uri) ?: throw PresetTrouble("Couldn't open the file.")).use(PresetBundle::read)
        val pair = Choice(b.name, b.processNames.first(), b.filamentNames.first())
        SliceProfile(resolver.flatten(b, pair.process, pair.filament).json.toString()).trouble?.let { throw PresetTrouble(it) }
        val before = runCatching { JSONObject(prefs.getString("export of ${b.name}", null)!!).optLong(Shared.AT) }.getOrDefault(0)
        val f = File(dir, Uri.encode(b.name) + ".json"); val new = File(dir, "new"); new.writeText(b.toString())
        if (!new.renameTo(f)) throw PresetTrouble("Couldn't save the presets on this phone.")
        exported(b.name, JSONObject().put("hash", Shared.hash(text(b))).put(Shared.AT, Shared.now(before))); changes.value++
        bundles.value = load(); choose(last(b.name)!!)
        return b.name
    }
    fun saved(): Pair<Map<String, *>, List<JSONObject>> = prefs.all to own().map { JSONObject(it.toString()) }
    /** Puts the presets of a backup in place of these. The new files are all written before an old one goes. */
    fun restore(all: Map<String, Any>, presets: List<PresetBundle>) {
        val files = presets.associateBy { Uri.encode(it.name) + ".json" }
        files.forEach { (name, b) -> val new = File(dir, "new"); new.writeText(b.toString()); if (!new.renameTo(File(dir, name))) throw java.io.IOException("the phone may be full") }
        dir.listFiles().orEmpty().forEach { if (it.name !in files) it.delete() }
        with(Backup) { prefs.replace(all) }; named.value = readNamed(); changes.value++; bundles.value = load(); choice.value = last(prefs.getString("printer", null))
    }
    fun last(printer: String?): Choice? {
        val b = bundles.value.find { it.name == printer } ?: bundles.value.find { it.name == printer?.replace(SIZE, "") } ?: bundles.value.firstOrNull() ?: return null
        fun kept(kind: String, names: List<String>, key: String = "$kind of ${b.name}") = prefs.getString(key, null)?.takeIf { it in names } ?: b.first?.str(kind)?.takeIf { it in names } ?: names.first()
        return Choice(b.name, kept("process", b.processNames.let { l -> listOfNotNull(b.start?.takeIf { it in l }) + l }, process(b)), kept("filament", b.filamentNames), prefs.getString("plate of ${b.name}", null)?.takeIf { it in PLATES })
    }
    /** Each size of nozzle has processes of its own. */
    private fun process(b: PresetBundle) = "process of ${b.name}" + b.size?.let { " at ${Inside.trim(it)}" }.orEmpty()
    fun choose(c: Choice) {
        prefs.edit().putString("printer", c.printer).putString(bundles.value.find { it.name == c.printer }?.let(::process) ?: "process of ${c.printer}", c.process).putString("filament of ${c.printer}", c.filament).putString("plate of ${c.printer}", c.plate).apply()
        choice.value = c
    }
    /** [filaments] has one for each nozzle, where they aren't all the chosen one. */
    fun flatten(c: Choice, filaments: List<String> = listOf(c.filament), heads: Heads? = null): Flat = resolver.flatten(bundles.value.find { it.name == c.printer } ?: throw PresetTrouble("That printer isn't here any more."), c.process, filaments, heads).also { f -> if (c.plate in plates(f.json)) f.json.put("curr_bed_type", c.plate) }

    companion object {
        private val SIZE = Regex(", 0\\.\\d mm nozzles$"); private const val USUAL = "0.4"
        private const val TUNED = "tuned of "; private const val STAMPS = "stamps of "; private const val AT = "loaded at "; private const val SPOOL = "spool of "
        private fun mark(s: Slot) = listOf(s.type, s.kind, s.vendor, s.color ?: "", s.spool).joinToString("|").uppercase()
        /** Orca's plates, and the setting that holds each one's temperature. */
        val PLATES = linkedMapOf("Textured PEI Plate" to "textured_plate_temp", "High Temp Plate" to "hot_plate_temp", "Cool Plate" to "cool_plate_temp", "Textured Cool Plate" to "textured_cool_plate_temp", "Engineering Plate" to "eng_plate_temp", "Supertack Plate" to "supertack_plate_temp")
        fun plateTemp(profile: JSONObject, plate: String) = profile.optJSONArray("${PLATES[plate]}_initial_layer").strings().firstOrNull()?.toDoubleOrNull()?.toInt() ?: 0
        /** The plates this filament may be printed on, or none when the printer has only one. As in Orca, 0 degrees means "not on this plate". */
        fun plates(profile: JSONObject) = if (profile.optString("support_multi_bed_types") != "1") emptyList() else PLATES.keys.filter { plateTemp(profile, it) > 0 || it == profile.optString("curr_bed_type") }
    }
}
