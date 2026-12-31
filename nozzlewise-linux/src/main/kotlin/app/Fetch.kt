package app.printdeck

import android.Folders
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Where the tab starts. Tests have a site of their own. */
val HOME = System.getProperty("nozzlewise.site") ?: Links.HOME

/** The browser of the 3Drop tab, and what is downloaded in it: that goes in the download list. It goes on while the owner looks at another page. */
class Fetcher(private val ctx: Context, private val scope: CoroutineScope = MainScope()) {
    class Going(val name: String, val percent: Int?)
    val waiting = MutableStateFlow(0); val going = MutableStateFlow<Going?>(null); val trouble = MutableStateFlow<String?>(null)
    var browser by mutableStateOf<Browser?>(null); private set
    /** Where the owner was, for when the browser was put away. */
    private var last: String? = null; private var size = Triple(1000, 700, 1.0); private val now = LinkedHashMap<Int, Going>(); private var idle: Job? = null
    /** Whether the tab is in sight. The browser sleeps out of sight. It still needs some 300 MB, so it is put away when nobody has looked at it for a minute. */
    var seen = false; set(v) { field = v; browser?.order("rest") { put("on", !v) }; idle?.cancel(); if (!v) idle = scope.launch { delay(60_000); while (now.isNotEmpty()) delay(5_000); rest() } }

    private val prefs = ctx.getSharedPreferences("browser", 0)
    /** Whether adverts are kept out. */
    var block by mutableStateOf(prefs.getBoolean("block", true)); private set
    fun block(on: Boolean) { block = on; prefs.edit().putBoolean("block", on).apply(); browser?.order("ads") { put("on", on) } }

    fun open(wide: Int, high: Int, scale: Double) { size = Triple(wide, high, scale); if (browser == null) fresh(last) }
    fun fresh(url: String? = null) {
        browser?.close(); now.clear(); tell(); val room = File(ctx.cacheDir, "browser"); room.listFiles()?.filter { it.name.startsWith("fetched ") }?.forEach { it.delete() }
        if (block) scope.launch(Dispatchers.IO) { AdList.renew(File(Folders.data, "browser/ads")) }
        browser = Browser(url ?: HOME, size.first, size.second, size.third, block = block) { what, o -> hear(what, o) }
    }
    fun rest() { if (now.isNotEmpty()) return; browser?.let { last = it.url; it.close() }; browser = null }
    fun close() { browser?.kill(); browser = null }
    fun stop() { browser?.order("stop") }

    private fun tell() { going.value = now.values.firstOrNull(); waiting.value = (now.size - 1).coerceAtLeast(0) }
    private fun hear(what: String, o: JSONObject) { when (what) {
        "getting" -> { now[o.getInt("id")] = Going(o.getString("name"), o.getInt("percent").takeIf { it >= 0 }); tell() }
        "stopped" -> { now.remove(o.getInt("id")); tell(); if (!o.optBoolean("asked")) trouble.value = "The download of ${o.getString("name")} stopped. You may need to sign in on that site first." }
        "big" -> { now.remove(o.getInt("id")); tell(); trouble.value = "This file is too big for Nozzlewise." }
        "shut" -> if (o.getBoolean("window")) trouble.value = "This site wanted a second window, and there is only one here. If you were signing in, use your email address and password instead."
        "told" -> trouble.value = o.getString("text").take(300)
        // A button that opens another program. Those for slicers carry the address of the file.
        "other" -> { val file = Links.slicer(o.getString("url")); if (file != null) browser?.order("fetch") { put("url", file) } else if (o.optBoolean("gesture")) trouble.value = "This button opens another program. Look for a download button instead." }
        "over" -> { now.clear(); tell() }
        "got" -> { val id = o.getInt("id"); val f = File(o.getString("file")); scope.launch {
            try { if (withContext(Dispatchers.IO) { ctx.haul.add(f, o.getString("name")) }.isEmpty()) trouble.value = "You already have this one in your list."
            } catch (e: NoModel) { trouble.value = e.message } catch (e: IOException) { trouble.value = "The download couldn't be kept: ${e.message}. Try again."
            } catch (e: OutOfMemoryError) { trouble.value = "There isn't enough free memory for this model." } finally { f.delete(); now.remove(id); tell() }
        } }
    } }
}
