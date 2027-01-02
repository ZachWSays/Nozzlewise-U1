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

    /** What a notification offers on Windows, by the word that comes back when it is clicked. */
    val offers = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()

    fun show(page: String? = null) { if (page != null) target = page; shown = true; front++
        // On Windows nothing in a window that was put away runs, not even what would bring it back.
        if (WINDOWS) java.awt.EventQueue.invokeLater { (window as? java.awt.Frame)?.takeIf { it.isShowing }?.let { it.extendedState = it.extendedState and java.awt.Frame.ICONIFIED.inv(); it.toFront() } } }

    fun browse(url: String): Boolean = url.startsWith("https://") && runCatching { if (WINDOWS) { java.awt.Desktop.getDesktop().browse(java.net.URI(url)); return true }; started("xdg-open", url).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.isSuccess

    /**
     * A small shell that waits until this copy has ended, then does [next]. Java can get stuck in its very last step, as on the owner's laptop, and
     * then a new copy finds this one there and steps aside for good. So after [patience] seconds the shell ends it for real. All is saved long before.
     */
    fun after(next: String = ":", pid: Long = ProcessHandle.current().pid(), patience: Int = 10): Result<Process> = runCatching {
        check(!WINDOWS) { "no shell" }
        started("setsid", "sh", "-c", "n=0; while kill -0 $pid 2>/dev/null; do sleep 0.5; n=\$((n+1)); [ \$n -ne ${patience * 2} ] || kill -9 $pid 2>/dev/null; done; $next")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    }

    private var lock: FileLock? = null
    /** True for the first copy. A second one passes on [word] and should end. */
    fun first(word: String): Boolean {
        lock = FileChannel.open(File(Folders.data, "lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock()
        if (lock == null) { Door.knock(Folders.data, word); return false }
        if (word == "quit") return false // nothing was running
        Door.open(Folders.data) { said -> java.awt.EventQueue.invokeLater { if (said == "quit") quit() else if (said.startsWith("hit ")) offers.remove(said.substring(4))?.invoke() ?: show() else show() } }
        return true
    }
}

/**
 * How a second copy of the app, or a click on a notification in Windows, reaches the one that runs. On Linux by a socket that is a file. Windows has
 * those too, but on the owner's computer nothing came through one. So there it is a port that only this computer reaches, and the file "door" holds
 * its number and a secret, as other people's programs can reach a port too.
 */
object Door {
    private const val MOST = 120
    private val lo = java.net.InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    fun open(room: File, windows: Boolean = WINDOWS, heard: (String) -> Unit): AutoCloseable? = runCatching {
        if (windows) {
            val s = java.net.ServerSocket(0, 20, lo); val secret = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            File(room, "door").writeText("${s.localPort} $secret")
            listen(s) { s.accept().use { c -> c.soTimeout = 2000; String(c.getInputStream().readNBytes(MOST)).let { if (it.startsWith("$secret ")) heard(it.substring(secret.length + 1)) } } }; s
        } else {
            val f = File(room, "running"); f.delete(); val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(f.path))
            listen(s) { s.accept().use { c -> val b = ByteBuffer.allocate(64); c.read(b); heard(String(b.array(), 0, b.position())) } }; s
        }
    }.onFailure { android.util.Log.w("PrintDeck", "Another copy can't reach this one", it) }.getOrNull()
    /** One caller that goes away halfway must not be the last one that is heard. */
    private fun listen(s: java.nio.channels.Channel, next: () -> Unit) = listen({ s.isOpen }, next)
    private fun listen(s: java.net.ServerSocket, next: () -> Unit) = listen({ !s.isClosed }, next)
    private fun listen(on: () -> Boolean, next: () -> Unit) { Thread({ while (on()) runCatching(next).onFailure { if (on()) { android.util.Log.w("PrintDeck", "A word from another copy was lost", it); Thread.sleep(200) } } }, "one copy").apply { isDaemon = true; start() } }

    fun knock(room: File, word: String, windows: Boolean = WINDOWS): Boolean = runCatching {
        if (windows) { val (port, secret) = File(room, "door").readText().split(' '); java.net.Socket().use { it.connect(java.net.InetSocketAddress(lo, port.toInt()), 2000); it.getOutputStream().write("$secret $word".toByteArray()) } }
        else SocketChannel.open(UnixDomainSocketAddress.of(File(room, "running").path)).use { it.write(ByteBuffer.wrap(word.toByteArray())) }
    }.onFailure { android.util.Log.w("PrintDeck", "The running copy can't be reached", it) }.isSuccess
}
