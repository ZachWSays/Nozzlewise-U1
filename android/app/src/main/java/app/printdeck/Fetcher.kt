package app.printdeck

import android.content.Context
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URLDecoder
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

/** Fetches the files that are tapped in the 3Drop tab. It goes on when the owner looks at another tab. */
class Fetcher(private val ctx: Context, private val scope: CoroutineScope = MainScope()) {
    /** [percent] is null when the site doesn't say how big the file is. */
    class Going(val name: String, val percent: Int?)
    val going = MutableStateFlow<Going?>(null)
    val trouble = MutableStateFlow<String?>(null)
    /** A page to go to, from a link that another app shared. */
    val page = MutableStateFlow<String?>(null)
    /** Set once a file has been handed to the slicer, until the screen has moved there. */
    val done = MutableStateFlow(false)
    private var job: Job? = null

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
        start(guess) { to ->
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

    /** A file that the page itself put together, handed over as text. */
    fun keep(base64: String, name: String) = start(name) { to -> to.writeBytes(try { Base64.decode(base64, Base64.DEFAULT) } catch (e: IllegalArgumentException) { throw IOException("it arrived damaged") }); name }

    private fun tell(name: String, percent: Int?) { if (going.value.let { it != null && (it.name != name || it.percent != percent) }) going.value = Going(name, percent) }

    private fun start(name: String, get: (File) -> String) {
        if (job?.isActive == true) return
        going.value = Going(name, null); trouble.value = null; done.value = false
        job = scope.launch {
            val f = File(ctx.cacheDir, "fetched")
            try {
                val n = withContext(Dispatchers.IO) { runInterruptible { get(f) } }
                ctx.slicer.open(f, n); done.value = true
            } catch (e: NoModel) { trouble.value = e.message
            } catch (e: IOException) { trouble.value = "The download stopped: ${e.message ?: "the connection was lost"}. Try again."
            } catch (e: IllegalArgumentException) { trouble.value = "Nozzlewise can't follow this download link."
            } finally { going.value = null }
        }
    }
    fun stop() { job?.cancel(); going.value = null }
}
