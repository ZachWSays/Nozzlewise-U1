import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.*

/**
 * Copies the phone app's source for the website's demo and makes the changes listed in changes.txt. Every change has to fit
 * exactly once, so when the phone app changes underneath one the build stops and names it, instead of quietly going wrong.
 *
 *     + File.kt                      take this file along, with its folder if it has one; the others stay out
 *     - line                         leave out this line wherever it stands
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
        val take = HashSet<String>(); val drop = HashSet<String>(); val edits = LinkedHashMap<String, MutableList<(String) -> String>>(); var at = ""
        val lines = changes.get().asFile.readLines(); var i = 0
        fun until(stop: String): String { val b = ArrayList<String>(); while (lines[i] != stop) { b += lines[i++]; if (i == lines.size) throw GradleException("changes.txt: no $stop") }; i++; return b.joinToString("\n") }
        fun once(name: String, s: String, what: String): Int { val n = s.indexOf(what); if (what.isEmpty() || n < 0 || s.indexOf(what, n + 1) >= 0) throw GradleException("changes.txt no longer fits $name: found ${if (n < 0) "nowhere" else "more than once"}:\n$what"); return n }
        while (i < lines.size) {
            val l = lines[i++]
            if (l.startsWith("+ ")) take += l.drop(2).trim().split(" ") else if (l.startsWith("- ")) drop += l.drop(2) else if (l.startsWith("@ ")) at = l.drop(2).trim()
            else if (l == "<<<") { val a = until("==="); val b = until(">>>"); val f = at; edits.getOrPut(f) { ArrayList() } += { s -> val n = once(f, s, a); s.substring(0, n) + b + s.substring(n + a.length) } }
            else if (l == "[[[") { val a = until("==="); val b = until("==="); val c = until("]]]"); val f = at
                edits.getOrPut(f) { ArrayList() } += { s -> val n = once(f, s, a); val e = if (b.isEmpty()) s.length else s.indexOf(b, n + a.length).also { if (it < 0) throw GradleException("changes.txt no longer fits $f: no end:\n$b") }; s.substring(0, n) + c + s.substring(e) } }
        }
        val seen = HashSet<String>()
        from.files.forEach { root -> root.walk().filter { it.extension == "kt" }.forEach { f ->
            val name = f.relativeTo(root).path.removePrefix("app/printdeck/"); if (name !in take) return@forEach; seen += name
            var s = f.readText().lines().filter { it !in drop }.joinToString("\n"); edits[f.name]?.forEach { s = it(s) }; if (edits.containsKey(f.name)) seen += f.name
            out.resolve(root.name + "-" + root.parentFile.parentFile.parentFile.name).resolve(f.relativeTo(root).path).apply { parentFile.mkdirs() }.writeText(s)
        } }
        (take + edits.keys - seen).let { if (it.isNotEmpty()) throw GradleException("changes.txt names files that aren't there: $it") }
    }
}
