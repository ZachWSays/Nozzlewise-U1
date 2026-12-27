package app.printdeck

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A model that was downloaded and isn't on a plate yet. [file] is what its file is kept as, [index] which of the [of] models in it this is. */
data class Found(val file: String, val index: Int, val of: Int, val fileName: String, val name: String, val about: String, val note: String?) {
    val id get() = "$file $index"
    fun toJson(): JSONObject = JSONObject().put("file", file).put("index", index).put("of", of).put("fileName", fileName).put("name", name).put("about", about).put("note", note)
    companion object { fun from(o: JSONObject) = Found(o.getString("file"), o.getInt("index"), o.optInt("of", 1), o.str("fileName"), o.str("name"), o.str("about"), o.str("note").ifEmpty { null }) }
}

/** The download list: what was fetched in the 3Drop tab, until the owner puts it on a plate. It outlives the app being closed. */
class Haul(private val dir: File, private val most: Int = 300, private val bytes: Long = 1_000_000_000) {
    private val list = File(dir, "list.json")
    init { dir.mkdirs(); dir.listFiles().orEmpty().forEach { if (it.isDirectory) it.deleteRecursively() } }
    val parts = MutableStateFlow(runCatching { JSONArray(list.readText()).objects().map(Found::from) }.getOrDefault(emptyList()).filter { File(dir, it.file).exists() })
    fun file(p: Found) = File(dir, p.file)

    /** Takes this file away from where it is. [only] says which of the models in it to list; null is all. Answers with what is new, and throws [NoModel] when there is nothing to print in it. */
    fun add(f: File, name: String, only: Set<Int>? = null): List<Found> {
        val room = File(dir, "room ${System.nanoTime()}"); room.mkdirs()
        val found = try { Arrivals.look(f, name, room).map { Triple(it.name, it.about, it.note) } } finally { room.deleteRecursively() }
        val sum = MessageDigest.getInstance("SHA-256"); f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; sum.update(b, 0, n) } }
        val id = sum.digest().take(12).joinToString("") { "%02x".format(it) }
        return synchronized(this) {
            val was = parts.value; val known = was.map { it.id }.toSet()
            val new = found.mapIndexed { i, (n, about, note) -> Found(id, i, found.size, name, n, about, note) }.filter { (only == null || it.index in only) && it.id !in known }
            val to = File(dir, id)
            if (was.size + new.size > most || !to.exists() && was.map { it.file }.distinct().sumOf { File(dir, it).length() } + f.length() > bytes) throw NoModel("Your download list is full. Put some of it on a plate, or remove some, and try again.")
            if (!to.exists() && !f.renameTo(to)) { val part = File(dir, "part"); f.copyTo(part, overwrite = true); if (!part.renameTo(to)) { part.delete(); throw IOException("the phone may be full") } }
            f.delete(); write(was + new); new
        }
    }
    @Synchronized fun remove(ids: Set<String>) = write(parts.value.filter { it.id !in ids })

    private fun write(l: List<Found>) {
        val part = File(dir, "list.new"); part.writeText(JSONArray(l.map { it.toJson() }).toString()); part.renameTo(list); parts.value = l
        val used = l.map { it.file }.toSet(); dir.listFiles().orEmpty().forEach { if (it.isFile && it.name !in used && it != list) it.delete() }
    }
}

/** Which of these go on a plate that already holds [before], going by what still fits. The rest wait for the next one. */
fun fitting(before: List<Item>, new: List<Item>, bed: Bed, apart: Apart? = null): List<Item> {
    val on = ArrayList(before); val taken = ArrayList<Item>()
    fun weight(x: Item) = x.model.mesh.triangles.toLong() * x.pose.copies
    var left = Mesh.MOST - before.sumOf(::weight)
    for (x in new) {
        if (on.size >= Plate.MOST || x.size[2] > bed.height || weight(x) > left || !Plate.fits(on + x, bed, apart)) continue
        on += x; taken += x; left -= weight(x)
    }
    return taken
}
