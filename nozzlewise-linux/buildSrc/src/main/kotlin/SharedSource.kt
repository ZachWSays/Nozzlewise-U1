import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.*

/**
 * Copies the phone app's source for the Linux build and makes the changes listed in changes.txt. Every change has to fit
 * exactly once, so when the phone app changes underneath one the build stops and names it, instead of quietly going wrong.
 *
 *     - File.kt                      leave this file out; with its folder if there are two of that name
 *     @ File.kt                      what follows is about this file
 *     <<< text === text >>>          replace the first text, which has to be there once, with the second
 *     [[[ start === end === text ]]] replace everything from start up to end, or to the end of the file if that is empty
 */
abstract class SharedSource : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val from: ConfigurableFileCollection
    @get:InputFile abstract val changes: RegularFileProperty
    @get:OutputDirectory abstract val into: DirectoryProperty

    @TaskAction fun run() {
        val out = into.get().asFile; out.deleteRecursively(); out.mkdirs()
        val left = HashSet<String>(); val edits = LinkedHashMap<String, MutableList<(String) -> String>>(); var at = ""
        val lines = changes.get().asFile.readLines(); var i = 0
        fun until(stop: String): String { val b = ArrayList<String>(); while (lines[i] != stop) { b += lines[i++]; if (i == lines.size) throw GradleException("changes.txt: no $stop") }; i++; return b.joinToString("\n") }
        fun once(name: String, s: String, what: String): Int { val n = s.indexOf(what); if (what.isEmpty() || n < 0 || s.indexOf(what, n + 1) >= 0) throw GradleException("changes.txt no longer fits $name: found ${if (n < 0) "nowhere" else "more than once"}:\n$what"); return n }
        while (i < lines.size) {
            val l = lines[i++]
            if (l.startsWith("- ")) left += l.drop(2).trim() else if (l.startsWith("@ ")) at = l.drop(2).trim()
            else if (l == "<<<") { val a = until("==="); val b = until(">>>"); val f = at; edits.getOrPut(f) { ArrayList() } += { s -> val n = once(f, s, a); s.substring(0, n) + b + s.substring(n + a.length) } }
            else if (l == "[[[") { val a = until("==="); val b = until("==="); val c = until("]]]"); val f = at
                edits.getOrPut(f) { ArrayList() } += { s -> val n = once(f, s, a); val e = if (b.isEmpty()) s.length else s.indexOf(b, n + a.length).also { if (it < 0) throw GradleException("changes.txt no longer fits $f: no end:\n$b") }; s.substring(0, n) + c + s.substring(e) } }
        }
        val seen = HashSet<String>()
        from.files.forEach { root -> root.walk().filter { it.extension == "kt" }.forEach { f ->
            (left.find { it == f.name || it == f.relativeTo(root).path })?.let { seen += it; return@forEach }
            var s = f.readText(); edits[f.name]?.forEach { s = it(s) }; if (edits.containsKey(f.name)) seen += f.name
            out.resolve(root.name + "-" + root.parentFile.parentFile.parentFile.name).resolve(f.relativeTo(root).path).apply { parentFile.mkdirs() }.writeText(words(s))
        } }
        (left + edits.keys - seen).let { if (it.isNotEmpty()) throw GradleException("changes.txt names files that aren't there: $it") }
    }

    /** A computer isn't tapped and isn't a phone. Only in what people read. */
    private fun words(s: String) = s.lines().joinToString("\n") { l -> if (l.trimStart().startsWith("*") || l.trimStart().startsWith("//") || '"' !in l) l else l
        .replace(Regex("\\b([Tt]his|[Tt]he|[Yy]our|[Aa]|other) phone\\b"), "$1 computer").replace("another phone or a new one", "your phone or another computer")
        .replace(Regex("\\bTap(?= [a-zA-Z])"), "Click").replace(Regex("(?<=[ ,.])tap(?= [a-z])"), "click").replace("Wi-Fi or mobile data", "the internet")
        // Nor is it always on Wi-Fi.
        .replace(Regex("\\b(same|home|printer's|its) Wi-Fi"), "$1 network").replace("Same Wi-Fi", "Same network").replace("isn't on Wi-Fi", "isn't on a network").replace("Other phones", "Your other devices") }
}
