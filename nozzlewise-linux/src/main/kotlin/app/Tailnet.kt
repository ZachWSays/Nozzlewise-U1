package tailnet

import app.printdeck.started
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

fun interface Listener { fun onChange() }

/** The same names as the phone's Tailscale library, for the one that runs beside this app: see tailnet/cmd/nozzlewise-net. */
object Tailnet {
    private fun program(): File {
        System.getProperty("nozzlewise.net")?.let { return File(it) }
        val r = System.getProperty("compose.application.resources.dir")
        return File(r ?: throw IOException("The connection program is missing"), "nozzlewise-net")
    }
    fun start(dir: String, name: String, control: String, l: Listener): Node = Node(started(program().path).redirectError(ProcessBuilder.Redirect.INHERIT).start(), l).apply {
        try { begin(dir, name, control) } catch (e: Exception) { close(); throw e }
    }
}

class Node internal constructor(private val p: Process, private val l: Listener) {
    private val waiting = ConcurrentHashMap<Int, CompletableFuture<JSONObject>>(); private val next = AtomicInteger(); private var port = 0L; private var key = ""; @Volatile private var closed = false
    private val to = p.outputStream.bufferedWriter()

    init {
        Thread({
            runCatching { p.inputStream.bufferedReader().forEachLine { line -> val o = JSONObject(line); if (o.has("news")) l.onChange() else waiting.remove(o.getInt("id"))?.complete(o) } }
            waiting.values.forEach { it.completeExceptionally(IOException("The connection to Tailscale ended")) }; waiting.clear()
            if (!closed) l.onChange() // the page should say so, instead of waiting for news
        }, "tailnet").apply { isDaemon = true; start() }
    }
    private fun ask(what: String, seconds: Long, more: JSONObject = JSONObject()): JSONObject {
        val id = next.incrementAndGet(); val f = CompletableFuture<JSONObject>(); waiting[id] = f
        try {
            if (!p.isAlive) throw IOException("The connection to Tailscale ended")
            synchronized(to) { to.write(more.put("id", id).put("do", what).toString()); to.newLine(); to.flush() }
            val o = f.get(seconds, TimeUnit.SECONDS); o.optString("error").let { if (it.isNotEmpty()) throw IOException(it) }; return o
        } catch (e: ExecutionException) { throw e.cause ?: e } catch (e: TimeoutException) { throw IOException("Tailscale didn't answer") } finally { waiting.remove(id) }
    }
    internal fun begin(dir: String, name: String, control: String) { val o = ask("start", 60, JSONObject().put("dir", dir).put("name", name).put("control", control)); port = o.getLong("port"); key = o.getString("key") }
    fun proxyPort() = port
    fun proxyKey() = key
    fun statusJSON(): String = try { ask("status", 15).getString("text") } catch (e: IOException) { JSONObject().put("state", "Failed").put("error", e.message).toString() }
    fun discoverJSON(): String = try { ask("discover", 180).getString("text") } catch (e: IOException) { "[]" }
    fun login() { ask("login", 30) }
    fun logout() { ask("logout", 30) }
    fun networkChanged() { runCatching { ask("network", 10) } }
    fun close() { closed = true; runCatching { to.close() }; if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroy() }
}
