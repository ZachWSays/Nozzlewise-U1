package app.printdeck

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class Unauthorized : IOException("Moonraker refused this phone")
class ApiError(val code: Int, message: String) : IOException(message)

/** [h264] and [mjpeg] are live streams to try, best first; [snapshot] always works. */
data class Webcam(val name: String, val snapshot: String, val flipH: Boolean, val flipV: Boolean, val rotation: Int, val h264: String? = null, val mjpeg: String? = null) {
    /** The U1's own touchscreen, which the extended firmware offers as if it were a camera. Fine to look at, useless for judging a print. */
    val screen get() = "/screen/" in snapshot
    /** Snapmaker's own file with the newest picture. */
    val stock get() = "/files/camera/monitor.jpg" in snapshot
    val label get() = if (screen) "Printer screen" else pretty(name)
}
data class GFile(val path: String, val modified: Double, val size: Long)
data class ConsoleLine(val text: String, val command: Boolean, val time: Double)

/** Client for one printer's Moonraker API. [stockCamera]: whether to fall back to the slow camera of Snapmaker's own firmware. Only the U1 edition does; the owner's app always asks for real video. */
class Moonraker(private val p: Printer, private val stockCamera: Boolean = BuildConfig.U1, private val http: () -> OkHttpClient) {
    private var objects: List<String>? = null
    private var meta: Meta? = null
    private var metaTried = ""; private var printing = false
    private var clock: PrintClock? = null; private var clockFor = ""; private var clockTries = 0; private var clockAt = 0L
    var macros: List<String> = emptyList(); private set
    var isU1 = false; private set
    /** Lights that have only a white channel, such as the U1's chamber light. */
    var whiteOnly: Set<String> = emptySet(); private set
    /** Lights with a separate white channel next to the colors. */
    var withWhite: Set<String> = emptySet(); private set

    private fun url(path: String, vararg q: Pair<String, String>): HttpUrl =
        (p.base + path).toHttpUrl().newBuilder().apply { q.forEach { addQueryParameter(it.first, it.second) } }.build()

    private suspend fun call(req: Request.Builder, slow: Boolean = false): JSONObject = withContext(Dispatchers.IO) {
        if (p.apiKey.isNotBlank()) req.header("X-Api-Key", p.apiKey)
        val c = if (slow) http().newBuilder().readTimeout(10, TimeUnit.MINUTES).build() else http()
        c.newCall(req.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (r.header("X-PrintDeck-Unreachable") != null) throw IOException(text)
            val o = runCatching { JSONObject(text) }.getOrNull()
            if (r.code == 401) throw Unauthorized()
            if (!r.isSuccessful) throw ApiError(r.code, o?.optJSONObject("error")?.str("message")?.let(::readable) ?: "The printer answered ${r.code}")
            o ?: throw ApiError(r.code, "Unexpected answer from the printer")
        }
    }

    private suspend fun get(path: String, vararg q: Pair<String, String>) = call(Request.Builder().url(url(path, *q)))
    private suspend fun post(path: String, vararg q: Pair<String, String>, body: JSONObject = JSONObject(), slow: Boolean = false) =
        call(Request.Builder().url(url(path, *q)).post(body.toString().toRequestBody(JSON)), slow)

    /** Moonraker's own storage on the printer, where [Shared] is kept. Null when there is nothing under [key] yet. */
    suspend fun kept(key: String): JSONObject? = try { get("/server/database/item", "namespace" to Shared.SPACE, "key" to key).getJSONObject("result").optJSONObject("value") } catch (e: ApiError) { if (e.code == 404) null else throw e }
    suspend fun keep(key: String, value: JSONObject) { post("/server/database/item", body = JSONObject().put("namespace", Shared.SPACE).put("key", key).put("value", value)) }

    /** One full reading of the printer. */
    suspend fun poll(): Snapshot {
        val names = objects ?: try {
            get("/printer/objects/list").getJSONObject("result").getJSONArray("objects").strings().also { list ->
                objects = list
                macros = list.filter { it.startsWith("gcode_macro ") }.map { it.removePrefix("gcode_macro ") }.filterNot { it.startsWith("_") }.sorted()
                isU1 = "machine_state_manager" in list && "print_task_config" in list
                // The U1's own light is white only (lava/printer.cfg in Snapmaker's u1-klipper), also when the question below gets lost.
                if (isU1) { whiteOnly = list.filter { it == "led cavity_led" }.toSet(); withWhite = whiteOnly }
                if (macros.isNotEmpty() || list.any { it.startsWith("led ") || it.startsWith("neopixel ") || it.startsWith("dotstar ") }) runCatching { lightChannels(list) }
            }
        } catch (e: ApiError) {
            return down()
        }
        val want = JSONObject()
        names.filter { n -> n in WANTED || WANTED_PREFIX.any { n.startsWith(it) } || Light.isLight(n) || AirFilter.isFilter(n) }.forEach { want.put(it, JSONObject.NULL) }
        if (isU1) Tuning.WANTED.forEach { (n, l) -> if (n in names) want.put(n, org.json.JSONArray(l)) }
        val s = try {
            post("/printer/objects/query", body = JSONObject().put("objects", want)).getJSONObject("result").getJSONObject("status")
        } catch (e: ApiError) {
            objects = null // Klipper restarted; its object list may have changed
            return down()
        }
        val file = s.optJSONObject("print_stats")?.str("filename").orEmpty()
        val busy = s.optJSONObject("print_stats")?.str("state").let { it == "printing" || it == "paused" }
        val again = busy && !printing; printing = busy // a new print may be of a new file with an old name
        if (file.isNotEmpty() && (again || file != meta?.filename && metaTried != file)) {
            metaTried = file
            meta = runCatching { metadata(file) }.getOrNull() ?: meta?.takeIf { it.filename == file }
        }
        val snap = Snapshot.parse(s, meta)
        if (snap.phase == Phase.Down) objects = null
        return clock?.takeIf { clockFor == clockKey(meta) && file == meta?.filename }?.on(snap) ?: snap
    }

    private fun clockKey(m: Meta?) = "${m?.filename}|${m?.modified}|${m?.size}"
    /** Whether the time in the file being printed is still to be read. */
    fun wantsClock(s: Snapshot) = s.busy && meta?.let { it.filename == s.filename && it.size > 0 && (clockFor != clockKey(it) || clock == null && clockTries in 1..2 && System.nanoTime() / 1_000_000 - clockAt > 60_000) } == true

    /** Reads the slicer's time out of the file being printed: all of it, or pieces of a large one. A file without it is asked once. */
    suspend fun readClock(mobile: Boolean) {
        val m = meta ?: return; val key = clockKey(m)
        if (clockFor != key) { clockFor = key; clock = null; clockTries = 0 }
        clockTries++; clockAt = System.nanoTime() / 1_000_000
        val marks = try { withContext(Dispatchers.IO) {
            val r = PrintClock.Reader(); val u = fileUrl(m.filename).toString()
            if (m.size <= (if (mobile) PrintClock.WHOLE_MOBILE else PrintClock.WHOLE)) { piece(u, null) { r.read(it, 0, true) }; r.marks(m.estimated) }
            else {
                val n = PrintClock.PIECES; val step = (m.size - 3 * PrintClock.PIECE) / (n - 1)
                for (i in 0 until n) { val at = i * step; piece(u, at until at + PrintClock.PIECE) { r.read(it, at, i == 0) } }
                piece(u, m.size - 2 * PrintClock.PIECE until m.size) { r.read(it, m.size - 2 * PrintClock.PIECE, false) }
                repeat(2) { r.marks(m.estimated, m.size)?.let(PrintClock::wide)?.forEach { at -> piece(u, at until at + PrintClock.PIECE) { r.read(it, at, whole = false, extra = true) } } }
                r.marks(m.estimated, m.size)
            }
        } } catch (e: IOException) { return }
        if (clockFor != key) return
        clockTries = 9; clock = marks?.let { PrintClock(it, it.minutes * 60) }
    }

    private suspend fun piece(u: String, range: LongRange?, read: (java.io.InputStream) -> Unit) = kotlinx.coroutines.coroutineScope {
        val call = open(u, range); val stop = launch(Dispatchers.Default) { try { awaitCancellation() } finally { call.cancel() } }
        try { call.execute().use { r -> if (r.code != (if (range == null) 200 else 206)) throw IOException("No such piece (${r.code})"); r.body!!.byteStream().use(read) } } finally { stop.cancel() }
    }

    private suspend fun lightChannels(list: List<String>) {
        val conf = post("/printer/objects/query", body = JSONObject().put("objects", JSONObject().put("configfile", org.json.JSONArray(listOf("settings")))))
            .getJSONObject("result").getJSONObject("status").getJSONObject("configfile").getJSONObject("settings")
        asks = conf.keys().asSequence().any { k -> k.startsWith("gcode_macro ") && conf.optJSONObject(k)?.str("gcode")?.contains(Prompt.MARK) == true }
        fun section(l: String) = conf.optJSONObject(l) ?: conf.optJSONObject(l.lowercase())
        val leds = list.filter { it.startsWith("led ") }.mapNotNull { l -> section(l)?.let { l to it } }
        whiteOnly = leds.filter { (_, c) -> c.has("white_pin") && listOf("red_pin", "green_pin", "blue_pin").none(c::has) }.map { it.first }.toSet()
        withWhite = leds.filter { (_, c) -> c.has("white_pin") }.map { it.first }.toSet() +
            list.filter { l -> l.startsWith("neopixel ") && section(l)?.opt("color_order")?.toString()?.contains('W') == true }
    }

    private suspend fun down(): Snapshot {
        val info = get("/server/info").getJSONObject("result")
        val state = info.str("klippy_state")
        val msg = runCatching { get("/printer/info").getJSONObject("result").str("state_message") }.getOrDefault("")
        return Snapshot(phase = if (state == "startup" || state == "ready") Phase.Starting else Phase.Down, message = msg.ifBlank { "Klipper isn't running on the printer" })
    }

    private var noHistory = false
    /** The newest print in the printer's history, or null if it keeps none. */
    suspend fun latestJob(): Job? {
        if (noHistory) return null
        return try {
            get("/server/history/list", "limit" to "1", "order" to "desc").getJSONObject("result").getJSONArray("jobs").objects().firstOrNull()
                ?.let { Job(it.str("job_id"), it.str("status"), it.str("filename"), it.num("total_duration")) } ?: Job("none", "none", "", 0.0)
        } catch (e: ApiError) { if (e.code == 404) noHistory = true; null }
    }

    /** What the printer's updater found last, or [again] after a new look, which only reads but can take minutes. Null if it has no updater. */
    suspend fun updates(again: Boolean = false): PrinterUpdates? = try {
        PrinterUpdates.from((if (again) post("/machine/update/refresh", slow = true) else get("/machine/update/status")).getJSONObject("result"))
    } catch (e: ApiError) { if (e.code == 404 && !again) null else throw e }

    /** Older prints, the newest first, from [start] on. */
    suspend fun jobs(start: Int, many: Int): List<PastPrint> = get("/server/history/list", "limit" to "$many", "start" to "$start", "order" to "desc").getJSONObject("result").getJSONArray("jobs").objects().map(PastPrint::from)
    suspend fun totals(): Totals? = get("/server/history/totals").getJSONObject("result").optJSONObject("job_totals")?.let { Totals(it.num("total_jobs").toInt(), it.num("total_print_time"), it.num("total_filament_used")) }

    /** Puts a G-code file on the printer and answers with the name it got there. The printer checks that it arrived whole, and refuses it otherwise. */
    suspend fun upload(file: File, name: String, progress: (Int) -> Unit): String {
        val sum = withContext(Dispatchers.IO) { MessageDigest.getInstance("SHA-256").also { d -> file.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } } }.digest().joinToString("") { "%02x".format(it) } }
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = file.length()
            override fun writeTo(sink: BufferedSink) = file.source().use { s ->
                val all = file.length().coerceAtLeast(1); var sent = 0L
                while (true) { val n = s.read(sink.buffer, 65536); if (n < 0) break; sink.emitCompleteSegments(); sent += n; progress((sent * 100 / all).toInt()) }
            }
        }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("root", "gcodes").addFormDataPart("checksum", sum).addFormDataPart("file", name, body).build()
        val req = Request.Builder().url(url("/server/files/upload")).post(form); if (p.apiKey.isNotBlank()) req.header("X-Api-Key", p.apiKey)
        // The printer reads through the whole file before it answers, which takes a Raspberry Pi a while.
        val c = http().newBuilder().writeTimeout(1, TimeUnit.MINUTES).readTimeout(5, TimeUnit.MINUTES).build().newCall(req.build())
        val (code, text) = suspendCancellableCoroutine { k ->
            k.invokeOnCancellation { c.cancel() }
            c.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (k.isActive) k.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    val r = runCatching { response.use { r -> r.body?.string().orEmpty().let { if (r.header("X-PrintDeck-Unreachable") != null) throw IOException(it) else r.code to it } } }
                    if (k.isActive) r.fold({ k.resume(it) }, { k.resumeWithException(it) })
                }
            })
        }
        if (code == 401) throw Unauthorized()
        if (code !in 200..299) throw ApiError(code, when (code) {
            413 -> "The printer has no room for this file. Delete some old ones first."
            422 -> "The file was damaged on the way. Send it again."
            else -> runCatching { JSONObject(text).getJSONObject("error").str("message") }.getOrNull()?.let(::readable)?.ifBlank { null } ?: "The printer answered $code"
        })
        return runCatching { JSONObject(text).let { it.optJSONObject("result") ?: it }.getJSONObject("item").str("path") }.getOrNull()?.ifBlank { null } ?: name
    }

    /** How far the printer can move, as x and y from and to and the height, or null if it doesn't say. */
    suspend fun reach(): List<Double>? {
        val t = post("/printer/objects/query", body = JSONObject().put("objects", JSONObject().put("toolhead", org.json.JSONArray(listOf("axis_minimum", "axis_maximum")))))
            .getJSONObject("result").getJSONObject("status").optJSONObject("toolhead") ?: return null
        val low = t.optJSONArray("axis_minimum").doubles(); val high = t.optJSONArray("axis_maximum").doubles()
        return if (low.size < 3 || high.size < 3) null else listOf(low[0], high[0], low[1], high[1], high[2])
    }

    /**
     * Tells a U1 that the next file is made for these nozzles, counted from 0. The U1 can send a file's filaments to other nozzles, and what
     * was set for an earlier file may still stand. It also only feeds and prepares nozzles it was told about, as its own screen does.
     * Answers why it can't be done, or null. Other printers need nothing.
     */
    suspend fun useNozzles(all: Set<Int>): String? = useNozzles(all.associateWith { it })

    /** The same for a file whose filaments go to other nozzles: [to] has the nozzle for each filament of the file. The file itself stays as it is; the printer forgets this after the print. */
    suspend fun useNozzles(to: Map<Int, Int>): String? {
        if (!isU1) return null
        val now = poll(); if (now.busy) return "Another print is running."
        // What an earlier file left behind goes too, so that a filament nobody asked about can't end up at a nozzle that prints.
        val rest = (0..3).filter { it !in to && now.spools?.map?.getOrNull(it).let { m -> m != null && m != it } }.associateWith { it }
        gcode((to + rest).toSortedMap().map { (n, at) -> "SET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=$n MAP_EXTRUDER=$at\n" }.joinToString("") + "SET_PRINT_USED_EXTRUDERS EXTRUDERS=${to.values.toSortedSet().joinToString(",")}")
        val new = poll(); new.prelude?.used?.let { u -> to.values.find { it !in u }?.let { return "The printer didn't accept nozzle ${it + 1}." } }
        return to.entries.sortedBy { it.key }.find { (n, at) -> new.spools?.map?.getOrNull(n) != at }?.let { "The printer didn't accept nozzle ${it.value + 1}." }
    }

    /** Puts every filament back at the nozzle of its own number, after a print that didn't start. */
    suspend fun straighten(to: Map<Int, Int>) { if (isU1 && !poll().busy) gcode(to.keys.sorted().joinToString("\n") { "SET_PRINT_EXTRUDER_MAP CONFIG_EXTRUDER=$it MAP_EXTRUDER=${if (it < 4) it else 0}" }) }

    /** Sets what the U1 does before the next print, and reads it back. [used] are the nozzles to tune the flow of. Returns what went wrong. */
    suspend fun prepare(p: Prelude, used: Set<Int>?): String? {
        val now = poll(); if (now.busy) return "Another print is running."
        val set = now.prelude ?: return "The printer didn't say how it's set. Try again."
        gcode(p.script(used, used.orEmpty().any { it in set.spared }))
        val new = poll().prelude
        return if (new?.now == p && (!p.flow || used.orEmpty().all { it in new.used && it !in new.spared })) null else "The printer didn't take the settings for before the print. Try again."
    }

    /**
     * Writes down what is loaded at the U1's nozzle [n], with the command its own app uses; what is null stays as it is. Nothing
     * heats or moves. The printer drops its flow tuning for that nozzle, as it should for another filament, so never during a print.
     */
    suspend fun setSpool(n: Int, reel: Reel?, colour: Int?): String? {
        val now = poll(); val slot = now.spools?.slots?.getOrNull(n)
        if (!isU1 || slot == null) return "The printer didn't say what's loaded. It may still be starting up."
        if (now.busy) return "It's printing. This can be changed after the print."
        if (!slot.present) return "Nothing is loaded in nozzle ${n + 1}."
        if (slot.spool > 0 && spoolman) return "This comes from Spoolman. Take the spool off there first."
        if (slot.tagged) return "The printer read this spool's own tag, so it can't be changed here."
        gcode("SET_PRINT_FILAMENT_CONFIG CONFIG_EXTRUDER='$n'" + (reel?.let { " FILAMENT_TYPE='${it.type}' FILAMENT_SUBTYPE='${it.kind}' VENDOR='${Filaments.GENERIC}'" } ?: "") + (colour?.let { " FILAMENT_COLOR_RGBA='%06XFF'".format(it) } ?: ""))
        val new = poll().spools?.slots?.getOrNull(n)
        return if ((reel == null || new?.type == reel.type && new.kind == reel.kind) && (colour == null || new?.color == colour)) null else "The printer didn't take the change. Try again."
    }

    private val spoolman get() = isU1 && Roll.MACRO in macros

    /** Asks Spoolman through the printer, which knows where it is. */
    private suspend fun roller(path: String): Any? {
        val r = post("/server/spoolman/proxy", body = JSONObject().put("request_method", "GET").put("path", path).put("use_v2_response", true)).opt("result")
        // An older Moonraker hands over Spoolman's answer as it is.
        if (r !is JSONObject || !r.has("response") || !r.has("error")) return r
        r.optJSONObject("error")?.let { throw ApiError(it.optInt("status_code"), if (it.optInt("status_code") == 404) "Spoolman doesn't have this spool any more." else "The printer can't reach Spoolman. See if it is running.") }
        return r.opt("response")
    }

    /** Every spool in use. */
    suspend fun rolls(): List<Roll> = Roll.list(roller("/v1/spool") as? org.json.JSONArray ?: throw ApiError(0, "The printer didn't pass on Spoolman's list. Try again."))
    /** The one with this number, or null if it was deleted there. */
    suspend fun roll(id: Int): Roll? = try { (roller("/v1/spool/$id") as? JSONObject)?.let(Roll::from) } catch (e: ApiError) { if (e.code == 404) null else throw e }

    /**
     * Has the paxx12 firmware take over spool [id] from Spoolman for nozzle [n], or none with 0. It looks the spool up by itself a
     * moment later, sets filament and color by it, and links the spool's tag if it read one. Nothing heats or moves.
     */
    suspend fun setRoll(n: Int, id: Int): String? {
        val now = poll(); val slot = now.spools?.slots?.getOrNull(n)
        if (slot == null) return "The printer didn't say what's loaded. It may still be starting up."
        if (!spoolman) return "Spoolman isn't set up on the printer any more."
        if (now.busy) return "It's printing. This can be changed after the print."
        if (!slot.present) return "Nothing is loaded in nozzle ${n + 1}."
        if (id > 0 && roll(id) == null) return "Spoolman doesn't have this spool any more."
        gcode("${Roll.MACRO} CHANNEL=$n SPOOL_ID=$id")
        repeat(20) { if (poll().spools?.slots?.getOrNull(n)?.spool == id) return null; kotlinx.coroutines.delay(500) }
        return "The printer didn't take the change. See if Spoolman is running, then try again."
    }

    /** Tells the U1 that nozzle [n] is high flow or standard, as its own screen does. It is a note: nothing heats or moves. */
    suspend fun setFlow(n: Int, high: Boolean): String? {
        val now = poll(); if (!isU1 || now.nozzles[n]?.high == null) return "The printer didn't say what nozzles it has. It may still be starting up."
        if (now.busy) return "It's printing. This can be changed after the print."
        gcode("SET_NOZZLE_PROPERTIES EXTRUDER=${if (n == 0) "extruder" else "extruder$n"} VOLUME_TYPE=${if (high) Fitted.HIGH else "standard"}")
        return if (poll().nozzles[n]?.high == high) null else "The printer didn't take the change. Try again."
    }
    /** Tells the U1 what [size] the nozzle in toolhead [n] has, in the same way. */
    suspend fun setSize(n: Int, size: Double): String? {
        val now = poll(); if (!isU1 || now.nozzles[n]?.high == null) return "The printer didn't say what nozzles it has. It may still be starting up."
        if (now.busy) return "It's printing. This can be changed after the print."
        gcode("SET_NOZZLE_PROPERTIES EXTRUDER=${if (n == 0) "extruder" else "extruder$n"} DIAMETER=${Inside.trim(size)}")
        return if (poll().nozzles[n]?.size?.let { kotlin.math.abs(it - size) < 0.01 } == true) null else "The printer didn't take the change. Try again."
    }

    /**
     * Has the U1 load or unload toolhead [n], as its own screen does: it heats, moves and cleans by itself. Comes back when that is over, minutes later, with what went wrong or null.
     * The printer carries on also when the phone loses touch, so nothing is ever sent twice; its own account of the feeder is what counts.
     */
    suspend fun feed(n: Int, load: Boolean): String? {
        val now = poll(); if (!isU1 || Feeder.MACRO !in macros) return "This printer can't load filament by itself."
        now.noFeeding(n, load)?.let { return it }
        var said: ApiError? = null; var lost = false
        try { gcode("${Feeder.MACRO} EXTRUDER=$n ${if (load) "LOAD" else "UNLOAD"}=1") } catch (e: ApiError) { said = e } catch (e: Unauthorized) { throw e } catch (e: IOException) { lost = true; kotlinx.coroutines.delay(3_000) }
        var f: Feeder? = null; val until = System.nanoTime() + 15 * 60_000_000_000L
        while (System.nanoTime() < until) {
            f = try { poll().let { if (n !in it.feeders) break; it.feeders[n] } } catch (e: Unauthorized) { throw e } catch (e: IOException) { null }
            if (f != null && f.doing == null) break
            kotlinx.coroutines.delay(2_000)
        }
        val done = if (load) f?.loaded == true else f != null && f.error == Feeder.OK && !f.loaded
        return when {
            said != null -> f?.trouble ?: said.message ?: "The printer refused."
            f == null || f.doing != null -> "Lost touch with the printer. It carries on by itself, so look at its screen."
            done -> null
            f.trouble != null -> f.trouble
            lost -> "The printer didn't hear it. Try again."
            else -> "The printer didn't ${if (load) "load" else "unload"} it. Look at its screen."
        }
    }

    /**
     * Runs [script] to its end, however long that takes, and answers with what the printer said meanwhile. When the phone loses touch, the printer
     * carries on: then this waits behind it with a command that does nothing (M400) and reads in the console how it went. Nothing is sent twice.
     */
    suspend fun act(script: String): List<String> {
        val from = said(1).lastOrNull()?.time ?: 0.0
        try { gcode(script) } catch (e: ApiError) { throw e } catch (e: Unauthorized) { throw e } catch (e: IOException) {
            val until = System.nanoTime() + 45 * 60_000_000_000L
            while (true) {
                kotlinx.coroutines.delay(3_000); if (System.nanoTime() > until) throw e
                try { poll().let { if (it.phase == Phase.Down || it.phase == Phase.Starting) throw ApiError(0, "The printer stopped. ${it.message}".trim()) }; gcode("M400"); break } catch (x: ApiError) { throw x } catch (x: Unauthorized) { throw x } catch (x: IOException) { }
            }
            val all = said(1000); val lines = all.filter { it.time > from }
            // When the console has scrolled past everything from before, the command itself may be gone from it too.
            if ((from == 0.0 || lines.size < all.size) && lines.none { it.command && it.text.trim() == script.trim() }) throw ApiError(0, "The printer didn't hear it. Try again.")
            lines.firstOrNull { !it.command && it.text.startsWith("!!") }?.let { throw ApiError(0, readable(it.text.removePrefix("!!"))) }
        }
        return said(1000).filter { it.time > from && !it.command }.map { it.text }
    }
    /** One of the U1's own calls for what can't wait in line behind a running command. */
    suspend fun press(path: String) { val r = post("/printer/$path").optJSONObject("result"); if (r?.str("state") == "error") throw ApiError(400, r.str("message").ifBlank { "The printer refused that" }) }

    /** Ends a calibration that the printer is still in, such as one from before the app was closed. */
    suspend fun endCalibration() {
        when (poll().tuning?.running) {
            Calibration.Level -> press("bed_mesh/abort_probe_mesh")
            Calibration.Offsets -> { press("extruder_offset_calibration/probe_abort"); act("EXTRUDER_OFFSET_ACTION_EXIT") }
            Calibration.Screws -> { press("auto_screws_tilt_adjust/abort_screws_adjust"); act("AUTO_SCREWS_TILT_ADJUST_EXIT") }
            Calibration.Home -> act("EXIT_HOMING_ORIGIN_CALIBRATION")
            else -> {}
        }
    }

    fun currentMeta() = meta
    suspend fun metadata(file: String) = Meta.from(get("/server/files/metadata", "filename" to file).getJSONObject("result"), file)
    suspend fun files() = get("/server/files/list", "root" to "gcodes").getJSONArray("result").objects()
        .map { GFile(it.str("path"), it.num("modified"), it.num("size").toLong()) }.sortedByDescending { it.modified }
    suspend fun deleteFile(path: String) = call(Request.Builder().url(fileUrl(path)).delete())
    fun fileUrl(path: String): HttpUrl = (p.base + "/server/files/gcodes").toHttpUrl().newBuilder().apply { path.split('/').forEach(::addPathSegment) }.build()

    /** Where the nozzle is at this moment, or null while the printer can't say. Small enough to ask for a few times a second. */
    /** What the printer goes by now that some calibration prints change and set back. Only reads. */
    suspend fun habits(n: Int): Habits { val e = if (n == 0) "extruder" else "extruder$n"
        val s = post("/printer/objects/query", body = JSONObject().put("objects", JSONObject().put("toolhead", JSONArray(listOf("square_corner_velocity"))).put(e, JSONArray(listOf("pressure_advance"))).put("configfile", JSONArray(listOf("settings"))))).optJSONObject("result")?.optJSONObject("status") ?: return Habits()
        return Habits.from(s.optJSONObject(e)?.let { s.put("extruder", it) } ?: s)
    }

    suspend fun motion(): Motion? {
        val r = post("/printer/objects/query", body = JSONObject().put("objects", MOTION)).optJSONObject("result") ?: return null
        val s = r.optJSONObject("status") ?: return null; val head = s.optJSONObject("toolhead"); val live = s.optJSONObject("motion_report")
        val at = (live?.optJSONArray("live_position") ?: head?.optJSONArray("position")).doubles().takeIf { it.size > 2 } ?: return null
        val off = s.optJSONObject("gcode_move")?.optJSONArray("homing_origin").doubles(); fun off(i: Int) = off.getOrElse(i) { 0.0 }
        return Motion(r.optDouble("eventtime").takeIf { it.isFinite() } ?: (System.nanoTime() / 1e9), at[0] - off(0), at[1] - off(1), at[2] - off(2), live?.num("live_velocity") ?: 0.0, s.optJSONObject("virtual_sdcard")?.num("file_position")?.toLong() ?: 0, Heater(head?.str("extruder").orEmpty(), 0.0, 0.0).tool ?: 0)
    }

    /** Gets a file that is on the printer. [heard] is told how far it is, from 0 to 1, when the size is known. */
    suspend fun fetch(path: String, to: File, heard: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val call = open(fileUrl(path).toString()); val stop = launch(Dispatchers.Default) { try { awaitCancellation() } finally { call.cancel() } } // reading waits for nobody
        try { call.execute().use { r ->
            if (!r.isSuccessful) throw ApiError(r.code, "The printer wouldn't hand over the file (${r.code})")
            val b = r.body!!; val all = b.contentLength(); var n = 0L; val buf = ByteArray(1 shl 16)
            to.outputStream().use { o -> b.byteStream().use { i -> while (true) { val k = i.read(buf); if (k < 0) break; o.write(buf, 0, k); n += k; if (all > 0) heard(n.toFloat() / all) } } }
            if (all > 0 && n != all) throw IOException("The file came only in part")
        } } finally { stop.cancel() }
    }

    suspend fun start(file: String) {
        val r = post("/printer/print/start", "filename" to file, slow = true).optJSONObject("result")
        if (r?.str("state") == "error") throw ApiError(400, r.str("message").ifBlank { "The printer refused to start" }) // the U1 says no this way
    }
    suspend fun pause() = post("/printer/print/pause", slow = true)
    suspend fun resume() = post("/printer/print/resume", slow = true)
    suspend fun cancel() = post("/printer/print/cancel", slow = true)
    suspend fun emergencyStop() = post("/printer/emergency_stop")
    suspend fun skip(part: String) = gcode("EXCLUDE_OBJECT NAME=$part")
    suspend fun firmwareRestart() = post("/printer/firmware_restart").also { objects = null }
    /** Uses the same call as the U1's touchscreen, which acts at once and leaves the saved run-on time alone. */
    suspend fun coverFan(fan: String, percent: Int, c: TopCover) {
        val r = try {
            post("/printer/control/purifier", body = JSONObject().put("fan", fan).put("speed", percent).put("skip_delay", 1)).optJSONObject("result")
        } catch (e: ApiError) {
            if (e.code != 404) throw e
            val delay = if (fan == "exhaust") c.exhaustDelay else c.circulationDelay
            gcode(if (percent > 0) "SET_PURIFIER FAN=$fan SPEED=${percent / 100.0}" else "SET_PURIFIER FAN=$fan SPEED=0 DELAY_OFF=0\nSET_PURIFIER FAN=$fan DELAY_OFF=$delay")
            null
        }
        if (r?.str("state") == "error") throw ApiError(400, r.str("message").removePrefix("[purifier] ").ifBlank { "The top cover refused that" })
    }

    sealed interface Shutdown { data object Accepted : Shutdown; data object Unclear : Shutdown; data class Refused(val why: String) : Shutdown }

    /** Shuts down the computer Klipper runs on. It may answer, or close the connection because it is already going down. */
    suspend fun shutdownHost(): Shutdown = try {
        post("/machine/shutdown"); Shutdown.Accepted
    } catch (e: ApiError) { Shutdown.Refused(e.message.orEmpty()) } catch (e: Unauthorized) { Shutdown.Refused(e.message.orEmpty()) } catch (e: IOException) {
        if (listOf("EOF", "reset by peer", "closed", "unexpected end").any { it in e.message.orEmpty() }) Shutdown.Accepted else Shutdown.Unclear
    }

    /** Whether anything at all still answers at this address. */
    suspend fun answers(seconds: Long = 4): Boolean = try { withContext(Dispatchers.IO) { http().newBuilder().callTimeout(seconds, TimeUnit.SECONDS).build().newCall(Request.Builder().url(p.base + "/server/info").build()).execute().use { it.header("X-PrintDeck-Unreachable") == null } } } catch (e: IOException) { false }

    suspend fun filter(f: AirFilter, on: Boolean) {
        val pin = f.pin.substringAfter(' ')
        if (on && f.asked && !f.running) {
            // The device turned down an earlier request. It only listens to a change, so take the request back first.
            gcode("SET_PIN PIN=$pin VALUE=0")
            kotlinx.coroutines.delay(2_500)
        }
        gcode("SET_PIN PIN=$pin VALUE=${if (on) 1 else 0}")
    }

    suspend fun light(l: Light, rgbw: List<Double>) {
        val (r, g, b, w) = (if (l.coarse) rgbw.map(Light::toCoarse) else rgbw).map { String.format(java.util.Locale.US, "%.3f", it.coerceIn(0.0, 1.0)) }
        gcode("SET_LED LED=${l.name} RED=$r GREEN=$g BLUE=$b WHITE=$w SYNC=0")
    }

    suspend fun gcode(script: String) = post("/printer/gcode/script", body = JSONObject().put("script", script), slow = true)
    /** Whether any macro here asks questions. Most printers have none, and then the console isn't read for them. */
    var asks = false; private set
    private var asked: Prompt? = null
    suspend fun prompt(): Prompt? = Prompt.read(console(), asked).also { asked = it }
    suspend fun console() = said(150)
    private suspend fun said(many: Int) = get("/server/gcode_store", "count" to "$many").getJSONObject("result").getJSONArray("gcode_store").objects()
        .map { ConsoleLine(it.str("message"), it.str("type") == "command", it.num("time")) }

    suspend fun webcams(): List<Webcam> {
        val list = runCatching { get("/server/webcams/list").getJSONObject("result").getJSONArray("webcams").objects() }.getOrDefault(emptyList())
        val cams = list.filter { it.optBoolean("enabled", true) }.mapNotNull(::camera)
        val u1Default = "${p.web}/webcam"
        if (!isU1) return cams.sortedBy { it.screen }
        // Snapmaker's own firmware lists no camera. It keeps one picture in a file, new as long as someone asks for it. The extended firmware has a camera server with
        // real video, unless it was told to use Snapmaker's. Stock answers every address it doesn't know with its web page, so what comes back has to be looked at.
        val real = cams.filterNot { it.screen }; val video = if (stockCamera && (real.isEmpty() || real.any { STOCK_U1 in it.snapshot })) isPicture("$u1Default/snapshot.jpg") else true
        // With remote screen switched on in the firmware the picture is there, listed as a webcam or not.
        val screen = cams.filter { it.screen }.ifEmpty { Webcam("gui", "${p.web}/screen/snapshot", false, false, 0).let { if (isPicture(it.snapshot)) listOf(it) else emptyList() } }
        return real.ifEmpty { listOf(Webcam("Camera", if (video) "$u1Default/snapshot.jpg" else "${p.base}/server$STOCK_U1", false, false, 0)) }
            .map { if (video && it.h264 == null && (STOCK_U1 in it.snapshot || it.snapshot.startsWith(u1Default + "/"))) it.copy(h264 = "$u1Default/stream.h264", mjpeg = "$u1Default/stream.mjpg?fps=10") else it }
            .sortedBy { STOCK_U1 in it.snapshot } + screen
    }

    private suspend fun isPicture(u: String) = runCatching { bytes(u) }.getOrNull().let { it != null && it.size > 2 && it.indexOfFirst { b -> b > 32 || b < 0 }.let { n -> n >= 0 && it[n] != '<'.code.toByte() && it[n] != '{'.code.toByte() } }

    private fun camera(c: JSONObject): Webcam? {
        val stream = c.str("stream_url"); val service = c.str("service")
        val shot = c.str("snapshot_url").ifBlank { stream.takeIf { "action=stream" in it }?.replace("action=stream", "action=snapshot").orEmpty() }
        if (shot.isBlank()) return null
        val cam = Webcam(c.str("name").ifBlank { "Camera" }, resolve(shot), c.optBoolean("flip_horizontal"), c.optBoolean("flip_vertical"), c.optInt("rotation"))
        val path = stream.substringBefore('?').trimEnd('/')
        val plain = service.startsWith("mjpegstreamer") || service.isBlank() || "action=stream" in stream || Regex("\\.mjpe?g$").containsMatchIn(path)
        return when {
            // paxx12's stream-http and camera-streamer both keep these next to their WebRTC page.
            path.endsWith("/webrtc") || path.endsWith("/player") -> resolve(path.substringBeforeLast('/')).let { cam.copy(h264 = "$it/stream.h264", mjpeg = "$it/stream.mjpg?fps=10") }
            stream.isNotBlank() && plain -> cam.copy(mjpeg = resolve(stream))
            else -> cam
        }
    }

    /** A call for a live stream. Its read timeout only fires if the camera goes silent. */
    fun open(u: String, range: LongRange? = null): okhttp3.Call {
        val b = Request.Builder().url(u); if (range != null) b.header("Range", "bytes=${range.first}-${range.last}")
        if (p.apiKey.isNotBlank() && u.startsWith(p.base)) b.header("X-Api-Key", p.apiKey)
        return http().newCall(b.build())
    }

    /** Webcam addresses are usually relative, or point at the printer itself as "localhost". */
    private fun resolve(u: String): String = when {
        u.startsWith("http") -> u.replace(Regex("^(https?)://(localhost|127\\.0\\.0\\.1)(?=[:/]|$)"), "$1://${p.host}")
        u.startsWith("/server/") -> p.base + u
        u.startsWith("/") -> p.web + u
        else -> "${p.web}/$u"
    }

    suspend fun bytes(u: String): ByteArray = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(u).header("Cache-Control", "no-cache")
        if (p.apiKey.isNotBlank() && (u.startsWith(p.base) || u.startsWith("${p.web}/screen/"))) b.header("X-Api-Key", p.apiKey)
        http().newCall(b.build()).execute().use { r -> if (!r.isSuccessful) throw ApiError(r.code, "No picture from the camera (${r.code})"); r.body!!.bytes() }
    }

    /** Snapmaker's stock camera service sleeps unless something asks for pictures over the websocket. */
    fun wakeCamera(c: Webcam) {
        if (!isU1 || STOCK_U1 !in c.snapshot) return
        val b = Request.Builder().url("${p.base}/websocket")
        if (p.apiKey.isNotBlank()) b.header("X-Api-Key", p.apiKey)
        http().newWebSocket(b.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"jsonrpc":"2.0","method":"camera.start_monitor","params":{"domain":"lan","interval":0,"req_id":7},"id":7}""")
            }
            override fun onMessage(webSocket: WebSocket, text: String) { if ("\"id\":" in text.replace(" ", "")) webSocket.close(1000, null) }
        })
    }

    companion object {
        private const val STOCK_U1 = "/files/camera/monitor.jpg"
        private val JSON = "application/json".toMediaType()
        private val MOTION = JSONObject().apply { for ((k, v) in mapOf("motion_report" to listOf("live_position", "live_velocity"), "virtual_sdcard" to listOf("file_position"), "toolhead" to listOf("extruder", "position"), "gcode_move" to listOf("homing_origin"))) put(k, org.json.JSONArray(v)) }
        private val WANTED = setOf("machine_state_manager", "print_stats", "virtual_sdcard", "webhooks", "heater_bed", "toolhead", "gcode_move", "fan", "exclude_object", "exception_manager",
            "purifier", "dragonbreath", "print_task_config", "temperature_sensor cavity", "extruder", "extruder1", "extruder2", "extruder3", "extruder4", "extruder5")
        private val WANTED_PREFIX = listOf("heater_generic ", "filament_switch_sensor ", "filament_motion_sensor ", "filament_feed ")

        /** Klipper wraps G-code errors in a Python dict; show only its message. */
        fun readable(m: String) = coded(m) ?: (Regex("""['"]message['"]:\s*(['"])(.*?)\1\s*[,}]""").find(m)?.groupValues?.get(2) ?: m).replace("\\n", "\n").trim()

        /** The U1 packs many of its errors in a line of its own: {"coded": "0003-0530-0000-0011", "msg":"The plate has not been removed"}. */
        private fun coded(m: String) = if ("\"coded\"" !in m && "\\\"coded" !in m) null else Regex("""\\?"msg\\?"\s*:\s*\\?"(.*?)\\?"\s*[,}]""").find(m)?.groupValues?.get(1)?.trim()?.ifEmpty { null }?.replaceFirstChar { it.uppercase() }

        fun isTimeout(e: Throwable) = e is SocketTimeoutException
    }
}
