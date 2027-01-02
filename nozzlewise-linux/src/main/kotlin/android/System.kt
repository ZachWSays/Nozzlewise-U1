// The few parts of Android that the phone app's code leans on, done the Linux way.
@file:Suppress("unused", "UNUSED_PARAMETER")

package android

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/** Where the app keeps its things, readable by its owner only. */
object Folders {
    private fun of(name: String, otherwise: String) = File(System.getenv(name)?.takeIf { it.startsWith("/") } ?: (System.getProperty("user.home") + otherwise), app.printdeck.BuildConfig.APP).also(::own)
    val data by lazy { System.getProperty("nozzlewise.home")?.let { File(it, "data").also(::own) } ?: if (app.printdeck.WINDOWS) windows("data") else of("XDG_DATA_HOME", "/.local/share") }
    private fun windows(part: String) = File(System.getenv("LOCALAPPDATA") ?: (System.getProperty("user.home") + "\\AppData\\Local"), app.printdeck.BuildConfig.APP + "\\" + part).also(::own)
    val cache by lazy { System.getProperty("nozzlewise.home")?.let { File(it, "cache").also(::own) } ?: if (app.printdeck.WINDOWS) windows("cache") else of("XDG_CACHE_HOME", "/.cache") }
    fun own(f: File) { f.mkdirs(); runCatching { Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString("rwx------")) } }
    /** Writes a file whole or not at all. */
    fun write(to: File, text: String) {
        val part = Files.createTempFile(to.parentFile.toPath(), to.name, ".part") // only its owner can read it
        try { Files.writeString(part, text); Files.move(part, to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) } finally { Files.deleteIfExists(part) }
    }
}

/** Saved settings: one JSON file for each name. */
internal class FilePreferences(private val file: File) : android.content.SharedPreferences {
    private val now = HashMap<String, Any>()
    init {
        if (file.exists()) try { JSONObject(file.readText()).let { o -> o.keys().forEach { k -> now[k] = o.get(k).let { v -> if (v is JSONArray) v.map { it.toString() }.toSet() else v } } } }
        // Kept, not thrown away: a person may still get something out of it.
        catch (e: org.json.JSONException) { runCatching { Files.move(file.toPath(), File(file.path + ".damaged").toPath(), StandardCopyOption.REPLACE_EXISTING) } }
    }
    override val all: Map<String, *> get() = synchronized(now) { now.toMap() }
    private inline fun <reified T> get(k: String, d: T): T = synchronized(now) { now[k] as? T ?: d }
    override fun getString(k: String, d: String?) = get<String?>(k, d)
    override fun getBoolean(k: String, d: Boolean) = get(k, d)
    override fun getInt(k: String, d: Int) = get<Number>(k, d).toInt()
    override fun getLong(k: String, d: Long) = get<Number>(k, d).toLong()
    override fun getFloat(k: String, d: Float) = get<Number>(k, d).toFloat()
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: Set<String>?) = synchronized(now) { now[k] as? Set<String> ?: d }
    override fun contains(k: String) = synchronized(now) { k in now }
    override fun edit() = object : android.content.SharedPreferences.Editor {
        private val put = LinkedHashMap<String, Any?>(); private var clear = false
        private fun set(k: String, v: Any?) = apply { put[k] = v }
        override fun putString(k: String, v: String?) = set(k, v)
        override fun putBoolean(k: String, v: Boolean) = set(k, v)
        override fun putInt(k: String, v: Int) = set(k, v)
        override fun putLong(k: String, v: Long) = set(k, v)
        override fun putFloat(k: String, v: Float) = set(k, v)
        override fun putStringSet(k: String, v: Set<String>?) = set(k, v?.toSet())
        override fun remove(k: String) = set(k, null)
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { change(); return runCatching { save() }.isSuccess }
        override fun apply() { change(); writer.execute { runCatching { save() }.onFailure { android.util.Log.w("PrintDeck", "Couldn't save ${file.name}", it) } } }
        private fun change() = synchronized(now) { if (clear) now.clear(); put.forEach { (k, v) -> if (v == null) now.remove(k) else now[k] = v } }
    }
    private fun save() = synchronized(this) { Folders.write(file, synchronized(now) { JSONObject(now as Map<*, *>).toString() }) }
    companion object {
        private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "settings") }
        /** Before the app ends: everything that was still waiting to be written. */
        fun finish() { writer.shutdown(); writer.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS) }
    }
}
