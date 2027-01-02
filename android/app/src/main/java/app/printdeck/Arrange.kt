package app.printdeck

/** A box on a printer's page that can be moved. [now] says when it shows, if that isn't always. [fits] is whether it can be half as wide as the page, [half] whether it is. */
data class Section(val id: String, val name: String, val now: String? = null, val fits: Boolean = true, val half: Boolean = false, /** Whether it can be left out, and whether it is. */ val hides: Boolean = false, val off: Boolean = false)

/** Where a box stands on a page two columns wide. */
data class Cell(val row: Int, val col: Int, val half: Boolean)

/** The boxes on a printer's page, in the order and size the owner likes. */
object Arrange {
    const val PRINT = "print"; const val CONTROL = "control"; const val SLICE = "slice"
    private const val HALF = "|half"; private const val OFF = "|off"
    /** How a box is written down: "camera", or "camera|half". */
    private fun Section.word() = if (half) id + HALF else if (off) id + OFF else id
    private fun id(word: String) = word.removeSuffix(HALF).removeSuffix(OFF)

    /** [mine] with what it doesn't know put after the one it normally follows. That is something newly fitted, or from a later version. */
    private fun weave(all: List<String>, mine: List<String>): List<String> {
        val out = mine.distinct().toMutableList(); all.forEachIndexed { i, k -> if (k !in out) out.add(if (i == 0) 0 else out.indexOf(all[i - 1]) + 1, k) }; return out
    }
    /** [normal] in the order and sizes of [mine]. */
    fun order(normal: List<Section>, mine: List<String>?): List<Section> {
        if (mine == null) return normal
        val size = mine.associate { id(it) to it.endsWith(HALF) }; val gone = mine.filter { it.endsWith(OFF) }.map(::id).toSet(); val by = normal.associateBy { it.id }
        return weave(normal.map { it.id }, mine.map(::id)).mapNotNull { k -> by[k]?.let { s -> s.copy(half = s.fits && (size[k] ?: s.half), off = s.hides && k in gone) } }
    }
    /** What to remember when the owner has put [shown] in order. What isn't there now, such as an unplugged top cover, keeps its place in [before]. */
    fun words(before: List<String>?, shown: List<Section>): List<String> {
        val old = before.orEmpty().associateBy(::id); val new = shown.associate { it.id to it.word() }
        return merge(weave(shown.map { it.id }, before.orEmpty().map(::id)), shown.map { it.id }).map { new[it] ?: old.getValue(it) }
    }
    /** [full] with the ones in [shown] in that order. The others keep their places. */
    fun <T> merge(full: List<T>, shown: List<T>): List<T> { val next = shown.filter { it in full }.iterator(); val move = shown.toSet(); return full.map { if (it in move && next.hasNext()) next.next() else it } }
    fun <T> move(l: List<T>, from: Int, to: Int) = l.toMutableList().apply { add(to, removeAt(from)) }.toList()

    /** Two halves that follow each other share a row. */
    fun pack(halves: List<Boolean>): List<Cell> { var row = -1; var open = false
        return halves.map { h -> if (h && open) { open = false; Cell(row, 1, true) } else { row++; open = h; Cell(row, 0, h) } } }

    /** The boxes this printer can show on [page]. */
    fun parts(page: String, s: PrinterState): List<Section> = order(normal(page, s), s.printer.layout[page])

    /** The boxes of the Slice tab that can be moved. What it prints with stays above them. */
    fun slice(nozzles: Int, mine: List<String>?): List<Section> = order(listOfNotNull(Section("bed", "Models on the bed", fits = false), Section("place", "Size and place", fits = false), Section("order", "Order", "With several models", false).takeIf { nozzles > 1 }, Section("supports", "Supports", fits = false),
        Section("tower", "Prime tower", "With several nozzles in one print", false).takeIf { nozzles > 1 }, Section("basic", "Basic settings", fits = false), Section("finer", "Advanced settings", fits = false), Section("trials", "Calibration prints", fits = false, hides = true)), mine)

    private fun normal(page: String, s: PrinterState): List<Section> {
        val n = s.snap ?: return emptyList(); val tools = n.heaters.count { it.tool != null }; val heat = n.heaters.filter { tools < 2 || it.tool == null }
        val heads = Section("heads", "Toolheads", fits = false).takeIf { tools > 1 }
        val warm = heat.mapIndexed { i, h -> Section("heat ${h.name}", h.label, half = i < heat.lastIndex || i % 2 == 1) }
        return if (page == CONTROL) listOfNotNull(heads) + warm + listOfNotNull(Section("move", "Move", fits = false), Section("fan", "Part fan").takeIf { n.fan != null }, Section("macros", "Macros").takeIf { s.macros.isNotEmpty() })
        else listOfNotNull(Section("camera", if (s.webcam != null) "Camera and 3D print" else "3D print", if (s.webcam != null) null else "During and after a print"), Section("job", "Progress", "During and after a print"), Section("buttons", "Print buttons", "Pause, Cancel, Choose a file"), heads) + warm + listOfNotNull(
            Section("filament", "Loaded filament").takeIf { s.isU1 || s.tellsLoaded }, Section("care", "Maintenance", "When something is due").takeIf { s.printer.care.isNotEmpty() }, Section("cover", "Top cover").takeIf { n.cover != null }) +
            n.filters.map { Section("filter ${it.pin}", it.name) } + n.lights.map { Section("light ${it.id}", if (n.lights.size == 1) "Light" else pretty(it.name)) } +
            listOfNotNull(Section("tune", "Fine-tune", "During a print"), Section("power", "Power").takeIf { s.printer.plug != null }, Section("watching", "What is being watched", "During a print"))
    }
}

/** Which nozzle a heater belongs to, from 0, or null for a bed or a chamber. */
val Heater.tool get() = if (name == "extruder") 0 else if (name.startsWith("extruder")) name.removePrefix("extruder").toIntOrNull() else null
