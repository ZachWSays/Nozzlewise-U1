package app.printdeck

import java.io.File

/** The same app runs on Linux and on Windows. What differs is asked here, or stands behind [WINDOWS] where it is used. */
val WINDOWS = System.getProperty("os.name").startsWith("Windows")
val SYSTEM = if (WINDOWS) "Windows" else "Linux"

object Win {
    /** A program that comes with the app. */
    fun beside(name: String): File? = System.getProperty("compose.application.resources.dir")?.let { File(it, if (WINDOWS) "$name.exe" else name) }
    /** Windows' own copy of a program, not one of the same name that something else put first in the path. */
    fun own(name: String) = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\$name").path

    /** Chromium's translator from OpenGL ES to Direct3D, which every Windows computer has. It has to be named before the first use. */
    fun angle() { if (!WINDOWS) return
        val d = System.getProperty("nozzlewise.angle")?.let(::File) ?: File(System.getProperty("compose.application.resources.dir") ?: return)
        org.lwjgl.system.Configuration.EGL_LIBRARY_NAME.set(File(d, "libEGL.dll").path); org.lwjgl.system.Configuration.OPENGLES_LIBRARY_NAME.set(File(d, "libGLESv2.dll").path) }

    /** Name and version as they stand in an .exe file's details, as "InternalName" and "ProductVersion". */
    fun details(f: File): Pair<String, String>? {
        val b = f.inputStream().use { it.readNBytes(4 shl 20) }; if (b.size < 2 || b[0] != 'M'.code.toByte() || b[1] != 'Z'.code.toByte()) return null
        val s = String(b, Charsets.ISO_8859_1)
        fun of(k: String): String? { val key = k.map { "$it\u0000" }.joinToString("") + "\u0000\u0000"; val at = s.indexOf(key).takeIf { it >= 0 } ?: return null
            var i = at + key.length; val out = StringBuilder(); while (i + 1 < s.length && s[i] == '\u0000' && s[i + 1] == '\u0000') i += 2 // filled up to a multiple of four
            while (i + 1 < s.length && out.length < 60 && !(s[i] == '\u0000' && s[i + 1] == '\u0000')) { out.append((s[i].code or (s[i + 1].code shl 8)).toChar()); i += 2 }; return out.toString().trim() }
        return (of("InternalName") ?: return null) to (of("ProductVersion") ?: return null)
    }

    /** The router behind each of this computer's addresses, from `route print -4 0.0.0.0`. Its words differ by language, its numbers don't. */
    fun routers(text: String): Map<String, String> = text.lines().map { it.trim().split(Regex("\\s+")) }.filter { it.size == 5 && it[0] == "0.0.0.0" && it[1] == "0.0.0.0" && it[2][0].isDigit() }
        .sortedBy { it[4].toIntOrNull() ?: Int.MAX_VALUE }.distinctBy { it[3] }.associate { it[3] to it[2] }
    fun routers(): Map<String, String> = runCatching { val p = started(own("route.exe"), "print", "-4", "0.0.0.0").redirectErrorStream(true).start(); p.outputStream.close(); routers(p.inputStream.bufferedReader().readText()) }.getOrDefault(emptyMap())
}

/** OrcaSlicer for Windows, as its makers put it on GitHub, in a folder of its own. One that is installed already is left alone. */
object OrcaKit {
    private const val VERSION = "2.5.5"; private const val SHA = "19c4abb7d29fc779bdd40c5cd3c2e2ec4b9f02dec4ca3f14325f6677e58a4a3e"
    private val from = System.getProperty("nozzlewise.orcakit") ?: "https://github.com/OrcaSlicer/OrcaSlicer/releases/download/v$VERSION/OrcaSlicer_Windows_V${VERSION}_x64_portable.zip"
    private val home get() = File(android.Folders.data, "orca"); private val folder get() = File(home, VERSION)
    private val program get() = File(folder, "orca-slicer.exe")
    fun version(): String? = VERSION.takeIf { File(folder, "ready").exists() && program.exists() }
    fun command(room: File) = listOf(program.path, "--datadir", File(room, "orca").path)

    fun fetch(going: () -> Boolean, tell: (Int) -> Unit): String? {
        val part = File(home, "part").apply { deleteRecursively(); mkdirs() }; val zip = File(part, "orca.zip")
        try {
            download(from, zip, SHA, going) { tell(it * 80 / 100) }?.let { return it.ifEmpty { null } }
            val out = File(part, "out").apply { mkdirs() }; val top = out.canonicalPath + File.separator
            java.util.zip.ZipFile(zip).use { z -> val all = z.size(); z.entries().asSequence().forEachIndexed { i, e -> if (!going()) return null
                val f = File(out, e.name); if (!f.canonicalPath.startsWith(top) && f.canonicalPath + File.separator != top) return "OrcaSlicer couldn't be unpacked."
                if (e.isDirectory) f.mkdirs() else { f.parentFile.mkdirs(); z.getInputStream(e).use { a -> f.outputStream().use { a.copyTo(it) } } }; tell(80 + i * 19 / all) } }
            val inner = out.walkTopDown().maxDepth(2).firstOrNull { it.name == "orca-slicer.exe" }?.parentFile ?: return "OrcaSlicer couldn't be unpacked."
            File(inner, "ready").writeText(VERSION); home.listFiles { f -> f.name != "part" }?.forEach { it.deleteRecursively() }
            return if (moved(inner, folder)) null else "OrcaSlicer couldn't be put in its place."
        } catch (e: java.io.IOException) { return "The download stopped: ${e.message ?: "the connection was lost"}. Try again." } finally { part.deleteRecursively() }
    }
}

/** A virus scanner can hold on to files that have just arrived, for some seconds. */
fun moved(a: File, b: File): Boolean { repeat(20) { if (a.renameTo(b)) return true; Thread.sleep(500) }; return false }

/** Answers what went wrong, nothing ("") when it was stopped, or null when the file is there and is the right one. */
fun download(url: String, to: File, sha: String, going: () -> Boolean, tell: (Int) -> Unit): String? {
    val sum = java.security.MessageDigest.getInstance("SHA-256")
    okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url(url).build()).execute().use { r ->
        if (!r.isSuccessful) return "The download site answered with error ${r.code}. Try again in a while."; val b = r.body!!; val size = b.contentLength(); var n = 0L
        b.byteStream().use { i -> to.outputStream().use { o -> val a = ByteArray(1 shl 16); while (true) { val c = i.read(a); if (c < 0) break; if (!going()) return ""; o.write(a, 0, c); sum.update(a, 0, c); n += c; if (size > 0) tell((n * 100 / size).toInt()) } } }
    }
    return if (sum.digest().joinToString("") { "%02x".format(it) } == sha) null else "What arrived isn't the file Nozzlewise expects, so it was thrown away. Try again."
}
