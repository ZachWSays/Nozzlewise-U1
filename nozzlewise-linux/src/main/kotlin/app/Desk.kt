package app.printdeck

import android.Folders
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.StandardOpenOption

/**
 * Another program, not yet running. Without what our own launcher leaves behind for itself where no .deb or .rpm holds the app (Arch, an AppImage):
 * with both of those, the browser part and the next start of the app would end at once, and other programs would look for libraries in our folder.
 */
fun started(vararg c: String): ProcessBuilder = started(c.toList())
fun started(c: List<String>): ProcessBuilder = ProcessBuilder(c).apply { environment().let { e ->
    if (e.remove("_JPACKAGE_LAUNCHER") == null) return@let
    val ours = File(System.getProperty("compose.application.resources.dir") ?: return@let).parent
    val rest = e["LD_LIBRARY_PATH"].orEmpty().split(':').filter { it.isNotEmpty() && it != ours }.joinToString(":"); if (rest.isEmpty()) e.remove("LD_LIBRARY_PATH") else e["LD_LIBRARY_PATH"] = rest } }

/** The window and the one running copy of the app. */
object Desk {
    var shown by mutableStateOf(true)
    /** A page that something outside the window asked for. */
    var target by mutableStateOf<String?>(null)
    /** The main window, while there is one. */
    var window: java.awt.Window? = null
    /** Goes up when the window should come to the front. */
    var front by mutableStateOf(0)
    var quit: () -> Unit = {}

    fun show(page: String? = null) { if (page != null) target = page; shown = true; front++ }

    fun browse(url: String): Boolean = url.startsWith("https://") && runCatching { started("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.isSuccess

    /**
     * A small shell that waits until this copy has ended, then does [next]. Java can get stuck in its very last step, as on the owner's laptop, and
     * then a new copy finds this one there and steps aside for good. So after [patience] seconds the shell ends it for real. All is saved long before.
     */
    fun after(next: String = ":", pid: Long = ProcessHandle.current().pid(), patience: Int = 10): Result<Process> = runCatching {
        started("setsid", "sh", "-c", "n=0; while kill -0 $pid 2>/dev/null; do sleep 0.5; n=\$((n+1)); [ \$n -ne ${patience * 2} ] || kill -9 $pid 2>/dev/null; done; $next")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    }

    private var lock: FileLock? = null
    /** True for the first copy. A second one passes on [word] and should end. */
    fun first(word: String): Boolean {
        val at = UnixDomainSocketAddress.of(File(Folders.data, "running").path)
        lock = FileChannel.open(File(Folders.data, "lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock()
        if (lock == null) { runCatching { SocketChannel.open(at).use { it.write(ByteBuffer.wrap(word.toByteArray())) } }; return false }
        if (word == "quit") return false // nothing was running
        runCatching {
            at.path.toFile().delete(); val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(at)
            Thread({ while (true) { val said = runCatching { s.accept().use { c -> val b = ByteBuffer.allocate(16); c.read(b); String(b.array(), 0, b.position()) } }.getOrNull() ?: break
                java.awt.EventQueue.invokeLater { if (said == "quit") quit() else show() } } }, "one copy").apply { isDaemon = true; start() }
        }
        return true
    }
}
