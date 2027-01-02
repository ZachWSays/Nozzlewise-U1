// What the phone app gets from Android, its build or the rest of its source.
package app.printdeck

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import java.text.DateFormat
import java.util.Date
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.get
import org.w3c.fetch.Response

object BuildConfig { const val U1 = true; const val VERSION_NAME = "demo"; const val TEST_SERVER = "" }

private val one by lazy { Repo(Context()) }
val Context.repo get() = one
private val store by lazy { PresetStore(Context()) }; private val bench by lazy { Slicer(Context()) }; private val list by lazy { Haul(java.io.File("files/haul")) }
val Context.presets get() = store; val Context.slicer get() = bench; val Context.haul get() = list

/** Fonts and drawings by the names the phone app uses. They are fetched before the first page is drawn. */
object R {
    object font { const val atkinson = 1; const val barlow_bold = 2; const val barlow_medium = 3; const val barlow_regular = 4; const val barlow_semibold = 5; const val bitter = 6; const val caprasimo = 7; const val cinzel = 8
        const val fredoka = 9; const val jersey = 10; const val jetbrains_mono = 11; const val nunito = 12; const val oxanium = 13; const val space_grotesk = 14 }
    object drawable { const val ic_mark = 50; const val ic_owl = 51; const val bean = 53 }
    val names = (listOf("", "atkinson", "barlow_bold", "barlow_medium", "barlow_regular", "barlow_semibold", "bitter", "caprasimo", "cinzel", "fredoka", "jersey", "jetbrains_mono", "nunito", "oxanium", "space_grotesk").mapIndexed { i, n -> i to "res/font/$n.ttf" }.drop(1)
        + listOf(50 to "res/drawable/ic_mark.xml", 51 to "res/drawable/ic_owl.xml")).toMap()
    private val got = HashMap<Int, ByteArray>()
    suspend fun fetch(ids: Collection<Int>) = ids.forEach { if (it !in got) got[it] = Web.bytes(names.getValue(it)) }
    fun has(id: Int) = id in got
    fun bytes(id: Int): ByteArray = got.getValue(id)
}

object Web {
    private val got = HashMap<String, ByteArray>()
    fun give(path: String, b: ByteArray) { got[path] = b }
    /** The same for a packed file, which isn't kept. */
    suspend fun unpacked(path: String): ByteArray { val a = Int8Array(unpack(path).await<ArrayBuffer>()); return ByteArray(a.length) { a[it] } }
    suspend fun bytes(path: String): ByteArray = got[path] ?: run {
        val r = window.fetch(path).await<Response>(); if (!r.ok) throw java.io.IOException("$path is missing")
        val a = Int8Array(r.arrayBuffer().await<ArrayBuffer>()); ByteArray(a.length) { a[it] }.also { got[path] = it }
    }
}

fun WebFont(id: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal, variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style)): Font =
    androidx.compose.ui.text.platform.Font("$id-${weight.weight}", R.bytes(id), weight, style, variationSettings)

object Notifier { fun finishTime(remaining: Double): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (remaining * 1000).toLong())) }
object Shared { const val AT = "at"; fun plain(o: org.json.JSONObject) = o.toString(); fun now(before: Long) = maxOf(System.currentTimeMillis(), before + 1); fun hash(s: String) = "${s.hashCode()}" }
object Backup { fun clean(o: org.json.JSONObject) = o }
class LruCache<K, V>(private val most: Int) { private val all = LinkedHashMap<K, V>(); operator fun get(k: K): V? = all.remove(k)?.also { all[k] = it }; fun put(k: K, v: V) { all.remove(k); all[k] = v; if (all.size > most) all.remove(all.keys.first()) } }

@JsFun("(p) => fetch(p).then(r => { if (!r.ok) throw new Error(p + ' is missing'); return new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).arrayBuffer(); })") private external fun unpack(p: String): kotlin.js.Promise<ArrayBuffer>

/** Gets a print for the 3D view, as the phone does from the printer. */
class LiveFiles {
    class Drawn(val key: String, val path: Toolpath, val shell: Toolpath)
    class Ask(val size: Long) : Exception()
    class Never(why: String) : Exception(why)
    suspend fun get(c: Moonraker, id: String, file: String, askFirst: Boolean, heard: (Float?) -> Unit): Drawn {
        last?.takeIf { it.key == "$id|$file" }?.let { return it }
        val s = c.at.find(file) ?: throw Never("That file isn't on the printer any more."); heard(0f); val made = c.at.ways[file]?.path?.takeIf { s.file.startsWith("made/") }
        if (made == null) { val all = try { Web.unpacked("${s.file}.bin") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { throw java.io.IOException("no file") }
        heard(null); kotlinx.coroutines.delay(60)
        c.at.ways[file] = Way(Toolpath.read(all) ?: throw Never("This file has no layers that can be drawn.")) }; val p = c.at.ways.getValue(file).path
        return Drawn("$id|$file", p, p.shell()).also { last = it }
    }
    private companion object { var last: Drawn? = null }
}

@JsFun("(m) => { globalThis.nzGl && (globalThis.nzGl.heap = m); }") private external fun heap(m: JsAny)
/** What draws the page, for its memory. */
object Skiko { suspend fun ready() { if (android.opengl.GLES30.there) heap(awaitSkiko.await<JsAny>()) } }

/** A page does one thing at a time, so these have nothing to do. */
@Target(AnnotationTarget.FUNCTION) annotation class Synchronized
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FIELD) annotation class Volatile
/** As in Java: where it is, or where it would go. */
fun IntArray.binarySearch(v: Int): Int { var a = 0; var b = size - 1; while (a <= b) { val m = (a + b) ushr 1; if (this[m] < v) a = m + 1 else if (this[m] > v) b = m - 1 else return m }; return -(a + 1) }
