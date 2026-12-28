package app.printdeck

import org.json.JSONObject

/** What a U1 says about the feeder of one toolhead. Its [state] is Snapmaker's own word, such as "load_heating" (klippy/extras/filament_feed.py in u1-klipper). */
data class Feeder(
    val state: String, val error: String = OK,
    /** The step it was at when it failed. */
    val failedAt: String = "",
    /** Filament is in the feeder's opening. */
    val inserted: Boolean = false,
    /** The feeder is connected and feeds by itself, and the toolhead's own sensor is on. Without these the printer silently ignores "load". */
    val works: Boolean = true, val sensor: Boolean = true,
    val soft: Boolean = false,
) {
    /** It tried and gave up. */
    val failed get() = state.endsWith("_fail") && error != OK
    val loaded get() = state == "load_finish" && error == OK
    /** What it is doing right now, or null when it rests. */
    val doing: String? get() = STEPS.entries.firstOrNull { state.endsWith(it.key) }?.value.takeIf { RUNS.any(state::startsWith) }
    /** What went wrong the last time, in words, or null. */
    val trouble: String? get() = if (error == OK) null else (ERRORS[error] ?: "Something went wrong at the printer.") + (STEPS.entries.firstOrNull { failedAt.endsWith(it.key) }?.let { " It stopped at this step: ${it.value.lowercase()}." } ?: "")

    companion object {
        const val OK = "ok"; const val UNLOADED = "unload_finish" // stays until the filament is out of the feeder
        const val MACRO = "AUTO_FEEDING"
        private val RUNS = listOf("preload_", "load_", "unload_", "manual_sta_")
        private val STEPS = linkedMapOf("prepare_finish" to "Waiting at the printer", "prepare" to "Getting ready", "homing" to "Finding its position", "picking" to "Picking up the toolhead", "heating" to "Heating", "heat_finish" to "Hot enough",
            "feeding" to "Feeding filament", "extruding" to "Pushing filament through", "extrude_finish" to "Waiting at the printer", "flushing" to "Cleaning the nozzle", "flush_finish" to "Waiting at the printer", "doing" to "Pulling the filament out")
        private val ERRORS = mapOf("no_filament" to "The feeder has no filament.", "residual_filament" to "There is still filament in the toolhead.", "timeout" to "The filament didn't arrive in time.", "distance" to "The filament didn't arrive at the toolhead.",
            "motor_speed" to "The feeder's motor is stuck or slow.", "wheel_speed" to "The filament doesn't move. It may be tangled or slipping.", "move" to "The toolhead couldn't move.", "move_home" to "The printer couldn't find its position.",
            "move_switch" to "The toolhead couldn't be picked up.", "move_extrude" to "The filament doesn't go through the nozzle. It may be clogged.", "heat" to "The nozzle didn't get hot.")

        /** By toolhead number. */
        fun all(s: JSONObject): Map<Int, Feeder> {
            val soft = s.optJSONObject("print_task_config")?.optJSONArray("filament_soft")
            return s.keys().asSequence().filter { it.startsWith("filament_feed ") }.mapNotNull(s::optJSONObject).flatMap { side -> side.keys().asSequence().mapNotNull { k ->
                val n = k.removePrefix("extruder").toIntOrNull() ?: return@mapNotNull null; val f = side.optJSONObject(k) ?: return@mapNotNull null
                n to Feeder(f.str("channel_state"), f.str("channel_error").ifEmpty { OK }, f.str("channel_error_state"), f.optBoolean("filament_detected"), f.optBoolean("module_exist", true) && !f.optBoolean("disable_auto"),
                    s.optJSONObject("filament_motion_sensor e${n}_filament")?.optBoolean("enabled", true) ?: true, soft?.optBoolean(n) ?: false)
            } }.toMap()
        }
    }
}
