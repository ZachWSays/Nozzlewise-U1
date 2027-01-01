// Files and streams as Java has them. The files only live in this page's memory and are gone with it.
package java.io

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class EOFException : IOException("The end came too soon")

abstract class InputStream : AutoCloseable {
    abstract fun read(b: ByteArray, at: Int, n: Int): Int
    fun read(b: ByteArray) = read(b, 0, b.size)
    fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 1) -1 else b[0].toInt() and 255 }
    open fun readBytes(): ByteArray { val o = ByteArrayOutputStream(); val b = ByteArray(1 shl 16); while (true) { val n = read(b); if (n <= 0) break; o.write(b, 0, n) }; return o.toByteArray() }
    fun copyTo(o: OutputStream, @Suppress("UNUSED_PARAMETER") size: Int = 0): Long { val b = readBytes(); o.write(b); return b.size.toLong() }
    fun buffered(@Suppress("UNUSED_PARAMETER") n: Int = 0) = this
    fun bufferedReader() = BufferedReader(readBytes().decodeToString())
    override fun close() {}
}
class ByteArrayInputStream(private val all: ByteArray) : InputStream() {
    private var i = 0
    override fun read(b: ByteArray, at: Int, n: Int): Int { if (i >= all.size) return if (n == 0) 0 else -1; val k = minOf(n, all.size - i); all.copyInto(b, at, i, i + k); i += k; return k }
    override fun readBytes(): ByteArray = (if (i == 0) all else all.copyOfRange(i, all.size)).also { i = all.size }
}
class DataInputStream(private val of: InputStream) : InputStream() {
    override fun read(b: ByteArray, at: Int, n: Int) = of.read(b, at, n)
    fun readUnsignedByte() = read().also { if (it < 0) throw EOFException() }
    fun readByte() = readUnsignedByte().toByte(); fun readBoolean() = readUnsignedByte() != 0
    fun readUnsignedShort() = (readUnsignedByte() shl 8) or readUnsignedByte(); fun readShort() = readUnsignedShort().toShort()
    fun readInt() = (readUnsignedShort() shl 16) or readUnsignedShort()
    fun readFully(b: ByteArray) { var i = 0; while (i < b.size) { val n = read(b, i, b.size - i); if (n < 1) throw EOFException(); i += n } }
}
abstract class OutputStream : AutoCloseable {
    abstract fun write(b: ByteArray, at: Int, n: Int)
    fun write(b: ByteArray) = write(b, 0, b.size); fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    fun buffered(@Suppress("UNUSED_PARAMETER") n: Int = 0) = this; open fun flush() {}; override fun close() {}
}
class BufferedOutputStream(private val to: OutputStream) : OutputStream() { override fun write(b: ByteArray, at: Int, n: Int) = to.write(b, at, n); override fun close() = to.close() }
open class ByteArrayOutputStream(n: Int = 64) : OutputStream() {
    private var all = ByteArray(maxOf(16, n)); private var n = 0
    override fun write(b: ByteArray, at: Int, n: Int) { if (this.n + n > all.size) all = all.copyOf(maxOf(all.size * 2, this.n + n)); b.copyInto(all, this.n, at, at + n); this.n += n }
    fun toByteArray() = all.copyOf(n); fun size() = n
}
class DataOutputStream(private val to: OutputStream) : OutputStream() {
    override fun write(b: ByteArray, at: Int, n: Int) = to.write(b, at, n)
    fun writeBytes(s: String) { for (c in s) write(c.code) }; fun writeByte(v: Int) = write(v); fun writeBoolean(v: Boolean) = write(if (v) 1 else 0); fun writeShort(v: Int) { write(v shr 8); write(v) }; fun writeInt(v: Int) { writeShort(v shr 16); writeShort(v) }
    override fun close() = to.close(); override fun flush() = to.flush()
}
class BufferedReader(@PublishedApi internal val all: String) : AutoCloseable { fun readText() = all; inline fun <T> useLines(f: (Sequence<String>) -> T): T = f(all.lineSequence()); override fun close() {} }
class BufferedWriter(private val done: (String) -> Unit) : AutoCloseable { private val b = StringBuilder(); fun write(s: String) { b.append(s) }; override fun close() = done("$b") }

class File(val path: String) {
    constructor(dir: File, name: String) : this(dir.path + "/" + name)
    val name get() = path.substringAfterLast('/')
    val isDirectory get() = path in folders; val isFile get() = path in all
    fun exists() = isFile || isDirectory; fun length() = all[path]?.size?.toLong() ?: 0L
    fun mkdirs(): Boolean { folders += path; return true }
    fun delete(): Boolean = all.remove(path) != null || folders.remove(path)
    fun deleteRecursively(): Boolean { all.keys.filter { it.startsWith("$path/") }.forEach { all.remove(it) }; folders.removeAll { it.startsWith("$path/") }; delete(); return true }
    fun listFiles(): Array<File>? = if (!isDirectory) null else (all.keys + folders).filter { it.substringBeforeLast('/') == path }.map(::File).toTypedArray()
    fun renameTo(to: File): Boolean { all[to.path] = all.remove(path) ?: return false; return true }
    fun copyTo(to: File, @Suppress("UNUSED_PARAMETER") overwrite: Boolean = false): File { all[to.path] = readBytes(); return to }
    fun readBytes() = all[path] ?: throw IOException("$name isn't there"); fun writeBytes(b: ByteArray) { all[path] = b }
    fun readText() = readBytes().decodeToString(); fun writeText(s: String) = writeBytes(s.encodeToByteArray())
    fun inputStream(): InputStream = ByteArrayInputStream(readBytes()); fun bufferedReader() = BufferedReader(readText()); fun bufferedWriter() = BufferedWriter(::writeText)
    fun outputStream(): OutputStream = object : ByteArrayOutputStream() { override fun close() = writeBytes(toByteArray()) }
    override fun equals(other: Any?) = other is File && other.path == path; override fun hashCode() = path.hashCode(); override fun toString() = path
    private companion object { val all = LinkedHashMap<String, ByteArray>(); val folders = LinkedHashSet<String>() }
}
