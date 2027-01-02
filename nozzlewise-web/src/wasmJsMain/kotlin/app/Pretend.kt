package app.printdeck

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** A print that the pretend printer has. [grams] are by filament of the file. samples.py makes them. */
class Sample(o: JSONObject) {
    val path = o.getString("path"); val file = o.getString("file"); val picture = "$file.png"; val seconds = o.getDouble("seconds"); val height = o.getDouble("height"); val layers = o.getInt("layers"); val size = o.getLong("size"); val added = System.currentTimeMillis() / 1000.0 - 86_400 * o.getDouble("days")
    val grams = o.getJSONArray("grams").let { a -> List(a.length()) { a.getDouble(it) } }; private val types = o.getJSONArray("types").let { a -> List(a.length()) { a.getString(it) } }; private val colours = o.getJSONArray("colours").let { a -> List(a.length()) { a.getString(it) } }
    val parts = o.getJSONArray("parts").let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.getString(0) to it.getJSONArray(1) } } }
    fun meta(): JSONObject = JSONObject().put("estimated_time", seconds).put("layer_count", layers).put("gcode_start_byte", 0).put("gcode_end_byte", size).put("layer_height", 0.2).put("first_layer_height", 0.2).put("object_height", height)
        .put("filament_weight_total", grams.sum()).put("filament_total", grams.sum() * 335).put("filament_weight", JSONArray(grams)).put("filament_type", types.joinToString(";")).put("filament_colour", colours.joinToString(";"))
        .put("nozzle_diameter_list", JSONArray(List(4) { 0.4 })).put("modified", added).put("size", size).put("thumbnails", JSONArray(listOf(JSONObject().put("width", 300).put("relative_path", picture))))

    companion object { var all = emptyList<Sample>()
        /** What was sliced here in the page. Its picture is kept under a name of its own. */
        fun of(name: String, s: Sliced, made: Toolpath, picture: ByteArray?, copies: List<Copy>, slots: List<Slot>): Sample {
            val file = "made/$name"; picture?.let { Web.give("$file.png", it) }; val n = slots.size
            return Sample(JSONObject().put("path", name).put("file", file).put("seconds", s.seconds).put("height", made.heights.max().toDouble()).put("layers", made.layers).put("size", made.total * 30L).put("days", 0).put("grams", JSONArray(List(n) { s.each.getOrNull(it) ?: 0.0 })).put("types", JSONArray(slots.map { it.type }))
                .put("colours", JSONArray(slots.map { Tint.hex(it.color ?: 0x808080) })).put("parts", JSONArray(copies.map { c -> JSONArray(listOf(c.name, JSONArray(c.outline.map { JSONArray(listOf(it.first, it.second)) }))) })))
        }
        suspend fun read() { val a = JSONArray(Web.bytes("prints/samples.json").decodeToString()); all = List(a.length()) { Sample(a.getJSONObject(it)) } } }
}

/** The way a print goes, once the 3D view has read it, so the pretend nozzle really follows it. */
class Way(val path: Toolpath) {
    private val far = FloatArray(path.total + 1).also { f -> for (i in 0 until path.total) f[i + 1] = f[i] + hypot((path.end(i, 2) - path.end(i, 0)).toDouble(), (path.end(i, 3) - path.end(i, 1)).toDouble()).toFloat() }
    val long get() = far.last().toDouble()
    /** Line and how far along it, [part] of the whole print in. */
    fun at(part: Double): Pair<Int, Float> { val want = (part * long).toFloat(); val n = far.toList0(want); val l = far[n + 1] - far[n]; return n to if (l > 0) ((want - far[n]) / l).coerceIn(0f, 1f) else 1f }
    private fun FloatArray.toList0(v: Float): Int { var a = 0; var b = size - 2; while (a < b) { val m = (a + b + 1) ushr 1; if (this[m] <= v) a = m else b = m - 1 }; return a }
}

/**
 * A Snapmaker U1 that isn't there. It answers in the same words as a real one, so the app reads it the same way. Prints go [FAST] times as
 * fast as they would, heating nearly so, and nothing leaves the page.
 */
class Pretend {
    private val now get() = System.currentTimeMillis() / 1000.0
    val files = ArrayList(Sample.all)
    /** Puts a visitor's own file on the printer. The sample print that was running makes room, or they would have to cancel it first. True when it did. */
    fun take(s: Sample, made: Toolpath): Boolean { val room = busy && Sample.all.any { it === file }; if (room) { done = 1.0; end("complete") }; files.removeAll { it.path == s.path }; files += s; ways[s.path] = Way(made); return room }
    fun find(path: String) = files.find { it.path == path }

    val slots = arrayListOf(Slot("PETG", 0x1E1E20, true, "", "Generic"), Slot("PLA", 0xF2F2F0, true, "", "Generic"), Slot("PLA", 0xD6262B, true, "", "Generic"), Slot("PLA", 0x1D3FC4, true, "", "Generic"))
    val high = arrayListOf(false, false, false, false); val wide = arrayListOf(0.4, 0.4, 0.4, 0.4)
    var route = (0..31).toList(); var used = setOf(0); var prelude = Prelude()
    var light = listOf(0.0, 0.0, 0.0, 1.0); var filter = true; var inner = 0.4; var exhaust = 0.0
    private val temps = arrayListOf(33.0, 32.0, 32.0, 31.0); private val goals = arrayListOf(0.0, 0.0, 0.0, 0.0); private var bed = 31.0; private var bedGoal = 0.0
    private var state = "standby"; private var file: Sample? = null; private var done = 0.0; private var ready = true; private var warm = 0.0
    private var speed = 1.0; private var flow = 1.0; private var fan = 0.0; private var lift = 0.0; private var tool = 0; private var homed = ""; private var at = arrayListOf(135.0, 135.0, 60.0); private var rel = false
    private val skipped = ArrayList<String>(); private var halted = false; private var starting = 0.0
    private val feeders = List(4) { "load_finish" }.toMutableList()
    val said = ArrayList<ConsoleLine>()
    val busy get() = state == "printing" || state == "paused"
    private fun say(t: String, command: Boolean = false) { said += ConsoleLine(t, command, now); while (said.size > 150) said.removeAt(0) }

    init { say("// Klipper state: Ready"); say("// This printer is only pretend. Try M105, G28 or a temperature."); start("Patchwork_ball.gcode"); done = 0.43; ready = true; homed = "xyz"; fan = 1.0; goals.indices.forEach { temps[it] = goals[it].coerceAtLeast(temps[it]) }; bed = bedGoal }

    val ways = HashMap<String, Way>(); private var watched = 0.0; private var ticked = now
    /** Slower while someone looks at the nozzle, or it would only flicker about. */
    private val pace get() = if (now - watched < 2) 4.0 else FAST
    /** Lets time go by up to now. */
    fun catchUp() { val t = now; tick((t - ticked).coerceIn(0.0, 30.0)); ticked = t }
    /** Where the nozzle is. Like a real printer it has read a little further. */
    fun motion(): Motion { catchUp(); watched = now; val f = file; val w = f?.let { ways[it.path] }; val v = if (w == null || state != "printing" || !ready) 0.0 else w.long / f.seconds * pace * speed
        return Motion(now, at[0], at[1], at[2], v, if (w == null) 0 else w.path.ends[w.at((done + 1.0 * pace / f.seconds).coerceAtMost(1.0)).first].toLong(), tool) }

    /** Lets [dt] seconds go by. */
    fun tick(dt: Double) {
        if (halted) { if (starting > 0) { starting -= dt; if (starting <= 0) { halted = false; say("// Klipper state: Ready") } }; return }
        fun near(t: Double, goal: Double, up: Double) = (if (goal > 0) goal else 27.0).let { g -> if (g > t) minOf(g, t + up * dt) else g + (t - g) * exp(-dt / 25) }
        temps.indices.forEach { temps[it] = near(temps[it], goals[it], 22.0) }; bed = near(bed, bedGoal, 6.0)
        val f = file ?: return
        if (state != "printing") return
        if (!ready) { warm += dt; if (warm > 4 && temps[tool] > goals[tool] - 2 && bed > bedGoal - 2) { ready = true; homed = "xyz"; fan = 1.0; say("// Bed leveled, printing ${f.path}") }; return }
        done += dt * pace * speed / f.seconds
        val on = f.grams.indices.filter { f.grams[it] > 0 }.map { route[it] }; val layer = (done * f.layers).toInt()
        ways[f.path]?.let { w -> val (i, p) = w.at(done.coerceAtMost(1.0)); tool = route[w.path.tool(i)]; at = arrayListOf(w.path.end(i, 0) + (w.path.end(i, 2) - w.path.end(i, 0)) * p.toDouble(), w.path.end(i, 1) + (w.path.end(i, 3) - w.path.end(i, 1)) * p.toDouble(), w.path.top(i).toDouble()) } ?: run {
        tool = on[layer / 3 % on.size]
        val a = now * 2.2; at = arrayListOf(135 + 30 * cos(a), 135 + 30 * sin(a * 1.3), (layer + 1) * 0.2) }
        if (done >= 1) end("complete")
    }

    fun start(path: String) {
        val f = find(path) ?: throw ApiError(404, "That file isn't on the printer any more.")
        file = f; state = "printing"; done = 0.0; ready = false; warm = 0.0; skipped.clear(); speed = 1.0; flow = 1.0; lift = 0.0
        val on = f.grams.indices.filter { f.grams[it] > 0 }.map { route[it] }; used = on.toSet(); tool = on.first()
        goals.indices.forEach { goals[it] = if (it in on) hot(slots[it].type) else 0.0 }; bedGoal = if (slots[tool].type.startsWith("PLA")) 60.0 else 75.0
        say("SDCARD_PRINT_FILE FILENAME=\"$path\"", true); say("// Heating and leveling the bed")
    }
    private fun hot(t: String) = when { t.startsWith("PLA") -> 220.0; t.startsWith("PETG") || t.startsWith("PCTG") -> 250.0; t.startsWith("TPU") -> 230.0; else -> 260.0 }
    fun hold(on: Boolean) { if (on && state == "printing") { state = "paused"; say("PAUSE", true) } else if (!on && state == "paused") { state = "printing"; say("RESUME", true) } }
    fun end(how: String) { state = how; goals.indices.forEach { goals[it] = 0.0 }; bedGoal = 0.0; fan = 0.0; route = (0..31).toList(); say(if (how == "complete") "// Done printing file" else "CANCEL_PRINT", how != "complete"); at[2] = at[2].coerceAtLeast(60.0) }
    fun stop() { if (busy) state = "error"; file = null; halted = true; starting = 0.0; homed = ""; goals.indices.forEach { goals[it] = 0.0 }; bedGoal = 0.0; fan = 0.0; say("M112", true); say("!! Shutdown due to emergency stop") }
    fun restart() { if (busy) end("cancelled"); halted = true; state = "standby"; file = null; starting = 3.0; homed = ""; goals.indices.forEach { goals[it] = 0.0 }; bedGoal = 0.0; say("FIRMWARE_RESTART", true) }
    fun skip(part: String) { if (part !in skipped) skipped += part; say("EXCLUDE_OBJECT NAME=$part", true) }

    suspend fun feed(n: Int, load: Boolean): String? {
        for (s in if (load) listOf("load_homing", "load_heating", "load_feeding", "load_extruding", "load_flushing") else listOf("unload_homing", "unload_heating", "unload_doing")) { feeders[n] = s; goals[n] = 240.0; temps[n] = maxOf(temps[n], 160.0); delay(1600) }
        goals[n] = 0.0; feeders[n] = if (load) "load_finish" else "wait"; slots[n] = slots[n].copy(present = load); return null
    }

    /** What is typed in the console or sent by a button. */
    fun run(script: String) = script.split('\n').map(String::trim).filter(String::isNotEmpty).forEach { l ->
        say(l, true); if (halted) { say("!! Klipper is stopped. Restart it first."); return@forEach }
        val w = l.uppercase().split(' ')
        fun num(c: Char) = w.drop(1).find { it.startsWith(c) }?.drop(1)?.toDoubleOrNull()
        fun word(k: String) = w.find { it.startsWith("$k=") }?.substringAfter('=')
        fun nozzle(k: String?) = if (k == null) tool else k.removePrefix("EXTRUDER").toIntOrNull() ?: 0
        when (w[0]) {
            "M220" -> speed = (num('S') ?: 100.0) / 100; "M221" -> flow = (num('S') ?: 100.0) / 100; "M106" -> fan = (num('S') ?: 255.0) / 255; "M107" -> fan = 0.0
            "SET_HEATER_TEMPERATURE" -> { val t = (word("TARGET")?.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 300.0); val h = word("HEATER").orEmpty(); if (h == "HEATER_BED") bedGoal = t.coerceAtMost(120.0) else if (h.startsWith("EXTRUDER")) goals[nozzle(h)] = t else say("!! Unknown heater $h") }
            "M104", "M109" -> goals[num('T')?.toInt()?.coerceIn(0, 3) ?: tool] = (num('S') ?: 0.0).coerceIn(0.0, 300.0); "M140", "M190" -> bedGoal = (num('S') ?: 0.0).coerceIn(0.0, 120.0)
            "TURN_OFF_HEATERS" -> if (busy) say("!! Not while printing") else { goals.indices.forEach { goals[it] = 0.0 }; bedGoal = 0.0 }
            "G28" -> if (busy) say("!! Not while printing") else { homed = "xyz"; at = arrayListOf(135.0, 135.0, 10.0) }; "M84" -> homed = ""
            "G91" -> rel = true; "G90" -> rel = false; "RESTORE_GCODE_STATE" -> rel = false; "SAVE_GCODE_STATE" -> {}
            "G0", "G1" -> if (homed.isEmpty()) say("!! Must home axis first") else if (state != "printing") "XYZ".forEachIndexed { i, c -> num(c)?.let { v -> at[i] = ((if (rel) at[i] else 0.0) + v).coerceIn(0.0, 270.0) } }
            "T0", "T1", "T2", "T3" -> if (!busy) tool = w[0][1].digitToInt()
            "SET_GCODE_OFFSET" -> lift += word("Z_ADJUST")?.toDoubleOrNull() ?: 0.0
            "M105" -> say("B:${f1(bed)} /${f1(bedGoal)} " + temps.indices.joinToString(" ") { "T$it:${f1(temps[it])} /${f1(goals[it])}" }); "M114" -> say("X:${f1(at[0])} Y:${f1(at[1])} Z:${f1(at[2])}")
            "HELP" -> say("// Try M105, G28, M220 S120, SET_HEATER_TEMPERATURE HEATER=extruder TARGET=200")
            else -> if (w[0] in MACROS) say("// ${pretty(w[0])} ran") else say("// Unknown command: \"${w[0]}\"")
        }
    }
    private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)

    fun status(): JSONObject {
        val f = file; val o = JSONObject(); fun wobble(t: Double, i: Int) = Math.round((t + sin(now / 3 + i) * 0.2) * 10) / 10.0
        o.put("webhooks", JSONObject().put("state", if (!halted) "ready" else if (starting > 0) "startup" else "shutdown").put("state_message", if (starting > 0) "Printer is not ready. Klipper is starting." else "Shutdown due to emergency stop"))
        val part = if (f == null) 0.0 else done.coerceIn(0.0, 1.0)
        o.put("print_stats", JSONObject().put("state", state).put("filename", f?.path.orEmpty()).put("print_duration", part * (f?.seconds ?: 0.0)).put("total_duration", part * (f?.seconds ?: 0.0) + 240).put("filament_used", part * (f?.grams?.sum() ?: 0.0) * 335).put("message", "")
            .put("info", JSONObject().put("total_layer", f?.layers ?: 0).put("current_layer", if (f == null || !ready) 0 else (ways[f.path]?.let { w -> w.path.layerOf(w.at(part).first) } ?: (part * f.layers).toInt()).plus(1).coerceAtMost(f.layers))))
        o.put("virtual_sdcard", JSONObject().put("progress", part).put("file_position", part * (f?.size ?: 0)))
        o.put("toolhead", JSONObject().put("homed_axes", homed).put("extruder", if (tool == 0) "extruder" else "extruder$tool").put("position", JSONArray(at)).put("axis_minimum", JSONArray(listOf(0, 0, 0))).put("axis_maximum", JSONArray(listOf(271, 271, 275))))
        o.put("gcode_move", JSONObject().put("speed_factor", speed).put("extrude_factor", flow).put("gcode_position", JSONArray(at)).put("homing_origin", JSONArray(listOf(0.0, 0.0, lift, 0.0))))
        o.put("heater_bed", JSONObject().put("temperature", wobble(bed, 9)).put("target", bedGoal)); o.put("fan", JSONObject().put("speed", fan))
        temps.forEachIndexed { i, t -> o.put(if (i == 0) "extruder" else "extruder$i", JSONObject().put("temperature", wobble(t, i)).put("target", goals[i]).put("nozzle_diameter", wide[i]).put("nozzle_volume_type", if (high[i]) "high_flow" else "standard")) }
        o.put("exclude_object", JSONObject().put("objects", JSONArray(f?.parts.orEmpty().map { (n, l) -> JSONObject().put("name", n).put("polygon", l) })).put("excluded_objects", JSONArray(skipped.toList())).put("current_object", f?.parts?.map { it.first }?.filter { it !in skipped }?.let { it.getOrNull((now / 5).toInt() % it.size.coerceAtLeast(1)) }.orEmpty()))
        o.put("purifier", JSONObject().put("power_detected", true).put("mode", 0).put("exhaust_fan", JSONObject().put("speed", exhaust).put("delay", 180)).put("inner_fan", JSONObject().put("speed", inner).put("delay", 180)))
        o.put("dragonbreath", JSONObject().put("connected", true).put("fan_percent", if (filter) 100 else 0).put("fan_reason", if (filter) "requested" else "off").put("fault", false)); o.put("output_pin dragonbreath_filter", JSONObject().put("value", if (filter) 1 else 0))
        o.put("temperature_sensor cavity", JSONObject().put("temperature", 24 + bed / 6)); o.put("led cavity_led", JSONObject().put("color_data", JSONArray(listOf(JSONArray(light)))))
        o.put("print_task_config", Spools(slots.toList(), route).toJson().put("auto_bed_leveling", prelude.level).put("flow_calibrate", prelude.flow).put("time_lapse_camera", prelude.film).put("flow_calib_extruders", JSONArray(List(4) { true })).put("extruders_used", JSONArray((0..3).map { it in used })))
        listOf("left" to (0..1), "right" to (2..3)).forEach { (side, l) -> o.put("filament_feed $side", JSONObject().apply { l.forEach { put("extruder$it", JSONObject().put("channel_state", feeders[it]).put("channel_error", "ok").put("filament_detected", true).put("module_exist", true)) } }) }
        return o
    }
    /** What is left, at the pace at which the pretend printer really goes by the slicer's time. */
    fun timed(s: Snapshot) = if (!s.busy) s else s.copy(remaining = (1 - done).coerceAtLeast(0.0) * (file?.seconds ?: 0.0) / speed)

    fun past(): List<PastPrint> = files.flatMapIndexed { i, f -> listOf(PastPrint("$i", f.path, if (i == 2) "cancelled" else "completed", f.added + 900, f.seconds * (if (i == 2) 0.3 else 1.02), f.grams.sum() * 335, f.grams.sum(), Meta.from(f.meta(), f.path))) }

    companion object { const val FAST = 20.0; val MACROS = listOf("AUTO_FEEDING", "CLEAN_NOZZLE", "LOAD_FILAMENT", "PRINT_START", "PURGE_LINE", "UNLOAD_FILAMENT") }
}
