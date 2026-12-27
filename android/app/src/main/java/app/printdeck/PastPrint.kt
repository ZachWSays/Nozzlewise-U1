package app.printdeck

import org.json.JSONObject

data class Totals(val prints: Int, val seconds: Double, val filamentMm: Double)

/** One print from Moonraker's history. [grams] is null when the file didn't say what a whole print weighs. */
data class PastPrint(val id: String, val file: String, val status: String, val began: Double, val seconds: Double, val filamentMm: Double, val grams: Double?, val meta: Meta?) {
    val good get() = status == "completed"
    val words get() = when (status) {
        "completed" -> "Finished"; "cancelled" -> "Cancelled"; "in_progress" -> "Printing"; "error" -> "Failed"
        "klippy_shutdown", "klippy_disconnect" -> "Klipper stopped"; "server_exit", "interrupted" -> "Interrupted"; else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
    companion object {
        fun from(o: JSONObject): PastPrint {
            val file = o.str("filename"); val m = o.optJSONObject("metadata")?.let { Meta.from(it, file) }; val used = o.num("filament_used")
            // The weight is for the whole file, and a print that was stopped used only part of that.
            val grams = m?.takeIf { it.filamentG > 0 && it.filamentMm > 0 && used > 0 }?.let { it.filamentG * (used / it.filamentMm).coerceAtMost(1.5) }
            // Without the file, its picture is gone too.
            return PastPrint(o.str("job_id"), file, o.str("status"), o.num("start_time"), o.num("print_duration"), used, grams, m?.takeIf { o.optBoolean("exists", true) })
        }
    }
}
