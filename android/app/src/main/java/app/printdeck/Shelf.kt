package app.printdeck

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** How a model was set up when it was last on the bench. Colors follow the spools, so of those only "all in one" is kept. [marks] is [Marks.kept], [CLEARED], or null for what the file itself says, and so is [dye] for its painted colors, with [inks] for those the file has none for. [mods] is what [Mod] writes, or null for the shapes that the file has. */
data class Setup(val pose: Pose = Pose(), val supports: Boolean? = null, val inside: Inside = Inside(), val one: Boolean = false, val base: Int? = null, val face: Int? = null, val tower: TowerWish = TowerWish(), val only: Boolean = false, val bore: String? = null, val marks: String? = null, val dye: String? = null, val inks: Map<Int, Int> = emptyMap(), val mods: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("turn", JSONArray(pose.turn.m.toList())).put("percent", pose.percent).put("copies", pose.copies).put("x", pose.x).put("y", pose.y).put("one", one).apply {
        supports?.let { put("supports", it) }; inside.walls?.let { put("walls", it) }; inside.infill?.let { put("infill", it) }; inside.pattern?.let { put("pattern", it) }
        inside.layer?.let { put("layer", it) }; inside.brim?.let { put("brim", it) }; inside.brimWidth?.let { put("brimWidth", it) }; inside.top?.let { put("top", it) }; inside.bottom?.let { put("bottom", it) }; inside.seam?.let { put("seam", it) }
        inside.more.let { m -> m.speed?.let { put("speed", it) }; if (m.nozzles.isNotEmpty()) put("hotter", JSONObject(m.nozzles.mapKeys { "${it.key}" })); m.bed?.let { put("warmer", it) }; m.iron?.let { put("iron", it) }; m.fuzzy?.let { put("fuzzy", it) }; if (m.vase) put("vase", true); m.holes?.let { put("holes", it) }; m.foot?.let { put("foot", it) } }
        base?.let { put("base", it) }; face?.let { put("face", it) }; if (!tower.on) put("noTower", true); tower.wall?.let { put("towerWall", it) }; if (tower.moved) put("towerX", tower.x).put("towerY", tower.y)
        pose.by?.let { l -> put("by", JSONArray(l.map { JSONArray(listOf(it.x, it.y)) })) }; if (only) put("onlyPainted", true); bore?.let { put("bore", it) }; marks?.let { put("marks", it) }; dye?.let { put("dye", it); put("inks", JSONObject(inks.mapKeys { (n, _) -> "$n" })) }; mods?.let { put("mods", JSONArray(it)) }
    }
    /** The colors that were painted on a model with this many triangles, or null when none were. */
    fun dyed(triangles: Int): Dye? = dye?.let { if (it == CLEARED) Marks.blank(triangles) else Marks.of(it, triangles, Dye.MOST) }?.let { Dye(it, inks) }
    val plain get() = pose.turn.none && pose.percent == 100.0 && pose.copies == 1 && pose.x == 0.0 && pose.y == 0.0 && pose.by == null && supports == null && inside == Inside() && !one && base == null && face == null && tower.copy(kind = null) == TowerWish() && !only && bore == null && marks == null && dye == null && mods == null

    companion object {
        /** For [marks] and [dye] when the owner took out all that the file came with. */
        const val CLEARED = "none"
        fun from(o: JSONObject): Setup? {
            val m = o.optJSONArray("turn").doubles(); val percent = o.optDouble("percent", 100.0)
            if (m.size != 9 || m.any { !it.isFinite() } || !(percent in 0.1..100_000.0)) return null
            fun num(k: String) = if (o.has(k)) o.optDouble(k).takeIf { it.isFinite() } else null
            return Setup(Pose(Turn(m.toDoubleArray()), percent, o.optInt("copies", 1).coerceIn(1, 99), num("x") ?: 0.0, num("y") ?: 0.0,
                o.optJSONArray("by")?.let { a -> List(a.length()) { i -> a.optJSONArray(i).doubles().takeIf { it.size == 2 && it.all { v -> v.isFinite() } }?.let { (x, y) -> Spot(x, y) } } }?.takeIf { it.isNotEmpty() && null !in it }?.filterNotNull()), if (o.has("supports")) o.optBoolean("supports") else null,
                Inside(num("walls")?.toInt(), num("infill")?.toInt(), o.optString("pattern").ifEmpty { null }, num("layer"), o.optString("brim").ifEmpty { null }, num("brimWidth"), num("top")?.toInt(), num("bottom")?.toInt(), o.optString("seam").ifEmpty { null }, Finer(num("speed")?.toInt()?.coerceIn(10, 300), o.optJSONObject("hotter")?.let { h -> h.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { it to h.optInt(k).coerceIn(-50, 50) } }.toMap() }.orEmpty(), num("warmer")?.toInt()?.coerceIn(-50, 50),
                    o.optString("iron").ifEmpty { null }, o.optString("fuzzy").ifEmpty { null }, o.optBoolean("vase"), num("holes")?.coerceIn(-1.0, 1.0), num("foot")?.coerceIn(0.0, 1.0))), o.optBoolean("one"),
                num("base")?.toInt()?.takeIf { it >= 0 }, num("face")?.toInt()?.takeIf { it >= 0 }, TowerWish(!o.optBoolean("noTower"), null, num("towerWall")?.toInt()?.takeIf { it >= 0 }, num("towerX"), num("towerY")).let { if (it.moved) it else it.copy(x = null, y = null) },
                o.optBoolean("onlyPainted"), o.optString("bore").ifEmpty { null }, o.optString("marks").ifEmpty { null }, o.optString("dye").ifEmpty { null },
                o.optJSONObject("inks")?.let { h -> h.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.takeIf { it in 1..Dye.MOST }?.let { it to (h.optInt(k) and 0xFFFFFF) } }.toMap() }.orEmpty(), o.optJSONArray("mods")?.toString())
        }
    }
}

/** A model that was opened before. [file] is what its file is kept as, [index] which of the models in it this is. */
data class Kept(val file: String, val index: Int, val fileName: String, val name: String, val at: Long, val setup: JSONObject?) {
    val id get() = "$file $index"
    fun toJson(): JSONObject = JSONObject().put("file", file).put("index", index).put("fileName", fileName).put("name", name).put("at", at).put("setup", setup)
    companion object { fun from(o: JSONObject) = Kept(o.getString("file"), o.getInt("index"), o.str("fileName"), o.str("name"), o.optLong("at"), o.optJSONObject("setup")) }
}

/** The last models that were opened, with their files and how they were set up. The oldest make room for new ones. */
class Shelf(private val dir: File, private val most: Int = 15, private val bytes: Long = 400_000_000) {
    private val list = File(dir, "list.json")

    @Synchronized fun all(): List<Kept> = runCatching { JSONArray(list.readText()).objects().map(Kept::from) }.getOrDefault(emptyList()).filter { File(dir, it.file).exists() }
    fun file(k: Kept) = File(dir, k.file)

    /** Puts model [index] of this file at the front. Answers with what is known of it, or null when the file is too big to keep. */
    fun keep(f: File, fileName: String, index: Int, name: String, now: Long): Kept? = keep(f, fileName, listOf(index to name), now)?.single()
    /** The same for several models of one file. */
    @Synchronized fun keep(f: File, fileName: String, models: List<Pair<Int, String>>, now: Long): List<Kept>? {
        if (f.length() > bytes / 2) return null
        dir.mkdirs(); val sum = MessageDigest.getInstance("SHA-256"); f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; sum.update(b, 0, n) } }
        val id = sum.digest().take(12).joinToString("") { "%02x".format(it) }; val to = File(dir, id)
        if (!to.exists() || to.length() != f.length()) { val part = File(dir, "part"); f.copyTo(part, overwrite = true); if (!part.renameTo(to)) { part.delete(); return null } }
        val was = all(); val ks = models.map { (index, name) -> Kept(id, index, fileName, name, now, was.find { it.file == id && it.index == index }?.setup) }; val ids = ks.map { it.id }.toSet()
        // A file with several models is only kept once, so it only counts once.
        val room = ArrayList<Kept>(); val files = HashMap<String, Long>()
        for (x in ks + was.filter { it.id !in ids }) { val size = if (x.file in files) 0 else file(x).length(); if (room.size < most && files.values.sum() + size <= bytes) { room += x; files[x.file] = file(x).length() } }
        write(room); return ks
    }
    @Synchronized fun set(id: String, setup: JSONObject?) { val l = all(); if (l.any { it.id == id && it.setup?.toString() != setup?.toString() }) write(l.map { if (it.id == id) it.copy(setup = setup) else it }) }
    @Synchronized fun remove(id: String) = write(all().filter { it.id != id })

    private fun write(l: List<Kept>) {
        dir.mkdirs(); val part = File(dir, "list.new"); part.writeText(JSONArray(l.map { it.toJson() }).toString()); part.renameTo(list)
        val used = l.map { it.file }.toSet(); dir.listFiles().orEmpty().forEach { if (it.name !in used && it != list) it.delete() }
    }
}
