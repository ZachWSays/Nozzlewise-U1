package app.printdeck

import org.json.JSONObject

/** A job around the printer that comes back after so many hours of printing. [since] is what the printer's own count said when it was last done. */
data class Care(val name: String, val every: Int, val since: Double, val told: Boolean = false) {
    fun left(hours: Double) = every - (hours - since)
    fun due(hours: Double) = left(hours) <= 0
    fun toJson(): JSONObject = JSONObject().put("name", name).put("every", every).put("since", since).put("told", told)

    companion object {
        fun from(o: JSONObject) = Care(o.getString("name"), o.getInt("every").coerceAtLeast(1), o.num("since"), o.optBoolean("told"))
        /** Only places to start: how often is up to the maker's manual and the owner. */
        val ideas = listOf("Clean and grease the rails" to 300, "Check the belts" to 300, "Check the nozzles for wear" to 400, "Clean the fans" to 200, "Wash the build plate" to 50)

        /** The jobs after the printer said how long it has printed, and which of them are due that the owner hasn't been told about. */
        fun check(all: List<Care>, hours: Double): Pair<List<Care>, List<Care>> {
            // Less than before means that the printer's history was cleared, so counting starts from there.
            val now = all.map { if (it.since > hours) it.copy(since = hours) else it }; val new = now.filter { it.due(hours) && !it.told }
            return now.map { if (it in new) it.copy(told = true) else it } to new
        }
    }
}
