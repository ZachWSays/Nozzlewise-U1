package app.printdeck

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A version of Nozzlewise on GitHub, with the file to install. */
data class Release(val version: String, val notes: String, val asset: Long, val bytes: Long, val sha256: String?) {
    companion object {
        /** Null when it has no app attached. */
        fun from(o: JSONObject): Release? = o.optJSONArray("assets").objects().find { it.str("name").endsWith(".apk", true) && it.str("state").let { s -> s.isEmpty() || s == "uploaded" } }
            ?.let { Release(o.str("tag_name").removePrefix("v"), plain(o.str("body")), it.getLong("id"), it.getLong("size"), it.str("digest").takeIf { d -> d.startsWith("sha256:") }?.substring(7)) }

        /** "1.21" is newer than "1.9". */
        fun newer(a: String, b: String): Boolean {
            fun parts(s: String) = Regex("\\d+").findAll(s).map { it.value.toIntOrNull() ?: 0 }.toList()
            val x = parts(a); val y = parts(b)
            for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
            return false
        }

        /** The marks that GitHub turns into headings, lists and bold text would only be in the way here. */
        private fun plain(s: String) = s.replace("\r", "").lines().joinToString("\n") { l -> l.trimEnd().replace(Regex("^#+ +"), "").replace(Regex("^(\\s*)[*-] +"), "$1• ").replace("**", "").replace("`", "") }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}

class UpdateError(message: String) : IOException(message)

/** Nozzlewise's releases. [key] is only needed while the repository is private, and only ever goes to GitHub's own address. */
class Releases(private val key: String, private val base: String = "https://api.github.com") {
    private fun ask(path: String, accept: String): okhttp3.Response {
        val q = Request.Builder().url("$base/repos/$REPO/$path").header("Accept", accept).header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "Nozzlewise")
        if (key.isNotEmpty()) q.header("Authorization", "Bearer $key") // OkHttp drops it when GitHub passes the download on to its file store
        val r = http.newCall(q.build()).execute(); if (r.isSuccessful) return r
        val left = r.header("X-RateLimit-Remaining"); r.close()
        throw UpdateError(when {
            r.code == 401 -> "GitHub didn't accept the access key. It may have expired. Remove it and enter a new one."
            (r.code == 403 || r.code == 429) && left == "0" -> "GitHub is getting too many requests from here. Try again in an hour."
            BuildConfig.U1 && r.code == 404 -> "There are no releases on GitHub yet."
            r.code == 403 || r.code == 404 -> if (key.isEmpty()) "GitHub doesn't show Nozzlewise's releases without an access key, because the repository is private." else "This access key can't see Nozzlewise's releases. It needs the repository \"${REPO.substringAfter('/')}\" with Contents set to read-only."
            else -> "GitHub answered with an error (${r.code}). Try again later."
        })
    }

    /** The newest version that has an app attached. Drafts and trial versions don't count. */
    fun newest(): Release {
        val all = ask("releases?per_page=20", "application/vnd.github+json").use { JSONArray(it.body?.string().orEmpty()) }.objects().filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }.mapNotNull(Release::from)
        return all.reduceOrNull { a, b -> if (Release.newer(b.version, a.version)) b else a } ?: throw UpdateError("There is no release with an app on GitHub yet.")
    }

    fun fetch(r: Release, to: File, tell: (Int) -> Unit) {
        val sum = MessageDigest.getInstance("SHA-256"); var n = 0L
        ask("releases/assets/${r.asset}", "application/octet-stream").use { a ->
            val from = (a.body ?: throw IOException("nothing arrived")).byteStream(); val part = ByteArray(1 shl 16)
            to.outputStream().use { o ->
                while (true) {
                    if (Thread.interrupted()) throw InterruptedException()
                    val k = from.read(part); if (k < 0) break
                    n += k; if (n > r.bytes) break
                    sum.update(part, 0, k); o.write(part, 0, k); tell((n * 100 / r.bytes).toInt())
                }
            }
        }
        val got = sum.digest().joinToString("") { "%02x".format(it) }
        if (n != r.bytes || r.sha256 != null && !got.equals(r.sha256, true)) { to.delete(); throw UpdateError("The download arrived incomplete or damaged, so it was thrown away. Try again.") }
    }

    companion object {
        val REPO = if (BuildConfig.U1) "ZachWSays/Nozzlewise-U1" else "ZachWSays/Nozzlewise"
        /** GitHub's page for making a key, with everything filled in but the choice of the repository. */
        const val NEW_KEY = "https://github.com/settings/personal-access-tokens/new?name=Nozzlewise+updates&description=Lets+the+Nozzlewise+app+read+its+own+releases&contents=read"
        private val http by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    }
}

/** Looks for a newer Nozzlewise on GitHub and hands it to Android to install. It looks by itself, but downloads and installs only on a tap. */
class Updater(private val ctx: Context, private val scope: CoroutineScope = MainScope(), private val github: (String) -> Releases = { Releases(it) }) {
    sealed interface Step {
        data object Idle : Step
        data object Checking : Step
        data object Newest : Step
        data class Found(val r: Release) : Step
        data class Getting(val r: Release, val percent: Int) : Step
        /** Android has the file and asks the owner. */
        data class Installing(val r: Release) : Step
    }
    val step = MutableStateFlow<Step>(Step.Idle)
    val trouble = MutableStateFlow<String?>(null)
    private val prefs = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
    /** The U1 edition's releases are public. */
    val open get() = BuildConfig.U1 || key.value.isNotEmpty()
    val key = MutableStateFlow(prefs.getString("key", "").orEmpty())
    /** A newer version that a quiet look found, for the line on the first screen, until the owner says "Not now" to it. */
    val news = MutableStateFlow(prefs.getString("news", null)?.takeIf { Release.newer(it, BuildConfig.VERSION_NAME) && it != prefs.getString("not now", null) })
    /** Whether to send a notification about a new version. */
    val tells = MutableStateFlow(prefs.getBoolean("tells", true))
    private var tried = 0L
    private val file = File(ctx.cacheDir, "update.apk"); private var have: Release? = null
    private var job: Job? = null

    /** A [new] key is kept only if it works. */
    fun check(new: String? = null) = run(Step.Idle) {
        step.value = Step.Checking
        val r = withContext(Dispatchers.IO) { github(new ?: key.value).newest() }
        if (new != null) { prefs.edit().putString("key", new).apply(); key.value = new; plan() }
        step.value = if (Release.newer(r.version, BuildConfig.VERSION_NAME)) Step.Found(r) else Step.Newest
        heard(r)
    }
    private fun heard(r: Release) {
        val new = Release.newer(r.version, BuildConfig.VERSION_NAME)
        tried = System.currentTimeMillis(); prefs.edit().remove("looked").apply { if (new) putString("news", r.version).putString("told", r.version) else remove("news") }.apply()
        news.value = r.version.takeIf { new && it != prefs.getString("not now", null) }
    }
    /** Looks each time the app is opened, but not again within [AGAIN] unless asked to look [now]. Only the check: nothing is downloaded. Without an answer it says nothing, and tries again the next time. */
    fun glance(now: Boolean = false) {
        val time = System.currentTimeMillis()
        if (!open || job?.isActive == true || !now && !due(time, tried)) return
        tried = time
        scope.launch { try { heard(withContext(Dispatchers.IO) { github(key.value).newest() }) } catch (e: IOException) { tried = 0 } catch (e: org.json.JSONException) { } }
    }
    /** The look from [UpdateJob]. Sends one notification for each new version, unless the owner has seen it in the app by then. */
    suspend fun look() {
        if (!open || !tells.value || job?.isActive == true) return
        try {
            val r = withContext(Dispatchers.IO) { github(key.value).newest() }; val told = prefs.getString("told", null)
            heard(r)
            if (news.value != null && told != r.version && !ctx.repo.seen) Notifier(ctx).update(r)
        } catch (e: IOException) { } catch (e: org.json.JSONException) { } // the next one may get through
    }
    fun tell(on: Boolean) { prefs.edit().putBoolean("tells", on).apply(); tells.value = on; plan(); if (!on) Notifier(ctx).clearUpdate() }
    fun plan() = UpdateJob.plan(ctx, open && tells.value)
    fun notNow() { news.value?.let { prefs.edit().putString("not now", it).apply() }; news.value = null; Notifier(ctx).clearUpdate() }
    fun forget() { stop(); prefs.edit().remove("key").apply(); key.value = ""; trouble.value = null; step.value = Step.Idle; plan() }

    /** Android only lets an app install another once the owner has allowed it for that app. */
    val allowed get() = ctx.packageManager.canRequestPackageInstalls()

    fun install(r: Release) = run(Step.Found(r)) {
        if (have != r || file.length() != r.bytes) {
            have = null; step.value = Step.Getting(r, 0)
            withContext(Dispatchers.IO) { runInterruptible { github(key.value).fetch(r, file) { p -> if ((step.value as? Step.Getting)?.percent != p) step.value = Step.Getting(r, p) } } }
        }
        withContext(Dispatchers.IO) { wrong()?.let { file.delete(); throw UpdateError(it) } }
        have = r; step.value = Step.Installing(r)
        withContext(Dispatchers.IO) { hand() }
    }
    fun stop() { job?.cancel() }

    private fun run(after: Step, f: suspend () -> Unit) {
        if (job?.isActive == true) return
        trouble.value = null
        job = scope.launch {
            try { f() } catch (e: UpdateError) { trouble.value = e.message; step.value = after
            } catch (e: IOException) { if (coroutineContext[Job]?.isActive != false) trouble.value = "Couldn't get through to GitHub, or the phone is full: ${e.message ?: "the connection was lost"}. Try again."; step.value = after
            } catch (e: org.json.JSONException) { trouble.value = "GitHub gave an answer Nozzlewise doesn't understand. Try again later."; step.value = after
            } catch (e: kotlinx.coroutines.CancellationException) { step.value = after; throw e
            } catch (e: RuntimeException) { trouble.value = "Android wouldn't take the update: ${e.message ?: e.javaClass.simpleName}"; step.value = after }
        }
    }

    /** Android checks the signature itself. Looking first gives a clearer answer than it would. */
    private fun wrong(): String? {
        val pm = ctx.packageManager; val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val new = pm.getPackageArchiveInfo(file.path, flags) ?: return "The file on GitHub isn't an app that this phone can read."
        if (new.packageName != ctx.packageName) return "The file on GitHub isn't Nozzlewise, so it wasn't installed."
        if (PackageInfoCompat.getLongVersionCode(new) <= BuildConfig.VERSION_CODE) return "The app in this release isn't newer than the one on this phone."
        if (Build.VERSION.SDK_INT >= 28) {
            val theirs = new.signingInfo?.apkContentsSigners?.toSet().orEmpty(); val ours = pm.getPackageInfo(ctx.packageName, flags).signingInfo?.apkContentsSigners?.toSet().orEmpty()
            if (theirs.isNotEmpty() && theirs != ours) return "The app on GitHub is signed with a different key than this one, so it wasn't installed."
        }
        return null
    }

    private fun hand() {
        val i = ctx.packageManager.packageInstaller
        i.mySessions.forEach { runCatching { i.abandonSession(it.sessionId) } }
        val id = i.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); setSize(file.length())
            // What Android shows while it updates. An update matters more than its picture, so trouble with that is passed over.
            setAppLabel(ctx.applicationInfo.loadLabel(ctx.packageManager)); runCatching { setAppIcon(ctx.getDrawable(R.mipmap.ic_launcher)?.toBitmap(192, 192)) }
         })
        i.openSession(id).use { s ->
            s.openWrite("app", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            // Android fills in the answer, so this one may be changed. It names its receiver, so nobody else can get it.
            val back = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java).setPackage(ctx.packageName), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(back.intentSender)
        }
    }

    fun answered(status: Int, why: String?) {
        val r = (step.value as? Step.Installing)?.r ?: return
        step.value = Step.Found(r)
        trouble.value = when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> null // the owner said no
            PackageInstaller.STATUS_FAILURE_STORAGE -> "The phone doesn't have enough free space for the update."
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Android says this update doesn't fit the app on this phone" + (why?.let { " ($it)" } ?: "") + "."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android or a security app on this phone blocked the update."
            else -> "Android couldn't install the update" + (why?.let { " ($it)" } ?: "") + "."
        }
    }

    companion object { const val AGAIN = 10 * 60_000L; fun due(now: Long, tried: Long) = now - tried !in 0..AGAIN; fun clean(ctx: Context) { File(ctx.cacheDir, "update.apk").delete(); Notifier(ctx).clearUpdate() } }
}

/** What Android says about the update: first that it wants to ask the owner, then how it went. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val u = ctx.updater
        when (val s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } ?: u.answered(PackageInstaller.STATUS_FAILURE, null)
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> u.answered(s, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
