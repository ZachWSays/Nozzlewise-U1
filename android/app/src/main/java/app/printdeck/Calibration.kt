package app.printdeck

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException

/** How much a calibration asks of a person. The page is sorted by it, as the owner wished. */
enum class Effort(val title: String, val about: String) {
    Alone("Runs by itself", "Check the bed, start it and come back when it's done."),
    Partway("Needs you partway", "It stops and waits for you a few times. Stay near the printer."),
    Hands("Hands-on", "You do the work and the printer measures."),
}

/** The U1's calibrations, as Snapmaker's own firmware does them (u1-klipper). [plate] says what has to be on the bed at the start. */
enum class Calibration(val title: String, val effort: Effort, val takes: String, val why: String, val time: String, val before: String) {
    Level("Bed leveling", Effort.Alone, "About 8 minutes", "Measures the bed and makes up for its bumps and slopes.", "When first layers don't stick evenly, or after changing the plate.", "The steel plate has to be on the bed, clean and with nothing on it."),
    Flow("Flow calibration", Effort.Alone, "About 4 minutes a nozzle", "Finds the pressure advance that suits the loaded filament, for clean corners and seams.", "With a new filament, or after changing a nozzle.", "The nozzle gets hot and pushes out some filament. Keep the bed clear."),
    Shake("Vibration compensation", Effort.Alone, "About 5 minutes", "Finds how the printer shakes, to print without ripples next to corners.", "When walls show ripples, or after moving the printer.", "The printer shakes loudly. It has to stand firmly, with nothing on the bed."),
    Home("Home calibration", Effort.Alone, "About 3 minutes", "Measures again where the printer's corner is, which toolhead changes rely on.", "When toolheads are picked up badly, or the printer says that its home is unstable.", "A mounted toolhead is parked first. Keep the bed and the space above it clear."),
    Motor("Motor vibration compensation", Effort.Alone, "About 8 minutes", "Makes the motors run smoother and quieter.", "After a firmware update that brings it, or when fine patterns show in walls.", "The toolhead moves fast. Nothing may be on the bed."),
    Offsets("Toolhead offsets", Effort.Partway, "15 to 20 minutes", "Measures where the four nozzles are, so that their colours line up.", "When colours don't line up, or after changing a nozzle or toolhead.", "You'll wipe each hot nozzle with the brass brush, and take the steel plate off when asked. Start with the plate on and nothing on it."),
    Screws("Manual leveling", Effort.Hands, "10 to 20 minutes", "Levels the bed itself with the four yellow wheels under it. No tools needed.", "When the printer asks for it, or bed leveling can't make up for the slope.", "Start with the steel plate on and nothing on it. Keep your hands away while the printer moves."),
}

/** What a U1 says about calibrating. [main] is the number of its main state (machine_state_manager.py). */
data class Tuning(
    val main: Int = 0, val motor: Boolean = false, val motorState: String = "",
    /** Bed leveling: "preheating", "prescanning", "probing", "completed", "aborted", the point it is at and the seconds left to preheat. */
    val mesh: String = "", val point: Int = 0, val points: Int = 0, val warm: Int = 0,
    val offsets: String = "", val screws: String = "", val corner: Int = 0, /** How far this corner is off, in mm. */ val off: Double? = null, val near: Double = 0.025,
    /** The mounted toolhead's name in Klipper, and 0 when one is mounted, 1 when all are parked, 2 when it can't tell. */
    val head: String = "", val parked: Int? = null,
) {
    /** The calibration that the printer is in, whoever started it. */
    val running: Calibration? get() = STATES[main]
    /** Whether [Moonraker.endCalibration] can end it. The others end by themselves. */
    val ends get() = running in setOf(Calibration.Level, Calibration.Offsets, Calibration.Screws, Calibration.Home)

    companion object {
        private val STATES = mapOf(2 to Calibration.Offsets, 3 to Calibration.Level, 4 to Calibration.Flow, 5 to Calibration.Shake, 8 to Calibration.Screws, 13 to Calibration.Home, 14 to Calibration.Motor)
        private val WORDS = listOf("IDLE", "PRINTING", "XYZ_OFFSET_CALIBRATE", "BED_LEVELING", "FLOW_CALIBRATION", "SHAPER_CALIBRATE", "UPGRADING", "ABNORMAL", "SCREWS_TILT_ADJUST", "AUTO_LOAD", "AUTO_UNLOAD", "MANUAL_LOAD", "PARK_POINT_MANUAL_CALIBRATION", "HOMING_ORIGIN_CALIBRATION", "STEPPER_RESONANCE_CALIBRATE")
        /** What is asked for, as these say far more than is needed here. */
        val WANTED = mapOf("bed_mesh" to listOf("progress"), "stepper_resonance_calibrate" to listOf("state", "error"),
            "auto_screws_tilt_adjust" to listOf("probe_step", "current_point", "need_adjusted_z", "adjust_tolerance"), "extruder_offset_calibration" to listOf("calibration_step"))

        fun from(s: JSONObject): Tuning? {
            val main = s.optJSONObject("machine_state_manager")?.opt("main_state")?.toString()?.substringAfterLast('.') ?: return null
            val mesh = s.optJSONObject("bed_mesh")?.optJSONObject("progress") ?: JSONObject(); val wheels = s.optJSONObject("auto_screws_tilt_adjust") ?: JSONObject()
            val heads = s.optJSONObject("extruder")?.optJSONArray("real_extruder_stats")
            return Tuning(main.toIntOrNull() ?: WORDS.indexOf(main).coerceAtLeast(0), s.has("stepper_resonance_calibrate"), s.optJSONObject("stepper_resonance_calibrate")?.str("state").orEmpty(),
                mesh.str("probe_state"), mesh.optInt("current_point"), mesh.optInt("total_points"), mesh.optInt("preheat_remaining_time"),
                s.optJSONObject("extruder_offset_calibration")?.str("calibration_step").orEmpty(), wheels.str("probe_step"), wheels.optInt("current_point"), wheels.optDouble("need_adjusted_z").takeIf { !it.isNaN() }, wheels.optDouble("adjust_tolerance", 0.025),
                heads?.optString(0).orEmpty(), heads?.optInt(1, 2))
        }

        /** Where the four yellow wheels are, by the printer's number, seen from the front. */
        fun corner(n: Int) = when (n) { 1 -> "front left"; 2 -> "front right"; 3 -> "rear right"; 4 -> "rear left"; else -> "next" }
    }
}

/** Runs one calibration from start to end and says how far it is. Only ever made after the person said yes. */
class Calibrator(private val c: Moonraker, val what: Calibration, private val bed: Int = 60, private val nozzles: List<Int> = emptyList(), private val pace: Long = 1_000, private val patience: Long = 30 * 60_000) {
    /** What only a person can do. */
    sealed interface Ask {
        data class Wipe(val nozzle: Int) : Ask
        /** [again] when the printer still felt the plate. */
        data class PlateOff(val again: Boolean) : Ask
        /** The wheels. Which one, and how far off, is in [Tuning]. */
        data object Turn : Ask
    }
    data class At(val step: String, val ask: Ask? = null, /** Whether Stop does something soon. */ val stops: Boolean = false, val stopping: Boolean = false, val end: End? = null)
    data class End(val good: Boolean, val text: String, val stopped: Boolean = false)

    val at = MutableStateFlow(At("Checking the printer"))
    private val taps = Channel<Unit>(Channel.CONFLATED)
    /** It ended, but the printer may not be back to rest. Said even after Stop. */
    private class Loose(text: String) : Exception(text)
    private object Stopped : Exception() { private fun readResolve(): Any = Stopped }

    /** Stops as soon as the printer can. */
    fun stop() = at.update { if (it.end == null) it.copy(stopping = true) else it }
    /** The person did what was asked. Answers with why that doesn't count yet, or null. */
    suspend fun next(): String? {
        if (at.value.ask != Ask.Turn) { taps.trySend(Unit); return null }
        return try { c.press("auto_screws_tilt_adjust/next_point_adjust"); null } catch (e: ApiError) { "The printer is still measuring. Try again in a moment." } catch (e: IOException) { "Can't reach the printer. Try again." }
    }

    suspend fun run(): End {
        val end = try { work() }
            catch (e: CancellationException) { throw e }
            catch (e: Stopped) { End(false, "Nothing new was saved.", true) }
            catch (e: Loose) { End(false, e.message.orEmpty()) }
            catch (e: ApiError) { if (at.value.stopping) End(false, "Nothing new was saved.", true) else End(false, e.message ?: "The printer refused.") }
            catch (e: Unauthorized) { End(false, "The printer refused this phone") }
            catch (e: IOException) { End(false, LOST) }
        at.update { At(it.step, end = end) }
        return end
    }

    private suspend fun work(): End {
        c.poll().noCalibration(what, nozzles)?.let { return End(false, it) }
        return when (what) { Calibration.Level -> level(); Calibration.Flow -> flow(); Calibration.Shake -> shake(); Calibration.Home -> home(); Calibration.Motor -> motor(); Calibration.Offsets -> offsets(); Calibration.Screws -> screws() }
    }

    private fun say(step: String, stops: Boolean = false, ask: Ask? = null) { at.update { it.copy(step = step, stops = stops, ask = ask) }; check() }
    private fun check() { if (at.value.stopping) throw Stopped }
    private suspend fun tuning() = c.poll().tuning ?: Tuning()

    /** Runs [script]. While it runs, Stop goes to [abort], again and again until it takes, but only while [now] says that the printer listens. */
    private suspend fun act(script: String, abort: String, now: (Tuning) -> Boolean) = coroutineScope {
        val watch = launch { at.first { it.stopping }; while (true) { try { if (now(tuning())) c.press(abort) } catch (e: IOException) { }; delay(pace) } }
        try { c.act(script) } finally { watch.cancel() }
    }
    /** What has to happen however it ends. Says so when it didn't. */
    private suspend fun <T> closing(script: String, warn: String, body: suspend () -> T): T {
        var failed: Exception? = null
        try { return body() } catch (e: Exception) { failed = e; throw e } finally {
            withContext(NonCancellable) { try { c.act(script) } catch (e: IOException) {
                // The printer refuses this when it has ended by itself already.
                val rests = e is ApiError && try { c.poll().tuning?.main == 0 } catch (x: IOException) { false }
                if (!rests) throw Loose(listOfNotNull((failed as? ApiError)?.message, warn).joinToString(" "))
            } }
        }
    }
    /** Waits for the person. A hot nozzle shouldn't wait for ever. */
    private suspend fun ask(step: String, what: Ask) {
        while (taps.tryReceive().isSuccess) { }
        say(step, true, what); coroutineScope {
            val stop = launch { at.first { it.stopping } }
            val went = withTimeoutOrNull(patience) { select { taps.onReceive { }; stop.onJoin { } }; true }; stop.cancel()
            check(); if (went == null) throw ApiError(0, "It waited half an hour for you, so it was ended.")
        }
    }

    private suspend fun level(): End = closing("M140 S0", "The bed may still be heating. Look at the printer.") {
        say("Finding its position", true); c.act("M140 S$bed\nG28"); say("Heating the bed to $bed°", true)
        val warm = withTimeoutOrNull(HEAT) { while (true) { val b = c.poll().heaters.find { it.name == "heater_bed" } ?: throw ApiError(0, "The printer doesn't say how warm its bed is."); check()
            if (b.target < bed - 1) throw ApiError(0, "Someone changed the bed's temperature meanwhile, so it was ended."); if (b.temp >= bed - 1) break; delay(pace) } }
        if (warm == null) throw ApiError(0, "The bed didn't get to $bed° in half an hour.")
        say("Measuring the bed", true); act("BED_MESH_CALIBRATE", "bed_mesh/abort_probe_mesh") { it.mesh in setOf("preheating", "prescanning", "probing") }
        if (tuning().mesh == "aborted") { check(); throw ApiError(0, "It was stopped at the printer.") }
        End(true, "The bed is measured and saved.")
    }

    private suspend fun flow(): End {
        val done = ArrayList<String>(); var bad = false
        for (n in nozzles) {
            if (at.value.stopping) return End(false, (done + "Stopped before nozzle ${n + 1}.").joinToString("\n"), true)
            at.update { it.copy(step = "Tuning nozzle ${n + 1}", stops = nozzles.last() != n) }
            val lines = try { c.act("T$n A0\nFLOW_CALIBRATE") } catch (e: ApiError) { throw ApiError(e.code, (done + "Nozzle ${n + 1}: ${e.message}").joinToString("\n")) }
            val got = lines.firstNotNullOfOrNull { GOT.find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
            if (got == null) bad = true
            done += if (got != null) "Nozzle ${n + 1}: ${"%.4f".format(java.util.Locale.US, got)}" else if (lines.any { "use default value" in it }) "Nozzle ${n + 1}: the result made no sense, so the printer uses its usual value for this filament." else "Nozzle ${n + 1}: the printer couldn't measure it."
        }
        return End(!bad, done.joinToString("\n"))
    }

    private suspend fun shake(): End { say("Testing how it shakes"); c.act("SHAPER_CALIBRATE"); return End(true, "Measured and saved.") }

    private suspend fun home(): End {
        var t = tuning()
        if (t.parked == 0) { say("Parking the toolhead", true); c.act("PARK_${t.head.uppercase()}"); t = tuning() }
        if (t.parked != 1) throw ApiError(0, "Every toolhead has to be parked for this, and the printer doesn't see all four in their places. Look at them first.")
        say("Finding its corner")
        closing("EXIT_HOMING_ORIGIN_CALIBRATION", "The printer may still think it's calibrating. Look at its screen.") { c.act("ENTER_HOMING_ORIGIN_CALIBRATION"); c.act("G28 X Y FORCE_CALIBRATION 1") }
        return End(true, "Measured and saved.")
    }

    private suspend fun motor(): End {
        say("Measuring the motors"); c.act("STEPPER_RESONANCE_FACTORY_CALIBRATE")
        return if (tuning().motorState == "failed") End(false, "The printer couldn't measure its motors. Look at its screen.") else End(true, "Measured and saved.")
    }

    private suspend fun offsets(): End = closing("EXTRUDER_OFFSET_ACTION_EXIT", "It couldn't be ended properly, so nozzles and bed may still be hot. Look at the printer.") {
        fun tool(n: Int) = "TOOL_ID=T$n"
        say("Heating and finding its position", true); c.act("EXTRUDER_OFFSET_ACTION_PRESTART")
        for (n in 0..3) {
            say("Heating nozzle ${n + 1}", true); c.act("EXTRUDER_OFFSET_ACTION_HEAT ${tool(n)}")
            say("Cleaning nozzle ${n + 1}", true); c.act("EXTRUDER_OFFSET_ACTION_AUTO_CLEAN ${tool(n)} SAFE_MOVE_Y_POS=250")
            say("Bringing nozzle ${n + 1} to the front", true); c.act("EXTRUDER_OFFSET_ACTION_MANUAL_CLEAN ${tool(n)}")
            ask("Wipe nozzle ${n + 1}", Ask.Wipe(n))
            say("Cooling nozzle ${n + 1}", true); c.act("EXTRUDER_OFFSET_ACTION_WAIT_COOL ${tool(n)} TEMP=140")
        }
        var again = false
        while (true) {
            ask("Take the steel plate off", Ask.PlateOff(again)); say("Checking that the plate is off", true)
            try { c.act("EXTRUDER_OFFSET_ACTION_DETECT_PLATE PRESENCE=0"); break } catch (e: ApiError) { if ("not been removed" !in e.message.orEmpty()) throw e; again = true }
        }
        for (n in 0..3) {
            say("Measuring nozzle ${n + 1}", true); act("EXTRUDER_OFFSET_ACTION_PROBE_CALIBRATE ${tool(n)}", "extruder_offset_calibration/probe_abort") { it.offsets.endsWith("_calibrating") }
            val went = tuning().offsets; if (went == "calibration_completed") break // saved, even when Stop came in just then
            check(); if (went.endsWith("_incomplete")) throw ApiError(0, "Nozzle ${n + 1} wasn't measured to the end, so nothing was saved.")
        }
        if (tuning().offsets != "calibration_completed") throw ApiError(0, "The printer didn't get a result for every nozzle, so nothing was saved.")
        End(true, "All four nozzles are measured and saved. Put the steel plate back on before you print.")
    }

    private suspend fun screws(): End = closing("AUTO_SCREWS_TILT_ADJUST_EXIT", "The printer may still think it's calibrating. Look at its screen.") {
        val path = "auto_screws_tilt_adjust/abort_screws_adjust"
        suspend fun ended(): End? = when (tuning().screws) { "adjust_complete" -> End(true, "The bed is level."); "adjust_aborted" -> { check(); throw ApiError(0, "It was stopped at the printer.") }; else -> null }
        say("Getting ready", true); c.act("AUTO_SCREWS_TILT_ADJUST_ENTRY"); say("Finding its position", true); c.act("AUTO_SCREWS_TILT_ADJUST_HOMING")
        say("Checking the steel plate", true); c.act("AUTO_SCREWS_TILT_ADJUST_DETECT_PLATE"); say("Measuring the four corners", true); c.act("AUTO_SCREWS_TILT_ADJUST_RESET_TO_INITIAL")
        act("AUTO_SCREWS_TILT_ADJUST_PROBE_REFERENCE_POINTS", path) { true }
        ended()?.let { return@closing it.copy(text = "The bed is level already. There was nothing to turn.") }
        say("Turn the wheel", true, Ask.Turn); act("AUTO_SCREWS_TILT_ADJUST_MANUAL_TUNING", path) { true }
        at.update { it.copy(ask = null) }; ended()?.let { it.copy(text = "${it.text} Now run Bed leveling, for what is left.") } ?: throw ApiError(0, "The printer didn't finish. Look at its screen.")
    }

    companion object {
        const val LOST = "Lost touch with the printer. It may carry on by itself, so look at its screen."
        private const val HEAT = 30 * 60_000L
        private val GOT = Regex("""Got pressure advance:\s*([\d.]+)""")
        /** Bed temperatures to measure at, by what they are for. A warm bed has another shape than a cold one. */
        val BEDS = listOf("PLA" to 60, "PETG" to 80, "ABS, ASA" to 100)
        /** How far off a corner is, in words. */
        fun turn(t: Tuning): String = t.off.let { o -> when { o == null -> "Measuring"; Math.abs(o) <= t.near -> "Level enough"; o > 0 -> "Turn clockwise"; else -> "Turn counterclockwise" } }
        /** How far it is, for what takes long. */
        fun words(t: Tuning): String? = when {
            t.main == 3 && t.mesh == "preheating" && t.warm > 0 -> "Letting the bed settle, ${t.warm} s left"
            t.main == 3 && t.mesh == "prescanning" -> "Checking the corners"
            t.main == 3 && t.mesh == "probing" && t.points > 0 -> "Point ${t.point} of ${t.points}"
            t.screws == "adjust_verify" -> "Checking all four corners"
            else -> null
        }
    }
}
