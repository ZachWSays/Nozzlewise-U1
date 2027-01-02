package app.printdeck

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import tailnet.Node
import tailnet.Tailnet
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.TimeUnit

data class TailState(val state: String = "Starting", val authUrl: String = "", val self: String = "", val account: String = "", val expiry: Long = 0, val error: String = "") {
    val running get() = state == "Running"
    val needsLogin get() = state == "NeedsLogin"
}

data class PrinterState(
    val printer: Printer, val link: Link = Link.Connecting, val snap: Snapshot? = null, val meta: Meta? = null, val error: String = "",
    val risk: Float? = null, val cameraSilent: Boolean = false, val offlineSince: Long = 0, val webcams: List<Webcam> = emptyList(), val macros: List<String> = emptyList(), val isU1: Boolean = false,
    val whiteOnly: Set<String> = emptySet(), val withWhite: Set<String> = emptySet(),
    /** How long it has printed in all, by its own count. */
    val hours: Double? = null,
    /** What the plug last reported, whether the printer is booting after being switched on, and the current step of switching off. */
    val power: Power? = null, val booting: Boolean = false, val powerStep: String? = null, val powerNote: String? = null,
    /** The spools of Spoolman that are loaded now, by their number there. */
    val rolls: Map<Int, Roll> = emptyMap(),
    /** The phone isn't on the printer's network and has no other way to it, so not hearing from it means nothing. */
    val away: Boolean = false,
    /** What the printer last said is loaded, also from before the app was started. Only to slice with: a print is checked against what the printer says at that moment. */
    val kept: Spools? = null,
    /** The file last seen printing, and the nozzle each of its filaments went to. The printer forgets that as soon as the print is over. */
    val ways: Pair<String, List<Int>>? = null,
) {
    /** Spoolman is set up on this printer, which takes the paxx12 firmware. */
    val spoolman get() = isU1 && Roll.MACRO in macros
    /** One nozzle and no spool record of its own, so the person can say what is loaded. */
    val tellsLoaded get() = snap != null && snap.spools == null && snap.heaters.count { it.name.startsWith("extruder") } == 1
    /** The printer's own record if it has one, otherwise what the person entered, which also holds while the printer is off. */
    fun spools(now: Snapshot? = snap) = now?.spools ?: if ((tellsLoaded || snap == null && !isU1) && printer.loaded.isNotEmpty()) Spools.single(printer.loaded, printer.loadedColour) else null
    /** What to slice with: as [spools], or what was there when the printer last answered. */
    val seen get() = spools() ?: kept
    /** Red, green, blue and white. A light without a white of its own may still report one, which it shows as all three. */
    fun glow(l: Light): List<Double> = l.color.map { if (l.coarse) Light.fromCoarse(it) else it }.let { if (l.id in whiteOnly) listOf(0.0, 0.0, 0.0, it.max()) else if (l.id !in withWhite && it[3] > 0.01 && it.take(3).all { c -> c < 0.01 }) listOf(it[3], it[3], it[3], 0.0) else if (l.id in withWhite) it else it.take(3) + 0.0 }
    val switchedOff get() = link == Link.Offline && power == Power.Off
    /** There is a print to show in 3D: one that is going on, or that has just finished. */
    val solidToo get() = snap != null && snap.filename.isNotEmpty() && (snap.busy || snap.phase == Phase.Complete)
    val webcam get() = webcams.find { it.name == printer.camera && !it.screen } ?: webcams.firstOrNull { !it.screen }
}

data class Settings(
    val watch: Boolean = true,
    val notify: Set<Kind> = if (BuildConfig.U1) setOf(Kind.Finished, Kind.Paused, Kind.Problem, Kind.Care) else Kind.entries.toSet(),
    val threshold: Float = 0.75f,
    val goveeKey: String = "",
    /** Show the cameras in the list of printers all the time, not only of those that are printing. */
    val cameras: Boolean = true,
    /** In the app for any U1: keep the filaments even between the person's own devices, through their printer. The owner's own app always does. */
    val share: Boolean = false,
)

/** A sliced file on its way to a printer. [cut] tells which slice it is. */
sealed interface Parcel {
    val cut: Cut
    data class Going(override val cut: Cut, val percent: Int) : Parcel
    /** Arrived as [path]. [ask] is true while the question whether to start it is on the screen. */
    data class There(override val cut: Cut, val id: String, val path: String, val meta: Meta, val ask: Boolean = true) : Parcel
    data class Lost(override val cut: Cut, val why: String) : Parcel

    companion object {
        /** A name every printer takes, which none of the [taken] files has: Klipper ignores capitals, and the U1 can't open names with a "#". */
        fun name(title: String, taken: Collection<String>): String {
            val plain = title.map { if (it.code in 32..126 && (it.isLetterOrDigit() || it in " ._-+()")) it else '_' }.joinToString("").trim(' ', '.').take(80).trim().ifEmpty { "Model" }
            val lower = taken.map { it.lowercase() }.toSet()
            return generateSequence(1) { it + 1 }.map { if (it == 1) "$plain.gcode" else "$plain-$it.gcode" }.first { it.lowercase() !in lower }
        }

        /** Why a file for [cut] must not go to a printer with this many [nozzles] and this [reach], or null. */
        fun mismatch(cut: Cut, printer: String, nozzles: Int, reach: List<Double>?): String? = when {
            nozzles != cut.nozzles -> "This was sliced for a printer with ${cut.nozzles} nozzle${if (cut.nozzles == 1) "" else "s"}, and the $printer has $nozzles."
            reach != null && cut.room.let { r -> r[0] < reach[0] - 1 || r[1] > reach[1] + 1 || r[2] < reach[2] - 1 || r[3] > reach[3] + 1 || r[4] > reach[4] + 1 } -> "This was sliced for another bed: it would print where the $printer can't reach."
            else -> null
        }

        /** Checks that [printer] can print this file and puts it there. Answers with the name it got. */
        suspend fun deliver(c: Moonraker, printer: String, cut: Cut, file: File, progress: (Int) -> Unit): String {
            val now = withTimeoutOrNull(15_000) { c.poll() } ?: throw ApiError(0, "The printer didn't answer. Try again.")
            val nozzles = now.heaters.count { it.name.startsWith("extruder") }
            if (nozzles == 0) throw ApiError(0, "The printer isn't ready. ${now.message}".trim())
            mismatch(cut, printer, nozzles, runCatching { c.reach() }.getOrElse { if (it is CancellationException) throw it else null })?.let { throw ApiError(0, it) }
            return c.upload(file, name(cut.title, c.files().map { it.path }), progress)
        }
    }
}

/** Owns the tailnet connection, one polling loop per printer, and everything saved on the phone. */
class Repo(private val ctx: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val tail = MutableStateFlow(TailState())
    val printers = MutableStateFlow<List<PrinterState>>(emptyList())
    val settings = MutableStateFlow(Settings())
    val look = MutableStateFlow(if (BuildConfig.U1) Look.THEMES.first { it.first == "Material dark" }.second else Look())
    val searching = MutableStateFlow(false)
    /** How each printer's camera is being shown, for the printer settings page. */
    val videoMode = MutableStateFlow<Map<String, String>>(emptyMap())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Plugs on the Govee account; null until a key has been checked. */
    val plugs = MutableStateFlow<List<Plug>?>(null)
    private val goveeBase by lazy { if (BuildConfig.TEST_SERVER) File(ctx.filesDir, "govee_url").takeIf { it.exists() }?.readText()?.trim() else null }
    private val bootUntil = HashMap<String, Long>()
    private val powerAt = HashMap<String, Long>()

    private val prefs: SharedPreferences = ctx.getSharedPreferences("printdeck", Context.MODE_PRIVATE)
    private val notifier = Notifier(ctx)
    /** Toolheads that this phone is having loaded or unloaded, and how the last try of each went if it went wrong. By printer and number. */
    val feeding = MutableStateFlow<Set<Pair<String, Int>>>(emptySet()); val feedTrouble = MutableStateFlow<Map<Pair<String, Int>, String>>(emptyMap())
    /** The calibration that this phone runs on a printer, or ran last until its result is tapped away; and the printers where one is running. */
    val calibrators = MutableStateFlow<Map<String, Calibrator>>(emptyMap()); val calibrating = MutableStateFlow<Set<String>>(emptySet())
    /** What waits for a person, shown in the middle of the screen. */
    val alerts = Alerts(prefs.getString("alerts", null)) { prefs.edit().putString("alerts", it).apply() }
    private val clients = HashMap<String, Moonraker>()
    private val watchers = HashMap<String, PrintWatcher>()
    private val loops = HashMap<String, Job>()
    private val visible = MutableStateFlow(false)
    /** Whether the app is on the screen. */
    val seen get() = visible.value
    /** Which camera each printer's page shows, if switched. Only the view: the camera check and photos stay with the printer's main camera. */
    val viewing = MutableStateFlow<Map<String, String>>(emptyMap())
    /** The newest camera picture of each running print, for its notification. */
    val pictures = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    private val finish = HashMap<String, FinishShot>()
    /** When each printer last gave a definite answer, for the quick look-ins while nothing prints. */
    private val checked = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val kick = MutableStateFlow(0)
    private val tailMutex = Mutex()
    private var node: Node? = null
    private var http = OkHttpClient()
    /** False while the phone itself has no network, which says nothing about the printers. */
    val online = MutableStateFlow(ctx.getSystemService(ConnectivityManager::class.java).activeNetwork != null)
    private val ways = java.util.concurrent.ConcurrentHashMap<String, Way>(); private val homes = java.util.concurrent.ConcurrentHashMap<String, OkHttpClient>(); private val aways = java.util.concurrent.ConcurrentHashMap<String, OkHttpClient>()
    @Volatile private var defaultUp = online.value
    /** The U1 edition reaches its printer over the home network. The owner's own app has only Tailscale, and no [lan]. */
    val lan = if (BuildConfig.U1) Lan(ctx) { ways.clear(); homes.clear(); online.value = lanUp() || defaultUp; wake() } else null
    private fun lanUp(): Boolean = lan?.here?.value != null
    /** Whether the phone is to join Tailscale. In the U1 edition only once remote access has been set up. */
    val remote = MutableStateFlow(!BuildConfig.U1 || prefs.getBoolean("remote", false))
    /** True on mobile data, also with a plan that Android counts as unlimited, and on Wi-Fi that Android has been told to go easy on. */
    val metered = MutableStateFlow(ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
    private var signedIn get() = prefs.getBoolean("signed_in", false); set(v) { if (v != signedIn) prefs.edit().putBoolean("signed_in", v).apply() }
    private var vision: PrintVision? = null
    private val visionMutex = Mutex()

    init {
        load()
        ctx.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { defaultUp = true; online.value = true; scope.launch { if (node == null) startTailnet() else withContext(Dispatchers.IO) { node?.networkChanged() }; wake() } }
            override fun onLost(network: Network) { defaultUp = false; online.value = lanUp() }
            override fun onCapabilitiesChanged(network: Network, c: android.net.NetworkCapabilities) { metered.value = !c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) || c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) }
        })
        scope.launch { startTailnet() }
        Widget.follow(ctx, scope, printers, look, checked)
        printers.value.forEach { startLoop(it.printer.id) }
        // The background service, and with it the watching notification, runs only while there is a print to watch.
        scope.launch { combine(printers, settings, feeding, calibrating) { _, s, f, k -> s.watch && printing() || f.isNotEmpty() || k.isNotEmpty() }.distinctUntilChanged().drop(1).collectLatest { on ->
            if (!on) { delay(1_500); withTimeoutOrNull(15_000) { telling.first { it == 0 } } } // let the last alert and its photo go out first
            WatchService.sync(ctx, this@Repo)
        } }
        // A printer that comes back is looked at more often again from now on, not only after the long wait.
        scope.launch { printers.map { resting() }.distinctUntilChanged().drop(1).collect { if (!it && !printing()) WatchService.sync(ctx, this@Repo) } }
    }

    /** A print is running or paused. One we lose sight of still counts for ten minutes, long enough to warn about it. */
    fun printing() = printers.value.any(::printing)
    private fun printing(s: PrinterState) = (s.snap?.busy ?: watcher(s.printer.id).busy) && (s.offlineSince == 0L || System.currentTimeMillis() - s.offlineSince < 10 * 60_000)

    /**
     * Since when a printer has given no sign of life, 0 if it has. Kept, as Android may end the app between two looks. A printer that is switched off
     * never says no: every try lasts until it is given up on, with the phone awake.
     */
    private fun gone(id: String) = prefs.getLong("gone_$id", 0)
    private fun noteGone(id: String, now: Long) { if (now == 0L) { if (gone(id) != 0L) prefs.edit().remove("gone_$id").apply() } else if (gone(id) == 0L) prefs.edit().putLong("gone_$id", now).apply() }
    /** Taken to be switched off, so there is no hurry to ask again. */
    private fun resting(s: PrinterState) = s.link != Link.Online && s.link != Link.NeedsKey && rested(gone(s.printer.id), System.currentTimeMillis())
    fun resting() = printers.value.isNotEmpty() && printers.value.all(::resting)

    /** Takes a pop-up away, and the notification that said the same. */
    fun got(a: Alert) {
        alerts.drop { it.key == a.key }; if (a.until == Until.Prompt) prefs.edit().putString("prompt_${a.printer}", a.what).apply()
        if (alerts.open.value.none { it.printer == a.printer }) { notifier.settle(a.printer); if (a.until == Until.Resumed) notifier.clear(a.printer) }
    }
    /** The tip about holding a printer shows until someone has seen it. */
    val hint = MutableStateFlow(!prefs.getBoolean("held", false))
    fun hinted() { if (hint.value) { hint.value = false; prefs.edit().putBoolean("held", true).apply() } }
    fun choose(a: Alert, c: Choice) { got(a); command(a.printer) { gcode(c.gcode) } }

    /** One look at every printer, for when the app was asleep. Waits for answers, asking again if the connection was still waking up. */
    suspend fun lookIn() {
        val began = SystemClock.elapsedRealtime()
        // Without a network, or signed out, no printer can answer: then only a moment, in case that is just changing.
        withTimeoutOrNull(if (online.value && (lan != null || !tail.value.needsLogin)) 22_000 else 6_000) {
            var tries = 0
            while (true) {
                wake()
                if (withTimeoutOrNull(6_000) { checked.first { m -> printers.value.all { (m[it.printer.id] ?: 0) >= began } } } != null) break
                if (tries++ == 0) withContext(Dispatchers.IO) { runCatching { node?.networkChanged() } }
            }
        }
        // Everything is known now; if a print is running, the service has to start before the phone may sleep again.
        if (settings.value.watch && printing()) WatchService.sync(ctx, this)
    }

    // region Tailscale

    private suspend fun startTailnet(): Unit = tailMutex.withLock {
        if (node != null || !remote.value) return@withLock
        val model = Build.MODEL.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val control = if (BuildConfig.DEBUG || BuildConfig.TEST_SERVER) File(ctx.filesDir, "control_url").takeIf { it.exists() }?.readText()?.trim().orEmpty() else ""
        try {
            val n = withContext(Dispatchers.IO) {
                Tailnet.start(File(ctx.filesDir, "tailnet").path, (if (BuildConfig.U1) "nozzlewise-" else "printdeck-") + model, control) { scope.launch { refreshTail() } }
            }
            val cred = okhttp3.Credentials.basic("printdeck", n.proxyKey())
            http = OkHttpClient.Builder()
                .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", n.proxyPort().toInt())))
                .addNetworkInterceptor { c -> c.proceed(c.request().newBuilder().header("Proxy-Authorization", cred).build()) }
                // OkHttp keeps the line above out of a websocket's request. The proxy then asks for its key, and this answers.
                .proxyAuthenticator { _, r -> if (r.request.header("Proxy-Authorization") != null) null else r.request.newBuilder().header("Proxy-Authorization", cred).build() }
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
            node = n; aways.clear()
            refreshTail()
        } catch (e: Exception) {
            // Usually the phone is offline, as it is for a moment after a restart. Keep trying.
            Log.w("PrintDeck", "Tailscale could not start", e)
            tail.value = TailState("Failed", error = e.message ?: "Tailscale could not start")
            scope.launch { delay(15_000); startTailnet() }
        }
    }

    val proxyPort get() = node?.proxyPort()?.toInt()
    val proxyKey get() = node?.proxyKey()

    private suspend fun refreshTail() {
        val n = node ?: return
        val o = JSONObject(withContext(Dispatchers.IO) { n.statusJSON() })
        val was = tail.value
        tail.value = TailState(o.str("state").let { if (it == "NoState") "Starting" else it }, o.str("authUrl"), o.str("self"), o.str("account"), o.optLong("expiry"), o.str("error"))
        if (tail.value.running) { signedIn = true; notifier.clearSignedOut() }
        else if (tail.value.needsLogin && signedIn) {
            // Without this the watching would just stop, with nobody told.
            signedIn = false
            if (settings.value.watch && printers.value.isNotEmpty()) notifier.signedOut()
        }
        if (tail.value.running && !was.running) {
            wake()
            if (printers.value.isEmpty() && lan == null) firstSearch()
        }
    }

    /** Returns the sign-in page to open. Tailscale needs a moment to issue one. */
    suspend fun signInUrl(): String? {
        if (node == null) startTailnet()
        val n = node ?: return null
        if (tail.value.authUrl.isEmpty()) {
            withContext(Dispatchers.IO) { runCatching { n.login() } }
            withTimeoutOrNull(20_000) { while (tail.value.authUrl.isEmpty() && !tail.value.running) { delay(400); refreshTail() } }
        }
        return tail.value.authUrl.ifEmpty { null }
    }

    fun signOut() = scope.launch {
        signedIn = false
        withContext(Dispatchers.IO) { runCatching { node?.logout() } }
        refreshTail()
    }

    /** Ends remote access on this phone. The printer keeps its own until it is removed there. */
    fun endRemote() = scope.launch {
        remote.value = false; prefs.edit().putBoolean("remote", false).apply(); signedIn = false; notifier.clearSignedOut()
        val n = tailMutex.withLock { node.also { node = null; http = OkHttpClient() } }; tail.value = TailState(); ways.clear(); aways.clear()
        printers.value.forEach { s -> if (s.printer.away.isNotEmpty()) edit(s.printer.copy(away = "")) }
        withContext(Dispatchers.IO) { runCatching { n?.logout() }; runCatching { n?.close() } }
    }
    suspend fun startRemote() { remote.value = true; prefs.edit().putBoolean("remote", true).apply(); startTailnet() }

    /** How to get to a printer just now. Null while there is no way at all. */
    enum class Way { Home, Away }
    fun way(p: Printer): Way? {
        if (lan == null) return if (tail.value.running) Way.Away else null
        val home = lan.here.value; val away = p.away.isNotEmpty() && tail.value.running
        ways[p.id]?.takeIf { if (it == Way.Home) home != null else away }?.let { return it }
        return if (home != null && (!away || home.place in p.places)) Way.Home else if (away) Way.Away else null
    }
    /** The other way, if the one just tried failed and there is one. */
    private fun turn(p: Printer): Boolean {
        val now = way(p) ?: return false; ways[p.id] = if (now == Way.Home) Way.Away else Way.Home
        return (way(p) != now).also { if (!it) ways.remove(p.id) }
    }
    /** On some other Wi-Fi than the printer's, or on none. */
    private fun stranger(p: Printer) = lan != null && when (way(p)) { null -> true; Way.Away -> false; Way.Home -> p.places.isNotEmpty() && lan.here.value?.place !in p.places }

    private fun httpFor(id: String): OkHttpClient {
        val l = lan ?: return http; val p = state(id)?.printer ?: return l.http
        return if (way(p) == Way.Away) aways.getOrPut(id) { http.newBuilder().addInterceptor { c -> c.proceed(c.request().let { q -> if (q.url.host == p.host) q.newBuilder().url(q.url.newBuilder().host(state(id)?.printer?.away?.ifEmpty { null } ?: p.host).build()).build() else q }) }.build() }
        else homes.getOrPut(id) { l.http.newBuilder().addInterceptor(Lan.sure(p)).build() }
    }

    /** Whether the printer answers over Tailscale, also while the home network is in use. */
    suspend fun answersAway(id: String): Boolean = state(id)?.printer?.takeIf { it.away.isNotEmpty() }?.let { Moonraker(it.copy(host = it.away)) { http }.answers() } == true

    /** Why a printer can't be reached, before even trying. */
    fun cut(id: String): String? {
        val p = state(id)?.printer ?: return null
        return if (way(p) != null) null else if (lan == null) "Tailscale isn't connected, so Nozzlewise can't reach the printer." else if (p.away.isNotEmpty()) "Remote access is still connecting. Try again in a moment." else "This phone isn't on the printer's Wi-Fi, so Nozzlewise can't reach it."
    }

    /** Puts a printer that the search found, or that was typed in, on the list. Answers with its id. */
    fun meet(f: FoundU1, key: String = ""): String {
        val place = listOfNotNull(lan?.here?.value?.place)
        printers.value.find { f.serial.isNotEmpty() && it.printer.serial == f.serial || it.printer.host == f.host }?.printer?.let { edit(it.copy(host = f.host, port = f.port, serial = f.serial, places = (place + it.places).distinct().take(4))); return it.id }
        val p = Printer(UUID.randomUUID().toString(), f.name, f.host, f.port, key, serial = f.serial, places = place); add(p); return p.id
    }
    private val sought = HashMap<String, Long>()
    /** The router may have given the printer a new address. Looks for it by its number, at most every two minutes. */
    private fun seek(id: String) {
        val l = lan ?: return; val p = state(id)?.printer ?: return; val now = SystemClock.elapsedRealtime()
        if (p.serial.isEmpty() || !visible.value || l.here.value?.place !in p.places || now - (sought[id] ?: -SEEK) < SEEK) return
        sought[id] = now; scope.launch { l.find().find { it.serial == p.serial && it.host != p.host }?.let { f -> state(id)?.printer?.let { edit(it.copy(host = f.host, port = f.port)) } } }
    }

    fun findPrinters(announce: Boolean = false) = scope.launch {
        if (node == null || searching.value) return@launch
        searching.value = true
        val added = try { search() } finally { searching.value = false }
        if (announce) messages.tryEmit(if (added == 0) "No new printers found" else "Added $added printer${if (added == 1) "" else "s"}")
    }

    /** Right after sign-in the connection is still settling and some devices don't answer yet, so look a few times. */
    private fun firstSearch() = scope.launch {
        searching.value = true
        try { for (wait in listOf(0L, 3_000L, 8_000L, 15_000L)) { delay(wait); search() } } finally { searching.value = false }
    }

    private suspend fun search(): Int {
        val n = node ?: return 0
        val found = JSONArray(withContext(Dispatchers.IO) { n.discoverJSON() }).objects()
        val new = found.filter { f -> printers.value.none { it.printer.host == f.str("ip") } }
        new.forEach { add(Printer(UUID.randomUUID().toString(), NAMES[it.str("name")] ?: pretty(it.str("name").replace('-', ' ')), it.str("ip"), it.getInt("port"))) }
        return new.size
    }

    // endregion
    // region Printers

    fun setVisible(v: Boolean) {
        visible.value = v
        if (v) { wake(); scope.launch { if (node == null) startTailnet() else refreshTail() } }
    }

    fun wake() { kick.value++ }

    /** The printers being asked again because of a tap on refresh. */
    val refreshing = MutableStateFlow<Set<String>>(emptySet())
    private val camsAgain = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Asks these printers again at once, cameras included, and says how that went. It only reads. */
    fun refresh(ids: List<String>) {
        if (ids.isEmpty() || refreshing.value.isNotEmpty()) return
        if (lan == null && !tail.value.running) { messages.tryEmit("Tailscale isn't connected, so Nozzlewise can't reach the printers"); return }
        if (ids.all { cut(it) != null }) { messages.tryEmit(cut(ids[0])!!); return }
        refreshing.value = ids.toSet(); camsAgain += ids; val since = SystemClock.elapsedRealtime(); wake()
        scope.launch {
            try {
                withTimeoutOrNull(12_000) { checked.first { m -> ids.all { (m[it] ?: 0) >= since } } }
                val quiet = ids.mapNotNull(::state).filter { it.link != Link.Online && it.link != Link.NeedsKey || (checked.value[it.printer.id] ?: 0) < since }
                messages.tryEmit(if (quiet.isEmpty()) "Refreshed" else quiet.joinToString(". ") { "${it.printer.name} " + if (it.switchedOff) "is switched off" else "didn't answer" })
            } finally { refreshing.value = emptySet() }
        }
    }

    fun add(p: Printer) {
        printers.update { it + PrinterState(p) }
        save(); startLoop(p.id); WatchService.sync(ctx, this)
    }

    fun edit(p: Printer) {
        val old = state(p.id)?.printer ?: return
        val moved = old.host != p.host || old.port != p.port || old.apiKey != p.apiKey
        if (moved) { clients.remove(p.id) }; if (moved || old.away != p.away || old.serial != p.serial) { ways.remove(p.id); homes.remove(p.id); aways.remove(p.id) }
        printers.update { l -> l.map { if (it.printer.id == p.id) (if (moved) PrinterState(p, kept = it.kept) else it.copy(printer = p)) else it } }
        save(); wake()
    }

    /** Puts the printers in this order, also on the widget. */
    fun order(ids: List<String>) { printers.update { l -> Arrange.merge(l.map { it.printer.id }, ids).mapNotNull { id -> l.find { it.printer.id == id } } }; save() }

    fun remove(id: String) {
        loops.remove(id)?.cancel(); finish.remove(id); pictures.update { it - id }; clients.remove(id); watchers.remove(id)
        printers.update { l -> l.filterNot { it.printer.id == id } }
        prefs.edit().remove("watch_$id").remove("prompt_$id").remove("spools_$id").remove("gone_$id").apply(); alerts.drop { it.printer == id }
        notifier.clear(id); save(); WatchService.sync(ctx, this)
    }

    /** [keep] is false while a slider is still moving, so the choice is only written once. */
    fun setLook(l: Look, keep: Boolean = true) { look.value = l; if (keep) { prefs.edit().putString("look", l.toJson().toString()).apply(); Picture.tidy(ctx, l.picture?.file) } }
    fun setSettings(s: Settings) { settings.value = s; save(); WatchService.sync(ctx, this) }

    fun state(id: String) = printers.value.find { it.printer.id == id }
    fun client(id: String): Moonraker? = state(id)?.let { s -> clients.getOrPut(id) { Moonraker(s.printer) { httpFor(id) } } }
    private fun watcher(id: String) = watchers.getOrPut(id) { PrintWatcher.restore(prefs.getString("watch_$id", null)?.let(::JSONObject)) }

    /** Runs a printer command, then refreshes. Failures show up as a message rather than a crash. */
    fun command(id: String, done: String? = null, quiet: Boolean = false, block: suspend Moonraker.() -> Unit) = scope.launch {
        if (quiet) watcher(id).expectChange(System.currentTimeMillis())
        try {
            client(id)?.block()
            done?.let(messages::tryEmit)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            messages.tryEmit(if (Moonraker.isTimeout(e)) "Still waiting on the printer" else explain(e))
        }
        wake()
    }

    /** The color each light last had while it was on, to return to. */
    fun lit(s: PrinterState, l: Light): List<Double> = prefs.getString("lit_${s.printer.id}_${l.id}", null)?.split(' ')?.mapNotNull(String::toDoubleOrNull)?.takeIf { it.size == 4 } ?: if (l.id in s.whiteOnly) listOf(0.0, 0.0, 0.0, 1.0) else listOf(1.0, 1.0, 1.0, 0.0)
    private fun keepLit(id: String) { val s = state(id) ?: return
        s.snap?.lights?.forEach { l -> val v = s.glow(l); if (v.max() > 0.01 && prefs.getString("lit_${id}_${l.id}", null) != v.joinToString(" ")) prefs.edit().putString("lit_${id}_${l.id}", v.joinToString(" ")).apply() }
    }
    /** All of a printer's lights, on in the colors they last had or off. */
    fun lights(id: String, on: Boolean) { val s = state(id) ?: return; val each = s.snap?.lights.orEmpty().map { it to if (on) lit(s, it) else listOf(0.0, 0.0, 0.0, 0.0) }
        command(id) { each.forEach { (l, v) -> light(l, v) } }
    }

    /** Prints the person chose to start despite a filament warning. */
    private val accepted = HashMap<String, String>()

    val parcel = MutableStateFlow<Parcel?>(null)
    private var posting: Job? = null

    /** Puts a finished slice on a printer. It only starts printing when the owner says so afterwards. */
    fun send(id: String, gcode: File, slice: Sliced) {
        val cut = slice.cut ?: return
        posting?.cancel(); parcel.value = Parcel.Going(cut, 0)
        posting = scope.launch {
            val copy = File(ctx.cacheDir, "sending.gcode")
            parcel.value = try {
                val c = client(id) ?: throw ApiError(0, "That printer isn't in Nozzlewise any more.")
                cut(id)?.let { throw ApiError(0, it) }
                withContext(Dispatchers.IO) { gcode.copyTo(copy, overwrite = true) } // the next slice clears the original away
                val name = Parcel.deliver(c, state(id)?.printer?.name.orEmpty(), cut, copy) { p -> parcel.update { if (it is Parcel.Going && it.cut === cut && it.percent != p) it.copy(percent = p) else it } }
                Parcel.There(cut, id, name, slice.meta(name)!!.copy(thumb = try { c.metadata(name).thumb } catch (e: CancellationException) { throw e } catch (e: Exception) { null }))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Parcel.Lost(cut, if (Moonraker.isTimeout(e)) "The printer stopped answering. Try again." else explain(e)) } finally { copy.delete() }
        }
    }
    fun stopSending() { posting?.cancel(); parcel.value = null }
    fun askToStart(ask: Boolean) = parcel.update { if (it is Parcel.There) it.copy(ask = ask) else it }

    /**
     * Starts a file after one last look at the spools, which may have changed since the dialog opened. [anyway] skips that.
     * [prelude] is for a U1, with the nozzles to [tune] the flow of.
     * [route] is for a U1 too: where each filament goes. It has checks of its own, and [anyway] then only allows another material.
     * [known] and [nozzles] are for a file sliced here: what it needs, and the only nozzles it may use on a printer with several.
     */
    fun startPrint(id: String, file: String, anyway: Boolean, known: Meta? = null, nozzles: Set<Int>? = null, prelude: Prelude? = null, tune: Set<Int>? = null, route: Route? = null) = scope.launch {
        val c = client(id) ?: return@launch
        if (id in calibrating.value) { messages.tryEmit("Not started. The printer is still calibrating."); return@launch }
        // Undone only when the print surely didn't start: without an answer it may have.
        var asked = false
        suspend fun undo() { route?.to?.takeIf { l -> l.any { (n, at) -> n != at } }?.let { runCatching { c.straighten(it) } } }
        suspend fun no(why: String) { messages.tryEmit("Not started. $why"); wake() }
        try {
            if (route != null) {
                val meta = known ?: c.metadata(file); val now = c.poll(); val needs = Route.needs(meta); val slots = now.spools?.slots ?: return@launch no("The printer didn't say what's loaded.")
                if (needs.map { it.n }.toSet() != route.to.keys) return@launch no("The file on the printer has changed. Open it again.")
                if (route.nozzles.any { slots.getOrNull(it) != route.seen[it] }) return@launch no("What's loaded has changed. Look again before you start.")
                Route.check(needs, route.to, slots, now.nozzles).firstOrNull { it.how == Route.How.Block || it.how == Route.How.Ask && !anyway }?.let { return@launch no("${it.title}.") }
                if (anyway) accepted[id] = file else accepted.remove(id)
                c.useNozzles(route.to)?.let { undo(); return@launch no(it) }
            } else if (!anyway) {
                val meta = known ?: runCatching { c.metadata(file) }.getOrNull()
                (FilamentCheck.check(meta, c.poll().let { state(id)?.spools(it) }?.let { if (nozzles != null) it.straight() else it }) as? FilamentCheck.Wrong)?.let { messages.tryEmit("Not started. ${it.text}"); wake(); return@launch }
                accepted.remove(id)
            } else accepted[id] = file
            if (nozzles != null && route == null) c.useNozzles(nozzles)?.let { messages.tryEmit("Not started. $it"); wake(); return@launch }
            if (prelude != null) c.prepare(prelude, tune)?.let { undo(); return@launch no(it) }
            asked = true; c.start(file)
            messages.tryEmit("Print started")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { messages.tryEmit(if (Moonraker.isTimeout(e)) "Still waiting on the printer" else explain(e)); if (!asked || e is ApiError) undo() }
        wake()
    }

    /** What was ticked before the last print, for the next one. */
    var prelude: Prelude get() = Prelude.read(prefs.getString("prelude", null)); set(v) = prefs.edit().putString("prelude", v.saved).apply()

    private fun keepSpools(id: String, now: Spools) { if (state(id)?.let { it.kept != now } == true) { set(id) { it.copy(kept = now) }; prefs.edit().putString("spools_$id", now.toJson().toString()).apply() } }

    /** Asks a printer what is loaded right now. Returns why it couldn't, or null. */
    suspend fun readSpools(id: String): String? {
        val c = client(id) ?: return "That printer isn't in Nozzlewise any more."
        cut(id)?.let { return it }
        return try {
            val now = withTimeoutOrNull(12_000) { c.poll() } ?: return "The printer didn't answer. Try again."
            if (now.spools == null) return "The printer didn't say what's loaded. It may still be starting up."
            set(id) { it.copy(snap = it.snap?.copy(spools = now.spools, nozzles = now.nozzles) ?: now, isU1 = c.isU1) }; keepSpools(id, now.spools); null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { explain(e) }
    }

    /** Tells the printer what is loaded at nozzle [n], then shows what it says itself. Returns what went wrong. */
    /** [name] is the slicing preset that goes with it, null for none. The printer isn't told it; it only knows plain materials. */
    suspend fun setSpool(id: String, n: Int, reel: Reel?, colour: Int?, name: String? = null): String? {
        fun slot() = state(id)?.snap?.spools?.slots?.getOrNull(n)
        val c = client(id) ?: return "That printer isn't in Nozzlewise any more."
        return try {
            val why = withTimeoutOrNull(20_000) { (if (colour == null && reel != null && slot()?.let { it.present && !it.tagged && it.type == reel.type && it.kind == reel.kind && it.vendor.equals(Filaments.GENERIC, true) } == true) null // the printer has it like that already, and would start its flow tuning over
                else c.setSpool(n, reel, colour)) ?: "" } ?: "The printer didn't answer. Try again."
            readSpools(id); wake(); if (why.isEmpty()) slot()?.let { ctx.presets.name(id, n, it, name) }; why.ifEmpty { null }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { explain(e) }
    }

    /** The person's spools in Spoolman, newest use first. */
    suspend fun rolls(id: String): Result<List<Roll>> = try {
        val c = client(id) ?: throw ApiError(0, "That printer isn't in Nozzlewise any more."); cut(id)?.let { throw ApiError(0, it) }
        Result.success(withTimeoutOrNull(20_000) { c.rolls() } ?: throw ApiError(0, "Spoolman didn't answer. Try again."))
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(IOException(explain(e))) }

    /** Puts a spool of Spoolman, or none, at nozzle [n], then shows what the printer says itself. Returns what went wrong. */
    suspend fun setRoll(id: String, n: Int, roll: Roll?): String? {
        val c = client(id) ?: return "That printer isn't in Nozzlewise any more."
        return try {
            val why = withTimeoutOrNull(30_000) { c.setRoll(n, roll?.id ?: 0) ?: "" } ?: "The printer didn't answer. Try again."
            if (roll != null && why.isEmpty()) set(id) { it.copy(rolls = it.rolls + (roll.id to roll)) }
            readSpools(id); wake(); why.ifEmpty { null }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { explain(e) }
    }

    /** Looks up how much is left on the loaded spools. Without an answer nothing is shown, rather than something old. */
    suspend fun weigh(id: String) {
        val s = state(id) ?: return; val c = client(id) ?: return
        val ids = if (s.spoolman) s.snap?.spools?.slots.orEmpty().filter { it.present && it.spool > 0 }.map { it.spool }.toSet() else emptySet()
        val found = try { withTimeoutOrNull(12_000) { ids.mapNotNull { c.roll(it) } }.orEmpty() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        set(id) { it.copy(rolls = found.associateBy { r -> r.id }) }
    }

    /** Only ever after the person said yes. Goes on when its page is closed. */
    fun feed(id: String, n: Int, load: Boolean) {
        val at = id to n; val c = client(id) ?: return; if (feeding.value.any { it.first == id }) return
        feeding.update { it + at }; feedTrouble.update { it - at }; val since = alerts.count
        scope.launch {
            val why = try { cut(id) ?: c.feed(n, load) } catch (e: CancellationException) { throw e } catch (e: Exception) { explain(e) } finally { feeding.update { it - at }; wake() }
            if (why != null) feedTrouble.update { it + (at to why) }
            if (why == null && load) { messages.tryEmit("Nozzle ${n + 1} is loaded"); return@launch }
            // The watcher sees most of it at the printer, and says it. The rest, such as a printer that refuses, is said here.
            if (!alerts.hears(since, 6_000) { it.printer == id && it.what == "$n" && it.until == if (why == null) Until.Pulled else Until.Retry })
                tell(id, if (why == null) Event(Kind.Hands, "Pull the filament out now", "Nozzle ${n + 1} is unloaded. Take its filament out at feeder ${n + 1}.", until = Until.Pulled, what = "$n")
                else Event(Kind.Problem, "${if (load) "Loading" else "Unloading"} nozzle ${n + 1} failed", why))
        }
    }

    /** Only ever after the person said yes. Goes on when its page is closed. */
    fun calibrate(id: String, what: Calibration, bed: Int = 60, nozzles: List<Int> = emptyList()) {
        val c = client(id) ?: return; if (id in calibrating.value) return; cut(id)?.let { messages.tryEmit(it); return }
        val k = Calibrator(c, what, bed, nozzles); calibrators.update { it + (id to k) }; calibrating.update { it + id }
        scope.launch {
            // Someone who has put the phone away hears about it. On the screen the page itself shows it.
            val told = launch { k.at.map { it.ask }.distinctUntilChanged().collect { a -> val (t, x) = when (a) {
                is Calibrator.Ask.Wipe -> "Wipe nozzle ${a.nozzle + 1}" to "It's hot. Use the brass brush, then tap in the app."
                is Calibrator.Ask.PlateOff -> "Take the steel plate off" to "Then tap in the app, and it goes on measuring."
                Calibrator.Ask.Turn -> "Turn the wheels" to "The corners are measured. The app shows which wheel to turn."
                null -> return@collect }
                if (!seen) send(id, Event(Kind.Hands, t, x), null) } }
            try { val end = k.run(); if (!seen) send(id, Event(Kind.Hands, if (end.good) "${what.title} is done" else if (end.stopped) "${what.title} was stopped" else "${what.title} didn't work", end.text), null) }
            finally { told.cancel(); calibrating.update { it - id }; wake() }
        }
    }
    /** The result was read. */
    fun calibrated(id: String) { if (id !in calibrating.value) calibrators.update { it - id } }

    /** Notes nozzle [n] as high flow or standard: on the printer where its firmware keeps that, else only here. Returns what went wrong. */
    suspend fun setFlow(id: String, n: Int, high: Boolean): String? {
        val s = state(id) ?: return "That printer isn't in Nozzlewise any more."; fun with(p: Printer) = p.copy(highFlow = if (high) p.highFlow + n else p.highFlow - n)
        if (s.snap?.nozzles?.get(n)?.high == null) { edit(with(s.printer)); return null }
        val c = client(id) ?: return "That printer isn't in Nozzlewise any more."
        return try {
            val why = withTimeoutOrNull(20_000) { c.setFlow(n, high) ?: "" } ?: "The printer didn't answer. Try again."
            if (why.isEmpty()) state(id)?.printer?.let { edit(with(it)) }
            wake(); why.ifEmpty { null }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { explain(e) }
    }
    /** Notes the [size] of nozzle [n]: on a U1, where every device sees it, or else only here. Returns what went wrong. */
    suspend fun setSize(id: String, n: Int, size: Double): String? {
        val s = state(id) ?: return "That printer isn't in Nozzlewise any more."; if (!s.isU1) { edit(s.printer.copy(sizes = s.printer.sizes + (n to size))); return null }
        val c = client(id) ?: return "That printer isn't in Nozzlewise any more."
        return try {
            val why = withTimeoutOrNull(20_000) { c.setSize(n, size) ?: "" } ?: "The printer didn't answer. Try again."
            if (why.isEmpty()) state(id)?.printer?.let { edit(it.copy(sizes = it.sizes + (n to size))) }
            wake(); why.ifEmpty { null }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { explain(e) }
    }
    /** See [Moonraker.habits]. Null when the printer doesn't answer. */
    suspend fun habits(id: String, n: Int): Habits? = try { withTimeoutOrNull(10_000) { client(id)?.habits(n) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    fun setHardened(id: String, n: Int, on: Boolean) { state(id)?.printer?.let { edit(it.harden(n, on)) } }

    fun hold(id: String) { command(id, quiet = true) { pause() }; notifier.clear(id); alerts.drop { it.printer == id && (it.offerPause || it.camera) } }

    fun ignoreCamera(id: String) { watcher(id).ignoreCamera(System.currentTimeMillis()); notifier.clear(id); alerts.drop { it.printer == id && it.camera } }

    private fun set(id: String, f: (PrinterState) -> PrinterState) = printers.update { l -> l.map { if (it.printer.id == id) f(it) else it } }

    /** How that went last, by printer: null when it worked, or what was wrong. */
    val shared = MutableStateFlow<Map<String, String?>>(emptyMap())
    /** Evens out with the printer what the phones know of its filament. Whatever goes wrong is tried again later, and nothing is said of it. */
    suspend fun share(id: String) {
        if (BuildConfig.U1 && !settings.value.share) return // theirs to turn on: whoever can reach the printer could read it
        val s = state(id) ?: return; val c = client(id) ?: return; val store = ctx.presets; if (s.snap == null) return
        try { withTimeoutOrNull(30_000) { even(c, store, s.printer, s.isU1, s.tellsLoaded && !s.isU1) { all ->
            if (s.tellsLoaded && !s.isU1) state(id)?.printer?.let { p -> Shared.loaded(p, all) }?.let(::edit)
            state(id)?.printer?.let { p -> Shared.hardened(p, all) }?.let(::edit)
            shared.update { it + (id to null) }
        } } } catch (e: CancellationException) { throw e } catch (e: Exception) { shared.update { it + (id to explain(e)) } }
    }

    /** Asks how long the printer has printed, and says which jobs around it are due. */
    suspend fun countHours(id: String) {
        val h = try { client(id)?.totals()?.seconds?.div(3600) ?: return } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
        set(id) { it.copy(hours = h) }; val p = state(id)?.printer ?: return
        val (now, due) = Care.check(p.care, h); if (now != p.care) edit(p.copy(care = now))
        if (due.isNotEmpty()) tell(id, Event(Kind.Care, "Maintenance is due", due.joinToString(". ") { it.name }))
    }

    private fun startLoop(id: String) {
        loops[id] = scope.launch {
            var failures = 0
            var lost = 0; var turned = false; var backAt = SystemClock.elapsedRealtime(); var wokeAt = 0L
            var cameraAt = 0L
            var pictureAt = 0L
            var camsFor: Moonraker? = null
            var timing: Job? = null; var camsAt = 0L; var weighed = emptySet<Int>(); var weighedAt = 0L
            var historyAt = 0L
            var hoursAt = 0L; var askedAt = 0L; var sharedAt = 0L; var sharedFor: Any? = null; var sharing: Job? = null
            var phase: Phase? = null
            launch { askPlug(id) } // the plug answers long before a printer that is off has been given up on
            while (isActive) {
                val seen = kick.value
                val c = client(id) ?: return@launch
                val way = state(id)?.printer?.let(::way)
                if (way != null) {
                    lost = 0
                    val now = System.currentTimeMillis()
                    val asked = SystemClock.elapsedRealtime()
                    try {
                        // With the app closed, one that was silent is first asked something short, and not for long.
                        state(id)?.let { s -> if (!visible.value && (s.link == Link.Offline || s.link == Link.Connecting) && !c.answers(if (s.link == Link.Offline || resting(s)) 5 else 8)) throw java.net.SocketTimeoutException("No answer") }
                        val snap = c.poll()
                        if (timing?.isActive != true && c.wantsClock(snap)) timing = launch { c.readClock(metered.value) }
                        failures = 0; turned = false; noteGone(id, 0)
                        lan?.here?.value?.place?.let { at -> state(id)?.printer?.let { p -> if (way == Way.Home && at !in p.places) edit(p.copy(places = (listOf(at) + p.places).take(4))) } }
                        if (snap.nozzles.values.any { it.high != null }) { val high = snap.nozzles.filterValues { it.high == true }.keys; state(id)?.printer?.let { p -> if (p.highFlow != high) edit(p.copy(highFlow = high)) } } // to slice with while it is off
                        snap.nozzles.filterValues { it.size > 0 }.mapValues { it.value.size }.takeIf { it.isNotEmpty() }?.let { now -> state(id)?.printer?.let { p -> if (p.sizes != now) edit(p.copy(sizes = now)) } }
                        val clock = SystemClock.elapsedRealtime()
                        // An empty answer may only mean the camera service was still starting, so ask again now and then.
                        val camerasToo = camsAgain.remove(id)
                        if (camerasToo || camsFor !== c || clock - camsAt > (if (state(id)?.webcams.isNullOrEmpty()) 60_000 else if (visible.value) 180_000 else Long.MAX_VALUE)) {
                            val first = camsFor !== c || state(id)?.webcams.isNullOrEmpty(); camsFor = c; camsAt = clock
                            val cams = c.webcams(); if (first) cams.firstOrNull()?.let(c::wakeCamera)
                            if (cams.isNotEmpty() || first) set(id) { it.copy(webcams = cams) }
                        }
                        if (snap.phase != Phase.Printing) set(id) { it.copy(risk = null, cameraSilent = false) }
                        set(id) { it.copy(link = Link.Online, offlineSince = 0, booting = false, power = if (it.printer.plug != null && it.powerStep == null) Power.On else it.power, away = false, snap = snap, ways = if (snap.busy) snap.spools?.let { x -> snap.filename to x.map } ?: it.ways else it.ways, meta = c.currentMeta(), error = "", macros = c.macros, isU1 = c.isU1, whiteOnly = c.whiteOnly, withWhite = c.withWhite) }
                        snap.spools?.let { keepSpools(id, it) }
                        keepLit(id)
                        if (visible.value) state(id)?.let { p ->
                            val on = if (p.spoolman) snap.spools?.slots.orEmpty().filter { it.present && it.spool > 0 }.map { it.spool }.toSet() else emptySet()
                            if (on != weighed || on.isNotEmpty() && clock - weighedAt > 60_000) { weighed = on; weighedAt = clock; launch { weigh(id) } }
                        }
                        val told = state(id)?.printer.let { p -> Triple(ctx.presets.changes.value, p?.loadedAt, p?.hardenedAt) }
                        if (sharing?.isActive != true && snap.phase != Phase.Starting && snap.phase != Phase.Down && (sharedAt == 0L || told != sharedFor || clock - sharedAt > (if (visible.value) 20_000 else 600_000))) { sharedAt = clock; sharedFor = told; sharing = launch { share(id) } }
                        // Snapmaker's own camera service goes to sleep a while after it was last asked for pictures.
                        if ((visible.value || snap.phase == Phase.Printing && settings.value.watch) && clock - wokeAt > (if (BuildConfig.U1 && visible.value) 12_000 else 60_000)) state(id)?.webcam?.let { wokeAt = clock; c.wakeCamera(it) }
                        // At home again after using remote access, or that was only a short break: the direct way is better.
                        if (lan != null && way == Way.Away && clock - backAt > 120_000) { backAt = clock; if (lan.here.value?.place in state(id)?.printer?.places.orEmpty()) ways.remove(id) }
                        state(id)?.printer?.let { if (c.isU1 && it.name == "Lava") edit(it.copy(name = "Snapmaker U1")) } // its factory network name
                        val w = watcher(id); val before = w.save().toString()
                        val latest = if (!snap.busy && (snap.phase != phase || clock - historyAt > 25_000)) { historyAt = clock; runCatching { c.latestJob() }.getOrNull() } else null
                        phase = snap.phase
                        val events = w.onReading(snap, now, latest)
                        w.save().toString().let { if (it != before) prefs.edit().putString("watch_$id", it).apply() }
                        if (events.any { it.kind == Kind.Started }) { shots(id).clear(); pictures.update { it - id } }
                        checked.update { it + (id to asked) }
                        if (alerts.drop { it.printer == id && it.over(snap) }.any { it.until == Until.Pulled }) notifier.settleHands(id)
                        events.forEach { tell(id, it) }
                        if (c.asks && (!visible.value || clock - askedAt > 3_000)) { askedAt = clock; try { question(id, c.prompt()) } catch (e: IOException) { } }
                        if (!snap.busy && state(id)?.printer?.care?.isNotEmpty() == true && (hoursAt == 0L || events.isNotEmpty() || clock - hoursAt > 1_800_000)) { hoursAt = clock; countHours(id) }
                        // Started from a slicer, a browser or the printer itself: too late to stop, not too late to say.
                        if (events.any { it.kind == Kind.Started } && accepted.remove(id) != snap.filename && state(id)?.spools(snap) != null)
                            (FilamentCheck.check(c.currentMeta()?.takeIf { it.filename == snap.filename }, state(id)?.spools(snap)) as? FilamentCheck.Wrong)?.let { tell(id, Event(Kind.Problem, "Wrong filament for this print", it.text, offerPause = true, until = Until.Over)) }
                        if (!snap.busy && pictures.value.containsKey(id)) pictures.update { it - id }
                        if (snap.phase == Phase.Printing && settings.value.watch) {
                            val t = SystemClock.elapsedRealtime(); val guard = state(id)?.printer?.watchCamera == true
                            if (t - pictureAt > (if (FinishShot.closing(snap)) 2_500L else if (guard) CAMERA_EVERY else 60_000L)) {
                                pictureAt = t
                                val score = guard && t - cameraAt > CAMERA_EVERY
                                if (score) cameraAt = t
                                takePicture(id, c, score)
                            }
                        }
                    } catch (e: CancellationException) { throw e } catch (e: Unauthorized) {
                        noteGone(id, 0); set(id) { it.copy(link = Link.NeedsKey, error = "") }; checked.update { it + (id to asked) }
                    } catch (e: Exception) {
                        val p = state(id)?.printer ?: return@launch
                        if (lan != null && !turned && turn(p)) { turned = true; continue }
                        turned = false; failures++; if (failures == 4 || failures % 40 == 0) seek(id)
                        if (failures == 1 && state(id)?.link == Link.Online) launch { askPlug(id) }
                        if (state(id)?.let { it.link == Link.Offline || resting(it) } == true) checked.update { it + (id to asked) } // off before and still off
                        if (failures >= 2 && online.value && !stranger(p)) noteGone(id, now)
                        if (failures >= 2) set(id) { it.copy(link = Link.Offline, away = stranger(p), offlineSince = if (it.offlineSince == 0L) now else it.offlineSince, error = explain(e)) }
                        set(id) { it.copy(booting = now < (bootUntil[id] ?: 0)) }
                        if (!online.value || stranger(p)) watcher(id).phoneOffline() else {
                            checkPower(id)
                            if (state(id)?.switchedOff != true) watcher(id).onUnreachable(now)?.let { tell(id, it) }
                        }
                    }
                }
                else if (lan != null && ++lost >= 2) { // the Wi-Fi may only just be coming up
                    set(id) { it.copy(link = Link.Offline, away = true, offlineSince = if (it.offlineSince == 0L) System.currentTimeMillis() else it.offlineSince) }
                    watcher(id).phoneOffline(); checked.update { it + (id to SystemClock.elapsedRealtime()) }
                }
                val s = state(id) ?: return@launch
                val busy = s.snap?.busy == true
                val pause = when {
                    id in calibrating.value -> 1_000L
                    feeding.value.any { it.first == id } -> 2_000L
                    visible.value -> if (s.link == Link.Offline || way == null) 4_000L else 1_500L
                    busy -> if (s.snap?.let(FinishShot::closing) == true) 2_500L else if (failures > 0) 5_000L else CAMERA_EVERY // together with the picture, so the phone's radio can rest in between
                    s.link == Link.Offline -> if (resting(s)) REST else 60_000L
                    else -> 30_000L
                }
                withTimeoutOrNull(pause) { kick.first { it != seen } }
                if (kick.value != seen) delay(150)
            }
        }
    }

    // region Power

    private fun govee() = settings.value.goveeKey.takeIf { it.isNotEmpty() }?.let { k -> goveeBase?.let { Govee(k, it) } ?: Govee(k) }

    /** Checks a key by listing its plugs, and keeps it only if that works. */
    suspend fun connectGovee(key: String) {
        try {
            val g = goveeBase?.let { Govee(key, it) } ?: Govee(key)
            plugs.value = g.plugs()
            setSettings(settings.value.copy(goveeKey = key))
            if (plugs.value!!.isEmpty()) messages.tryEmit("No smart plugs on this Govee account")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { messages.tryEmit(Govee.explain(e)) }
    }

    fun forgetGovee() {
        plugs.value = null
        setSettings(settings.value.copy(goveeKey = ""))
        printers.value.forEach { edit(it.printer.copy(plug = null)) }
        printers.update { l -> l.map { it.copy(power = null) } }
    }

    fun setPlug(id: String, plug: Plug?) { state(id)?.let { edit(it.printer.copy(plug = plug)); set(id) { s -> s.copy(power = null) }; powerAt.remove(id) } }

    /** Asks the plug only while its printer is silent, well inside Govee's limits. */
    private suspend fun checkPower(id: String) {
        val s = state(id) ?: return
        val plug = s.printer.plug ?: return
        val clock = SystemClock.elapsedRealtime()
        if (s.link != Link.Offline || s.powerStep != null || clock - (powerAt[id] ?: -100_000) < 25_000) return
        powerAt[id] = clock
        val now = try { govee()?.state(plug) } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
        if (state(id)?.powerStep == null) powerIs(id, now)
    }

    /** Asks the plug before it's sure that the printer doesn't answer, so that "Turn on" is there early. [checkPower] asks again after that, and only then does it count for alerts. */
    private suspend fun askPlug(id: String) {
        val s = state(id) ?: return; val plug = s.printer.plug ?: return; val before = checked.value[id]
        if (!online.value || s.link == Link.Offline || s.powerStep != null || s.booting) return
        val now = try { govee()?.state(plug) } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
        // Whatever the printer itself has said meanwhile is worth more.
        if (now == Power.Off && checked.value[id] == before) set(id) { if (it.powerStep != null || it.booting || it.printer.plug != plug) it else it.copy(power = now, link = Link.Offline, snap = null, risk = null) }
    }

    private suspend fun powerIs(id: String, p: Power?) {
        set(id) { if (p == Power.Off) it.copy(power = p, snap = null, link = Link.Offline, booting = false, risk = null, powerNote = null) else it.copy(power = p) }
        if (p == Power.Off) { bootUntil.remove(id); watcher(id).onPowerOff()?.let { tell(id, it) }; prefs.edit().putString("watch_$id", watcher(id).save().toString()).apply() }
    }

    fun powerOn(id: String) = scope.launch {
        val plug = state(id)?.printer?.plug ?: return@launch
        try {
            govee()?.set(plug, Power.On) ?: return@launch
            powerAt[id] = SystemClock.elapsedRealtime(); bootUntil[id] = System.currentTimeMillis() + 4 * 60_000; noteGone(id, 0)
            set(id) { it.copy(power = Power.On, booting = true, powerNote = null) }
            wake()
        } catch (e: CancellationException) { throw e } catch (e: Exception) { messages.tryEmit(Govee.explain(e)) }
    }

    /** Only ever called from a tap. [blind] skips the checks, after a warning, for a printer that doesn't answer. */
    fun powerOff(id: String, blind: Boolean) = scope.launch {
        val s = state(id) ?: return@launch
        val plug = s.printer.plug ?: return@launch
        val c = client(id) ?: return@launch
        val g = govee() ?: return@launch
        if (s.powerStep != null) return@launch
        try {
            val result = PowerOff.run(c, { g.set(plug, Power.Off) }, blind, { t -> set(id) { it.copy(powerStep = t, powerNote = null) } })
            when (result) {
                is PowerOff.Result.Kept -> { Log.i("PrintDeck", "Not switched off: ${result.why}"); set(id) { it.copy(powerNote = result.why) }; messages.tryEmit(result.why) }
                PowerOff.Result.Done -> { powerAt[id] = SystemClock.elapsedRealtime(); powerIs(id, Power.Off) }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w("PrintDeck", "Switching off failed", e)
            set(id) { it.copy(powerNote = "Switching off failed. Check the plug in the Govee app.") }
        } finally { set(id) { it.copy(powerStep = null) }; wake() }
    }

    // endregion

    /** Runs beside the polling loop so a slow camera never delays the printer's own status. */
    private fun takePicture(id: String, c: Moonraker, score: Boolean) = scope.launch {
        if (!taking.add(id)) return@launch // the last one is still on its way
        val cam = state(id)?.webcam
        val frame = try {
            if (cam == null) return@launch
            val f = runCatching { c.bytes(cam.snapshot) }.getOrNull()
            val after = if (f == null) null else runCatching { c.poll() }.getOrNull()
            if (f != null && after != null && shots(id).offer(f, after, c.currentMeta()?.height ?: 0.0, SystemClock.elapsedRealtime()))
                withContext(Dispatchers.Default) { decode(f, 360)?.let { orient(it, cam) } }?.let { b -> pictures.update { it + (id to b) } }
            f
        } finally { taking.remove(id) }
        if (!score || !checking.add(id)) return@launch
        try { scoreFrame(id, frame) } finally { checking.remove(id) }
    }

    private fun shots(id: String) = finish.getOrPut(id) { FinishShot() }
    private val taking = HashSet<String>()
    private val checking = HashSet<String>()
    private val cameraMisses = HashMap<String, Int>()

    private suspend fun scoreFrame(id: String, frame: ByteArray?) {
        val s = state(id) ?: return
        val silent = if (frame == null) (cameraMisses[id] ?: 0) + 1 else 0
        cameraMisses[id] = silent
        if (silent >= 3) set(id) { it.copy(cameraSilent = true, risk = null) } else if (silent == 0) set(id) { it.copy(cameraSilent = false) }
        if (frame == null) return
        val began = SystemClock.elapsedRealtime()
        val risk = withContext(Dispatchers.Default) { runCatching { risk(id, frame) }.onFailure { Log.w("PrintDeck", "Camera check failed", it) }.getOrNull() } ?: return
        if (BuildConfig.DEBUG) Log.i("PrintDeck", "camera risk $risk, scored in ${SystemClock.elapsedRealtime() - began} ms")
        set(id) { it.copy(risk = risk) }
        val e = watcher(id).onCameraRisk(risk, settings.value.threshold, System.currentTimeMillis()) ?: return
        if (s.printer.autoPause) {
            command(id, quiet = true) { pause() }
            tell(id, e.copy(title = "Paused: this print may be failing"), frame)
        } else tell(id, e, frame)
    }

    private val lastFrame = HashMap<String, Int>()
    private suspend fun risk(id: String, jpeg: ByteArray): Float? = visionMutex.withLock {
        val hash = jpeg.contentHashCode()
        if (lastFrame.put(id, hash) == hash) return null // a frozen camera proves nothing
        val v = vision ?: PrintVision(ctx.assets.open("print_watch.onnx").use { it.readBytes() }).also { vision = it }
        val b = decode(jpeg, 600) ?: return null
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        v.risk(px, b.width, b.height)
    }

    /** A macro's question goes up once, and away when the macro closes it. */
    private suspend fun question(id: String, p: Prompt?) {
        val key = p?.time?.toString()
        if (alerts.drop { it.printer == id && it.until == Until.Prompt && it.what != key }.isNotEmpty()) notifier.settleHands(id)
        if (p == null || key == prefs.getString("prompt_$id", null) || alerts.open.value.any { it.printer == id && it.what == key }) return
        alerts.raise(Alert(id, p.title, p.text, Until.Prompt, key!!, choices = p.choices)); send(id, Event(Kind.Hands, p.title, p.text), null)
    }

    private val telling = MutableStateFlow(0)
    private suspend fun tell(id: String, e: Event, jpeg: ByteArray? = null) { Alert.of(id, e)?.let(alerts::raise); telling.value++; try { send(id, e, jpeg) } finally { telling.value-- } }
    private suspend fun send(id: String, e: Event, jpeg: ByteArray?) {
        val s = settings.value
        if (e.kind != Kind.Hands && (!s.watch || e.kind !in s.notify)) return // someone is standing at the printer for those
        val p = state(id) ?: return
        val cam = p.webcam
        // By the time a print counts as finished the bed is usually down, so use the picture kept from just before that.
        val kept = if (e.kind == Kind.Finished) shots(id).forFinish(SystemClock.elapsedRealtime()) else null
        if (kept != null) Log.i("PrintDeck", "Finish photo from ${(SystemClock.elapsedRealtime() - kept.at) / 1000} s ago at ${kept.z} mm; now at ${p.snap?.pos?.getOrNull(2)} mm")
        val image = jpeg ?: kept?.jpeg ?: if (cam == null || e.kind == Kind.Care || e.kind == Kind.Hands) null else withTimeoutOrNull(8_000) { runCatching { client(id)?.bytes(cam.snapshot) }.getOrNull() }
        notifier.show(p.printer, e, image?.let { decode(it, 500) }?.let { if (cam != null) orient(it, cam) else it })
    }

    // endregion

    /** [presets] and [slicer] keep their own part. Keys that are on this phone stay. */
    fun backup(): String = ctx.presets.saved().let { (slicing, bundles) -> Backup.make(BuildConfig.VERSION_NAME, System.currentTimeMillis(), printers.value.map { it.printer }, JSONObject(prefs.getString("settings", null) ?: "{}"), look.value, slicing, bundles).toString() }
    fun restore(b: Backup.Saved) {
        ctx.slicer.cancel(); ctx.presets.restore(b.slicing, b.presets); ctx.slicer.useNozzle(null); ctx.slicer.reload()
        val was = printers.value.map { it.printer }
        was.forEach { remove(it.id) }
        b.printers.forEach { p -> add(p.copy(apiKey = was.find { it.host == p.host && it.port == p.port }?.apiKey.orEmpty())) }
        setSettings(settingsFrom(b.settings).copy(goveeKey = settings.value.goveeKey)); setLook(b.look.copy(picture = b.look.picture?.takeIf { Picture.file(ctx, it.file).exists() } ?: look.value.picture))
    }
    private fun settingsFrom(o: JSONObject) = Settings(o.optBoolean("watch", true), o.optJSONArray("notify").strings().mapNotNull { n -> Kind.entries.find { it.name == n } }.toSet() + (if (o.has("third")) emptySet() else setOf(Kind.ThirdLayer)) + (if (o.has("care")) emptySet() else setOf(Kind.Care)), o.optDouble("threshold", 0.75).toFloat(), o.optString("goveeKey"), o.optBoolean("cameras", true), o.optBoolean("share", false))

    private fun load() {
        val list = JSONArray(prefs.getString("printers", "[]")).objects().map(Printer::from)
        printers.value = list.map { p -> PrinterState(p, kept = runCatching { prefs.getString("spools_${p.id}", null)?.let { Spools.from(JSONObject(it)) } }.getOrNull()) }
        runCatching { prefs.getString("look", null)?.let { look.value = Look.from(JSONObject(it)) } }
        prefs.getString("settings", null)?.let(::JSONObject)?.let { o ->
            settings.value = settingsFrom(o)
        }
    }

    private fun save() {
        val s = settings.value
        prefs.edit().putString("printers", JSONArray(printers.value.map { it.printer.toJson() }).toString())
            .putString("settings", JSONObject().put("third", true).put("care", true).put("watch", s.watch).put("notify", JSONArray(s.notify.map { it.name })).put("threshold", s.threshold.toDouble()).put("goveeKey", s.goveeKey).put("cameras", s.cameras).put("share", s.share).toString()).apply()
    }

    companion object {
        /** [Shared] for one phone and one printer: reads what the printer has, takes over what is newer there, and writes back what is newer here. */
        suspend fun even(c: Moonraker, store: PresetStore, p: Printer, u1: Boolean, tellsLoaded: Boolean, load: (JSONObject) -> Unit) {
            val theirs = c.kept(Shared.KEY) ?: JSONObject(); if (!Shared.readable(theirs)) return
            val mine = withContext(Dispatchers.IO) { Shared.of(p, tellsLoaded, store.shared(p.id, u1)) }; val all = Shared.merge(mine, theirs)
            fun exports(o: JSONObject) = o.optJSONObject("exports") ?: JSONObject()
            for (n in exports(all).keys()) {
                val x = exports(all).optJSONObject(n) ?: continue; val h = x.str("hash")
                if (h != exports(mine).optJSONObject(n)?.str("hash")) c.kept(Shared.bodyKey(n))?.str("text")?.let { t -> withContext(Dispatchers.IO) { store.receive(p.id, n, t, x) } }
                else if (h != exports(theirs).optJSONObject(n)?.str("hash")) store.body(n)?.takeIf { Shared.hash(it) == h }?.let { c.keep(Shared.bodyKey(n), JSONObject().put("text", it)) }
            }
            fun own(o: JSONObject, b: String, t: String) = o.optJSONObject("mine")?.optJSONObject(b)?.optJSONObject(t)
            all.optJSONObject("mine")?.let { l -> for (b in l.keys()) { if (store.bundles.value.none { it.name == b }) continue; val f = l.optJSONObject(b) ?: continue
                for (t in f.keys()) { val x = f.optJSONObject(t) ?: continue; val at = x.optLong(Shared.AT)
                    if (at > (own(mine, b, t)?.optLong(Shared.AT) ?: 0)) { if (x.optBoolean("gone")) withContext(Dispatchers.IO) { store.receiveMine(b, t, null, x) } else c.kept(Shared.mineKey(b, t))?.str("text")?.let { s -> withContext(Dispatchers.IO) { store.receiveMine(b, t, s, x) } } }
                    else if (x.has("hash") && x.str("hash") != own(theirs, b, t)?.str("hash")) store.mineBody(b, t)?.takeIf { Shared.hash(it) == x.str("hash") }?.let { c.keep(Shared.mineKey(b, t), JSONObject().put("text", it)) } } } }
            store.take(p.id, u1, all); load(all)
            if (!Shared.same(all, theirs)) c.keep(Shared.KEY, all)
        }
        /** How long to leave between looks while every printer is switched off, and how long one has to be silent to count as that. */
        const val REST = 15 * 60_000L; private const val SILENT = 10 * 60_000L
        fun rested(gone: Long, now: Long) = gone > 0 && now - gone >= SILENT
        private const val CAMERA_EVERY = 20_000L; private const val SEEK = 120_000L
        /** Friendlier names for the network names these printers use. Anything can be renamed in the app. */
        private val NAMES = mapOf("lava" to "Snapmaker U1") + KNOWN

        fun explain(e: Exception): String = when {
            e is Unauthorized -> "The printer refused this phone"
            e is ApiError -> e.message ?: "The printer refused that"
            else -> "Can't reach the printer"
        }

        /** Decodes at reduced size, keeping the short side at or above [short] pixels. */
        fun decode(jpeg: ByteArray, short: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
            var n = 1
            while (minOf(o.outWidth, o.outHeight) / (n * 2) >= short) n *= 2
            return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = n })
        }

        fun orient(b: Bitmap, c: Webcam): Bitmap {
            if (!c.flipH && !c.flipV && c.rotation == 0) return b
            val m = Matrix().apply { postScale(if (c.flipH) -1f else 1f, if (c.flipV) -1f else 1f); postRotate(c.rotation.toFloat()) }
            return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        }
    }
}
