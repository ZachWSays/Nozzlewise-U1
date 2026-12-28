package app.printdeck

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** When a pop-up has had its time, also without anyone tapping it away. */
enum class Until {
    /** Only a tap. */
    Tap,
    /** The next print starts. */
    NewPrint,
    /** The print is no longer paused. */
    Resumed,
    /** The print is over. */
    Over,
    /** The printer answers again. */
    Answer,
    /** The printer no longer lists the faults it is about. */
    Fixed,
    /** The filament has been taken out of the feeder. */
    Pulled,
    /** The feeder is at work again. */
    Retry,
    /** The macro has closed its question. */
    Prompt,
}

/** A button of a macro's question, and what it sends to the printer. */
data class Choice(val label: String, val gcode: String)

/** Something that needs a person. It stands in the middle of the screen until it is tapped away or taken care of. [what] says which faults or which toolhead it is about. */
data class Alert(val printer: String, val title: String, val text: String, val until: Until = Until.Tap, val what: String = "", val camera: Boolean = false, val offerPause: Boolean = false, val choices: List<Choice> = emptyList()) {
    /** The same thing said again takes the place of the first. */
    val key get() = listOf(printer, until, if (until == Until.Pulled || until == Until.Retry || until == Until.Prompt) what else title).joinToString("/")

    /** Whether [s] shows that it has been taken care of. */
    fun over(s: Snapshot): Boolean = when (until) {
        Until.Tap, Until.Prompt -> false
        Until.NewPrint -> s.phase == Phase.Printing
        Until.Resumed -> s.phase != Phase.Paused
        Until.Over -> !s.busy
        Until.Answer -> true
        Until.Fixed -> s.phase != Phase.Down && s.phase != Phase.Starting && s.faults.none { it.key in what.split('|') }
        Until.Pulled -> feeder(s)?.let { it.doing == null && it.state != Feeder.UNLOADED } == true
        Until.Retry -> feeder(s)?.doing != null
    }
    private fun feeder(s: Snapshot) = what.toIntOrNull()?.let(s.feeders::get)

    fun toJson(): JSONObject = JSONObject().put("printer", printer).put("title", title).put("text", text).put("until", until.name).put("what", what).put("camera", camera).put("pause", offerPause)
        .put("choices", JSONArray(choices.map { JSONObject().put("label", it.label).put("gcode", it.gcode) }))

    companion object {
        fun from(o: JSONObject) = Alert(o.str("printer"), o.str("title"), o.str("text"), Until.entries.find { it.name == o.str("until") } ?: Until.Tap, o.str("what"), o.optBoolean("camera"), o.optBoolean("pause"), o.optJSONArray("choices").objects().map { Choice(it.str("label"), it.str("gcode")) })
        /** What of [e] belongs in the middle of the screen: whatever needs a person, and not the everyday news. */
        fun of(id: String, e: Event): Alert? = if (e.kind == Kind.Problem || e.kind == Kind.Paused || e.kind == Kind.Hands) Alert(id, e.title, e.text, e.until, e.what, e.fromCamera, e.offerPause) else null
    }
}

/** The pop-ups that still wait for someone, newest first. [save] keeps them for when Android ends the app in between. */
class Alerts(saved: String?, private val save: (String) -> Unit) {
    val open = MutableStateFlow(runCatching { JSONArray(saved ?: "[]").objects().map(Alert::from) }.getOrDefault(emptyList()))
    /** Every one raised since the app started, by number, so that someone can wait for the next. */
    private val raised = MutableStateFlow<List<Alert>>(emptyList())
    val count get() = raised.value.size

    fun raise(a: Alert) { raised.update { it + a }; set((listOf(a) + open.value.filter { it.key != a.key }).take(MOST)) }
    /** Whether one that fits comes along after the first [since], within a moment. */
    suspend fun hears(since: Int, ms: Long, fits: (Alert) -> Boolean) = withTimeoutOrNull(ms) { raised.first { l -> l.drop(since).any(fits) } } != null
    /** Takes out those that [done] picks and answers with them. */
    fun drop(done: (Alert) -> Boolean): List<Alert> { val out = open.value.filter(done); if (out.isNotEmpty()) set(open.value - out.toSet()); return out }

    private fun set(l: List<Alert>) { open.value = l; save(JSONArray(l.map { it.toJson() }).toString()) }
    private companion object { const val MOST = 8 }
}

/** A question that a Klipper macro shows with `RESPOND TYPE=command MSG="action:prompt_begin ..."`. [time] tells one from the next. */
data class Prompt(val time: Double, val title: String, val text: String, val choices: List<Choice>) {
    companion object {
        const val MARK = "action:prompt"
        private val LINE = Regex("""^(?://\s*)?action:prompt_(\w+)\s*(.*)$""")

        /** The question that is open after these console lines, oldest first. [was] is the one from before: it still stands while the console merely moved on. */
        fun read(lines: List<ConsoleLine>, was: Prompt? = null): Prompt? {
            val said = lines.flatMap { o -> o.text.lines().mapNotNull { l -> LINE.find(l.trim())?.let { Triple(o.time, it.groupValues[1], it.groupValues[2].trim()) } } }
            if (said.isEmpty()) return was?.takeIf { w -> lines.isNotEmpty() && lines.first().time > w.time }
            var title = ""; val text = ArrayList<String>(); val choices = ArrayList<Choice>(); var open = was?.takeIf { w -> said.none { it.second == "begin" } && lines.first().time > w.time }
            for ((time, what, rest) in said) when (what) {
                "begin" -> { title = rest; text.clear(); choices.clear(); open = null }
                "text" -> text += rest
                "button", "footer_button" -> rest.split('|').let { p -> if (p[0].isNotBlank()) choices += Choice(p[0].trim(), p.getOrNull(1)?.trim()?.ifEmpty { null } ?: p[0].trim()) }
                "show" -> open = Prompt(time, title.ifEmpty { "The printer asks" }, text.joinToString("\n"), choices.toList())
                "end" -> open = null
            }
            return open
        }
    }
}
