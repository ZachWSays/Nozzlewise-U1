package app.printdeck

import org.json.JSONArray
import org.json.JSONObject

data class Printer(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val apiKey: String = "",
    val watchCamera: Boolean = true,
    val autoPause: Boolean = false,
    val camera: String = "",
    val plug: Plug? = null,
    /** The material the person says is loaded, for a printer that keeps no record of its spool. */
    val loaded: String = "",
    val loadedColour: Int? = null,
    val care: List<Care> = emptyList(),
    /** The boxes on its pages in order, by [Arrange]'s names. Empty means as they come. */
    val layout: Map<String, List<String>> = emptyMap(),
    /** For the U1 edition: the printer's own number, the home networks it was reached on, and its Tailscale address if it has remote access. */
    val serial: String = "", val places: List<String> = emptyList(), val away: String = "",
    /** The U1's nozzles by number: which are high flow, as the printer last said or as the person did where it can't say, and which the person marked as hardened. */
    val highFlow: Set<Int> = emptySet(), val hardened: Set<Int> = emptySet(),
    /** Which Tailscale Nozzlewise put on the U1, or [RemoteAccess.FIRMWARE] when it belongs to the firmware. Empty when that was before 0.9.4. */
    val tail: String = "",
    /** When the person last changed [loaded], and the mark at each of the [hardened] nozzles, for [Shared]. */
    val loadedAt: Long = 0, val hardenedAt: Map<Int, Long> = emptyMap(),
    /** Whether its page shows the print in 3D instead of the camera, while there is one. */
    val solid: Boolean = false,
    /** The size of each nozzle in mm, as the U1 last said or as the person did for another printer. Empty when nobody has. */
    val sizes: Map<Int, Double> = emptyMap(),
) {
    val base get() = "http://$host:$port"
    fun harden(n: Int, on: Boolean, at: Long = Shared.now(hardenedAt[n] ?: 0)) = copy(hardened = if (on) hardened + n else hardened - n, hardenedAt = hardenedAt + (n to at))
    /** The web interface and webcams live on port 80 unless Moonraker itself was found there. */
    val web get() = "http://$host"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("host", host).put("port", port)
        .put("apiKey", apiKey).put("watchCamera", watchCamera).put("autoPause", autoPause).put("camera", camera).put("plug", plug?.toJson()).put("loaded", loaded).put("loadedColour", loadedColour).put("care", JSONArray(care.map { it.toJson() })).put("layout", JSONObject().apply { layout.forEach { (k, v) -> put(k, JSONArray(v)) } }).apply { if (serial.isNotEmpty()) put("serial", serial); if (places.isNotEmpty()) put("places", JSONArray(places)); if (away.isNotEmpty()) put("away", away); if (tail.isNotEmpty()) put("tail", tail); if (loadedAt > 0) put("loadedAt", loadedAt); if (solid) put("solid", true); if (sizes.isNotEmpty()) put("sizes", JSONObject().apply { sizes.forEach { (n, mm) -> put("$n", mm) } }); if (highFlow.isNotEmpty()) put("highFlow", JSONArray(highFlow.sorted())); if (hardened.isNotEmpty()) put("hardened", JSONArray(hardened.sorted())); if (hardenedAt.isNotEmpty()) put("hardenedAt", JSONObject().apply { hardenedAt.forEach { (n, at) -> put("$n", at) } }) }

    companion object {
        private fun numbers(o: JSONObject, key: String) = o.optJSONArray(key).doubles().map { it.toInt() }.toSet()
        fun from(o: JSONObject) = Printer(
            o.getString("id"), o.getString("name"), o.getString("host"), o.getInt("port"), o.optString("apiKey"),
            o.optBoolean("watchCamera", true), o.optBoolean("autoPause"), o.optString("camera"), Plug.from(o.optJSONObject("plug")), o.optString("loaded"), if (o.isNull("loadedColour")) null else o.optInt("loadedColour"), o.optJSONArray("care")?.objects()?.map(Care::from).orEmpty(),
            o.optJSONObject("layout")?.let { l -> listOf(Arrange.PRINT, Arrange.CONTROL).filter(l::has).associateWith { l.optJSONArray(it).strings() } }.orEmpty(),
            o.optString("serial"), o.optJSONArray("places")?.strings().orEmpty(), o.optString("away"), numbers(o, "highFlow"), numbers(o, "hardened"), o.optString("tail"), o.optLong("loadedAt"),
            o.optJSONObject("hardenedAt")?.let { h -> h.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to h.optLong(k) } }.toMap() }.orEmpty(), o.optBoolean("solid"),
            o.optJSONObject("sizes")?.let { h -> h.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to h.optDouble(k) } }.filter { it.second in 0.1..2.0 }.toMap() }.orEmpty(),
        )
    }
}

enum class Link { Connecting, Online, NeedsKey, Offline }

/** What the printer is doing, folded down from Klipper's several overlapping state fields. */
enum class Phase { Idle, Printing, Paused, Complete, Cancelled, Failed, Down, Starting }

data class Heater(val name: String, val temp: Double, val target: Double, val numbered: Boolean = false) {
    val label
        get() = when {
            name == "heater_bed" -> "Bed"
            name == "extruder" -> if (numbered) "Nozzle 1" else "Nozzle"
            name == "heater_generic dragonbreath" || name == "heater_generic panda_breath" -> "Chamber"
            name.startsWith("extruder") -> "Nozzle ${(name.removePrefix("extruder").toIntOrNull() ?: 0) + 1}"
            else -> pretty(name.substringAfter(' '))
        }
}

/** What the printer says about the nozzle in one toolhead. Snapmaker's firmware knows its size and its flow, older ones not the flow. Whether it is hardened, none does. */
data class Fitted(val size: Double, val high: Boolean?) {
    companion object {
        /** The sizes the U1 knows, and the slicers have presets for. */
        val SIZES = listOf(0.2, 0.4, 0.6, 0.8)
        const val HIGH = "high_flow"
        private val ROUGH = Regex("[- ](CF|GF)\\b|glow|wood|metal", RegexOption.IGNORE_CASE)
        /** Whether the filament of this preset wears down a nozzle that isn't hardened: by what the preset asks for, or by its name. */
        fun wears(profile: JSONObject, n: Int, preset: String, type: String) = (profile.optJSONArray("required_nozzle_HRC").strings().let { it.getOrNull(n) ?: it.firstOrNull() }?.toDoubleOrNull() ?: 0.0) >= 40 || ROUGH.containsMatchIn(type) || ROUGH.containsMatchIn(preset)
    }
}

data class Meta(
    val filename: String, val estimated: Double = 0.0, val layers: Int = 0, val startByte: Long = 0, val endByte: Long = 0,
    val layerHeight: Double = 0.0, val firstLayerHeight: Double = 0.0, val height: Double = 0.0,
    val thumb: String? = null, val filamentMm: Double = 0.0, val filamentG: Double = 0.0, val modified: Double = 0.0, val size: Long = 0,
    /** Materials the file was sliced for, and how much of each it uses, in the same order. */
    val materials: List<String> = emptyList(), val used: List<Double> = emptyList(),
    /** The color of each filament and the size of its nozzle in millimetres, in that order too. */
    val colours: List<Int?> = emptyList(), val sizes: List<Double> = emptyList(),
) {
    companion object {
        fun from(o: JSONObject, name: String): Meta {
            val thumbs = o.optJSONArray("thumbnails") ?: JSONArray()
            val best = (0 until thumbs.length()).map { thumbs.getJSONObject(it) }.maxByOrNull { it.optInt("width") }
            val dir = name.substringBeforeLast('/', "")
            return Meta(
                name, o.num("estimated_time"), o.num("layer_count").toInt(), o.num("gcode_start_byte").toLong(), o.num("gcode_end_byte").toLong(),
                o.num("layer_height"), o.num("first_layer_height"), o.num("object_height"),
                best?.optString("relative_path")?.takeIf { it.isNotEmpty() }?.let { if (dir.isEmpty()) it else "$dir/$it" },
                o.num("filament_total"), o.num("filament_weight_total"), o.num("modified"), o.num("size").toLong(),
                o.str("filament_type").split(';').map { it.trim().trim('"') }.let { if (it.all(String::isEmpty)) emptyList() else it },
                listOf("filament_weight", "filament_weights", "filament_used_mm").firstNotNullOfOrNull { k -> o.optJSONArray(k).doubles().takeIf { l -> l.any { it > 0 } } }.orEmpty(),
                o.str("filament_colour").split(';').map { c -> c.trim().trim('"').let { if (it.length >= 7) Tint.parse(it.take(7)) else null } }.let { l -> if (l.all { it == null }) emptyList() else l },
                o.optJSONArray("nozzle_diameter_list").doubles().ifEmpty { listOf(o.num("nozzle_diameter")).filter { it > 0 } },
            )
        }
    }
}

/** The Snapmaker U1's plug-in lid: Klipper calls it the "purifier", its circulation fan "inner". */
data class TopCover(val exhaust: Double, val circulation: Double, val mode: Int, val exhaustDelay: Int, val circulationDelay: Int) {
    /** In these modes the printer itself switches the exhaust off every second to hold heat in. */
    val holdsHeat get() = mode == 2 || mode == 3
}

/**
 * An air filter blower on a Klipper output pin. With DragonBreath (open firmware for the Panda Breath chamber heater)
 * [reason] says why its blower runs, which matters because it refuses the filter while heating or cooling down
 * yet Klipper goes on showing the pin as on.
 */
data class AirFilter(val pin: String, val asked: Boolean, val reason: String? = null, val connected: Boolean = true, val fault: String? = null) {
    val dragon get() = reason != null
    val name get() = if (dragon) "DragonBreath filter" else pretty(pin.substringAfter(' '))
    val running get() = if (reason == null) asked else reason != "off"
    /** The blower belongs to the heater, the device's own automatic filtering or a fault right now. */
    val busy get() = reason != null && reason != "off" && reason != "requested"

    companion object { fun isFilter(k: String) = k.startsWith("output_pin ") && "filter" in k.lowercase() }
}

/** One Klipper light. [color] is red, green, blue, white from 0 to 1. */
data class Light(val id: String, val color: List<Double>) {
    val name get() = id.substringAfter(' ')
    /** The PCA9533 chip on MightyBoards (Creator Pro) knows only off, a third, two thirds and full for each color. */
    val coarse get() = id.startsWith("pca9533 ")
    val on get() = color.any { it > 0.01 }

    companion object {
        private val TYPES = listOf("led ", "neopixel ", "dotstar ", "pca9533 ", "pca9632 ")
        fun isLight(k: String) = TYPES.any { k.startsWith(it) }

        /** Klipper's own scale for the PCA9533 is uneven: 0.25 gives a third, 0.5 gives two thirds, 0.75 and up is full. */
        fun toCoarse(v: Double) = doubleArrayOf(0.0, 0.25, 0.5, 1.0)[Math.round(v.coerceIn(0.0, 1.0) * 3).toInt()]
        /** Red, green and blue for a hue in degrees, a saturation and a brightness from 0 to 1; the closest it can do for a coarse light, but never all off. */
        fun nearest(h: Float, s: Float, b: Float, coarse: Boolean): List<Double> = listOf(5, 3, 1).map { n -> val k = (n + h / 60.0) % 6; b * (1 - s * minOf(k, 4 - k, 1.0).coerceAtLeast(0.0)) }.let { v -> if (coarse) v.map { Math.round(it * 3) / 3.0 } else v }
        /** The other way round. Greys have no hue, so they keep [hue]. */
        fun hsb(rgb: List<Double>, hue: Float): List<Float> { val (r, g, b) = rgb; val max = maxOf(r, g, b); val span = max - minOf(r, g, b)
            if (max < 0.01) return listOf(hue, 0f, 1f); if (span < 0.01) return listOf(hue, 0f, max.toFloat())
            val h = when (max) { r -> (g - b) / span; g -> 2 + (b - r) / span; else -> 4 + (r - g) / span } * 60
            return listOf((if (h < 0) h + 360 else h).toFloat(), (span / max).toFloat(), max.toFloat()) }
        fun fromCoarse(v: Double) = when ((v * 4).toInt()) { 0 -> 0.0; 1 -> 1 / 3.0; 2 -> 2 / 3.0; else -> 1.0 }
    }
}

data class Fault(val key: String, val message: String)

/** One object of a print, as Klipper's exclude_object lists it. The outline is in millimetres on the plate; it can be empty. */
data class Part(val name: String, val outline: List<Pair<Double, Double>> = emptyList()) {
    /** "BRACKET.STL_ID_0_COPY_1" is how Orca names things. */
    val label get() = pretty(name.replace(Regex("_ID_\\d+_COPY_\\d+$", RegexOption.IGNORE_CASE), "").replace(Regex("\\.(STL|3MF|STEP|STP|OBJ)$", RegexOption.IGNORE_CASE), "")).ifEmpty { name }

    private fun holds(x: Double, y: Double): Boolean {
        var inside = false; var b = outline.last()
        for (a in outline) {
            if (a.second > y != b.second > y && x < (b.first - a.first) * (y - a.second) / (b.second - a.second) + a.first) inside = !inside
            b = a
        }
        return inside
    }
    private fun middle() = outline.map { it.first }.average() to outline.map { it.second }.average()

    companion object {
        fun from(o: JSONObject): Part {
            fun point(a: JSONArray?) = a.doubles().takeIf { it.size >= 2 }?.let { it[0] to it[1] }
            val line = o.optJSONArray("polygon")?.let { a -> (0 until a.length()).mapNotNull { point(a.optJSONArray(it)) } }.orEmpty()
            // Without an outline, a small square around the middle still shows where it is.
            return Part(o.str("name"), if (line.size >= 3) line else point(o.optJSONArray("center"))?.let { (x, y) -> listOf(x - 5 to y - 5, x + 5 to y - 5, x + 5 to y + 5, x - 5 to y + 5) }.orEmpty())
        }
        /** The object under a tap, or the nearest one within [reach] mm, since some are smaller than a fingertip. */
        fun at(parts: List<Part>, x: Double, y: Double, reach: Double): Part? {
            val drawn = parts.filter { it.outline.isNotEmpty() }
            fun far(p: Part) = p.middle().let { (a, b) -> Math.hypot(a - x, b - y) }
            return drawn.filter { it.holds(x, y) }.minByOrNull(::far)
                ?: drawn.minByOrNull { p -> p.outline.minOf { (a, b) -> Math.hypot(a - x, b - y) } }?.takeIf { p -> p.outline.minOf { (a, b) -> Math.hypot(a - x, b - y) } <= reach }
        }
    }
}

data class Snapshot(
    val phase: Phase = Phase.Idle,
    val filename: String = "",
    val message: String = "",
    val progress: Double = 0.0,
    val printSeconds: Double = 0.0,
    val totalSeconds: Double = 0.0,
    val remaining: Double? = null,
    val layer: Int = 0,
    val layers: Int = 0,
    val heaters: List<Heater> = emptyList(),
    val activeTool: String = "extruder",
    val pos: List<Double> = listOf(0.0, 0.0, 0.0),
    val homed: String = "",
    val speed: Double = 1.0,
    val flow: Double = 1.0,
    val fan: Double? = null,
    val zOffset: Double = 0.0,
    val filePosition: Long = 0,
    val filamentUsed: Double = 0.0,
    val filamentOut: List<String> = emptyList(),
    val faults: List<Fault> = emptyList(),
    val parts: List<Part> = emptyList(),
    val skipped: List<String> = emptyList(),
    val printingPart: String = "",
    /** Whether this printer's Klipper has [exclude_object] at all. */
    val canSkip: Boolean = false,
    val cover: TopCover? = null,
    val chamber: Double? = null,
    val lights: List<Light> = emptyList(),
    val filters: List<AirFilter> = emptyList(),
    val spools: Spools? = null,
    /** By toolhead number. */
    val nozzles: Map<Int, Fitted> = emptyMap(),
    /** The U1's feeders by toolhead number. */
    val feeders: Map<Int, Feeder> = emptyMap(),
    /** The U1 is levelling, calibrating or the like, which it doesn't count as printing. */
    val occupied: Boolean = false,
    /** What the U1 is set to do before the next print. */
    val prelude: Prelude.State? = null,
    /** The U1's calibrations. */
    val tuning: Tuning? = null,
    /** How much of the file has been read, when [progress] goes by [PrintClock] instead. */
    val through: Double? = null,
) {
    val busy get() = phase == Phase.Printing || phase == Phase.Paused
    /** Why toolhead [n] can't be loaded ([load]) or unloaded now, or null when it can. */
    fun noFeeding(n: Int, load: Boolean): String? {
        val f = feeders[n]; val running = feeders.entries.firstOrNull { it.value.doing != null }
        return when {
            phase == Phase.Down || phase == Phase.Starting || f == null -> "The printer hasn't said anything about this feeder. It may still be starting up."
            busy -> "Loading and unloading have to wait until the print is over."
            running != null -> if (running.key == n) "This feeder is at work." else "The printer is busy with nozzle ${running.key + 1}."
            occupied -> "The printer is busy with something else. Look at its screen."
            !load -> if (f.loaded || f.inserted || spools?.slots?.getOrNull(n)?.present == true) null else "Nothing is loaded here."
            f.loaded -> "Already loaded."
            !f.works -> "Automatic feeding is off for this nozzle, or its feeder isn't connected. Look at the printer's screen."
            !f.inserted -> "To load, first push filament into the feeder of nozzle ${n + 1}."
            !f.sensor -> "The filament sensor of this nozzle is switched off, so the printer won't load it."
            else -> null
        }
    }
    /** Why [what] can't be started now, or null when it can. [on] are the nozzles for the flow. */
    fun noCalibration(what: Calibration, on: List<Int> = emptyList()): String? = when {
        phase == Phase.Down || phase == Phase.Starting || tuning == null -> "The printer isn't ready. It may still be starting up."
        busy -> "This has to wait until the print is over."
        feeders.values.any { it.doing != null } -> "The printer is loading or unloading filament."
        occupied -> "The printer is busy with something else. Look at its screen."
        what == Calibration.Motor && !tuning.motor -> "This printer's firmware doesn't have it yet."
        what == Calibration.Flow -> if (on.isEmpty()) "Choose a nozzle first." else on.firstNotNullOfOrNull(::noFlow)
        else -> null
    }
    /** Why the flow of nozzle [n] can't be tuned, or null when it can. */
    fun noFlow(n: Int): String? = spools?.slots?.getOrNull(n).let { if (it?.present != true) "Nothing is loaded in nozzle ${n + 1}." else if (it.type.isEmpty()) "Set the filament of nozzle ${n + 1} first." else null }
    /** Tells whether the file is through, which the time can't. */
    val fileProgress get() = through ?: progress
    /** Why nothing can be skipped, or null when something can. */
    val noSkipping get() = when {
        !canSkip -> "This printer isn't set up for it. Add a line saying [exclude_object] to printer.cfg, then restart Klipper once nothing is printing."
        parts.isEmpty() -> "The printer hasn't seen any named objects in this file. If the print has only just started, look again in a minute. Otherwise turn on \"Exclude objects\" in Orca's process settings and slice it again."
        parts.count { it.name !in skipped } < 2 -> if (parts.size == 1) "This print has only one object. To stop it, cancel the print." else "Only one object is still printing. To stop it, cancel the print."
        else -> null
    }

    companion object {
        fun parse(s: JSONObject, meta: Meta?): Snapshot {
            val ps = s.optJSONObject("print_stats") ?: JSONObject()
            val sd = s.optJSONObject("virtual_sdcard") ?: JSONObject()
            val hooks = s.optJSONObject("webhooks") ?: JSONObject()
            val klippy = hooks.optString("state", "ready")
            val state = ps.optString("state", "standby")
            val phase = when {
                klippy == "startup" -> Phase.Starting
                klippy != "ready" -> Phase.Down
                state == "printing" -> Phase.Printing
                state == "paused" -> Phase.Paused
                state == "complete" -> Phase.Complete
                state == "cancelled" -> Phase.Cancelled
                state == "error" -> Phase.Failed
                else -> Phase.Idle
            }
            val file = ps.str("filename")
            val m = meta?.takeIf { it.filename == file }
            val filePos = sd.num("file_position").toLong()
            val progress = when {
                phase == Phase.Complete -> 1.0
                m != null && m.endByte > m.startByte -> (filePos - m.startByte).toDouble() / (m.endByte - m.startByte)
                else -> sd.num("progress")
            }.coerceIn(0.0, 1.0)
            val dur = ps.num("print_duration")
            val th = s.optJSONObject("toolhead") ?: JSONObject()
            val gm = s.optJSONObject("gcode_move") ?: JSONObject()
            val pos = (gm.optJSONArray("gcode_position") ?: th.optJSONArray("position")).doubles()
            val info = ps.optJSONObject("info") ?: JSONObject()
            val layers = info.num("total_layer").toInt().takeIf { it > 0 } ?: m?.layers ?: 0
            // Layer 0 is a file saying that no layer has begun, as before the U1 levels and tunes. Later on it only means that the file never counts.
            val waiting = info.num("total_layer") > 0 && !info.isNull("current_layer") && info.num("current_layer") < 1 && progress < 0.1
            // Without a number the nozzle's height tells, but not while it does something else, high above the bed.
            val away = busyElsewhere(s.optJSONObject("machine_state_manager")) || m != null && m.height > 0 && pos.size > 2 && pos[2] > m.height + 2 && progress < 0.5
            val layer = info.num("current_layer").toInt().takeIf { it > 0 }
                ?: if (!waiting && !away && m != null && m.layerHeight > 0 && dur > 0 && pos.size > 2 && layers > 0)
                    (Math.ceil((pos[2] - m.firstLayerHeight) / m.layerHeight - 1e-6).toInt() + 1).coerceIn(0, layers) else 0

            val heaters = s.keys().asSequence().filter { k -> k == "heater_bed" || k.startsWith("extruder") && !k.contains(' ') || k.startsWith("heater_generic ") }
                .mapNotNull { k -> s.optJSONObject(k)?.takeIf { it.has("target") }?.let { Heater(k, it.num("temperature"), it.num("target")) } }
                .sortedBy { (if (it.name == "heater_bed") "y" else if (it.name.startsWith("extruder")) "a" else "z") + it.name }.toList()
                .let { l -> if (l.any { it.name == "extruder1" }) l.map { it.copy(numbered = true) } else l }

            val out = s.keys().asSequence().filter { it.startsWith("filament_switch_sensor ") || it.startsWith("filament_motion_sensor ") }
                .filter { k -> s.getJSONObject(k).let { it.optBoolean("enabled") && !it.optBoolean("filament_detected", true) } }
                .map { pretty(it.substringAfter(' ')) }.toList()

            val ex = s.optJSONObject("exclude_object") ?: JSONObject()
            return Snapshot(
                phase, file, if (phase == Phase.Down || phase == Phase.Starting) hooks.str("state_message") else ps.str("message"),
                progress, dur, ps.num("total_duration"),
                if (phase == Phase.Printing || phase == Phase.Paused) remaining(progress, dur, m?.estimated ?: 0.0) else null,
                layer, layers, heaters, th.optString("extruder", "extruder"), pos, th.optString("homed_axes"),
                gm.optDouble("speed_factor", 1.0), gm.optDouble("extrude_factor", 1.0), s.optJSONObject("fan")?.num("speed"),
                gm.optJSONArray("homing_origin").doubles().getOrElse(2) { 0.0 }, filePos, ps.num("filament_used"), out, faults(s, ps),
                ex.optJSONArray("objects").objects().map(Part::from), ex.optJSONArray("excluded_objects").strings(), ex.str("current_object"), s.has("exclude_object"),
                s.optJSONObject("purifier")?.takeIf { it.optBoolean("power_detected") }?.let { p ->
                    val e = p.optJSONObject("exhaust_fan") ?: JSONObject(); val i = p.optJSONObject("inner_fan") ?: JSONObject()
                    TopCover(e.num("speed"), i.num("speed"), p.optInt("mode"), e.optInt("delay", 180), i.optInt("delay", 180))
                },
                s.optJSONObject("temperature_sensor cavity")?.num("temperature")?.takeIf { it > 0 },
                s.keys().asSequence().filter(Light::isLight).sorted().mapNotNull { k ->
                    s.getJSONObject(k).optJSONArray("color_data")?.optJSONArray(0).doubles().takeIf { it.size >= 3 }?.let { Light(k, (it + 0.0).take(4)) }
                }.toList(),
                s.keys().asSequence().filter(AirFilter::isFilter).sorted().map { k ->
                    val asked = s.getJSONObject(k).num("value") > 0
                    val d = s.optJSONObject("dragonbreath")?.takeIf { "dragonbreath" in k }
                    if (d == null) AirFilter(k, asked)
                    else AirFilter(k, asked, d.str("fan_reason").ifEmpty { if (d.num("fan_percent") > 0) "requested" else "off" }, d.optBoolean("connected"), if (d.optBoolean("fault")) d.str("fault_reason").ifEmpty { "unknown" } else null)
                }.toList(),
                s.optJSONObject("print_task_config")?.let(Spools::from),
                heaters.filter { it.tool != null }.associate { h -> h.tool!! to s.getJSONObject(h.name).let { o -> Fitted(o.num("nozzle_diameter"), o.str("nozzle_volume_type").takeIf(String::isNotEmpty)?.let { it == Fitted.HIGH }) } },
                Feeder.all(s), s.optJSONObject("machine_state_manager")?.opt("main_state")?.toString().let { it != null && it.substringAfterLast('.') !in setOf("0", "1", "IDLE", "PRINTING", "null", "") },
                s.optJSONObject("print_task_config")?.let(Prelude::from), Tuning.from(s),
            )
        }

        /** Trust the slicer early on and the observed pace later. */
        fun remaining(progress: Double, printed: Double, estimated: Double): Double? {
            val byPace = if (progress > 0.02 && printed > 60) printed / progress - printed else null
            val bySlicer = if (estimated > 0) (estimated - printed).coerceAtLeast(0.0) else null
            return when {
                byPace != null && bySlicer != null -> bySlicer * (1 - progress) + byPace * progress
                else -> bySlicer ?: byPace
            }
        }

        /** Snapmaker's Klipper lists hardware and AI-camera faults that stock Klipper does not have. */
        private fun faults(s: JSONObject, ps: JSONObject): List<Fault> {
            val all = ArrayList<JSONObject>()
            when (val e = s.optJSONObject("exception_manager")?.opt("exceptions")) {
                is JSONArray -> all += e.objects()
                is JSONObject -> e.keys().forEach { k -> e.optJSONObject(k)?.let(all::add) }
            }
            ps.optJSONObject("exception")?.let(all::add)
            val dragon = s.optJSONObject("dragonbreath")?.takeIf { it.optBoolean("fault") }
                ?.let { Fault("dragonbreath-${it.str("fault_reason")}", "DragonBreath switched its heater off: ${it.str("fault_reason").ifEmpty { "unknown fault" }.replace('_', ' ')}") }
            return listOfNotNull(dragon) + all.filter { it.str("message").isNotBlank() && it.optInt("level", 2) >= 2 }
                .map { Fault("${it.optInt("id")}-${it.optInt("index")}-${it.optInt("code")}", explain(it.optInt("id"), it.optInt("code"), it.str("message"))) }
                .distinctBy { it.key }
        }

        /** The U1 homes, levels, cleans a nozzle or tunes its flow, also in the middle of a print (ActionCode in machine_state_manager.py). */
        private fun busyElsewhere(state: JSONObject?): Boolean {
            val what = state?.opt("action_code")?.toString()?.substringAfterLast('.') ?: return false
            return what.toIntOrNull()?.let { it in 1..3 || it >= 192 } ?: listOf("HOMING", "DETECT_PLATE", "PREHEAT", "CALIBRATING", "LEVELING", "PRESCANNING", "CLEAN").any { it in what }
        }

        private fun explain(id: Int, code: Int, raw: String) = if (id != 532) raw.replaceFirstChar { it.uppercase() } else when (code) {
            1 -> "The printer's camera sees something left on the bed"
            2 -> "The printer's camera sees spaghetti"
            4 -> "The printer's camera sees a dirty nozzle"
            5 -> "Filament is wrapping around the nozzle"
            else -> raw
        }
    }
}

fun pretty(s: String) = s.replace('_', ' ').trim().lowercase().replaceFirstChar { it.uppercase() }
fun fileTitle(path: String) = path.substringAfterLast('/').removeSuffix(".gcode").removeSuffix(".3mf").replace('_', ' ')

/** Klipper sends null for unknown numbers and strings; org.json turns those into NaN and "null". */
fun JSONObject.num(k: String): Double = optDouble(k, 0.0).let { if (it.isNaN() || it.isInfinite()) 0.0 else it }
fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)
fun JSONArray?.doubles(): List<Double> = this?.let { a -> (0 until a.length()).map { i -> a.optDouble(i, 0.0).let { if (it.isNaN()) 0.0 else it } } } ?: emptyList()
fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).map { i -> a.optString(i) } } ?: emptyList()
fun JSONArray?.objects(): List<JSONObject> = this?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) } } ?: emptyList()
