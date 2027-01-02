package app.printdeck

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** The kinds of package, and how a computer puts one in. The desktop itself asks for the password (pkexec); the app never sees it. */
enum class Pack(val ending: String, private val ask: (String) -> List<String>, private val put: () -> List<String>) {
    Deb(".deb", { listOf("dpkg-deb", "--field", it, "Package", "Version") }, { listOf("apt-get", "install", "-y", "-o", "DPkg::Lock::Timeout=120") }),
    /** Fedora has dnf, openSUSE zypper. */
    Rpm(".rpm", { listOf("rpm", "-qp", "--nosignature", "--queryformat", "Package: %{NAME}\nVersion: %{VERSION}\n", it) }, { if (File("/usr/bin/zypper").exists()) listOf("zypper", "--non-interactive", "install", "--allow-unsigned-rpm") else listOf("dnf", "install", "-y") }),
    Arch(".pkg.tar.zst", { listOf("pacman", "-Qip", it) }, { listOf("pacman", "-U", "--noconfirm") }),
    /** One file with everything in it, for any other Linux. It needs no password: the new file takes the place of the old one. */
    AppImage(".AppImage", { emptyList() }, { emptyList() }),
    /** The installer for Windows, for this person only, so that Windows doesn't ask for a password. It can't replace files in use, so it goes to work once this copy has ended. */
    Setup(".exe", { emptyList() }, { emptyList() });

    /** The name and version inside a package, or null when it can't be read. */
    fun inside(f: File): Pair<String, String>? = if (this == AppImage) unpacked(f) else if (this == Setup) Win.details(f) else say(ask(f.path))?.let(::read)
    fun command(f: File) = listOf("pkexec") + put() + f.path

    companion object {
        /** The kind this copy was installed from. Null when it wasn't, as when it runs from its own source. */
        val here: Pack? by lazy {
            System.getProperty("nozzlewise.pack")?.let { valueOf(it) } ?: when {
                WINDOWS -> Setup.takeIf { System.getProperty("compose.application.resources.dir")?.let { File(File(it).parentFile.parentFile, "uninstall.exe").exists() } == true }
                file != null -> AppImage
                File("/var/lib/dpkg/info/${BuildConfig.APP}.list").exists() -> Deb
                File("/var/lib/pacman/local").list()?.any { it.matches(Regex(Regex.escape(BuildConfig.APP) + "-[0-9][^-]*-[0-9]+")) } == true -> Arch
                say(listOf("rpm", "-q", BuildConfig.APP)) != null -> Rpm
                else -> null
            }
        }
        /** The AppImage this copy runs from. Another program's, which started this one, is not meant. */
        val file: File? by lazy { val me = System.getProperty("compose.application.resources.dir"); val room = System.getenv("APPDIR"); System.getenv("APPIMAGE")?.takeIf { me != null && !room.isNullOrEmpty() && me.startsWith(room) }?.let(::File) }
        /** What a shell runs to open the app again. */
        val start: String get() = file?.let { "'" + it.path.replace("'", "'\\''") + "'" } ?: BuildConfig.APP

        /** From lines such as "Package: nozzlewise", or pacman's "Name            : nozzlewise". */
        fun read(s: String): Pair<String, String>? {
            fun part(k: String) = s.lines().firstNotNullOfOrNull { Regex("(?:$k) *: (.+)").matchEntire(it.trim()) }?.groupValues?.get(1)?.trim()
            val name = part("Package|Name"); val version = part("Version")?.substringBefore('-')
            return if (name == null || version == null) null else name to version
        }
        /** An AppImage says it in its menu entry. */
        private fun unpacked(f: File): Pair<String, String>? {
            if (!runCatching { f.inputStream().use { it.readNBytes(11) }.let { it[1] == 'E'.code.toByte() && it[8] == 'A'.code.toByte() && it[9] == 'I'.code.toByte() && it[10].toInt() == 2 } }.getOrDefault(false)) return null
            f.setExecutable(true); val room = File(f.parentFile, "update-look").apply { deleteRecursively(); mkdirs() }
            return try { say(listOf(f.path, "--appimage-extract", "${BuildConfig.APP}.desktop"), room)?.let { File(room, "squashfs-root/${BuildConfig.APP}.desktop").readText() }?.let { t -> Regex("X-AppImage-Version=(.+)").find(t)?.let { BuildConfig.APP to it.groupValues[1].trim() } } } catch (e: IOException) { null } finally { room.deleteRecursively() }
        }
        private fun say(c: List<String>, room: File? = null): String? = try {
            val p = started(c).directory(room).redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment()["LC_ALL"] = "C" }.start(); p.outputStream.close(); val s = p.inputStream.bufferedReader().readText()
            s.takeIf { p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0 }
        } catch (e: IOException) { null }
        /** Puts [new] in the place of [old], whole or not at all. The copy that runs keeps the old one until it ends. */
        fun swap(new: File, old: File) {
            val part = File(old.path + ".part")
            try { new.copyTo(part, true); java.nio.file.Files.setPosixFilePermissions(part.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x")); java.nio.file.Files.move(part.toPath(), old.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
            catch (e: IOException) { part.delete(); throw UpdateError("The new version couldn't be put in ${old.parent}. The disk may be full, or the folder may not let you change files.") }
        }
    }
}

/** The entry in the applications menu that an AppImage doesn't bring by itself. The other packages do. */
object Menu {
    private val base = File(System.getenv("XDG_DATA_HOME")?.takeIf { it.startsWith("/") } ?: (System.getProperty("user.home") + "/.local/share"))
    private val entry = File(base, "applications/${BuildConfig.APP}.desktop"); private val icon = File(base, "icons/hicolor/256x256/apps/${BuildConfig.APP}.png")
    fun there() = entry.exists()
    fun add(): String? = try {
        val from = File(System.getenv("APPDIR")); val at = Pack.file!!.path.let { if (it.any { c -> c in "\"`$\\%" }) throw IOException("name") else "\"$it\"" }
        icon.parentFile.mkdirs(); File(from, "${BuildConfig.APP}.png").copyTo(icon, true); entry.parentFile.mkdirs()
        android.Folders.write(entry, File(from, "${BuildConfig.APP}.desktop").readText().replace(Regex("(?m)^Exec=${BuildConfig.APP}"), Regex.escapeReplacement("Exec=$at")).replace(Regex("(?m)^Icon=.*"), Regex.escapeReplacement("Icon=${icon.path}"))); null
    } catch (e: IOException) { if (e.message == "name") "The path of this file has a character that a menu can't take. Rename the file or its folder and open it again." else "The menu entry couldn't be written." }
    fun remove() { entry.delete(); icon.delete() }
    /** After the file was moved, renamed or updated. */
    fun follow() { if (Pack.here == Pack.AppImage && there()) add() }
}

/** Looks for a newer Nozzlewise Linux on GitHub and installs it. It looks by itself, but downloads and installs only on a click. [Releases] is the phone's own. */
class Updater(private val ctx: Context, private val scope: CoroutineScope = MainScope(), private val pack: Pack? = Pack.here, private val github: (String) -> Releases = ::releases) {
    sealed interface Step {
        data object Idle : Step
        data object Checking : Step
        data object Newest : Step
        data class Found(val r: Release) : Step
        data class Getting(val r: Release, val percent: Int) : Step
        /** The desktop asks for the password, and then the package goes in. */
        data class Installing(val r: Release) : Step
        /** In place, but this window still is the old one. */
        data class Done(val r: Release) : Step
    }
    val step = MutableStateFlow<Step>(Step.Idle)
    val trouble = MutableStateFlow<String?>(null)
    private val prefs = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val key = MutableStateFlow(prefs.getString("key", "").orEmpty())
    /** A newer version that a quiet look found, for the line above the printers, until the owner says "Not now" to it. */
    val news = MutableStateFlow(prefs.getString("news", null)?.takeIf { Release.newer(it, BuildConfig.VERSION_NAME) && it != prefs.getString("not now", null) })
    /** The public edition's releases are there for everyone. */
    val open get() = BuildConfig.U1 || key.value.isNotEmpty()
    val tells = MutableStateFlow(prefs.getBoolean("tells", true))
    private var tried = 0L; private var job: Job? = null
    private val file = File(ctx.cacheDir, "nozzlewise-update${pack?.ending ?: ""}"); private var have: Release? = null
    init { ctx.cacheDir.listFiles { f -> f.name.startsWith("nozzlewise-update") }?.forEach { it.delete() } }

    /** A [new] key is kept only if it works. */
    fun check(new: String? = null) = run(Step.Idle) {
        step.value = Step.Checking
        val r = withContext(Dispatchers.IO) { github(new ?: key.value).newest() }
        if (new != null) { prefs.edit().putString("key", new).apply(); key.value = new }
        step.value = if (Release.newer(r.version, BuildConfig.VERSION_NAME)) Step.Found(r) else Step.Newest
        heard(r)
    }
    private fun heard(r: Release) {
        val new = Release.newer(r.version, BuildConfig.VERSION_NAME); tried = System.currentTimeMillis()
        prefs.edit().apply { if (new) putString("news", r.version).putString("told", r.version) else remove("news") }.apply()
        news.value = r.version.takeIf { new && it != prefs.getString("not now", null) }
    }
    /** Each time the window is opened, but not again within ten minutes unless asked to look [now]. Without an answer it says nothing. */
    fun glance(now: Boolean = false) {
        if (!open || job?.isActive == true || !now && System.currentTimeMillis() - tried in 0..AGAIN) return
        scope.launch { quiet() }
    }
    private suspend fun quiet(): Release? { val before = tried; tried = System.currentTimeMillis()
        return try { withContext(Dispatchers.IO) { github(key.value).newest() }.also(::heard) } catch (e: IOException) { tried = before; null } catch (e: org.json.JSONException) { null } }
    /** As long as the app runs, also without its window. One notification for each new version, unless the owner has the window open. */
    suspend fun follow() { while (true) { delay(EVERY)
        if (!open || !tells.value || job?.isActive == true) continue
        val told = prefs.getString("told", null); val r = quiet() ?: continue
        if (news.value != null && told != r.version && !ctx.repo.seen) Notifier(ctx).update(r)
    } }
    fun tell(on: Boolean) { prefs.edit().putBoolean("tells", on).apply(); tells.value = on; if (!on) Notifier(ctx).clearUpdate() }
    fun notNow() { news.value?.let { prefs.edit().putString("not now", it).apply() }; news.value = null; Notifier(ctx).clearUpdate() }
    fun forget() { stop(); prefs.edit().remove("key").remove("news").apply(); key.value = ""; news.value = null; trouble.value = null; step.value = Step.Idle }

    /** [free] says whether the app may end by itself afterwards. */
    fun install(r: Release, free: () -> Boolean = { true }) = run(Step.Found(r)) {
        val p = pack ?: throw UpdateError("This copy wasn't installed from a package, so it can't update itself.")
        if (have != r || file.length() != r.bytes) {
            have = null; step.value = Step.Getting(r, 0)
            withContext(Dispatchers.IO) { runInterruptible { github(key.value).fetch(r, file) { n -> if ((step.value as? Step.Getting)?.percent != n) step.value = Step.Getting(r, n) } } }
        }
        withContext(Dispatchers.IO) { wrong(p.inside(file), r)?.let { file.delete(); throw UpdateError(it) } }
        have = r; step.value = Step.Installing(r)
        if (p == Pack.Setup) { step.value = Step.Done(r); if (free()) restart(); return@run }
        val (code, said) = withContext(Dispatchers.IO) { val own = Pack.file; if (p == Pack.AppImage && own != null) { Pack.swap(file, own); 0 to "" } else put(p.command(file)) }
        if (code != 0) { Log.w("PrintDeck", "The update didn't go in ($code): $said"); why(code, said)?.let { throw UpdateError(it) }; step.value = Step.Found(r); return@run }
        file.delete(); have = null; step.value = Step.Done(r); if (free()) restart()
    }
    /** Only a download can be stopped. What the package manager has begun, it finishes. */
    fun stop() { if (step.value !is Step.Installing) job?.cancel() }

    private fun put(c: List<String>): Pair<Int, String> = try {
        val p = started(c).redirectErrorStream(true).start(); p.outputStream.close(); val said = p.inputStream.bufferedReader().readText(); p.waitFor() to said
    } catch (e: IOException) { NOBODY to e.message.orEmpty() }

    private fun run(after: Step, f: suspend () -> Unit) {
        if (job?.isActive == true) return
        trouble.value = null
        job = scope.launch {
            try { f() } catch (e: UpdateError) { trouble.value = e.message; step.value = after
            } catch (e: IOException) { if (coroutineContext[Job]?.isActive != false) trouble.value = "Couldn't get through to GitHub, or the disk is full: ${e.message ?: "the connection was lost"}. Try again."; step.value = after
            } catch (e: org.json.JSONException) { trouble.value = "GitHub gave an answer Nozzlewise doesn't understand. Try again later."; step.value = after
            } catch (e: CancellationException) { step.value = after; throw e }
        }
    }

    companion object {
        const val AGAIN = 10 * 60_000L; private val EVERY = java.lang.Long.getLong("nozzlewise.every")?.takeIf { BuildConfig.TEST_SERVER } ?: (4 * 3_600_000L); val PAGE = "https://github.com/${Releases.REPO}/releases"
        private const val NOBODY = 127
        private fun releases(key: String) = System.getProperty("nozzlewise.github")?.takeIf { BuildConfig.TEST_SERVER }?.let { Releases(key, it) } ?: Releases(key)

        /** What is wrong with a package that holds [inside], if anything. */
        fun wrong(inside: Pair<String, String>?, r: Release): String? = when {
            inside == null -> "The file on GitHub isn't a package that this computer can read."
            inside.first != BuildConfig.APP -> "The file on GitHub isn't ${BuildConfig.NAME}, so it wasn't installed."
            inside.second != r.version -> "The file in release ${r.version} is version ${inside.second}, so it wasn't installed."
            !Release.newer(inside.second, BuildConfig.VERSION_NAME) -> "The version in this release isn't newer than the one on this computer."
            else -> null
        }
        /** pkexec itself answers 126 when the owner closes its question, and 127 when it can't ask or the password was wrong. */
        fun why(code: Int, said: String): String? = when (code) {
            126 -> null
            NOBODY -> "The update wasn't installed, because the password wasn't accepted or this desktop has no window to ask for it. Try again, or install it by hand from the downloads page."
            else -> "The computer couldn't install the update: " + (said.lines().map { it.trim() }.lastOrNull { it.startsWith("E:") || it.contains("error", true) || it.contains("failed", true) } ?: said.lines().lastOrNull { it.isNotBlank() }?.trim() ?: "error $code").take(300)
        }

        /** Ends this copy and opens the new one. A small shell waits for the end, as there can only be one copy, and ends it if it gets stuck. */
        fun restart() {
            // By way of the shell: what this copy starts itself ends with it. The installer knows by its name that it should ask nothing and open the app afterwards.
            if (WINDOWS) { runCatching { started("explorer.exe", File(android.Folders.cache, "nozzlewise-update.exe").path).start() }.onSuccess { java.awt.EventQueue.invokeLater { Desk.quit() } }.onFailure { Log.w("PrintDeck", "No restart", it) }; return }
            Desk.after("exec ${Pack.start}").onSuccess { java.awt.EventQueue.invokeLater { Desk.quit() } }.onFailure { Log.w("PrintDeck", "No restart", it) }
        }
    }
}
