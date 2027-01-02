package app.printdeck

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Where OrcaSlicer is on this computer. It does the slicing, without its window, from Flathub: the same for every Linux, and kept apart from the rest. */
object Orca {
    const val ID = "com.orcaslicer.OrcaSlicer"
    /** For tests: a command that runs the slicer. */
    private val own = System.getProperty("nozzlewise.orca")
    private fun ask(vararg c: String): Pair<Int, String> = try {
        val p = started(*c).redirectErrorStream(true).start().also { it.outputStream.close() }; val s = p.inputStream.bufferedReader().readText(); p.waitFor() to s
    } catch (e: java.io.IOException) { -1 to "" }
    val flatpak by lazy { ask("flatpak", "--version").first == 0 }
    /** Whether it can be used, as its version, or null. */
    fun version(): String? = if (own != null) "test" else if (WINDOWS) OrcaKit.version() else if (!flatpak) null else ask("flatpak", "info", ID).takeIf { it.first == 0 }?.second?.lines()?.firstNotNullOfOrNull { l -> l.substringAfter("Version:", "").trim().ifEmpty { null } } ?: null
    /** [room] is a folder it may read and write. It gets no network and no window. */
    fun command(room: File): List<String> = own?.split(' ') ?: if (WINDOWS) OrcaKit.command(room) else listOf("flatpak", "run", "--unshare=network", "--nosocket=x11", "--nosocket=wayland", "--nosocket=fallback-x11", "--filesystem=${room.path}", "--command=orca-slicer", ID)

    /** Gets it from Flathub, for this person only. [tell] hears how far it is, from 0 to 100. Answers what went wrong, or null. */
    fun fetch(keep: (Process) -> Unit, tell: (Int) -> Unit): String? {
        if (!flatpak) return "This computer has no Flatpak, which OrcaSlicer comes with. Install the flatpak package from your software manager first."
        val far = ask("flatpak", "remote-add", "--user", "--if-not-exists", "flathub", "https://dl.flathub.org/repo/flathub.flatpakrepo"); if (far.first != 0) return "Couldn't reach Flathub. Check your internet connection and try again."
        val p = started("flatpak", "install", "--user", "--noninteractive", "-y", "flathub", ID).redirectErrorStream(true).start().also { it.outputStream.close() }; keep(p)
        val last = ArrayDeque<String>(); var parts = 0
        p.inputStream.bufferedReader().forEachLine { l -> if (l.isNotBlank()) { last.addLast(l.trim()); if (last.size > 3) last.removeFirst() }; if (l.startsWith("Installing")) tell((++parts * 14).coerceAtMost(95)) }
        return if (p.waitFor() == 0 && version() != null) null else last.lastOrNull { it.startsWith("error", true) }?.let { "Flatpak said: ${it.substringAfter(':').trim()}" } ?: "The download stopped. Try again."
    }
}

/** Runs one slice, in OrcaSlicer's own process, and checks what came out before anyone may print it. */
class SliceService(private val dir: File) {
    @Volatile private var process: Process? = null; @Volatile private var stopped = false
    fun stop() { stopped = true; process?.let { p -> p.descendants().forEach { it.destroy() }; p.destroy(); if (!p.waitFor(300, TimeUnit.MILLISECONDS)) { p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() } } }

    sealed interface Said { class At(val percent: Int, val stage: String) : Said; class Done(val seconds: Double, val grams: Double, val metres: Double, val layers: Int, val took: Double, val tools: Set<Int>, val each: List<Double>, val block: Double) : Said; class Failed(val why: String) : Said }

    fun run(tell: (Said) -> Unit) {
        fun fail(why: String) { if (!stopped) tell(Said.Failed(why)) }
        try {
            val began = System.nanoTime(); val p = SliceProfile(File(dir, "profile.json").readText()); p.trouble?.let { return fail(it) }
            val place = JSONObject(File(dir, "place.json").readText()); val tools = place.getJSONArray("nozzles").doubles().map { it.toInt() }.toSet()
            val pipe = File(dir, "progress"); val piped = !WINDOWS && runCatching { started("mkfifo", pipe.path).start().waitFor() == 0 }.getOrDefault(false)
            val c = Orca.command(dir) + listOf("--slice", "1", "--arrange", "0", "--orient", "0", "--allow-newer-file", "--debug", "1", "--outputdir", dir.path) + (if (piped) listOf("--pipe", pipe.path) else emptyList()) + File(dir, "model.3mf").path
            val b = started(c).directory(dir).redirectErrorStream(true).redirectOutput(File(dir, "log.txt")).redirectInput(File(if (WINDOWS) "NUL" else "/dev/null")); b.environment().keys.removeAll(setOf("DISPLAY", "WAYLAND_DISPLAY"))
            if (stopped) return
            val run = try { b.start() } catch (e: java.io.IOException) { return fail("OrcaSlicer isn't on this computer. Get it on the Slice page.") }
            process = run; if (stopped) return stop()
            if (!piped) tell(Said.At(10, "Slicing")) // on Windows it doesn't say how far it is
            // Opened for both ways, so that neither end waits for the other for ever.
            if (piped) Thread({ runCatching { java.io.RandomAccessFile(pipe, "rw").use { f ->
                val from = java.io.FileInputStream(f.fd).bufferedReader()
                while (run.isAlive) { if (!from.ready()) { Thread.sleep(80); continue }; val o = runCatching { JSONObject(from.readLine()) }.getOrNull() ?: continue; if (run.isAlive && !stopped) tell(Said.At(o.optInt("total_percent").coerceIn(0, 99), o.optString("message"))) }
            } } }, "slice progress").apply { isDaemon = true; start() }
            val code = run.waitFor(); if (stopped) return
            val made = File(dir, "plate_1.gcode"); val said = runCatching { JSONObject(File(dir, "result.json").readText()) }.getOrNull()
            if (code != 0 || !made.exists()) {
                val log = File(dir, "log.txt").takeIf { it.exists() }?.readText().orEmpty(); Log.w("PrintDeck", "OrcaSlicer ended with $code: ${log.takeLast(2000)}")
                return fail(words(said?.optString("error_string").orEmpty() + "\n" + log, code))
            }
            var seconds = 0.0; var metres = 0.0; var grams = 0.0; var layers = 0; var towers = 0
            made.bufferedReader().useLines { all -> for (l in all) if (l == ";TYPE:Prime tower") towers++ else if (l.startsWith("; ")) when {
                l.startsWith("; estimated printing time (normal mode) =") -> seconds = time(l.substringAfter('='))
                l.startsWith("; total estimated time:") || "total estimated time:" in l && seconds == 0.0 -> seconds = time(l.substringAfter("total estimated time:"))
                l.startsWith("; filament used [mm] =") -> metres = l.substringAfter('=').split(',').sumOf { it.trim().toDoubleOrNull() ?: 0.0 } / 1000
                l.startsWith("; filament used [g] =") -> grams = l.substringAfter('=').split(',').sumOf { it.trim().toDoubleOrNull() ?: 0.0 }
                l.startsWith("; total layer number:") || l.startsWith("; total layers count =") -> layers = l.substringAfterLast(if ('=' in l) '=' else ':').trim().toIntOrNull() ?: layers
            } }
            val finished = File(dir, FINISHED); val copies = place.getJSONArray("copies").objects().map(Copy::from)
            val sweep = place.optJSONArray("apart")?.doubles()?.let { (r, rod) -> Sweep(copies, r, rod) }
            p.colours = place.optJSONArray("colours").strings().map { Tint.parse(it).takeIf { _ -> it.isNotEmpty() } }
            val inside = p.putBack(made, finished, if (p.labelled) copies else emptyList(), File(dir, PICTURE).takeIf { it.exists() }?.readText(), place.optJSONArray("tower")?.doubles()?.toDoubleArray(), sweep); made.delete()
            fun no(why: String) { finished.delete(); fail(why) }
            if (!inside) return no(OVER)
            // Another nozzle would be hot for another filament, so this is never taken on trust.
            if (p.nozzleCount > 1 && (p.tools.isEmpty() || !tools.containsAll(p.tools))) return no("OrcaSlicer made a file for nozzle ${p.tools.sorted().joinToString { "${it + 1}" }.ifEmpty { "?" }} instead of nozzle ${tools.sorted().joinToString { "${it + 1}" }}, so it was thrown away.")
            // Without its tower, a nozzle that waited would start on the model itself. When supports of their own turn out not to be needed, there is only one and no tower.
            if (place.has("tower") && towers == 0 && p.tools.size > 1) return no("OrcaSlicer left out the tower that gets each nozzle flowing, so the file was thrown away.")
            if (p.clash) return no(if (sweep != null) CLOSE else Tower.TOUCH)
            val (longer, more) = p.more; if (metres > 0) grams *= 1 + more / metres; seconds += longer; metres += more
            if (!stopped) tell(Said.Done(seconds, grams, metres, layers, (System.nanoTime() - began) / 1e9, if (p.nozzleCount > 1) p.tools else tools, p.grams.take(p.nozzleCount), p.block))
        } catch (e: Exception) { Log.w("PrintDeck", "Slicing", e); fail("The slicer stopped: ${e.message ?: e.javaClass.simpleName}") }
    }

    /** What OrcaSlicer said, for people. */
    private fun words(s: String, code: Int) = when {
        "over the boundary" in s || "outside" in s && "volume" in s || "fully inside the print volume" in s -> OVER
        "ollision" in s || "Object conflicts" in s || "too close" in s -> CLOSE
        "empty initial layer" in s || "first layer" in s && "empty" in s -> FLOATS
        code == 137 || "Out of memory" in s || "bad_alloc" in s -> "The computer ran out of memory for this model. Close other programs and try again, or use a simpler model."
        "not installed" in s -> "OrcaSlicer isn't on this computer. Get it on the Slice page."
        else -> s.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it != "Success." }.firstOrNull()?.take(300)?.let { "OrcaSlicer said: $it" } ?: "OrcaSlicer stopped without a reason (code $code). Print watching isn't affected."
    }

    companion object {
        private const val FLOATS = "Almost nothing of this model touches the bed, so the first layer would be empty. Lay it on a flat face, turn it, or turn supports on."
        private const val CLOSE = "The print head would come too close to a model that is already finished. Print these layer by layer, or take one off."
        private const val OVER = "Something would be printed over the edge of the bed, probably the brim, skirt or supports around the model. Move the model further in, or make it smaller."
        const val PICTURE = "picture.txt"; const val FINISHED = "finished.gcode"
        fun time(s: String) = Regex("(\\d+)\\s*([dhms])").findAll(s.substringBefore(';')).sumOf { it.groupValues[1].toDouble() * mapOf("d" to 86400, "h" to 3600, "m" to 60, "s" to 1).getValue(it.groupValues[2]) }

        /** The settings that belong to a filament, besides those that start with "filament_". From Preset.cpp of OrcaSlicer 2.5.5. */
        private val OF_FILAMENT by lazy { SliceService::class.java.getResource("/assets/slicing/filament.txt")!!.readText().lines().filter { it.isNotEmpty() }.toSet() }

        /** The profile the way OrcaSlicer keeps it in a project. [mixes] become filaments after the real ones, each with the settings of its first nozzle. */
        fun project(profile: JSONObject, f: SliceProfile, mixes: List<Mix> = emptyList()): String {
            val o = JSONObject(SliceProfile(profile.toString()).forEngine()) /* read again, as the tower was put in since */; val n = f.nozzleCount; fun all(v: Any) = JSONArray(List(n) { v })
            // Whose built-in presets these were made from. Orca may only fill in what the profile doesn't mention.
            o.put("name", "project_settings").put("from", "project").put("version", "2.5.5.0").put("exclude_object", "0").put("post_process", JSONArray())
            for ((k, v) in listOf("filament_settings_id" to "Nozzlewise", "filament_ids" to "", "filament_colour" to "#F2C14E")) if (o.optJSONArray(k)?.length() != n) o.put(k, all(v))
            o.put("filament_map", JSONArray(List(n) { "${it + 1}" })); o.remove("mixed_filament_definitions") // that is for the phone's engine
            if (mixes.isNotEmpty()) {
                for (k in o.keys().asSequence().toList()) o.optJSONArray(k)?.takeIf { it.length() == n && (k.startsWith("filament_") || k in OF_FILAMENT) }?.let { a -> val now = List(n) { a.get(it) }; o.put(k, JSONArray(now + mixes.map { now[it.parts[0].first] })) }
                val none = List(n) { "" }; val many = n + mixes.size
                o.put("filament_is_mixed", JSONArray(List(n) { "0" } + mixes.map { "1" })).put("filament_mixed_components", JSONArray(none + mixes.map { m -> m.parts.joinToString(",") { "${it.first + 1}" } }))
                    .put("filament_mixed_sublayer_ratios", JSONArray(none + mixes.map { m -> val sum = m.parts.sumOf { it.second }; m.parts.joinToString(",") { "%.4f".format(java.util.Locale.ROOT, it.second.toDouble() / sum) } })).put("enable_mixed_color_sublayer", "0")
                // It wants to know what washing one color out for another takes, for every pair. Nozzles of their own need no washing, so any number does.
                o.put("flush_volumes_matrix", JSONArray(List(many * many) { if (it % (many + 1) == 0) "0" else "140" })).put("flush_volumes_vector", JSONArray(List(many * 2) { "140" }))
            }
            return o.toString()
        }
    }
}
