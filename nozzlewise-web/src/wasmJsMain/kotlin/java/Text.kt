package java.text

import java.util.Date

@JsFun("(at, day) => day ? new Date(at).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' }) : new Date(at).toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })")
private external fun said(at: Double, day: Boolean): String

class DateFormat private constructor(private val day: Boolean) {
    fun format(d: Date) = said(d.time.toDouble(), day)
    companion object { const val SHORT = 3; const val MEDIUM = 2; fun getDateInstance(style: Int) = DateFormat(true); fun getTimeInstance(style: Int) = DateFormat(false) }
}
