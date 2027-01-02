package app.printdeck

import org.json.JSONArray
import org.json.JSONObject

/**
 * What every phone should know about a printer's filament, kept in Moonraker's own storage on that printer: what is loaded, which preset goes
 * with it, which nozzles are hardened, the presets of an Orca export, and the filaments that were added or tuned in the app. Each entry says when a person last changed it, and the newest one counts. An entry from before
 * this was kept has 0 there and gives way to whatever the printer already has.
 */
object Shared {
    const val SPACE = "nozzlewise"
    const val KEY = "filament"
    const val AT = "at"
    private const val VERSION = 1

    /** The time for a change made now: always later than what it replaces, also when another phone's clock runs ahead. */
    fun now(before: Long) = maxOf(System.currentTimeMillis(), before + 1)
    fun readable(o: JSONObject) = o.optInt("v", VERSION) <= VERSION

    /** Both together, by the newest of each entry. What only a later version of the app understands stays as it is. */
    fun merge(mine: JSONObject, theirs: JSONObject): JSONObject {
        if (mine.has(AT) && theirs.has(AT)) return if (mine.optLong(AT) > theirs.optLong(AT)) mine else theirs
        val all = JSONObject()
        for (k in theirs.keys()) all.put(k, theirs.get(k))
        for (k in mine.keys()) { val a = mine.get(k); val b = all.opt(k); all.put(k, if (a is JSONObject && b is JSONObject) merge(a, b) else b ?: a) }
        return all
    }
    fun same(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.length() == b.length() && a.keys().asSequence().all { b.has(it) && same(a.get(it), b.get(it)) }
        a is JSONArray && b is JSONArray -> a.length() == b.length() && (0 until a.length()).all { same(a.get(it), b.get(it)) }
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        else -> a == b
    }
    fun hash(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    /** [o] written down the same way on every device, whatever order it keeps things in. */
    fun plain(o: Any): String = when (o) { is JSONObject -> o.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + plain(o.get(it)) }; is JSONArray -> (0 until o.length()).joinToString(",", "[", "]") { plain(o.get(it)) }; is String -> JSONObject.quote(o); else -> o.toString() }
    /** Where one filament of the person's own is. */
    fun mineKey(bundle: String, title: String) = "mine-" + hash("$bundle|$title").take(16)
    /** Where the presets themselves are. Moonraker would split a name at its dots. */
    fun bodyKey(preset: String) = "export-" + hash(preset).take(16)

    fun of(p: Printer, tellsLoaded: Boolean, presets: JSONObject): JSONObject = presets.put("v", VERSION).apply {
        if (tellsLoaded && (p.loaded.isNotEmpty() || p.loadedAt > 0)) put("loaded", JSONObject().put("name", p.loaded).put(AT, p.loadedAt).apply { p.loadedColour?.let { put("colour", it) } })
        // A mark that was taken off stays as "not hardened", or it would come back.
        val marks = p.hardened + p.hardenedAt.keys
        if (marks.isNotEmpty()) put("hardened", JSONObject().apply { marks.forEach { put("$it", JSONObject().put("on", it in p.hardened).put(AT, p.hardenedAt[it] ?: 0L)) } })
    }
    /** [p] with what is loaded according to [all], or null when that is nothing new. */
    fun loaded(p: Printer, all: JSONObject): Printer? = all.optJSONObject("loaded")?.takeIf { it.optLong(AT) >= p.loadedAt }
        ?.let { p.copy(loaded = it.str("name").take(20), loadedColour = if (it.has("colour")) it.optInt("colour") and 0xFFFFFF else null, loadedAt = it.optLong(AT)) }?.takeIf { it != p }
    /** [p] with the hardened nozzles according to [all], or null when that is nothing new. */
    fun hardened(p: Printer, all: JSONObject): Printer? {
        val marks = all.optJSONObject("hardened") ?: return null; var now = p
        for (k in marks.keys()) { val n = k.toIntOrNull() ?: continue; val x = marks.optJSONObject(k) ?: continue; val at = x.optLong(AT); val was = p.hardenedAt[n] ?: 0
            if (at >= was && (x.optBoolean("on") != n in p.hardened || at != was)) now = now.harden(n, x.optBoolean("on"), at) }
        return now.takeIf { it != p }
    }
}
