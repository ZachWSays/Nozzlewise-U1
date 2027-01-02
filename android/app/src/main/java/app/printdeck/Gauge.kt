package app.printdeck

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What the finished layers can be colored by. Orca has the same list. [places] is how many decimals say something. */
enum class Ramp(val label: String, val unit: String, val places: Int) {
    Kinds("Line type", "", 0), Spools("Filament", "", 0), Speed("Speed", "mm/s", 0), Flow("Flow", "mm³/s", 1), Heat("Temperature", "°C", 0), Fan("Fan speed", "%", 0), Time("Layer time", "", 0),
    High("Layer height", "mm", 2), Wide("Line width", "mm", 2), Pull("Acceleration", "mm/s²", 0), Advance("Pressure advance", "", 3);
    val plain get() = this == Kinds || this == Spools
    fun words(v: Double): String = if (this == Time) v.roundToInt().let { if (it < 60) "${it}s" else if (it < 3600) "${it / 60}m ${it % 60}s" else "${it / 3600}h ${it / 60 % 60}m" } else String.format(java.util.Locale.ROOT, "%.${places}f", v)

    companion object {
        /** From low to high, as in Orca. */
        val all = listOf(0x0B2C7A, 0x135985, 0x1C8891, 0x04D60F, 0xAAF200, 0xFCF903, 0xF5CE0A, 0xD16830, 0xC2523C, 0x942616)
        const val COLORS = 10
        fun at(part: Double): Int { val r = part.coerceIn(0.0, 1.0) * (COLORS - 1); val a = r.toInt().coerceAtMost(COLORS - 2); return listOf(16, 8, 0).fold(0) { c, s -> val x = all[a] shr s and 255; val y = all[a + 1] shr s and 255; (c shl 8) or (x + (y - x) * (r - a)).roundToInt() } }
    }
}

/** How each printed line is printed, read along with a [Toolpath]: how fast, how much plastic, how warm and the rest. */
class Gauge {
    /** What changes now and then. A nozzle of 0 degrees is one the file doesn't name, which the settings at its end do. */
    private data class Mood(val tool: Int, val heat: Double, val fan: Double, val pull: Double, val advance: Double)
    private val rows = ArrayList<ByteBuffer>(); private var n = 0
    private val moods = ArrayList<Mood>(); private val index = HashMap<Mood, Int>(); private var mood = -1
    private val heats = DoubleArray(16); private val advances = DoubleArray(16); private var fan = 0.0; private var pull = 0.0; private var tool = 0
    private var speed = 0.0; private var flow = 0.0; private var dx = 0.0; private var dy = 0.0
    private val first = DoubleArray(16); private var layer = -1; private var times = DoubleArray(256); private var total = 0.0

    fun feed(perMinute: Double) { speed = perMinute / 60 }
    fun tool(t: Int) { tool = t; mood = -1 }
    fun layer(count: Int) { layer = count - 1; if (layer >= times.size) times = times.copyOf(times.size * 2) }
    /** [curve] is how long a curved move is, or 0 for a straight one. */
    fun move(x: Double, y: Double, z: Double, curve: Double, push: Double) {
        val flat = if (curve > 0) curve else hypot(x, y); val far = if (flat > 0) hypot(flat, z) else maxOf(kotlin.math.abs(z), kotlin.math.abs(push))
        if (speed <= 0 || far <= 0) return
        flow = if (push > 0 && flat > 0) push * ROUND / flat * speed else 0.0
        // Turning a corner costs the time it takes to slow down and speed up again.
        var time = far / speed
        if (curve == 0.0 && flat > 0) { val cos = (x * dx + y * dy) / flat; if (pull > 0) time += minOf(speed / pull, 2 * sqrt(far / pull)) * (1 - cos).coerceIn(0.0, 1.0); dx = x / flat; dy = y / flat }
        if (layer >= 0) times[layer] += time
    }
    /** The next line is printed like this. */
    fun line(speed: Double = this.speed, flow: Double = this.flow) {
        if (mood < 0) { val m = Mood(tool, heats[tool], fan, pull, advances[tool]); mood = index.getOrPut(m) { moods += m; moods.lastIndex }.coerceAtMost(65535) }
        if (n % Toolpath.CHUNK == 0) rows += ByteBuffer.allocateDirect(Toolpath.CHUNK * EACH).order(ByteOrder.nativeOrder())
        fun short(v: Double) = v.roundToInt().coerceIn(0, 65535).toShort()
        rows.last().putShort(short(speed * FINE)).putShort(short(flow * FINER)).putShort(mood.toShort()); n++
    }
    fun set(heat: Double, fan: Double, pull: Double, advance: Double) { heats[tool] = heat; this.fan = fan; this.pull = pull; advances[tool] = advance; mood = -1 }
    fun took(seconds: Double) { if (layer >= 0) times[layer] += seconds }

    fun command(l: String) {
        when {
            l.startsWith("M104") || l.startsWith("M109") -> { var s = -1.0; var t = tool; Toolpath.numbers(l) { c, v -> if (c == 'S' || c == 'R') s = v else if (c == 'T') t = v.toInt() }; if (s >= 0 && t in 0..15) { heats[t] = s; mood = -1 } }
            l.startsWith("M106") -> { var s = -1.0; var p = 0.0; Toolpath.numbers(l) { c, v -> if (c == 'S') s = v else if (c == 'P') p = v }; if (p < 2) { fan = (if (s < 0) 255.0 else s) / 2.55; mood = -1 } }
            l.startsWith("M107") -> { var p = 0.0; Toolpath.numbers(l) { c, v -> if (c == 'P') p = v }; if (p < 2) { fan = 0.0; mood = -1 } }
            l.startsWith("M204") -> { Toolpath.numbers(l) { c, v -> if (c == 'S' || c == 'P') pull = v }; mood = -1 }
            l.startsWith("SET_VELOCITY_LIMIT") -> word(l, "ACCEL=")?.let { pull = it; mood = -1 }
            l.startsWith("SET_PRESSURE_ADVANCE") -> word(l, " ADVANCE=")?.let { v -> val e = l.substringAfter("EXTRUDER=", "").substringBefore(' ').trim(); val t = if (e.isEmpty()) tool else e.removePrefix("extruder").ifEmpty { "0" }.toIntOrNull() ?: tool; if (t in 0..15) { advances[t] = v; mood = -1 } }
            l.startsWith("M900") -> { Toolpath.numbers(l) { c, v -> if (c == 'K') advances[tool] = v }; mood = -1 }
            l.startsWith("G4 ") -> { var s = 0.0; Toolpath.numbers(l) { c, v -> if (c == 'P') s += v / 1000 else if (c == 'S') s += v }; took(s) }
        }
    }
    private fun word(l: String, k: String) = l.substringAfter(k, "").substringBefore(' ').substringBefore(';').trim().toDoubleOrNull()
    /** The settings and the time that the slicer wrote into the file. */
    fun note(l: String) {
        if (l.startsWith("; nozzle_temperature_initial_layer = ") || l.startsWith("; nozzle_temperature = ")) l.substringAfter("= ").split(',').forEachIndexed { i, v -> v.trim().toDoubleOrNull()?.let { if (i < 16 && first[i] == 0.0) first[i] = it } }
        else if (l.startsWith("; estimated printing time (normal mode) = ")) total = Regex("(\\d+)([dhms])").findAll(l.substringAfter("= ")).sumOf { it.groupValues[1].toDouble() * when (it.groupValues[2]) { "d" -> 86400; "h" -> 3600; "m" -> 60; else -> 1 } }
    }
    fun done(layers: Int) = apply {
        rows.forEach { it.rewind() }; for (i in moods.indices) if (moods[i].heat == 0.0) moods[i] = moods[i].copy(heat = first[moods[i].tool].takeIf { it > 0 } ?: first[0])
        times = times.copyOf(layers); val sum = times.sum(); if (total > 0 && sum > 0) (total / sum).coerceIn(0.5, 3.0).let { by -> for (i in times.indices) times[i] *= by }
    }

    private fun row(i: Int, k: Int) = rows[i / Toolpath.CHUNK].getShort(i % Toolpath.CHUNK * EACH + 2 * k).toInt() and 0xFFFF
    fun of(p: Toolpath, i: Int, layer: Int, by: Ramp): Double = when (by) {
        Ramp.Speed -> row(i, 0) / FINE; Ramp.Flow -> row(i, 1) / FINER; Ramp.Time -> times[layer]; Ramp.Wide -> p.shape(i, 1); Ramp.High -> p.shape(i, 2)
        Ramp.Heat -> moods[row(i, 2)].heat; Ramp.Fan -> moods[row(i, 2)].fan; Ramp.Pull -> moods[row(i, 2)].pull; Ramp.Advance -> moods[row(i, 2)].advance; else -> 0.0 }
    /** What there is something to show for. */
    fun has(by: Ramp) = when (by) { Ramp.Heat -> moods.any { it.heat > 0 }; Ramp.Pull -> moods.any { it.pull > 0 }; Ramp.Advance -> moods.any { it.advance > 0 }; else -> true }

    companion object { const val EACH = 6; private const val FINE = 20.0; private const val FINER = 500.0; /** The filament's cross-section in mm². */ private const val ROUND = PI * 0.875 * 0.875 }
}

/** Where every line of [of] lies on the scale [by], from 0 to 255, for the picture, and what the scale says. [few] are all values there are when that is only some, from high to low. [lows] and [highs] are of each layer. */
class Shades(val of: Toolpath, val by: Ramp, val chunks: List<ByteBuffer>, val low: Double, val high: Double, val few: List<Double>?, val lows: DoubleArray, val highs: DoubleArray) {
    fun part(v: Double) = if (high - low < 1e-9) 0.5 else ((v - low) / (high - low)).coerceIn(0.0, 1.0)

    companion object {
        private const val FEW = 8; private val OTHER = Toolpath.kinds.lastIndex
        fun of(p: Toolpath, by: Ramp): Shades? {
            val g = p.gauge ?: return null; if (by.plain || p.total == 0) return null
            var low = Double.MAX_VALUE; var high = -Double.MAX_VALUE; val lows = DoubleArray(p.layers) { Double.MAX_VALUE }; val highs = DoubleArray(p.layers) { -Double.MAX_VALUE }
            var ten = 1.0; repeat(by.places) { ten *= 10 }; fun round(v: Double) = (v * ten).roundToInt() / ten
            val seen = HashSet<Double>(); var last = Double.NaN
            // The lines of the tower and of the printer's own start have sizes of their own, which would stretch the scale.
            val shape = by == Ramp.High || by == Ramp.Wide; val only = shape && p.used.any { it != OTHER }
            for (l in 0 until p.layers) for (i in p.starts[l] until p.starts[l + 1]) { if (only && p.kind(i) == OTHER) continue; val v = g.of(p, i, l, by); if (v < lows[l]) lows[l] = v; if (v > highs[l]) highs[l] = v; if (v != last) { last = v; if (seen.size <= FEW) seen += round(v) } }
            for (l in 0 until p.layers) if (highs[l] >= lows[l]) { lows[l] = round(lows[l]); highs[l] = round(highs[l]); if (lows[l] < low) low = lows[l]; if (highs[l] > high) high = highs[l] }
            if (high < low) return null
            val s = Shades(p, by, List(p.chunks.size) { ByteBuffer.allocateDirect(Toolpath.CHUNK).order(ByteOrder.nativeOrder()) }, low, high, seen.sortedDescending().takeIf { it.size <= FEW }, lows, highs)
            for (l in 0 until p.layers) for (i in p.starts[l] until p.starts[l + 1]) s.chunks[i / Toolpath.CHUNK].put(i % Toolpath.CHUNK, (s.part(round(g.of(p, i, l, by))) * 255).roundToInt().toByte())
            return s
        }
    }
}
