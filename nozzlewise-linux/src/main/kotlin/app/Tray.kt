package app.printdeck

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The icon in the desktop's tray, drawn by the small program in nozzlewise-linux/tray. Without it the app works the same, only without an icon there. */
object Tray {
    /** The desktop has a tray and the icon is in it. */
    @Volatile var here = false; private set
    private var program: Process? = null
    private val awake = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Keeps the screen from going dark while this is on. The small program asks the desktop for it, which forgets it when that program ends. */
    fun awake(on: Boolean) { awake.value = on }

    private val notices = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    /** On Windows the small program shows the notifications too. */
    fun notice(o: JSONObject) { notices.trySend(o.toString()) }

    fun start(repo: Repo, scope: CoroutineScope) {
        val file = File(System.getProperty("nozzlewise.tray") ?: (Win.beside("nozzlewise-tray") ?: return).path); val icon = File(file.parentFile, if (WINDOWS) "tray.ico" else "tray.png")
        val p = try { started(file.path, icon.path, BuildConfig.NAME).redirectError(ProcessBuilder.Redirect.DISCARD).start() } catch (e: java.io.IOException) { Log.w("PrintDeck", "No tray icon", e); return }
        program = p
        Thread({ runCatching { p.inputStream.bufferedReader().forEachLine(::said) }; here = false }, "tray").apply { isDaemon = true; start() }
        scope.launch(Dispatchers.IO) {
            val to = p.outputStream.bufferedWriter()
            merge(repo.printers.map(::news).distinctUntilChanged(), awake.map { JSONObject().put("awake", it).toString() }, notices.receiveAsFlow()).collect { runCatching { to.write(it); to.newLine(); to.flush() } }
        }
    }
    fun stop() { runCatching { program?.outputStream?.close() }; program?.destroy() }

    private fun said(w: String) { when (w) { "here" -> here = true; "gone" -> here = false
        else -> if (w.startsWith("trouble ")) Log.w("PrintDeck", w) else said2(w) } }
    private fun said2(w: String) { when (w) {
        else -> java.awt.EventQueue.invokeLater { when { w == "open" -> Desk.show(); w == "quit" -> Desk.quit(); w.startsWith("printer ") -> Desk.show("printer/" + w.substringAfter(' ')) } } } }

    private fun news(all: List<PrinterState>): String {
        val lines = all.map { s -> val busy = s.snap?.takeIf { s.link == Link.Online && it.busy }; "${s.printer.name}: ${app.printdeck.ui.stateWord(s)}" + (busy?.let { " ${(it.progress * 100).toInt()}%" } ?: "") }
        return JSONObject().put("tip", lines.joinToString("\n").ifEmpty { BuildConfig.NAME }).put("printers", JSONArray(all.mapIndexed { i, s -> JSONObject().put("id", s.printer.id).put("text", lines[i]) })).toString()
    }
}
