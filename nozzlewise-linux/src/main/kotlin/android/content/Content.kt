package android.content

import android.FilePreferences
import android.Folders
import android.net.ConnectivityManager
import android.net.Uri
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

interface SharedPreferences {
    val all: Map<String, *>
    fun getString(k: String, d: String?): String?
    fun getBoolean(k: String, d: Boolean): Boolean
    fun getInt(k: String, d: Int): Int
    fun getLong(k: String, d: Long): Long
    fun getFloat(k: String, d: Float): Float
    fun getStringSet(k: String, d: Set<String>?): Set<String>?
    fun contains(k: String): Boolean
    fun edit(): Editor
    interface Editor {
        fun putString(k: String, v: String?): Editor
        fun putBoolean(k: String, v: Boolean): Editor
        fun putInt(k: String, v: Int): Editor
        fun putLong(k: String, v: Long): Editor
        fun putFloat(k: String, v: Float): Editor
        fun putStringSet(k: String, v: Set<String>?): Editor
        fun remove(k: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
}

/** Files that come with the app. */
class Assets { fun open(name: String): InputStream = Assets::class.java.getResourceAsStream("/assets/$name") ?: throw FileNotFoundException(name) }

class ContentResolver {
    fun openInputStream(u: Uri): InputStream? = u.file.inputStream()
    fun openOutputStream(u: Uri, mode: String = "w"): OutputStream? = u.file.outputStream()
}

open class Context {
    open val applicationContext: Context get() = this
    val filesDir: File get() = Folders.data
    val cacheDir: File get() = Folders.cache
    val assets = Assets(); val contentResolver = ContentResolver()
    private val kept = HashMap<String, SharedPreferences>()
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = synchronized(kept) { kept.getOrPut(name) { FilePreferences(File(filesDir, "$name.json")) } }
    @Suppress("UNCHECKED_CAST") fun <T> getSystemService(c: Class<T>): T = if (c == ConnectivityManager::class.java) ConnectivityManager.one as T else error("Linux has no ${c.simpleName}")
    companion object { const val MODE_PRIVATE = 0 }
}
