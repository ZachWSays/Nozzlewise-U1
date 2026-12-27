package app.printdeck

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Printers, presets and settings in one file, for another phone or a new one. Keys and passwords stay out of it: whoever has the file must not get into anything with it. */
object Backup {
    class Trouble(message: String) : Exception(message)
    /** What Orca may keep in a printer's preset to sign in to it. Nozzlewise never uses these. */
    private val SECRET = Regex("print_?host.*|.*(api_?key|password|token|secret).*", RegexOption.IGNORE_CASE)

    // "app" keeps the name the app had until 1.29, so that backups go both ways between versions.
    fun make(version: String, at: Long, printers: List<Printer>, settings: JSONObject, look: Look, slicing: Map<String, *>, bundles: List<JSONObject>): JSONObject = JSONObject().put("app", "PrintDeck").put("backup", 1).put("version", version).put("at", at)
        .put("printers", JSONArray(printers.map { it.copy(apiKey = "").toJson() })).put("settings", clean(settings.toString().let(::JSONObject).apply { remove("goveeKey") })).put("look", look.toJson())
        .put("slicing", JSONObject().apply { slicing.forEach { (k, v) -> if (v is String || v is Boolean || v is Int) put(k, v) } }).put("presets", JSONArray(bundles.map(::clean)))

    private fun clean(o: JSONObject): JSONObject = JSONObject().apply { for (k in o.keys()) if (!SECRET.matches(k)) put(k, clean(o.get(k))) }
    private fun clean(v: Any): Any = when (v) { is JSONObject -> clean(v); is JSONArray -> JSONArray().apply { for (i in 0 until v.length()) put(clean(v.get(i))) }; else -> v }

    class Saved(val version: String, val at: Long, val printers: List<Printer>, val settings: JSONObject, val look: Look, val slicing: Map<String, Any>, val presets: List<PresetBundle>)

    /** Reads all of it before anything on the phone is changed, so a damaged file changes nothing. */
    fun read(text: String): Saved = try {
        val o = JSONObject(text); if (o.str("app") != "PrintDeck" || o.optInt("backup") < 1) throw Trouble("This isn't a Nozzlewise backup.")
        if (o.optInt("backup") > 1) throw Trouble("This backup was made by a newer Nozzlewise. Update this one first.")
        val s = o.getJSONObject("slicing")
        Saved(o.str("version"), o.optLong("at"), o.getJSONArray("printers").objects().map(Printer::from).distinctBy { it.id }, o.getJSONObject("settings"), Look.from(o.getJSONObject("look")), s.keys().asSequence().associateWith { s.get(it) }, o.getJSONArray("presets").objects().map(::PresetBundle))
    } catch (e: org.json.JSONException) { throw Trouble("This isn't a Nozzlewise backup, or it's damaged.") }

    fun SharedPreferences.replace(all: Map<String, Any>) = edit().clear().apply { all.forEach { (k, v) -> when (v) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v) } } }.commit()
}
