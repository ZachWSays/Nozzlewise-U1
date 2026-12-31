package app.printdeck

import org.json.JSONArray
import org.json.JSONObject

/** What a printer says is loaded at one nozzle. [type] is empty when nobody told it; [kind] is a variety such as "Matte". */
data class Slot(val type: String, val color: Int?, val present: Boolean = true, val kind: String = "", val vendor: String = "", /** Read from the spool's own tag. */ val tagged: Boolean = false,
    /** Its number in Spoolman, 0 without one. The printer then calls the filament [tagged] too. */ val spool: Int = 0) {
    val words get() = "$type $kind".trim()
    /** Such as "Silk PLA", with the brand if the printer knows one. */
    val title get() = "${vendor.takeUnless { it.equals(Filaments.GENERIC, true) }.orEmpty()} ${Filaments.name(type, kind)}".trim()
}

/** The Snapmaker U1's record of its spools, and which nozzle each filament of a file goes to. */
data class Spools(val slots: List<Slot>, val map: List<Int>) {
    /** With every filament of a file going to the nozzle of its own number, as [Moonraker.useNozzles] sets it. */
    fun straight() = if (slots.size > 1) copy(map = List(32) { it }) else this
    /** To be read back with [from]. */
    fun toJson(): JSONObject = JSONObject().put("filament_type", JSONArray(slots.map { it.type })).put("filament_sub_type", JSONArray(slots.map { it.kind })).put("filament_vendor", JSONArray(slots.map { it.vendor }))
        .put("filament_color_rgba", JSONArray(slots.map { s -> s.color?.let { "%06X".format(java.util.Locale.ROOT, it and 0xFFFFFF) }.orEmpty() })).put("filament_exist", JSONArray(slots.map { it.present })).put("filament_official", JSONArray(slots.map { it.tagged }))
        .put("filament_spool_id", JSONArray(slots.map { it.spool })).put("extruder_map_table", JSONArray(map))
    companion object {
        /** Every filament of a file goes through the one nozzle. */
        fun single(type: String, colour: Int? = null) = Spools(listOf(Slot(type, colour)), List(32) { 0 })

        fun from(o: JSONObject): Spools? {
            fun known(s: String) = s.trim().takeUnless { it.isEmpty() || it.equals("NONE", true) || it == "null" }.orEmpty()
            val types = o.optJSONArray("filament_type").strings().ifEmpty { return null }
            val sub = o.optJSONArray("filament_sub_type").strings(); val color = o.optJSONArray("filament_color_rgba").strings(); val vendor = o.optJSONArray("filament_vendor").strings()
            val there = o.optJSONArray("filament_exist"); val tag = o.optJSONArray("filament_official"); val rolls = o.optJSONArray("filament_spool_id")
            return Spools(types.mapIndexed { i, t ->
                val type = known(t); val kind = known(sub.getOrElse(i) { "" })
                // "PLA" with sub type "CF" is written the way slicers write it; names such as Basic or Matte don't change the material.
                val filled = type.isNotEmpty() && kind.uppercase() in setOf("CF", "GF")
                Slot(if (filled) "$type-$kind" else type, if (type.isEmpty()) null else color.getOrNull(i)?.take(6)?.let(Tint::parse), there?.optBoolean(i, true) ?: true, if (filled) "" else kind, known(vendor.getOrElse(i) { "" }), tag?.optBoolean(i) ?: false, rolls?.optInt(i) ?: 0)
            }, o.optJSONArray("extruder_map_table").doubles().map { it.toInt() })
        }
    }
}

/** A filament as the U1 records it. [kind] is a variety such as "Matte", empty for the plain one. */
data class Reel(val type: String, val kind: String = "") { val name get() = Filaments.name(type, kind) }

/** What a U1 nozzle can be set to. The printer keeps the words as they are and looks up its own settings by them. */
object Filaments {
    const val GENERIC = "Generic"
    data class Colour(val name: String, val rgb: Int)

    /** "Silk PLA" and "Support for PLA", but "TPU 95A" and "PETG HF", as Snapmaker's app has it. */
    fun name(type: String, kind: String) = when { kind.isEmpty() -> type; kind == "Support" -> "Support for $type"; type.isEmpty() -> kind; kind == "HF" || kind[0].isDigit() -> "$type $kind"; else -> "$kind $type" }

    /** The generic list of Snapmaker's app, like kinds together. The owner left out its brands: they are little more than names. */
    val all = listOf("PLA", "PLA|Silk", "PLA|Support", "PLA-CF", "PETG", "PETG|HF", "PETG-CF", "PCTG", "ABS", "ASA", "TPU|95A", "TPU|95A HF", "TPU|90A", "PVA", "BVOH", "HIPS", "PA", "PA-CF", "PC", "PE", "PE-CF", "PHA", "EVA")
        .map { x -> x.split('|').let { Reel(it[0], it.getOrElse(1) { "" }) } }

    /** What to tell the printer for a filament preset [name] for [material]: the entry of [all] nearest to it, as the printer knows no others. */
    fun reel(name: String, material: String): Reel {
        val family = FilamentCheck.family(material); fun has(vararg w: String) = w.any { Regex("(^|[^A-Z0-9])$it($|[^A-Z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(name) }
        val fibre = Regex("[- ](CF|GF)", RegexOption.IGNORE_CASE).containsMatchIn(material)
        val fast = has("HF", "Rapid", "High[- ]Flow", "High Speed")
        val type = listOf(material, if (fibre) "$family-CF" else family, family).find { t -> all.any { it.type == t } } ?: material
        val kind = when { type == "PLA" && has("Support", "Breakaway") -> "Support"; type == "PLA" && has("Silk") -> "Silk"; type == "PETG" && fast -> "HF"; type == "TPU" && has("90A") -> "90A"; type == "TPU" && fast -> "95A HF"; type == "TPU" -> "95A"; else -> "" }
        return Reel(type, kind)
    }

    /** Snapmaker's palette, in its order. */
    val colours = listOf("White" to 0xFFFFFF, "Light grey" to 0xE0E0E0, "Grey" to 0x8C9098, "Black" to 0x000000, "Brown" to 0x6F4A2F, "Cream" to 0xFEE3A1, "Gold" to 0xF4BF31, "Fluorescent yellow" to 0xF7F617,
        "Sage" to 0xBDC7A3, "Green" to 0x2C9E58, "Fluorescent green" to 0x38FE0F, "Dark green" to 0x1B5E20, "Light blue" to 0x8BD4ED, "Teal" to 0x4DB6AC, "Blue" to 0x1E88E5, "Navy" to 0x003474,
        "Lavender" to 0x6C5AB1, "Purple" to 0x8E24AA, "Magenta" to 0xD81B60, "Pink" to 0xF5597A, "Red" to 0xE82E1B, "Light pink" to 0xF4D5E1, "Orange" to 0xF58C0A, "Dark orange" to 0xE65100).map { Colour(it.first, it.second) }
    /** The one of [colours] that looks the same, if there is one. */
    fun colour(rgb: Int) = colours.map { c -> c to listOf(16, 8, 0).maxOf { Math.abs((c.rgb shr it and 255) - (rgb shr it and 255)) } }.minBy { it.second }.takeIf { it.second <= 10 }?.first
    fun colourName(rgb: Int) = colour(rgb)?.name ?: Tint.hex(rgb)
}

/** Compares the filament a file was sliced for with what is loaded. */
object FilamentCheck {
    sealed interface Result { val text: String }
    /** Everything the file uses is loaded where it expects it. */
    data class Match(override val text: String) : Result
    /** The printer or the file doesn't say enough to tell. */
    data class Unsure(override val text: String) : Result
    data class Wrong(override val text: String) : Result

    // Longer names first, so PETG isn't read as PET or PCTG as PC.
    private val FAMILIES = listOf("PCTG", "PETG", "HIPS", "BVOH", "PEBA", "PLA", "ABS", "ASA", "TPU", "TPE", "PVA", "PVB", "PET", "PPS", "PC", "PA", "PP", "PE")

    /** The plain material: "Generic PLA-CF", "PLA+" and "PLA" are all PLA, since they print at like temperatures. */
    fun family(s: String): String {
        val words = s.uppercase().split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        for (w in words) FAMILIES.firstOrNull { w.startsWith(it) }?.let { return it }
        return words.joinToString(" ")
    }

    /** Each filament the file really uses, by its number in the file. Null if that can't be told. */
    private fun needs(m: Meta): List<Pair<Int, String>>? {
        val used = m.used.indices.filter { m.used[it] > 0.0001 }
        if (used.isNotEmpty()) return used.map { it to (m.materials.getOrNull(it) ?: m.materials.singleOrNull() ?: return null) }
        return if (m.materials.isNotEmpty() && m.materials.map(::family).distinct().size == 1) listOf(0 to m.materials[0]) else null
    }

    fun check(m: Meta?, s: Spools?): Result {
        val needs = m?.let(::needs)?.filter { it.second.isNotBlank() }
        if (needs.isNullOrEmpty()) return Unsure("This file doesn't say which filament it needs, so check the spool yourself.")
        val names = needs.map { it.second }.distinct().joinToString(" and ")
        if (s == null) return Unsure("This file needs $names. Set what's loaded on the printer's page to have this checked for you.")
        val wrong = ArrayList<String>(); val unsure = ArrayList<String>()
        for ((tool, want) in needs) {
            val at = s.map.getOrElse(tool) { tool }
            val slot = s.slots.getOrNull(at)
            if (s.slots.size == 1 && slot != null) { if (family(slot.type) != family(want)) wrong += "This file needs $want, but ${slot.type} is loaded."; continue }
            when {
                slot == null -> unsure += "The printer doesn't say what's in nozzle ${at + 1}. This file needs $want."
                !slot.present -> wrong += "This file needs $want in nozzle ${at + 1}, but nothing is loaded there." + elsewhere(s, want, at)
                slot.type.isEmpty() -> unsure += "The printer doesn't say what's in nozzle ${at + 1}. This file needs $want."
                family(slot.type) != family(want) -> wrong += "This file needs $want in nozzle ${at + 1}, but ${slot.type} is loaded there." + elsewhere(s, want, at)
            }
        }
        return when {
            wrong.isNotEmpty() -> Wrong(wrong.distinct().joinToString("\n"))
            unsure.isNotEmpty() -> Unsure(unsure.distinct().joinToString("\n") + " Check the spool yourself.")
            else -> Match("Needs $names, and that's what is loaded.")
        }
    }

    private fun elsewhere(s: Spools, want: String, not: Int) =
        s.slots.withIndex().firstOrNull { (i, x) -> i != not && x.present && x.type.isNotEmpty() && family(x.type) == family(want) }?.let { " There is ${it.value.type} in nozzle ${it.index + 1}." }.orEmpty()
}

/** Finds a nozzle for each color of a model. */
object ColourMatch {
    private fun apart(a: Int, b: Int) = listOf(16 to 0.30, 8 to 0.59, 0 to 0.11).sumOf { (s, w) -> ((a shr s and 255) - (b shr s and 255)).let { w * it * it } }

    /** For each wanted color the nozzle, from 0, whose spool looks most like it. Each gets its own where there are enough; colors nobody knows get what is left. */
    fun nozzles(want: List<Int?>, slots: List<Slot>, count: Int): List<Int> {
        val there = (0 until count).filter { slots.getOrNull(it)?.present ?: slots.isEmpty() }.ifEmpty { (0 until count).toList() }
        fun cost(w: Int?, n: Int): Double { val c = slots.getOrNull(n)?.color; return if (w == null || c == null) 20_000.0 else apart(w, c) }
        if (want.size > there.size) return want.mapIndexed { i, w -> if (w == null) there[i % there.size] else there.minBy { cost(w, it) } }
        var best = there.take(want.size); var least = Double.MAX_VALUE
        fun go(left: List<Int>, so: List<Int>, sum: Double) { if (sum >= least) return; if (so.size == want.size) { least = sum; best = so } else for (n in left) go(left - n, so + n, sum + cost(want[so.size], n)) }
        go(there, emptyList(), 0.0); return best
    }
}

/** Finds the filament preset that goes with a loaded spool. */
object SpoolMatch {
    private val FIBRE = Regex("[- ](CF|GF)\\b", RegexOption.IGNORE_CASE)
    private fun words(s: String) = s.uppercase().split(Regex("[^A-Z0-9+]+")).filter { it.isNotEmpty() }.toSet()

    /** Whether something sliced for [type] may be printed with this spool. Fibre-filled ones need their own settings. */
    fun suits(slot: Slot, type: String) = slot.type.isNotEmpty() && FilamentCheck.family(slot.type) == FilamentCheck.family(type) && FIBRE.find(slot.type)?.groupValues?.get(1)?.uppercase() == FIBRE.find(type)?.groupValues?.get(1)?.uppercase()

    /**
     * [presets] maps each preset's name to its material. [before] is the one last used with this spool; without one, the name that
     * says most about the spool wins, then the one that names its color, then [now]. Null when none is for this material.
     */
    fun pick(slot: Slot, presets: Map<String, String>, before: String?, now: String): String? {
        val fit = presets.filterValues { suits(slot, it) }.keys
        if (before in fit) return before
        val known = words(slot.type) + words(slot.kind) + words(slot.vendor)
        fun says(n: String) = words(n).count { it in known || it.trimEnd('+') in known } // "PLA+" is a PLA
        val best = fit.maxOfOrNull(::says) ?: return null
        val level = fit.filter { says(it) == best }; val top = level.maxOf { colour(it, slot.color) }
        return level.filter { colour(it, slot.color) == top }.let { l -> l.find { it == now } ?: l.minWithOrNull(compareBy({ words(it).size }, { !it.startsWith("Generic ") })) }
    }

    /** As above, but the person's own presets, [mine], go before those that come with the app, unless one of these was used with this spool before. */
    fun pick(slot: Slot, presets: Map<String, String>, before: String?, now: String, mine: Set<String>): String? {
        if (before != null && before !in mine && suits(slot, presets[before].orEmpty())) return before
        return pick(slot, presets.filterKeys { it in mine }, before, now) ?: pick(slot, presets, before, now)
    }

    /** 1 when a preset's name has the spool's color in it, -1 when it has only other colors, 0 when it names none or the spool's is unknown. */
    fun colour(preset: String, rgb: Int?): Int {
        val named = words(preset).mapNotNull { w -> COLOURS.entries.find { w in it.value }?.key }
        return if (rgb == null || named.isEmpty()) 0 else if (named.any { it in names(rgb) }) 1 else -1
    }
    private val COLOURS = mapOf("black" to setOf("BLACK"), "white" to setOf("WHITE", "IVORY", "CREAM"), "grey" to setOf("GREY", "GRAY", "SILVER"), "red" to setOf("RED"), "orange" to setOf("ORANGE"),
        "brown" to setOf("BROWN", "BRONZE", "COPPER"), "yellow" to setOf("YELLOW", "GOLD"), "green" to setOf("GREEN", "OLIVE"), "cyan" to setOf("CYAN", "TEAL", "TURQUOISE"), "blue" to setOf("BLUE", "NAVY"),
        "purple" to setOf("PURPLE", "VIOLET", "LAVENDER"), "pink" to setOf("PINK", "MAGENTA"))
    /** What people may call a color. Neighbouring colors overlap, since a printer's list of colors is coarse. */
    private fun names(rgb: Int): Set<String> {
        val r = rgb shr 16 and 255; val g = rgb shr 8 and 255; val b = rgb and 255
        val max = maxOf(r, g, b); val span = max - minOf(r, g, b)
        val hue = when { span == 0 -> 0f; max == r -> 60f * (g - b) / span; max == g -> 120 + 60f * (b - r) / span; else -> 240 + 60f * (r - g) / span }.let { if (it < 0) it + 360 else it }
        return buildSet {
            if (max < 70) add("black"); if (max > 215 && span < 45) add("white"); if (span < 40 && max in 50..230) add("grey")
            if (span < 25 || max < 40) return@buildSet
            if (hue < 18 || hue > 340) add("red"); if (hue in 12f..45f) { if (max > 170) add("orange"); if (max < 220) add("brown") }
            if (hue in 40f..70f) add("yellow"); if (hue in 65f..170f) add("green"); if (hue in 160f..200f) add("cyan"); if (hue in 190f..255f) add("blue")
            if (hue in 250f..310f) add("purple"); if (hue in 295f..350f || (hue < 15 || hue > 340) && max > 200 && span < 150) add("pink")
        }
    }
    /** How a spool is remembered: with its color, then without. */
    fun keys(slot: Slot) = listOf(slot.type, slot.kind, slot.vendor).joinToString("|").uppercase().let { listOf("$it|${slot.color ?: ""}", it) }
}
