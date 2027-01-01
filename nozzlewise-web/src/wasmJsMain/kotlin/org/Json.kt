// The part of Android's JSON that the app uses.
package org.json

class JSONException(message: String) : Exception(message)

private fun number(v: Any?): Double? = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null }
private fun whether(v: Any?): Boolean? = when { v is Boolean -> v; v == "true" -> true; v == "false" -> false; else -> null }
private fun quoted(s: String) = buildString { append('"'); for (c in s) when { c == '"' || c == '\\' -> append('\\').append(c); c == '\n' -> append("\\n"); c == '\r' -> append("\\r"); c == '\t' -> append("\\t"); c < ' ' -> append("\\u" + c.code.toString(16).padStart(4, '0')); else -> append(c) }; append('"') }
private fun written(v: Any?): String = when (v) {
    null, JSONObject.NULL -> "null"; is String -> quoted(v); is JSONObject, is JSONArray, is Boolean -> "$v"
    is Double, is Float -> (v as Number).toDouble().let { if (it == kotlin.math.floor(it) && kotlin.math.abs(it) < 1e15) "${it.toLong()}" else "$it" }
    is Number -> "$v"; else -> quoted("$v")
}
private fun kept(v: Any?): Any? = when (v) { is Map<*, *> -> JSONObject().also { o -> v.forEach { (k, x) -> o.put("$k", x) } }; is Collection<*> -> JSONArray(v); else -> v }

class JSONObject() {
    private val all = LinkedHashMap<String, Any>()
    constructor(s: String) : this() { val o = JSONTokener(s).nextValue() as? JSONObject ?: throw JSONException("Not an object"); all.putAll(o.all) }
    constructor(m: Map<*, *>) : this() { m.forEach { (k, v) -> put("$k", v) } }
    fun put(k: String, v: Any?) = apply { val x = kept(v); if (x == null) all.remove(k) else all[k] = x }
    fun has(k: String) = k in all; fun isNull(k: String) = all[k].let { it == null || it === NULL }; fun length() = all.size; fun keys(): Iterator<String> = all.keys.toList().iterator(); fun remove(k: String): Any? = all.remove(k)
    fun opt(k: String): Any? = all[k]; fun get(k: String): Any = all[k] ?: throw JSONException("No value for $k")
    fun optString(k: String, or: String = ""): String = all[k]?.let { if (it is String) it else written(it) } ?: or
    fun optDouble(k: String, or: Double = Double.NaN) = number(all[k]) ?: or; fun optInt(k: String, or: Int = 0) = number(all[k])?.toInt() ?: or; fun optLong(k: String, or: Long = 0) = number(all[k])?.toLong() ?: or
    fun optBoolean(k: String, or: Boolean = false) = whether(all[k]) ?: or; fun optJSONObject(k: String) = all[k] as? JSONObject; fun optJSONArray(k: String) = all[k] as? JSONArray
    fun getString(k: String) = get(k).let { it as? String ?: written(it) }; fun getInt(k: String) = number(get(k))!!.toInt(); fun getLong(k: String) = number(get(k))!!.toLong(); fun getDouble(k: String) = number(get(k))!!; fun getBoolean(k: String) = whether(get(k))!!
    fun getJSONObject(k: String) = optJSONObject(k) ?: throw JSONException("No object $k"); fun getJSONArray(k: String) = optJSONArray(k) ?: throw JSONException("No list $k")
    override fun toString() = all.entries.joinToString(",", "{", "}") { quoted(it.key) + ":" + written(it.value) }
    companion object { val NULL: Any = object { override fun toString() = "null" } }
}

class JSONArray() {
    private val all = ArrayList<Any?>()
    constructor(s: String) : this() { val a = JSONTokener(s).nextValue() as? JSONArray ?: throw JSONException("Not a list"); all.addAll(a.all) }
    constructor(c: Collection<*>) : this() { c.forEach { put(it) } }
    fun put(v: Any?) = apply { all += kept(v) }; fun length() = all.size; fun opt(i: Int) = all.getOrNull(i); fun get(i: Int): Any = all.getOrNull(i) ?: throw JSONException("Nothing at $i"); fun isNull(i: Int) = all.getOrNull(i).let { it == null || it === JSONObject.NULL }
    fun optString(i: Int, or: String = ""): String = all.getOrNull(i)?.let { if (it is String) it else written(it) } ?: or
    fun optDouble(i: Int, or: Double = Double.NaN) = number(all.getOrNull(i)) ?: or; fun optInt(i: Int, or: Int = 0) = number(all.getOrNull(i))?.toInt() ?: or; fun getInt(i: Int) = number(get(i))!!.toInt(); fun getDouble(i: Int) = number(get(i))!!; fun getString(i: Int) = get(i).let { it as? String ?: written(it) }
    fun optBoolean(i: Int, or: Boolean = false) = whether(all.getOrNull(i)) ?: or; fun optJSONObject(i: Int) = all.getOrNull(i) as? JSONObject; fun optJSONArray(i: Int) = all.getOrNull(i) as? JSONArray
    fun getJSONObject(i: Int) = optJSONObject(i) ?: throw JSONException("No object at $i"); fun getJSONArray(i: Int) = optJSONArray(i) ?: throw JSONException("No list at $i")
    override fun toString() = all.joinToString(",", "[", "]") { written(it) }
}

class JSONTokener(private val s: String) {
    private var i = 0
    private fun bad(): Nothing = throw JSONException("Can't read this at $i")
    private fun skip(): Char { while (i < s.length && s[i].isWhitespace()) i++; return if (i < s.length) s[i] else bad() }
    fun nextValue(): Any? = when (skip()) {
        '{' -> { i++; val o = JSONObject(); if (skip() == '}') i++ else while (true) { if (skip() != '"') bad(); val k = text(); if (skip() != ':') bad(); i++; o.put(k, nextValue() ?: JSONObject.NULL); val c = skip(); i++; if (c == '}') break; if (c != ',') bad() }; o }
        '[' -> { i++; val a = JSONArray(); if (skip() == ']') i++ else while (true) { a.put(nextValue() ?: JSONObject.NULL); val c = skip(); i++; if (c == ']') break; if (c != ',') bad() }; a }
        '"' -> text()
        else -> { val from = i; while (i < s.length && s[i] !in ",]}: \n\r\t") i++; val w = s.substring(from, i); when (w) { "null" -> JSONObject.NULL; "true" -> true; "false" -> false; else -> w.toIntOrNull() ?: w.toLongOrNull() ?: w.toDoubleOrNull() ?: bad() } }
    }
    private fun text(): String = buildString { i++; while (true) { if (i >= s.length) bad(); val c = s[i++]; if (c == '"') break; if (c != '\\') append(c) else when (val e = s[i++]) { 'n' -> append('\n'); 't' -> append('\t'); 'r' -> append('\r'); 'b' -> append('\b'); 'f' -> append('\u000c'); 'u' -> { append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }; else -> append(e) } } }
}
