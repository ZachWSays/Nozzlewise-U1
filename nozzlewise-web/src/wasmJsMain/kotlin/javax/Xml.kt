package javax.xml.parsers

import java.io.InputStream
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

class SAXParserFactory { var isNamespaceAware = false; var isValidating = false; fun setFeature(s: String, on: Boolean) {}; fun newSAXParser() = SAXParser(); companion object { fun newInstance() = SAXParserFactory() } }
class SAXParser {
    val xmlReader get() = this; var contentHandler: DefaultHandler? = null; var errorHandler: DefaultHandler? = null
    fun setEntityResolver(f: (String?, String?) -> InputSource?) {}
    fun parse(s: InputSource) = parse(s.from, contentHandler!!)
    fun parse(s: InputSource, h: DefaultHandler) = parse(s.from, h)
    /** One pass over the bytes, without making anything of what isn't asked for. */
    fun parse(from: InputStream, h: DefaultHandler) {
        val b = from.readBytes(); var i = 0; val n = b.size; val open = ArrayList<String>(); val known = HashMap<Int, String>(); fun bad(): Nothing = throw SAXException("Can't read this at $i")
        fun end(c: Char): Int { val v = c.code.toByte(); var j = i; while (j < n && b[j] != v) j++; if (j == n) bad(); return j }
        fun space() { while (i < n && b[i] in 0..32) i++ }
        fun name(): String { val a = i; var k = 7; while (i < n && b[i] > 32 && b[i] != EQ && b[i] != SL && b[i] != GT) { k = k * 31 + b[i]; i++ }; if (a == i) bad(); known[k]?.let { if (it.length == i - a) return it }; return b.decodeToString(a, i).also { known[k] = it } }
        fun plain(a: Int, z: Int): String { val s = b.decodeToString(a, z); return if ('&' !in s) s else s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace(Regex("&#(x?)([0-9a-fA-F]+);")) { m -> m.groupValues[2].toInt(if (m.groupValues[1].isEmpty()) 10 else 16).let { if (it < 65536) it.toChar().toString() else "?" } }.replace("&amp;", "&") }
        while (i < n) {
            if (b[i] != LT) { val a = i; while (i < n && b[i] != LT) i++; if (open.isNotEmpty() && (a until i).any { b[it] > 32 || b[it] < 0 }) plain(a, i).toCharArray().let { h.characters(it, 0, it.size) }; continue }
            i++; if (i >= n) bad()
            if (b[i] == '?'.code.toByte()) { i = end('>') + 1; continue }
            if (b[i] == '!'.code.toByte()) { if (i + 2 < n && b[i + 1] == '-'.code.toByte()) { while (i + 2 < n && !(b[i] == '-'.code.toByte() && b[i + 1] == '-'.code.toByte() && b[i + 2] == GT)) i++; i += 3 } else i = end('>') + 1; continue }
            if (b[i] == SL) { i++; val q = name(); space(); if (i >= n || b[i] != GT || open.removeLastOrNull() != q) bad(); i++; h.endElement("", q.substringAfter(':'), q); continue }
            val q = name(); val a = Attributes(); var closed = false
            while (true) { space(); if (i >= n) bad(); if (b[i] == GT) { i++; break }; if (b[i] == SL) { i++; closed = true; if (i >= n || b[i] != GT) bad(); i++; break }
                val k = name(); space(); if (i >= n || b[i] != EQ) bad(); i++; space(); val c = b[i].toInt().toChar(); if (c != '"' && c != '\'') bad(); i++; val z = end(c); a.names += k; a.values += plain(i, z); i = z + 1 }
            h.startElement("", q.substringAfter(':'), q, a); if (closed) h.endElement("", q.substringAfter(':'), q) else open += q
        }
        if (open.isNotEmpty()) bad()
    }
    private companion object { const val LT: Byte = 60; const val GT: Byte = 62; const val EQ: Byte = 61; const val SL: Byte = 47 }
}
