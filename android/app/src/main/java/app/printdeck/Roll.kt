package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** A spool as Spoolman, the person's own list of spools, has it. [left] is in grams, null if it can't tell. */
data class Roll(
    val id: Int, val name: String = "", val vendor: String = "", val material: String = "", val variant: String = "", val color: Int? = null,
    val left: Double? = null, val place: String = "", val lastUsed: String = "",
) {
    /** "Polymaker Matte PLA", or what else there is to call it by. */
    val title get() = "$vendor ${Filaments.name(material, variant)}".trim().ifEmpty { name.ifEmpty { "Spool $id" } }
    val grams get() = left?.let { "${Math.round(it.coerceAtLeast(0.0))} g" }

    companion object {
        /** The paxx12 firmware has this macro only while Spoolman is set up on the printer. */
        const val MACRO = "SET_SPOOL_ID"

        private fun text(o: JSONObject?, k: String) = o?.opt(k)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim().orEmpty()

        fun from(o: JSONObject): Roll? {
            val id = o.optInt("id").takeIf { it > 0 } ?: return null; val f = o.optJSONObject("filament")
            // Spoolman keeps extra fields as JSON inside a string: "\"Silk\"".
            val variant = text(f?.optJSONObject("extra"), "variant").let { v -> if (v.startsWith('"')) runCatching { JSONTokener(v).nextValue() as? String }.getOrNull().orEmpty().trim() else v }
            val colour = (text(f, "multi_color_hexes").split(',').firstOrNull { it.isNotBlank() } ?: text(f, "color_hex")).trim().removePrefix("#").take(6)
            return Roll(id, text(f, "name"), text(f?.optJSONObject("vendor"), "name"), text(f, "material"), variant, Tint.parse(colour).takeIf { colour.length == 6 },
                o.optDouble("remaining_weight").takeUnless { it.isNaN() }, text(o, "location"), text(o, "last_used"))
        }

        /** The spools in use, the last used first and empty ones at the end. */
        fun list(a: JSONArray) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filterNot { it.optBoolean("archived") }.mapNotNull(::from)
            .sortedWith(compareBy<Roll> { (it.left ?: 1.0) <= 0 }.thenByDescending { it.lastUsed }.thenByDescending { it.id })

        /** Every word has to be somewhere in it, so "matte red" finds a red matte one. */
        fun search(all: List<Roll>, find: String): List<Roll> {
            val words = find.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }; if (words.isEmpty()) return all
            return all.filter { r -> listOf(r.vendor, r.material, r.variant, r.name, r.place, "#${r.id}", r.color?.let(Filaments::colourName).orEmpty()).joinToString(" ").lowercase().let { t -> words.all { it in t } } }
        }

        /** The grams each nozzle prints of a file, by the nozzle from 0. Empty where the file doesn't say. */
        fun needs(m: Meta?, map: List<Int>): Map<Int, Double> {
            if (m == null || m.filamentG <= 0) return emptyMap()
            // How much of each is in grams or in millimetres, depending on the slicer, so it only serves to share out the total.
            val sum = m.used.filter { it > 0 }.sum()
            val each = if (sum > 0) m.used.withIndex().filter { it.value > 0 }.map { it.index to m.filamentG * it.value / sum } else if (m.materials.size == 1) listOf(0 to m.filamentG) else return emptyMap()
            return each.groupBy { (i, _) -> map.getOrElse(i) { i } }.mapValues { (_, l) -> l.sumOf { it.second } }
        }

        /** What to say where a spool may run out during this print, or null. Only ever a hint: people weigh differently, and so do spools. */
        fun short(m: Meta?, s: Spools?, rolls: Map<Int, Roll>): String? = s?.let {
            needs(m, s.map).toSortedMap().mapNotNull { (n, g) ->
                val slot = s.slots.getOrNull(n)?.takeIf { it.present && it.spool > 0 } ?: return@mapNotNull null; val r = rolls[slot.spool]; val left = r?.left ?: return@mapNotNull null
                if (g <= left) null else "Nozzle ${n + 1} needs about ${Math.round(g)} g, and Spoolman says its spool has ${r.grams} left."
            }.joinToString("\n").ifEmpty { null }
        }
    }
}
