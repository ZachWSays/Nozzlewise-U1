package android.util

object Log {
    private fun say(l: String, m: String, e: Throwable?): Int { System.err.println("${java.time.LocalTime.now().withNano(0)} $l $m" + (e?.let { ": $it" } ?: "")); return 0 }
    fun i(tag: String, m: String, e: Throwable? = null) = say("I", m, e)
    fun w(tag: String, m: String, e: Throwable? = null) = say("W", m, e)
    fun e(tag: String, m: String, e: Throwable? = null) = say("E", m, e)
}

class LruCache<K : Any, V : Any>(private val most: Int) {
    private val m = object : LinkedHashMap<K, V>(16, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<K, V>) = size > most }
    fun get(k: K): V? = synchronized(m) { m[k] }
    fun put(k: K, v: V): V? = synchronized(m) { m.put(k, v) }
}
