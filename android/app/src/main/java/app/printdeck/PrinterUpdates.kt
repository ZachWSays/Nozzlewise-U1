package app.printdeck

import org.json.JSONObject

/** One thing on a printer that can be updated. [next] is the newer version, or null when it is up to date. */
data class Updatable(val name: String, val now: String, val next: String?, val trouble: String? = null)

/** What a printer's own updater says. It is only ever read here: installing is left to the printer's web interface, which shows what goes wrong. */
data class PrinterUpdates(val parts: List<Updatable>, val busy: Boolean = false) {
    val waiting get() = parts.count { it.next != null }

    companion object {
        fun from(o: JSONObject): PrinterUpdates {
            val all = o.optJSONObject("version_info") ?: JSONObject()
            return PrinterUpdates(all.keys().asSequence().mapNotNull { k -> all.optJSONObject(k)?.let { part(k, it) } }.sortedBy { it.next == null }.toList(), o.optBoolean("busy"))
        }

        private fun part(key: String, o: JSONObject): Updatable? {
            if (key == "system") { val n = o.optInt("package_count"); return Updatable("System packages", "", if (n > 0) "$n to update" else null) }
            val now = o.str("version"); val next = o.str("remote_version")
            val behind = if (o.has("commits_behind_count")) o.optInt("commits_behind_count") else o.optJSONArray("commits_behind")?.length() ?: 0
            val known = next.isNotEmpty() && next != "?"
            if (now.isEmpty() && !known) return null
            // Two commits can carry the same version, so the count goes first where there is one.
            val newer = behind > 0 || known && next != now && !o.has("commits_behind") && !o.has("commits_behind_count")
            val trouble = when {
                o.optBoolean("corrupt") -> "Its files are damaged"
                o.has("is_valid") && !o.optBoolean("is_valid") -> "Can't be updated as it is"
                o.optBoolean("is_dirty") -> "Changed by hand"
                !known && !newer -> "Couldn't be checked"
                else -> null
            }
            return Updatable(pretty(key), now, if (newer) next.takeIf { known && it != now } ?: "$behind newer change${if (behind == 1) "" else "s"}" else null, trouble)
        }
    }
}
