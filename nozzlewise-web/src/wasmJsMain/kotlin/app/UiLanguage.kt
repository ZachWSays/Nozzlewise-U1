// The same names for the pages, which are a package of their own.
package app.printdeck.ui

import app.printdeck.format
import java.util.Locale

internal val Math = app.printdeck.Math
internal val System = app.printdeck.System
internal fun String.Companion.format(l: Locale, form: String, vararg v: Any?): String = form.format(l, *v)
internal fun String.format(vararg v: Any?): String = with(app.printdeck.Said) { said(this@format, v) }
internal val kotlinx.coroutines.Dispatchers.IO get() = Default
internal fun <T : Comparable<T>> Iterable<T>.toSortedSet(): Set<T> = toSet().sorted().toCollection(LinkedHashSet())
