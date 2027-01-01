package java.nio

/** Only what the 3D view asks for. Numbers lie in it with the low byte first, as graphics chips want them. */
abstract class Buffer { internal abstract val raw: ByteArray; var at = 0; fun rewind() { at = 0 } }
enum class ByteOrder { LITTLE_ENDIAN; companion object { fun nativeOrder() = LITTLE_ENDIAN } }

class ByteBuffer private constructor(override val raw: ByteArray) : Buffer() {
    fun hasRemaining() = at < raw.size; fun position() = at; fun array() = raw; fun clear() = apply { at = 0 }; fun putInt(v: Int): ByteBuffer { for (k in 0..3) raw[at++] = (v shr 8 * k).toByte(); return this }
    fun order(@Suppress("UNUSED_PARAMETER") o: ByteOrder) = this
    fun capacity() = raw.size
    fun duplicate() = ByteBuffer(raw).also { it.at = at }
    fun position(i: Int): ByteBuffer { at = i; return this }
    fun get(i: Int) = raw[i]
    fun get(into: ByteArray): ByteBuffer { raw.copyInto(into, 0, at, at + into.size); at += into.size; return this }
    fun put(i: Int, b: Byte): ByteBuffer { raw[i] = b; return this }
    fun put(b: Byte): ByteBuffer { raw[at++] = b; return this }
    fun put(b: ByteArray): ByteBuffer { b.copyInto(raw, at); at += b.size; return this }
    private fun int(i: Int) = (raw[i].toInt() and 255) or (raw[i + 1].toInt() and 255 shl 8) or (raw[i + 2].toInt() and 255 shl 16) or (raw[i + 3].toInt() shl 24)
    fun getFloat(i: Int) = Float.fromBits(int(i))
    fun getShort(i: Int) = ((raw[i].toInt() and 255) or (raw[i + 1].toInt() shl 8)).toShort()
    fun putFloat(i: Int, v: Float): ByteBuffer { val b = v.toRawBits(); for (k in 0..3) raw[i + k] = (b shr 8 * k).toByte(); return this }
    fun putFloat(v: Float): ByteBuffer { putFloat(at, v); at += 4; return this }
    fun putShort(v: Short): ByteBuffer { raw[at++] = v.toByte(); raw[at++] = (v.toInt() shr 8).toByte(); return this }
    fun asFloatBuffer() = FloatBuffer(this)
    companion object { fun allocateDirect(n: Int) = ByteBuffer(ByteArray(n)); fun allocate(n: Int) = allocateDirect(n); fun of(b: ByteArray) = ByteBuffer(b) }
}
class FloatBuffer(private val of: ByteBuffer) : Buffer() {
    override val raw get() = of.raw
    fun capacity() = raw.size / 4
    fun position() = at; fun position(i: Int): FloatBuffer { at = i; return this }; fun hasRemaining() = at < capacity()
    fun get(i: Int) = of.getFloat(4 * i)
    fun put(v: Float): FloatBuffer { of.putFloat(4 * at, v); at++; return this }
    fun put(i: Int, v: Float): FloatBuffer { of.putFloat(4 * i, v); return this }
    fun put(a: FloatArray, from: Int, n: Int): FloatBuffer { for (i in from until from + n) put(a[i]); return this }
    fun put(a: FloatArray): FloatBuffer { for (v in a) { of.putFloat(4 * at, v); at++ }; return this }
}
