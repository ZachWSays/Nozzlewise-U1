// The reader of XML that the app uses for 3MF files.
package org.xml.sax

import java.io.InputStream

open class SAXException(s: String? = null, val exception: Exception? = null) : Exception(s, exception) { constructor(e: Exception) : this(e.message, e) }
class InputSource(val from: InputStream) { constructor(s: java.io.BufferedReader) : this(java.io.ByteArrayInputStream(s.readText().encodeToByteArray())) }
class Attributes { val names = ArrayList<String>(); val values = ArrayList<String>()
    val length get() = names.size; fun getValue(n: String): String? = names.indexOf(n).let { if (it < 0) null else values[it] }; fun getValue(i: Int): String = values[i]; fun getQName(i: Int): String = names[i]; fun getLocalName(i: Int): String = names[i].substringAfter(':'); fun getURI(i: Int): String = if (':' in names[i]) names[i].substringBefore(':') else ""; fun getValue(uri: String, n: String) = names.indexOfFirst { it.substringAfter(':') == n }.let { if (it < 0) null else values[it] } }
