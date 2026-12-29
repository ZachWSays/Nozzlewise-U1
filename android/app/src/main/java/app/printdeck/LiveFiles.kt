package app.printdeck

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.SoftReference

/** The file that a printer is printing, brought here to be drawn. */
class LiveFiles(private val dir: File) {
    class Drawn(val key: String, val path: Toolpath, val shell: Toolpath)
    /** It is this large, and the phone is on mobile data. */
    class Ask(val size: Long) : Exception()
    /** It can't be drawn, and trying again won't help. */
    class Never(why: String) : Exception(why)

    /** Gets [file]. [heard] is told how far the download is, from 0 to 1, and then nothing while the file is read. */
    suspend fun get(c: Moonraker, id: String, file: String, askFirst: Boolean, heard: (Float?) -> Unit): Drawn {
        val m = try { c.metadata(file) } catch (e: ApiError) { null }; val key = listOf(id, file, m?.modified, m?.size).joinToString("|")
        last?.get()?.takeIf { m != null && it.key == key }?.let { return it }
        val here = File(dir, "$id.gcode"); val note = File(dir, "$id.txt")
        withContext(Dispatchers.IO) { dir.mkdirs(); dir.listFiles().orEmpty().forEach { if (it.name.startsWith("part") && System.currentTimeMillis() - it.lastModified() > 3_600_000) it.delete() } } // what a stopped app left behind
        if (m == null || withContext(Dispatchers.IO) { !here.exists() || !note.exists() || note.readText() != key }) {
            if (askFirst && (m == null || m.size > SMALL)) throw Ask(m?.size ?: 0)
            val part = withContext(Dispatchers.IO) { File.createTempFile("part", null, dir) }
            try {
                heard(0f); c.fetch(file, part, heard)
                withContext(Dispatchers.IO) { note.delete(); here.delete(); if (!part.renameTo(here)) throw java.io.IOException("There's no room for the file"); note.writeText(key) }
            } finally { part.delete() }
        }
        heard(null)
        return withContext(Dispatchers.IO) {
            try { val p = Toolpath.read(here) ?: throw Never("This file has no layers that can be drawn."); Drawn(key, p, p.shell()).also { last = SoftReference(it) }
            } catch (e: Toolpath.TooDetailed) { throw Never("This print has too many lines to draw. The print itself is fine.")
            } catch (e: OutOfMemoryError) { throw Never("There isn't enough free memory to draw this print. The print itself is fine.") }
        }
    }

    companion object {
        const val SMALL = 10_000_000L
        /** Kept for coming back to it, as long as there is memory to spare. */
        private var last: SoftReference<Drawn>? = null
    }
}
