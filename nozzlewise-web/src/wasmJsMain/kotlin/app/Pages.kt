package app.printdeck

import android.content.Context
import kotlinx.browser.localStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The phone's own, as far as the pages ask it, for one pretend printer. Nothing is kept but the theme. */
class Repo(@Suppress("UNUSED_PARAMETER") ctx: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val client = Moonraker(Pretend())
    val printers = MutableStateFlow(listOf(PrinterState(Printer("u1", "Snapmaker U1", "demo", 7125, care = listOf(Care(Care.ideas[0].first, 300, 190.0), Care(Care.ideas[4].first, 50, 260.0)), solid = true), webcams = listOf(Webcam("case", "prints/camera.jpg")))))
    val settings = MutableStateFlow(Settings()); val look = MutableStateFlow(Look()); val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val viewing = MutableStateFlow<Map<String, String>>(emptyMap()); val refreshing = MutableStateFlow<Set<String>>(emptySet()); val metered = MutableStateFlow(false)
    val feeding = MutableStateFlow<Set<Pair<String, Int>>>(emptySet()); val feedTrouble = MutableStateFlow<Map<Pair<String, Int>, String>>(emptyMap())
    val calibrating = MutableStateFlow<Set<String>>(emptySet())
    var prelude = Prelude()
    fun setLook(l: Look, @Suppress("UNUSED_PARAMETER") keep: Boolean = true) { look.value = l }
    private val lit = HashMap<String, List<Double>>()

    fun run() { scope.launch { while (true) { client.at.catchUp(); read(); delay(500) } } }
    private suspend fun read() { val s = client.poll(); set("u1") { it.copy(link = Link.Online, snap = s, meta = client.currentMeta(), isU1 = true, macros = client.macros, whiteOnly = setOf("led cavity_led"), withWhite = setOf("led cavity_led"), hours = 289.7, risk = 0.04f, kept = s.spools, ways = if (s.busy) s.filename to s.spools!!.map else it.ways) }
        state("u1")?.let { x -> s.lights.forEach { l -> x.glow(l).let { v -> if (v.max() > 0.01) lit[l.id] = v } } } }
    private fun set(id: String, f: (PrinterState) -> PrinterState) = printers.update { l -> l.map { if (it.printer.id == id) f(it) else it } }

    fun state(id: String) = printers.value.find { it.printer.id == id }
    fun client(id: String): Moonraker? = client.takeIf { state(id) != null }
    fun edit(p: Printer) = set(p.id) { it.copy(printer = p) }
    fun order(@Suppress("UNUSED_PARAMETER") ids: List<String>) {}
    fun wake() { scope.launch { read() } }
    fun refresh(ids: List<String>) { scope.launch { refreshing.update { it + ids }; delay(900); read(); refreshing.update { it - ids.toSet() } } }

    fun command(id: String, done: String? = null, @Suppress("UNUSED_PARAMETER") quiet: Boolean = false, block: suspend Moonraker.() -> Unit) = scope.launch {
        try { client(id)?.block(); done?.let(messages::tryEmit) } catch (e: CancellationException) { throw e } catch (e: Exception) { messages.tryEmit(explain(e)) }
        read()
    }
    fun lit(s: PrinterState, l: Light): List<Double> = lit[l.id] ?: if (l.id in s.whiteOnly) listOf(0.0, 0.0, 0.0, 1.0) else listOf(1.0, 1.0, 1.0, 0.0)
    fun lights(id: String, on: Boolean) { val s = state(id) ?: return; val each = s.snap?.lights.orEmpty().map { it to if (on) lit(s, it) else listOf(0.0, 0.0, 0.0, 0.0) }; command(id) { each.forEach { (l, v) -> light(l, v) } } }

    suspend fun readSpools(@Suppress("UNUSED_PARAMETER") id: String): String? { delay(350); read(); return null }
    suspend fun setSpool(id: String, n: Int, reel: Reel?, colour: Int?, name: String? = null): String? {
        val why = client.setSpool(n, reel, colour); read(); if (why == null) state(id)?.snap?.spools?.slots?.getOrNull(n)?.let { Context().presets.name(id, n, it, name) }; return why
    }
    suspend fun rolls(@Suppress("UNUSED_PARAMETER") id: String): Result<List<Roll>> = Result.success(emptyList())
    suspend fun setRoll(@Suppress("UNUSED_PARAMETER") id: String, @Suppress("UNUSED_PARAMETER") n: Int, @Suppress("UNUSED_PARAMETER") roll: Roll?): String? = null
    suspend fun weigh(@Suppress("UNUSED_PARAMETER") id: String) {}
    fun feed(id: String, n: Int, load: Boolean) { val at = id to n; if (feeding.value.isNotEmpty()) return; feeding.update { it + at }; feedTrouble.update { it - at }
        scope.launch { val why = try { client.feed(n, load) } finally { feeding.update { it - at }; read() }; messages.tryEmit(why ?: if (load) "Nozzle ${n + 1} is loaded" else "Pull the filament out now") } }
    suspend fun setFlow(id: String, n: Int, high: Boolean): String? { client.setFlow(n, high); state(id)?.printer?.let { p -> edit(p.copy(highFlow = if (high) p.highFlow + n else p.highFlow - n)) }; read(); return null }
    suspend fun habits(@Suppress("UNUSED_PARAMETER") id: String, @Suppress("UNUSED_PARAMETER") n: Int): Habits? { delay(300); return Habits(5.0, 0.02) }
    suspend fun setSize(id: String, n: Int, size: Double): String? { val why = client.setSize(n, size); read(); return why }
    fun setHardened(id: String, n: Int, on: Boolean) { state(id)?.printer?.let { edit(it.harden(n, on)) } }

    fun startPrint(id: String, file: String, anyway: Boolean, known: Meta? = null, nozzles: Set<Int>? = null, prelude: Prelude? = null, tune: Set<Int>? = null, route: Route? = null) = scope.launch {
        try {
            if (client.poll().busy) { messages.tryEmit("Not started. Another print is running."); return@launch }
            if (route != null) client.useNozzles(route.to)
            if (prelude != null) client.prepare(prelude, tune)
            client.start(file); messages.tryEmit("Print started")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { messages.tryEmit(explain(e)) }
        read()
    }
    val parcel = MutableStateFlow<Parcel?>(null); private var posting: kotlinx.coroutines.Job? = null
    fun send(id: String, slicer: Slicer, slice: Sliced) {
        val cut = slice.cut ?: return; val made = slicer.made ?: return; val copies = slicer.copies; val picture = slicer.picture?.let { t -> runCatching { java.util.Base64.getDecoder().decode(t.substringAfter("thumbnail begin").substringAfter("\n").substringBefore("; thumbnail end").replace(Regex("[;\\s]"), "")) }.getOrNull() }
        posting?.cancel(); parcel.value = Parcel.Going(cut, 0)
        posting = scope.launch {
            val name = Parcel.name(cut.title, client.at.files.map { it.path })
            val room = client.take(name, slice, made, picture, copies, client.at.slots) { p -> parcel.update { if (it is Parcel.Going && it.cut === cut) it.copy(percent = p) else it } }
            read(); if (room) messages.tryEmit("The demo finished its sample print early, so yours can start.")
            parcel.value = Parcel.There(cut, id, name, slice.meta(name)!!.copy(thumb = client.metadata(name).thumb))
        }
    }
    fun stopSending() { posting?.cancel(); parcel.value = null }
    fun askToStart(ask: Boolean) = parcel.update { if (it is Parcel.There) it.copy(ask = ask) else it }
    fun powerOn(@Suppress("UNUSED_PARAMETER") id: String) {}
    fun powerOff(@Suppress("UNUSED_PARAMETER") id: String, @Suppress("UNUSED_PARAMETER") blind: Boolean) {}

    fun explain(e: Exception) = Companion.explain(e)
    companion object { fun explain(e: Exception): String = if (e is ApiError) e.message ?: "The printer refused that" else "Can't reach the printer" }
}
