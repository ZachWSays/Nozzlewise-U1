package app.printdeck

import android.Folders
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.OkHttpClient
import okhttp3.Request
import org.cef.browser.Frames
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue

/** Chromium, fetched once from Maven Central: with it inside, every download of Nozzlewise would be twice the size. */
object BrowserKit {
    private const val VERSION = "jcef-17e805a+cef-152.0.6+g708dc14+chromium-152.0.7977.83"
    private val SHA = if (WINDOWS) "0dc2ce28766d267f551398e24af7a9bec244b888e651bd97a14ac2d128550875" else "83f427992cd783fb6f3d499fdf275675187818aa7ca9c4a2a4d43af534a8bdfc"; private val KIND = if (WINDOWS) "jcef-natives-windows-amd64" else "jcef-natives-linux-amd64"
    private val from = System.getProperty("nozzlewise.kit") ?: "https://repo1.maven.org/maven2/me/friwi/$KIND/$VERSION/$KIND-$VERSION.jar"
    private val home get() = File(Folders.data, "browser")
    val folder get() = File(home, "chromium-" + VERSION.substringAfterLast('-'))
    val here get() = File(folder, "ready").exists()

    /** Answers what went wrong, or null. [tell] hears how far it is, from 0 to 100. */
    fun fetch(going: () -> Boolean, tell: (Int) -> Unit): String? {
        val part = File(home, "part").apply { deleteRecursively(); mkdirs() }; val jar = File(part, "kit.jar"); val sum = MessageDigest.getInstance("SHA-256")
        try {
            OkHttpClient().newCall(Request.Builder().url(from).build()).execute().use { r ->
                if (!r.isSuccessful) return "The download site answered with error ${r.code}. Try again in a while."; val b = r.body!!; val size = b.contentLength(); var n = 0L
                b.byteStream().use { i -> jar.outputStream().use { o -> val a = ByteArray(1 shl 16); while (true) { val c = i.read(a); if (c < 0) break; if (!going()) return null; o.write(a, 0, c); sum.update(a, 0, c); n += c; if (size > 0) tell((n * 92 / size).toInt()) } } }
            }
            if (sum.digest().joinToString("") { "%02x".format(it) } != SHA) return "The browser that arrived isn't the one Nozzlewise expects, so it was thrown away. Try again."
            val out = File(part, "out").apply { mkdirs() }; val tar = File(part, "kit.tar.gz")
            java.util.zip.ZipFile(jar).use { z -> val e = z.entries().asSequence().first { it.name.endsWith(".tar.gz") }; z.getInputStream(e).use { i -> tar.outputStream().use { i.copyTo(it) } } }; jar.delete(); tell(95)
            if (started(if (WINDOWS) Win.own("tar.exe") else "tar", "xzf", tar.path, "-C", out.path).start().waitFor() != 0) return "The browser couldn't be unpacked. The disk may be full."
            File(out, "ready").writeText(VERSION); home.listFiles { f -> f.name.startsWith("chromium-") }?.forEach { it.deleteRecursively() }; if (!moved(out, folder)) return "The browser couldn't be put in its place."
            return null
        } catch (e: IOException) { return "The download stopped: ${e.message ?: "the connection was lost"}. Try again." } finally { part.deleteRecursively() }
    }
}

/** The picture of a page, in pieces. Only a piece that changed is replaced, and the old one is let go at once: left to Java's cleaning up, they piled up to 2 GB. */
class Tiles {
    private var wide = 0; private var high = 0; private val all = HashMap<Int, Image>(); private var turn by mutableStateOf(0)
    fun take(w: Int, h: Int, fresh: List<Pair<Int, Image>>) { if (w != wide || h != high) { clear(); wide = w; high = h }; fresh.forEach { (t, i) -> all.put(t, i)?.close() }; turn++ }
    fun draw(c: Canvas) { turn; if (wide == 0) return; val across = (wide + Frames.TILE - 1) / Frames.TILE; all.forEach { (t, i) -> c.drawImage(i, (t % across * Frames.TILE).toFloat(), (t / across * Frames.TILE).toFloat()) } }
    fun clear() { all.values.forEach { it.close() }; all.clear(); wide = 0; high = 0 }
}

/** How long a page may take to answer, in milliseconds. An old computer can be busy for a while. */
private const val PATIENCE = 6000
/** The newest browser for the 3Drop tab, and for a printer's own page. */
private val LAST = HashMap<Boolean, Process>()

/** One browser, which is a process of its own. See browser/Child.kt. With [proxy] it only goes through that, as for a printer's page over Tailscale. */
class Browser(first: String, wide: Int, high: Int, scale: Double, proxy: String? = null, key: String? = null, block: Boolean = false, private val news: (String, JSONObject) -> Unit) {
    val picture = Tiles()
    var url by mutableStateOf(first); private set
    var loading by mutableStateOf(true); private set
    var canGoBack by mutableStateOf(false); private set
    /** The page didn't load, or the browser is gone when it is [over]. */
    var failed by mutableStateOf(false); var over by mutableStateOf(false); private set
    var cursor by mutableStateOf(0); private set
    private val frames = File.createTempFile("frames", null, System.getenv("XDG_RUNTIME_DIR")?.let(::File)?.takeIf { it.canWrite() } ?: Folders.cache.also { it.mkdirs() })
    private val process: Process; private val orders = LinkedBlockingQueue<String>(); private val latest = java.util.concurrent.atomic.AtomicReference<JSONObject?>(null)
    @Volatile private var closed = false

    init {
        // Windows doesn't let go of a file that is in use. So what earlier browsers left is cleared away now; those still open stay.
        if (WINDOWS) Folders.cache.listFiles { f -> f.name.startsWith("frames") && f != frames }?.forEach { it.delete() }
        val own = System.getProperty("jpackage.app-path"); val me = if (own != null) listOf(own) else listOf(File(System.getProperty("java.home"), if (WINDOWS) "bin\\java.exe" else "bin/java").path, "--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "--add-opens=java.desktop/java.awt.event=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"), "app.printdeck.MainKt")
        process = started(me + "--browser").apply { environment().let { it["_JAVA_OPTIONS"] = listOfNotNull(it["_JAVA_OPTIONS"], "-Xmx160m -XX:+UseSerialGC -XX:TieredStopAtLevel=1").joinToString(" ") } } // it only passes things on
            .redirectError(File(Folders.cache.also { it.mkdirs() }, "browser.log")).start()
        // Two browsers can't share one place for their cookies: the second would never show anything. So this one waits until the one before it has ended, which takes some 3 seconds.
        val before = synchronized(LAST) { LAST.put(proxy == null, process) }
        orders += JSONObject().put("kit", BrowserKit.folder.path).put("room", File(Folders.cache, "browser").path).put("keep", File(Folders.data, if (proxy == null) "browser/kept" else "browser/kept for printers").path).put("frames", frames.path).put("most", Arrivals.MOST_BYTES)
            .put("url", first).put("w", wide).put("h", high).put("scale", scale).put("proxy", proxy.orEmpty()).put("key", key.orEmpty()).put("ads", if (proxy == null) File(Folders.data, "browser/ads").path else "").put("block", block).toString()
        Thread({ runCatching { before?.waitFor(8, java.util.concurrent.TimeUnit.SECONDS); process.outputStream.bufferedWriter().use { w -> while (!closed) { val l = orders.take(); if (l.isEmpty()) break; w.write(l); w.newLine(); if (orders.isEmpty()) w.flush() } } } }, "browser orders").apply { isDaemon = true; start() }
        Thread({
            val shared = RandomAccessFile(frames, "rw").use { f -> if (f.length() != Frames.EACH) f.setLength(Frames.EACH); f.channel.map(FileChannel.MapMode.READ_ONLY, 0, Frames.EACH) }; val row = ByteArray(Frames.TILE * Frames.TILE * 4)
            runCatching { process.inputStream.bufferedReader().forEachLine { l -> if (l.startsWith(Frames.MARK)) runCatching { JSONObject(l.substring(Frames.MARK.length)) }.getOrNull()?.let { o ->
                if (o.getString("is") == "picture") {
                    val w = o.getInt("w"); val h = o.getInt("h"); val ts = o.getJSONArray("tiles"); val across = (w + Frames.TILE - 1) / Frames.TILE
                    val fresh = List(ts.length()) { val t = ts.getInt(it); val x = t % across * Frames.TILE; val y = t / across * Frames.TILE; val tw = minOf(Frames.TILE, w - x); val th = minOf(Frames.TILE, h - y)
                        for (r in 0 until th) shared.get(((y + r) * w + x) * 4, row, r * tw * 4, tw * 4)
                        t to Image.makeRaster(ImageInfo(tw, th, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), row, tw * 4) }
                    java.awt.EventQueue.invokeLater { if (closed) fresh.forEach { it.second.close() } else { picture.take(w, h, fresh); if (BuildConfig.TEST_SERVER) count(w, h); order("shown") } }
                } else java.awt.EventQueue.invokeLater { hear(o) }
            } } }
            frames.delete(); if (!closed) { Log.w("PrintDeck", "The browser ended"); java.awt.EventQueue.invokeLater { over = true; failed = true; loading = false; news("over", JSONObject()) } }
        }, "browser news").apply { isDaemon = true; start() }
    }
    private fun hear(o: JSONObject) { if (closed) return; when (val k = o.getString("is")) {
        "alive" -> answered = true
        "ready" -> frames.delete() // Both have it open now, and it lasts for as long as one of them has.
        "at" -> { url = o.getString("url"); answered = true; canGoBack = o.optBoolean("back") } // a page such as Fluidd changes its address without loading anything
        "loading" -> { loading = o.getBoolean("on"); canGoBack = o.getBoolean("back") }
        "fine" -> failed = false // Chromium's own page about what went wrong is loaded after "failed", and isn't one of these.
        "failed" -> failed = true
        "lost" -> { failed = true; over = true; close() }
        "copied" -> runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(o.getString("text")), null) }
        "cursor" -> cursor = o.getInt("c")
        else -> news(k, o)
    } }
    fun order(what: String, fill: JSONObject.() -> Unit = {}) { if (!closed) orders += JSONObject().put("do", what).apply(fill).toString() }
    fun go(to: String) { failed = false; order("go") { put("url", to) } }
    /** The same, but [frozen] is called when the page that is there now doesn't answer: it can keep the next one from loading. */
    fun go(to: String, frozen: () -> Unit) { answered = false; go(to); javax.swing.Timer(PATIENCE) { if (!answered && !closed) { Log.w("PrintDeck", "The page is frozen"); frozen() } }.apply { isRepeats = false; start() } }
    private var answered = true
    fun back() { failed = false; order("back") }
    fun again() { failed = false; order("again") }
    /** It ends by itself once it hears nothing more, and is helped along if it doesn't. */
    private var since = System.nanoTime(); private var shown = 0
    /** How many pictures a second arrive, for the log of a test. */
    private fun count(w: Int, h: Int) { shown++; val t = System.nanoTime(); if (t - since > 1_000_000_000) { Log.i("PrintDeck", "Browser: ${shown * 1_000_000_000L / (t - since)} pictures a second, $w x $h"); since = t; shown = 0 } }
    fun close() { if (closed) return; orders += ""; closed = true; picture.clear(); val p = process; Thread({ if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) { p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }; frames.delete() }, "browser end").apply { isDaemon = true; start() } }
    fun kill() { closed = true; process.descendants().forEach { it.destroyForcibly() }; process.destroyForcibly(); frames.delete() }
}
