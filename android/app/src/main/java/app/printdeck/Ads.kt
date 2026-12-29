package app.printdeck

import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * What EasyList and EasyPrivacy say about an address, and what they hide on a site. Of the rules for hiding, only those for named sites are used: the ones
 * for every site are thousands of style rules, which an old computer feels on every page. A rule with a condition that isn't known here is left out.
 */
class Ads(lists: List<BufferedReader>) {
    enum class Kind { Script, Image, Style, Frame, Xhr, Media, Font, Ping, Socket, Object, Other }
    private class Rule(val text: String, val start: Int, val end: Boolean, val third: Boolean?, val kinds: Int, val on: List<String>?, val off: List<String>?)
    private var names = LongArray(120_000); private var count = 0
    private val block = HashMap<String, MutableList<Rule>>(); private val allow = HashMap<String, MutableList<Rule>>(); private val free = ArrayList<String>()
    /** What to hide on a site, what not to, and where nothing is hidden at all. */
    private val hide = HashMap<String, MutableList<Hide>>(); private val show = HashMap<String, MutableList<String>>(); private val bare = HashSet<String>()
    private class Hide(val what: String, val off: List<String>)
    val size get() = count + block.values.sumOf { it.size }

    init { lists.forEach { r -> r.use { it.forEachLine(::take) } }; names = names.copyOf(count).also { it.sort() } }

    private fun take(line: String) {
        if (line.isEmpty() || line[0] == '!' || line[0] == '[') return
        val h = line.indexOf('#').let { if (it >= 0 && it + 1 < line.length && line[it + 1] in "#@?$") it else -1 }; if (h >= 0) { if (h > 0) site(line, h); return }
        val good = line.startsWith("@@"); var p = if (good) line.substring(2) else line; val cut = p.lastIndexOf('$'); var third: Boolean? = null; var yes = 0; var no = 0; var on: List<String>? = null; var off: List<String>? = null; var page = false; var plain = false
        if (cut >= 0) { for (o in p.substring(cut + 1).split(',')) when {
            o == "third-party" || o == "3p" -> third = true; o == "~third-party" || o == "1p" -> third = false
            o.startsWith("domain=") -> o.substring(7).lowercase().split('|').partition { !it.startsWith("~") }.let { (a, b) -> on = a.ifEmpty { null }; off = b.map { it.drop(1) }.ifEmpty { null } }
            o == "document" || o == "doc" -> page = true
            o == "elemhide" || o == "ehide" -> plain = true
            o == "important" || o == "match-case" -> {}
            else -> { val k = KINDS[o.removePrefix("~")] ?: return; if (o.startsWith("~")) no = no or (1 shl k.ordinal) else yes = yes or (1 shl k.ordinal) }
        }; p = p.substring(0, cut) }
        p = p.lowercase(); if (p.length > 1 && p.startsWith("/") && p.endsWith("/")) return // a regular expression
        val name = if (p.startsWith("||")) p.substring(2).removeSuffix("^").takeIf { n -> n.isNotEmpty() && n.all { it.isLetterOrDigit() || it in ".-_" } } else null
        if (plain) { if (good && name != null && on == null) bare += name; return }
        if (page && yes == 0) { if (good && name != null && on == null) free += name; return }
        if (!good && name != null && p.endsWith("^") && third == null && yes == 0 && no == 0 && on == null && off == null) { if (count == names.size) names = names.copyOf(count * 2); names[count++] = hash(name, 0); return }
        val start = if (p.startsWith("||")) 2 else if (p.startsWith("|")) 1 else 0; val end = p.length > start && p.endsWith("|"); val t = p.substring(start, p.length - if (end) 1 else 0)
        if (t.all { it == '*' || it == '^' } && on == null) return // everything there is
        val r = Rule(t, start, end, third, (if (yes == 0) -1 else yes) and no.inv(), on, off)
        (if (good) allow else block).getOrPut(word(t, start > 0, end)) { ArrayList(1) } += r
    }
    /** A rule for how something looks on the sites that come before the mark at [h]. */
    private fun site(line: String, h: Int) {
        val not = line.startsWith("#@#", h); if (!not && !line.startsWith("##", h)) return // what else there is only ad blockers understand
        val what = line.substring(h + if (not) 3 else 2).trim(); if (what.isEmpty() || what.any { it in "{}<" } || "/*" in what) return
        val (off, on) = line.substring(0, h).lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }.partition { it.startsWith("~") }
        if (not) on.forEach { show.getOrPut(it) { ArrayList(1) } += what } else { val r = Hide(what, off.map { it.drop(1) }); on.forEach { hide.getOrPut(it) { ArrayList(1) } += r } }
    }
    /** The style that hides [host]'s own adverts, or nothing. Each has a rule of its own: a browser drops a whole rule when it doesn't know one part of it. */
    fun hides(host: String): String { val at = host.lowercase().trimEnd('.'); val own = ups(at); if (own.any { it in bare }) return ""
        val not = own.flatMapTo(HashSet()) { show[it].orEmpty() }
        return own.flatMap { hide[it].orEmpty() }.filter { r -> r.what !in not && r.off.none { within(at, it) } }.mapTo(LinkedHashSet()) { it.what }.joinToString("") { "$it{display:none!important}\n" } }
    private fun ups(host: String): List<String> = generateSequence(host) { h -> h.substringAfter('.', "").ifEmpty { null } }.toList()

    /** The longest whole word an address must have for the rule to fit: only the rules of its own words are looked at. */
    private fun word(t: String, first: Boolean, last: Boolean): String { var best = ""; var i = 0
        while (i < t.length) { if (!t[i].plain) { i++; continue }; var j = i; while (j < t.length && t[j].plain) j++
            if ((if (i == 0) first else t[i - 1] != '*') && (if (j == t.length) last else t[j] != '*') && j - i > best.length && t.substring(i, j) !in COMMON) best = t.substring(i, j); i = j }
        return best }

    /** With more than one kind when it isn't clear what something is. Then one that is allowed as any of them isn't blocked. */
    fun blocks(url: String, page: String, vararg kinds: Kind): Boolean { val kind = kinds.fold(0) { n, k -> n or (1 shl k.ordinal) }
        val u = url.lowercase(); val a = u.indexOf("://"); if (a < 0 || !(u.startsWith("http") || u.startsWith("ws"))) return false
        val from = a + 3; var to = from; while (to < u.length && u[to] !in "/?#") to++
        val h0 = u.lastIndexOf('@', to).let { if (it >= from) it + 1 else from }; val h1 = u.indexOf(':', h0).let { if (it in h0 until to) it else to }; val host = u.substring(h0, h1); val at = host(page)
        if (free.any { within(at, it) }) return false
        val third = site(host) != site(at)
        if (!(named(host) || any(block, u, h0, h1, at, third, kind))) return false
        return !any(allow, u, h0, h1, at, third, kind)
    }
    private fun named(host: String): Boolean { var i = 0; while (true) { if (names.binarySearch(hash(host, i)) >= 0) return true; i = host.indexOf('.', i) + 1; if (i == 0) return false } }
    private fun any(rules: HashMap<String, MutableList<Rule>>, u: String, h0: Int, h1: Int, at: String, third: Boolean, kind: Int): Boolean {
        fun fits(r: Rule) = r.kinds and kind != 0 && (r.third == null || r.third == third) && (r.on == null || r.on.any { within(at, it) }) && (r.off == null || r.off.none { within(at, it) }) && fits(r, u, h0, h1)
        rules[""]?.let { if (it.any(::fits)) return true }
        var i = 0; while (i < u.length) { if (!u[i].plain) { i++; continue }; var j = i; while (j < u.length && u[j].plain) j++; if (rules[u.substring(i, j)]?.any(::fits) == true) return true; i = j }
        return false
    }
    private fun fits(r: Rule, u: String, h0: Int, h1: Int): Boolean = when (r.start) {
        1 -> from(r, 0, u, 0)
        2 -> { var i = h0; var ok = false; while (i in h0 until h1 && !ok) { ok = from(r, 0, u, i); i = u.indexOf('.', i).let { if (it < 0) h1 else it + 1 } }; ok }
        else -> { val c = r.text.firstOrNull(); c == null || u.indices.any { (c == '*' || c == '^' || u[it] == c) && from(r, 0, u, it) } }
    }
    private fun from(r: Rule, p0: Int, u: String, u0: Int): Boolean { var p = p0; var i = u0; val t = r.text
        while (p < t.length) { val c = t[p]
            if (c == '*') { if (p == t.length - 1) return true; for (k in i..u.length) if (from(r, p + 1, u, k)) return true; return false }
            if (i == u.length) return c == '^' && p == t.length - 1
            if (c == '^') { if (u[i].isLetterOrDigit() || u[i] in "_-.%") return false } else if (c != u[i]) return false
            p++; i++ }
        return !r.end || i == u.length }

    private var lastHost = ""; private var lastSite = ""
    @Synchronized private fun site(host: String): String { if (host != lastHost) { lastSite = "http://$host/".toHttpUrlOrNull()?.topPrivateDomain() ?: host; lastHost = host }; return lastSite }

    companion object {
        private val KINDS = mapOf("script" to Kind.Script, "image" to Kind.Image, "stylesheet" to Kind.Style, "css" to Kind.Style, "subdocument" to Kind.Frame, "frame" to Kind.Frame, "xmlhttprequest" to Kind.Xhr, "xhr" to Kind.Xhr, "media" to Kind.Media, "font" to Kind.Font, "ping" to Kind.Ping, "websocket" to Kind.Socket, "object" to Kind.Object, "other" to Kind.Other)
        private val COMMON = setOf("http", "https", "www", "com", "net", "org", "js", "html", "php", "images", "static")
        private val Char.plain get() = this in 'a'..'z' || this in '0'..'9' || this == '%'
        private fun hash(s: String, from: Int): Long { var h = -3750763034362895579L; for (i in from until s.length) h = (h xor s[i].code.toLong()) * 1099511628211L; return h }
        private fun host(url: String) = url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':').lowercase()
        private fun within(host: String, name: String) = host == name || host.length > name.length && host.endsWith(name) && host[host.length - name.length - 1] == '.'
        /** What a web view asks for, by what it accepts in return. It doesn't tell a page's own requests from scripts. */
        fun kinds(accept: String, url: String): Array<Kind> { val end = url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase(); return when {
            "text/html" in accept -> arrayOf(Kind.Frame); accept.startsWith("text/css") -> arrayOf(Kind.Style); accept.startsWith("image/") -> arrayOf(Kind.Image)
            end in setOf("js", "mjs") -> arrayOf(Kind.Script); end in setOf("woff", "woff2", "ttf", "otf") -> arrayOf(Kind.Font); end in setOf("mp4", "webm", "m3u8", "ts", "mp3") -> arrayOf(Kind.Media, Kind.Xhr)
            accept.isEmpty() || "*/*" in accept -> arrayOf(Kind.Script, Kind.Xhr); else -> arrayOf(Kind.Xhr) } }
        /** Puts a style on a page in a way that a page's own rules about styles don't stop. [css] is a piece of script that gives it. */
        fun wear(css: String) = "(()=>{try{const c=$css;if(!c||window.__nwWorn)return;Object.defineProperty(window,'__nwWorn',{value:1});const s=new CSSStyleSheet();s.replaceSync(c);document.adoptedStyleSheets=[...document.adoptedStyleSheets,s]}catch(e){}})()"
        val LISTS = listOf("easylist.txt", "easyprivacy.txt")
        /** The lists in [folder] if they were fetched, else those that came with the app. */
        fun load(folder: File) = Ads(LISTS.map { n -> val f = File(folder, n); if (f.exists()) f.bufferedReader() else GZIPInputStream(Ads::class.java.getResourceAsStream("/ads/$n.gz")!!).bufferedReader() })
    }
}

/** The lists of adverts are renewed when they are a few days old. A new one counts from the next time the browser starts. */
object AdList {
    private const val DAYS = 4 * 86_400_000L
    fun renew(folder: File, client: OkHttpClient = OkHttpClient(), from: String = "https://easylist.to/easylist/") { folder.mkdirs(); for (n in Ads.LISTS) runCatching {
        val f = File(folder, n); if (System.currentTimeMillis() - f.lastModified() in 0 until DAYS) return@runCatching; val part = File(folder, "$n.part")
        try { client.newCall(Request.Builder().url(from + n).build()).execute().use { r -> if (!r.isSuccessful) return@runCatching; part.outputStream().use { o -> r.body!!.byteStream().use { it.copyTo(o) } } }
            // Whole, and really such a list: the last line of an interrupted one could block too much.
            if (part.length() in 300_000..20_000_000 && part.useLines { it.first().startsWith("[Adblock") }) part.renameTo(f) } finally { part.delete() }
    }.onFailure { Log.w("PrintDeck", "The list of adverts wasn't renewed: ${it.message}") } }
}
