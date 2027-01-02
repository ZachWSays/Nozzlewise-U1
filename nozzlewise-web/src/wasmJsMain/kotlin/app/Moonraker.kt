package app.printdeck

import java.io.IOException
import kotlinx.coroutines.delay

class Unauthorized : IOException("Moonraker refused this phone")
class ApiError(val code: Int, message: String) : IOException(message)
data class Webcam(val name: String, val snapshot: String, val flipH: Boolean = false, val flipV: Boolean = false, val rotation: Int = 0) {
    val screen get() = false; val stock get() = false; val label get() = pretty(name)
}
data class GFile(val path: String, val modified: Double, val size: Long)
data class ConsoleLine(val text: String, val command: Boolean, val time: Double)

/** The phone's own client, as far as the pages know it, with [Pretend] at the other end instead of a printer. */
class Moonraker(val at: Pretend) {
    private var meta: Meta? = null
    val isU1 get() = true
    val macros get() = Pretend.MACROS

    private suspend fun wire() = delay(120)
    suspend fun poll(): Snapshot {
        val s = at.status(); val file = s.optJSONObject("print_stats")?.str("filename").orEmpty()
        if (file.isNotEmpty() && file != meta?.filename) meta = runCatching { metadata(file) }.getOrNull()
        return at.timed(Snapshot.parse(s, meta))
    }
    suspend fun motion(): Motion? { delay(40); return at.motion() }
    suspend fun reach(): List<Double>? = null
    fun currentMeta() = meta
    suspend fun metadata(file: String): Meta { wire(); return Meta.from(at.find(file)?.meta() ?: throw ApiError(404, "That file isn't on the printer any more."), file) }
    suspend fun files(): List<GFile> { wire(); return at.files.map { GFile(it.path, it.added, it.size) }.sortedByDescending { it.modified } }
    suspend fun deleteFile(path: String) { wire(); at.files.removeAll { it.path == path } }
    fun fileUrl(path: String) = path
    suspend fun bytes(path: String): ByteArray = Web.bytes(path)
    suspend fun console(): List<ConsoleLine> = at.said.toList()

    suspend fun gcode(script: String) { wire(); at.run(script) }
    suspend fun start(file: String) { wire(); at.start(file) }
    suspend fun pause() { wire(); at.hold(true) }
    suspend fun resume() { wire(); at.hold(false) }
    suspend fun cancel() { wire(); at.end("cancelled") }
    suspend fun emergencyStop() { wire(); at.stop() }
    suspend fun firmwareRestart() { wire(); at.restart() }
    suspend fun skip(part: String) { wire(); at.skip(part) }
    suspend fun light(l: Light, rgbw: List<Double>) { wire(); at.light = rgbw }
    suspend fun filter(f: AirFilter, on: Boolean) { wire(); at.filter = on }
    suspend fun coverFan(fan: String, percent: Int, c: TopCover) { wire(); if (fan == "inner") at.inner = percent / 100.0 else at.exhaust = percent / 100.0 }

    suspend fun act(script: String): List<String> { delay(1200); at.run(script); return emptyList() }
    suspend fun press(path: String) { wire() }
    suspend fun endCalibration() {}

    suspend fun setSpool(n: Int, reel: Reel?, colour: Int?): String? { delay(500); if (at.busy) return "Filament and color can be changed after the print."
        at.slots[n] = at.slots[n].let { s -> Slot(reel?.type ?: s.type, colour ?: s.color, true, reel?.kind ?: if (reel == null) s.kind else "", Filaments.GENERIC) }; return null }
    suspend fun setFlow(n: Int, high: Boolean): String? { delay(400); at.high[n] = high; return null }
    suspend fun setSize(n: Int, size: Double): String? { delay(400); if (at.busy) return "The nozzle's size can be changed after the print."; at.wide[n] = size; return null }
    suspend fun feed(n: Int, load: Boolean): String? = at.feed(n, load)
    suspend fun useNozzles(to: Map<Int, Int>): String? { wire(); at.route = (0..31).map { to[it] ?: it }; at.used = to.values.toSet(); return null }
    suspend fun straighten(to: Map<Int, Int>) { at.route = (0..31).toList() }
    suspend fun prepare(p: Prelude, used: Set<Int>?): String? { at.prelude = p; return null }

    suspend fun updates(again: Boolean = false): PrinterUpdates? { delay(if (again) 1500 else 200); return PrinterUpdates(listOf(Updatable("Moonraker", "v0.9.3", null), Updatable("Klipper", "v0.12.0", null), Updatable("Fluidd", "v1.34.0", null))) }
    suspend fun jobs(start: Int, many: Int): List<PastPrint> { wire(); return at.past().drop(start).take(many) }
    suspend fun totals(): Totals? { wire(); return Totals(214, 1_043_000.0, 3_120_000.0) }

    /** Puts a slice on the printer, as far as there is one. */
    suspend fun take(name: String, s: Sliced, made: Toolpath, picture: ByteArray?, copies: List<Copy>, slots: List<Slot>, heard: (Int) -> Unit): Boolean { for (k in 1..10) { delay(90); heard(k * 10) }; return at.take(Sample.of(name, s, made, picture, copies, slots), made) }

    companion object { fun isTimeout(@Suppress("UNUSED_PARAMETER") e: Throwable) = false }
}
