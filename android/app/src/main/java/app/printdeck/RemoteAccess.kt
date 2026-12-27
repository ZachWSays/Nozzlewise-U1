package app.printdeck

import android.content.Context
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** Something about remote access that the person can act on. */
class RemoteTrouble(message: String) : IOException(message)
/** The printer didn't take the password. */
class WrongPassword : IOException("The printer didn't accept the password.")
/** Nothing answers where the printer takes commands. */
class RootClosed : IOException("Root Access isn't open on the printer yet. On its screen, go to Settings, Maintenance, Root Access, agree, and tap Open. Then try again.")

/** A line to the printer's own system, as its owner has opened it with "Root Access". */
class PrinterShell(host: String, port: Int, password: String, sockets: SocketFactory?) : AutoCloseable {
    private val session: Session
    init {
        try {
            session = JSch().getSession("root", host, port).apply {
                setPassword(password); setConfig("StrictHostKeyChecking", "no") // a printer makes its own key, which nobody could vouch for
                setConfig("PreferredAuthentications", "password,keyboard-interactive")
                if (sockets != null) setSocketFactory(object : com.jcraft.jsch.SocketFactory {
                    override fun createSocket(h: String, p: Int): Socket = sockets.createSocket().apply { connect(java.net.InetSocketAddress(h, p), 6_000) }
                    override fun getInputStream(s: Socket): InputStream = s.getInputStream()
                    override fun getOutputStream(s: Socket) = s.getOutputStream()
                })
                serverAliveInterval = 10_000; connect(10_000)
            }
        } catch (e: JSchException) {
            val m = e.message.orEmpty()
            throw if (m.startsWith("Auth", true) || "Too many auth" in m) WrongPassword() else if (generateSequence<Throwable>(e) { it.cause }.any { it is java.net.ConnectException }) RootClosed() else IOException("Couldn't sign in to the printer: $m", e)
        }
    }

    class Answer(val code: Int, val text: String)
    /** Runs [command] with [input] piped into it. */
    fun run(command: String, input: InputStream? = null, tell: (Long) -> Unit = {}): Answer {
        val c = session.openChannel("exec") as ChannelExec
        try {
            c.setCommand(command); val err = ByteArrayOutputStream(); c.setErrStream(err); c.setInputStream(null)
            val out = c.inputStream; val into = if (input != null) c.outputStream else null
            c.connect(10_000)
            if (into != null) into.use { o -> val b = ByteArray(1 shl 15); var n = 0L; while (true) { val k = input!!.read(b); if (k < 0) break; o.write(b, 0, k); n += k; tell(n) } }
            val text = out.readBytes().toString(Charsets.UTF_8)
            while (!c.isClosed) Thread.sleep(20)
            return Answer(c.exitStatus, if (c.exitStatus == 0) text else (text + err).trim())
        } catch (e: JSchException) { throw IOException("The connection to the printer was lost", e) } finally { c.disconnect() }
    }
    override fun close() = session.disconnect()
}

/** What the printer says about itself before anything is changed on it. */
class PrinterLook(text: String) {
    private val all = text.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
    val extended = all["firmware"] == "extended"
    val have = all["have"]
    /** Why it can't be done here, or null. */
    val trouble: String? = when {
        "arch" !in all -> "The printer gave an answer Nozzlewise doesn't understand."
        all["arch"] !in setOf("aarch64", "arm64") + extraArch -> "This printer's computer is of a kind Nozzlewise has no Tailscale for (${all["arch"]})."
        extended && all["vpn"] != "yes" -> "This version of the extended firmware has no Tailscale. Update the extended firmware first."
        all["other"] == "yes" -> "Tailscale is on this printer already, put there by something else. Nozzlewise leaves it alone."
        !extended && have == null && (all["free"]?.toLongOrNull() ?: Long.MAX_VALUE) < 160_000 -> "The printer doesn't have enough free space. Delete some old print files and try again."
        else -> null
    }
    /** Without the firmware's start script to hang on to, it would be gone after a restart. */
    val stays = extended || all["hook"] == "yes"
    companion object { var extraArch = emptySet<String>() }
}

/** The steps on the printer. Everything here waits, so call it away from the screen. */
class RemoteInstaller(private val shell: PrinterShell, private val script: ByteArray) {
    private fun nozzlewise(what: String, input: InputStream? = null, tell: (Long) -> Unit = {}) = shell.run("$BEFORE sh $AT $what", input, tell)
    private fun must(what: String, trouble: String, input: InputStream? = null, tell: (Long) -> Unit = {}) = nozzlewise(what, input, tell).let { if (it.code != 0) throw RemoteTrouble("$trouble ${it.text.lines().lastOrNull { l -> l.isNotBlank() }.orEmpty()}".trim()); it.text }

    fun look(): PrinterLook {
        shell.run("umask 077; cat > $AT", ByteArrayInputStream(script)).let { if (it.code != 0) throw RemoteTrouble("The printer refused the installer. ${it.text}") }
        return PrinterLook(must("look", "The printer couldn't be checked."))
    }
    fun unpack(tgz: File, tell: (Int) -> Unit) { tgz.inputStream().use { must("unpack", "Tailscale couldn't be put on the printer:", it) { n -> tell((n * 100 / tgz.length()).toInt()) } } }
    fun install() { must("install", "Tailscale couldn't be started on the printer.") }
    fun up() { nozzlewise("up") }
    fun remove() { must("remove", "Not everything could be removed.") }
    fun tidy() { runCatching { shell.run("rm -f $AT") } }

    class Status(val state: String, val url: String, val address: String)
    /** Null while Tailscale is still starting. */
    fun status(): Status? = nozzlewise("status").takeIf { it.code == 0 }?.let { a -> runCatching { JSONObject(a.text.substring(a.text.indexOf('{'))) }.getOrNull() }?.let { o -> Status(o.str("BackendState"), o.str("AuthURL"), o.optJSONArray("TailscaleIPs")?.strings()?.firstOrNull { ':' !in it }.orEmpty()) }

    companion object { const val AT = "/tmp/nozzlewise.sh"; private const val BEFORE = "PATH=\$PATH:/usr/local/bin:/usr/local/sbin:/usr/sbin:/sbin;" }
}

/** Sets up remote access for a printer: Tailscale on the printer, then on this phone. Only ever on a tap, and never during a print. */
class RemoteAccess(private val ctx: Context) {
    sealed interface Step {
        data object Idle : Step
        data class Working(val what: String, val percent: Int? = null) : Step
        data class Password(val wrong: Boolean) : Step
        /** Someone has to sign in on this page. */
        data class SignIn(val url: String, val phone: Boolean, val approve: Boolean = false) : Step
        data class Done(val stays: Boolean) : Step
        data object Removed : Step
    }
    val step = MutableStateFlow<Step>(Step.Idle)
    val trouble = MutableStateFlow<String?>(null)
    /** Which part is done, for the list of steps: 0 nothing, 1 on the printer, 2 the printer signed in, 3 the phone too. */
    val done = MutableStateFlow(0)
    private var job: Job? = null
    private var password = "snapmaker" // the one Snapmaker gives every U1
    val busy get() = job?.isActive == true

    fun stop() { job?.cancel(); step.value = Step.Idle }
    fun forget() { if (!busy) { step.value = Step.Idle; trouble.value = null; done.value = 0 } }

    private fun run(f: suspend () -> Unit) {
        if (busy) return
        trouble.value = null
        job = ctx.repo.scope.launch {
            try { f() } catch (e: CancellationException) { throw e } catch (e: WrongPassword) { step.value = Step.Password(password != "snapmaker") } catch (e: IOException) { trouble.value = e.message ?: "The connection to the printer was lost. Try again."; step.value = Step.Idle }
        }
    }

    private suspend fun open(id: String): RemoteInstaller {
        val repo = ctx.repo; val p = repo.state(id)?.printer ?: throw RemoteTrouble("That printer isn't in Nozzlewise any more.")
        val here = repo.lan?.here?.value; if (here == null || repo.way(p) != Repo.Way.Home) throw RemoteTrouble("This needs the phone and the printer to be on the same Wi-Fi.")
        step.value = Step.Working("Checking the printer")
        val now = withTimeoutOrNull(12_000) { runCatching { repo.client(id)?.poll() }.getOrNull() } ?: throw RemoteTrouble("The printer didn't answer. Try again.")
        if (now.busy) throw RemoteTrouble("A print is running. Wait until it's done: this must not get in its way.")
        val script = ctx.assets.open("remote/nozzlewise.sh").use { it.readBytes() }
        shell?.close(); return RemoteInstaller(io { PrinterShell(p.host, 22, password, here.network.socketFactory) }.also { shell = it }, script)
    }
    private var shell: PrinterShell? = null
    private suspend fun <T> io(f: () -> T): T = runInterruptible(Dispatchers.IO, f)

    fun install(id: String, own: String? = null) = run {
        if (own != null) password = own
        try {
            val i = open(id); val look = io { i.look() }; look.trouble?.let { throw RemoteTrouble(it) }
            val running = io { i.status() }?.state == "Running"
            if (!running) {
                if (look.extended) step.value = Step.Working("Switching on the extended firmware's own Tailscale. This can take a few minutes")
                else if (look.have != VERSION) { val f = fetch(); step.value = Step.Working("Copying it to the printer", 0); io { i.unpack(f) { n -> step.value = Step.Working("Copying it to the printer", n) } }; f.delete() }
                if (!look.extended) step.value = Step.Working("Starting it on the printer")
                io { i.install() }
            }
            done.value = 1; join(i)
            val at = io { i.status() }?.address.orEmpty(); if (at.isEmpty()) throw RemoteTrouble("The printer has no Tailscale address yet. Try again.")
            io { i.tidy() }; done.value = 2
            val repo = ctx.repo; repo.state(id)?.printer?.let { repo.edit(it.copy(away = at)) }
            phone(id); done.value = 3; step.value = Step.Done(look.stays)
        } finally { shell?.close(); shell = null }
    }

    /** Has the printer signed in to Tailscale, by someone, on a page in the browser. */
    private suspend fun join(i: RemoteInstaller) {
        step.value = Step.Working("Waiting for Tailscale on the printer"); var asked = 0L; val began = System.currentTimeMillis()
        while (true) {
            val s = io { i.status() }; val now = System.currentTimeMillis()
            when {
                s?.state == "Running" -> return
                s?.state == "NeedsMachineAuth" -> step.value = Step.SignIn("", false, approve = true)
                s != null && s.url.isNotEmpty() -> step.value = Step.SignIn(s.url, false)
                s != null && now - asked > 30_000 -> { asked = now; io { i.up() } }
                s == null && now - began > 90_000 -> throw RemoteTrouble("Tailscale didn't start on the printer. Restart the printer and try again.")
            }
            delay(1_500)
        }
    }

    private suspend fun phone(id: String) {
        val repo = ctx.repo; step.value = Step.Working("Connecting this phone"); repo.startRemote()
        while (!repo.tail.value.running) {
            if (repo.tail.value.state == "NeedsMachineAuth") step.value = Step.SignIn("", true, approve = true)
            else if (repo.tail.value.needsLogin) repo.signInUrl()?.let { step.value = Step.SignIn(it, true) }
            withTimeoutOrNull(3_000) { while (!repo.tail.value.running) delay(300) }
        }
        step.value = Step.Working("Trying it out")
        repeat(8) { if (repo.answersAway(id)) return; delay(3_000) }
        throw RemoteTrouble("Both are signed in, but the printer can't be reached over Tailscale. Make sure you signed in to the same Tailscale account for the printer and the phone.")
    }

    fun remove(id: String, own: String? = null) = run {
        if (own != null) password = own
        try { val i = open(id); io { i.look() }; step.value = Step.Working("Removing it from the printer"); io { i.remove(); i.tidy() }; ctx.repo.endRemote().join(); done.value = 0; step.value = Step.Removed } finally { shell?.close(); shell = null }
    }

    /** The phone gets Tailscale from its makers and checks it, since the printer may lack what a safe download needs. */
    private suspend fun fetch(): File {
        val f = File(ctx.cacheDir, "tailscale.tgz"); step.value = Step.Working("Downloading Tailscale", 0)
        if (!(f.exists() && io { sum(f) } == SHA256)) io { download(f, URL) { n -> step.value = Step.Working("Downloading Tailscale", n) } }
        if (io { sum(f) } != SHA256) { f.delete(); throw RemoteTrouble("The download arrived damaged, so it was thrown away. Try again.") }
        return f
    }
    private fun download(f: File, url: String, tell: (Int) -> Unit) = try {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build().newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("${r.code}"); val all = r.body!!.contentLength(); var n = 0L
            r.body!!.byteStream().use { from -> f.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { if (Thread.interrupted()) throw InterruptedException(); val k = from.read(b); if (k < 0) break; o.write(b, 0, k); n += k; if (all > 0) tell((n * 100 / all).toInt()) } } }
        }
    } catch (e: IOException) { throw RemoteTrouble("Tailscale couldn't be downloaded. Check that this phone has internet and try again.") }

    companion object {
        const val VERSION = "1.106.6"
        private const val URL = "https://pkgs.tailscale.com/stable/tailscale_${VERSION}_arm64.tgz"
        private const val SHA256 = "76acc25127c51ea02241030e996e986144d8b9e1097140bba84bd37853ed0c28"
        fun sum(f: File) = MessageDigest.getInstance("SHA-256").let { d -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val k = i.read(b); if (k < 0) break; d.update(b, 0, k) } }; d.digest().joinToString("") { "%02x".format(it) } }
    }
}
