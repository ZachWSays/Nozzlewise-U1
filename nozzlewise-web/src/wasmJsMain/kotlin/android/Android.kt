package android.content

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** The app itself, for whatever asks for it. */
open class Context {
    val applicationContext get() = this; val filesDir = File("files").apply { mkdirs() }; val cacheDir = File("cache").apply { mkdirs() }; val assets = Assets; val contentResolver = Resolver
    fun getSharedPreferences(name: String, @Suppress("UNUSED_PARAMETER") mode: Int) = all.getOrPut(name) { SharedPreferences() }
    companion object { const val MODE_PRIVATE = 0; private val all = HashMap<String, SharedPreferences>() }
}
/** The app's own files. They are fetched before the first page is drawn. */
object Assets { val all = HashMap<String, ByteArray>(); fun open(name: String): InputStream = ByteArrayInputStream(all[name] ?: throw java.io.IOException("$name isn't here")) }
object Resolver { fun openInputStream(u: Uri): InputStream? = ByteArrayInputStream(u.bytes) }

/** Forgotten with the page. */
class SharedPreferences {
    val all = HashMap<String, Any?>()
    fun contains(k: String) = k in all; fun getString(k: String, or: String?): String? = all[k] as? String ?: or; fun getInt(k: String, or: Int) = all[k] as? Int ?: or; fun getLong(k: String, or: Long) = all[k] as? Long ?: or; fun getBoolean(k: String, or: Boolean) = all[k] as? Boolean ?: or
    fun edit() = Editor(this)
    class Editor(private val of: SharedPreferences) {
        private val todo = ArrayList<() -> Unit>()
        fun putString(k: String, v: String?) = apply { todo += { if (v == null) of.all.remove(k) else of.all[k] = v } }; fun putInt(k: String, v: Int) = apply { todo += { of.all[k] = v } }; fun putLong(k: String, v: Long) = apply { todo += { of.all[k] = v } }; fun putBoolean(k: String, v: Boolean) = apply { todo += { of.all[k] = v } }
        fun remove(k: String) = apply { todo += { of.all.remove(k) } }; fun clear() = apply { todo += { of.all.clear() } }; fun apply() { todo.forEach { it() }; todo.clear() }; fun commit(): Boolean { apply(); return true }
    }
}
