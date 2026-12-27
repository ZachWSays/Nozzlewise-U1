package app.printdeck

import android.content.Context
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object Links {
    const val HOME = "https://three-drop.com/"
    /** The first web address in a text that was shared. */
    fun first(text: String) = Regex("https?://[^\\s<>\"]+").find(text)?.value?.trimEnd('.', ',', ')', '!', '?')
    /** The file behind an "Open in Bambu Studio" or "Open in Orca" button. Those don't go to a page; they carry the address of the file. */
    fun slicer(url: String): String? {
        val scheme = url.substringBefore(':').lowercase(); if (scheme in setOf("http", "https", "intent", "about", "data", "blob", "javascript", "file", "content")) return null
        val rest = url.substringAfter(':').trimStart('/')
        val file = Regex("[?&](?:file|url)=([^&]+)").find(rest)?.groupValues?.get(1) ?: rest.takeIf { it.startsWith("http", true) } ?: return null
        val plain = if (file.contains("://")) file else runCatching { URLDecoder.decode(file, "UTF-8") }.getOrNull() ?: return null
        return plain.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
    }
}

/** What the pages in the 3Drop tab run, to get at files that a page puts together itself. */
object PageFiles {
    const val NAME = "printdeckFiles"
    /** The biggest piece a file is handed over in, in bytes. Divisible by three, so the pieces of text can be read one by one. */
    private const val PIECE = 3_000_000
    /**
     * Runs before the page does. Many sites take a file's address back right after the tap, Thingiverse's "Download all files" among them, which is
     * before it can be read. A minute later is soon enough. It also notes what a link wants its file to be called, as the link is often gone by then too.
     */
    const val EARLY = "(()=>{if(window.__nwNames)return;const names=new Map();Object.defineProperty(window,'__nwNames',{value:names});const drop=URL.revokeObjectURL;URL.revokeObjectURL=function(u){setTimeout(()=>drop.call(URL,u),60000)};" +
        "const note=a=>{if(a&&a.download&&String(a.href).startsWith('blob:'))names.set(a.href,a.download)};const click=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){note(this);return click.call(this)};" +
        "document.addEventListener('click',e=>note(e.target&&e.target.closest&&e.target.closest('a[download]')),true)})()"
    /** Hands the file at [url] over in pieces, to whoever knows the [word]. [title] is its name when it has none. */
    fun take(url: String, word: String, title: String) = "(async()=>{const k=${JSONObject.quote(word)},h=window.$NAME,u=${JSONObject.quote(url)};try{let n=(window.__nwNames&&window.__nwNames.get(u))||'';if(!n)for(const a of document.querySelectorAll('a[download]'))if(a.href===u)n=a.download;" +
        "const b=await(await fetch(u)).blob();if(!b.size||b.size>${Arrivals.MOST_BYTES})throw 0;for(let i=0;i<b.size;i+=$PIECE){const t=await new Promise((y,x)=>{const r=new FileReader();r.onerror=x;r.onload=()=>y(String(r.result).split(',')[1]||'');r.readAsDataURL(b.slice(i,i+$PIECE))});" +
        "if(!h.piece(k,t,n||${JSONObject.quote(title)},b.size))return}h.end(k)}catch(e){h.lost(k)}})()"
}

/** Fetches the files that are tapped in the 3Drop tab, one after another, and puts them in the download list. It goes on when the owner looks at another tab. */
class Fetcher(private val ctx: Context, private val scope: CoroutineScope = MainScope()) {
    /** [percent] is null when the site doesn't say how big the file is. */
    class Going(val name: String, val percent: Int?)
    /** How many wait for the one that is [going]. */
    val waiting = MutableStateFlow(0)
    val going = MutableStateFlow<Going?>(null)
    val trouble = MutableStateFlow<String?>(null)
    /** A page to go to, from a link that another app shared. */
    val page = MutableStateFlow<String?>(null)
    private val jobs = LinkedHashMap<String, Job>(); private val turn = Mutex(); private var count = 0

    /** The sign-ins made in the tab, each sent only to the site it belongs to, also when one site passes on to another. */
    private val cookies = object : CookieJar {
        override fun loadForRequest(url: HttpUrl) = CookieManager.getInstance().getCookie(url.toString())?.split("; ")?.mapNotNull { c ->
            runCatching { Cookie.Builder().hostOnlyDomain(url.host).name(c.substringBefore('=').trim()).value(c.substringAfter('=', "").trim()).build() }.getOrNull()
        }.orEmpty()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
    }
    private val http by lazy { OkHttpClient.Builder().cookieJar(cookies).connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }

    fun fetch(url: String, agent: String, from: String?, named: String? = null) {
        val at = url.toHttpUrlOrNull(); if (at == null) { trouble.value = "Nozzlewise can't follow this download link."; return }
        val guess = named ?: at.pathSegments.lastOrNull { it.isNotEmpty() } ?: "Model"
        start(url, guess) { to ->
            val q = Request.Builder().url(at).header("User-Agent", agent)
            // Only which site it came from, not the page, as this also goes to any other site the link passes on to.
            from?.toHttpUrlOrNull()?.takeIf { it.isHttps == at.isHttps }?.let { q.header("Referer", it.resolve("/").toString()) }
            val call = http.newCall(q.build())
            call.execute().use { r ->
                if (r.code == 401 || r.code == 403) throw NoModel("${r.request.url.host} didn't allow this download. You may need to sign in there first.")
                if (!r.isSuccessful) throw NoModel("${r.request.url.host} answered with error ${r.code}. Try again later.")
                val b = r.body ?: throw IOException("nothing arrived"); val size = b.contentLength()
                if (size > Arrivals.MOST_BYTES) throw NoModel("This file is too big for Nozzlewise.")
                val name = named ?: URLUtil.guessFileName(r.request.url.toString(), r.header("Content-Disposition"), null).takeIf { r.header("Content-Disposition") != null } ?: guess
                Arrivals.copy(b.byteStream(), to, Arrivals.MOST_BYTES) { n -> if (Thread.interrupted()) throw InterruptedException(); tell(name, if (size > 0) (n * 100 / size).toInt() else null) }
                if (size > 0 && to.length() != size) throw IOException("only part of it arrived")
                name
            }
        }
    }

    /** Files that a page is handing over in pieces, by their word. */
    private class Pieces(val file: File) { var name = "Model"; var got = 0L }
    private val pieces = ConcurrentHashMap<String, Pieces>()
    fun expect(word: String) { pieces[word] = Pieces(File(ctx.cacheDir, "piece $word")) }
    /** Comes from the page, on a thread of its own. Answers whether to go on. */
    fun piece(word: String, base64: String, name: String): Boolean {
        val p = pieces[word] ?: return false
        try {
            val b = Base64.decode(base64, Base64.DEFAULT); p.got += b.size; if (p.got > Arrivals.MOST_BYTES) throw IOException("too big")
            FileOutputStream(p.file, true).use { it.write(b) }; p.name = name; return true
        } catch (e: IOException) { lost(word) } catch (e: IllegalArgumentException) { lost(word) }
        return false
    }
    fun end(word: String) { val p = pieces.remove(word) ?: return; scope.launch { start(word, p.name) { to -> if (!p.file.renameTo(to)) throw IOException("the phone may be full"); p.name } } }
    fun lost(word: String) { val p = pieces.remove(word) ?: return; p.file.delete(); trouble.value = "Nozzlewise couldn't get this file from the page. Try the site's other download button, or its app." }

    private fun tell(name: String, percent: Int?) { if (going.value.let { it != null && (it.name != name || it.percent != percent) }) going.value = Going(name, percent) }

    /** [key] is what is fetched: tapping it again while it is on its way does nothing. */
    private fun start(key: String, name: String, get: (File) -> String) {
        if (jobs[key]?.isActive == true) return
        trouble.value = null; val f = File(ctx.cacheDir, "fetched ${count++}")
        lateinit var me: Job
        me = scope.launch(start = CoroutineStart.LAZY) {
            try {
                turn.withLock {
                    going.value = Going(name, null); tally()
                    try {
                        val new = withContext(Dispatchers.IO) { runInterruptible { get(f) }.let { n -> ctx.haul.add(f, n) } }
                        if (new.isEmpty()) trouble.value = "You already have this one in your list."
                    } finally { going.value = null }
                }
            } catch (e: NoModel) { trouble.value = e.message
            } catch (e: IOException) { trouble.value = "The download stopped: ${e.message ?: "the connection was lost"}. Try again."
            } catch (e: IllegalArgumentException) { trouble.value = "Nozzlewise can't follow this download link."
            } catch (e: OutOfMemoryError) { trouble.value = "The phone doesn't have enough free memory for this model."
            } finally { f.delete(); if (jobs[key] === me) jobs.remove(key); tally() }
        }
        jobs[key] = me; me.start(); tally()
    }
    private fun tally() { waiting.value = (jobs.size - 1).coerceAtLeast(0) }
    fun stop() { jobs.values.toList().forEach { it.cancel() } }
}
