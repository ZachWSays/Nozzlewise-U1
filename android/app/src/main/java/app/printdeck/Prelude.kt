package app.printdeck

import org.json.JSONObject

/** What a U1 does before and during the next print. It forgets all three after every print, so they are sent each time. */
data class Prelude(val level: Boolean = true, val flow: Boolean = false, val film: Boolean = false) {
    val saved get() = listOf(level, flow, film).joinToString("") { if (it) "1" else "0" }

    /** [used] are the nozzles to tune: the start code skips the ones that aren't marked. [all] also when a nozzle was left out before. */
    fun script(used: Set<Int>?, all: Boolean) = (if (flow && used != null) "SET_PRINT_USED_EXTRUDERS EXTRUDERS=${used.sorted().joinToString(",")}\n" else "") +
        "SET_PRINT_PREFERENCES BED_LEVEL=${bit(level)} FLOW_CALIBRATE=${bit(flow)} TIME_LAPSE_CAMERA=${bit(film)}" + if (flow && all) " FLOW_CALIBRATE_EXTRUDERS=0,1,2,3" else ""

    /** What the printer holds now. */
    data class State(val now: Prelude, /** Nozzles that are left out of the tuning. */ val spared: List<Int>, val used: List<Int>)

    companion object {
        private fun bit(b: Boolean) = if (b) 1 else 0
        fun read(s: String?) = s?.takeIf { it.length == 3 }?.let { Prelude(it[0] == '1', it[1] == '1', it[2] == '1') } ?: Prelude()

        /** Null for a printer that doesn't have these. */
        fun from(o: JSONObject): State? {
            if (listOf("auto_bed_leveling", "flow_calibrate", "time_lapse_camera").any { !o.has(it) }) return null
            fun where(k: String, v: Boolean) = o.optJSONArray(k)?.let { a -> (0 until a.length()).filter { a.optBoolean(it) == v } }.orEmpty()
            return State(Prelude(o.optBoolean("auto_bed_leveling"), o.optBoolean("flow_calibrate"), o.optBoolean("time_lapse_camera")), where("flow_calib_extruders", false), where("extruders_used", true))
        }

        /** The nozzles a file prints with, or null if it doesn't say. */
        fun nozzles(m: Meta?, s: Spools?): Set<Int>? = m?.used?.indices?.filter { m.used[it] > 0.0001 }?.map { s?.map?.getOrNull(it) ?: it }?.toSet()?.ifEmpty { null }

        /** Why the flow can't be tuned for this print, or null when it can. The printer would stop with an error at a nozzle it knows nothing about. */
        fun noFlow(used: Set<Int>?, s: Spools?): String? {
            if (used == null) return "This file doesn't say which nozzles it uses."
            val bare = used.filter { s?.slots?.getOrNull(it)?.type.isNullOrEmpty() }.toSet()
            return if (bare.isEmpty()) null else "Set the filament for ${app.printdeck.ui.nozzleWords(bare)} first."
        }
    }
}
