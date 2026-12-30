package app.printdeck

/** One filament that a sliced file really prints with. [n] is its number in the file, from 0; what the file doesn't say is null, or empty for [type]. */
data class Need(val n: Int, val type: String, val colour: Int?, val grams: Double?, val size: Double?)

/** Which nozzle of a U1 prints which filament of a file, for one print. [seen] is what was loaded in those nozzles when the person chose. */
data class Route(val to: Map<Int, Int>, val seen: Map<Int, Slot>) {
    val nozzles get() = to.values.toSet()

    /** Something to know before the print. [Block] can't be printed, [Ask] only after a second question, [Say] is just said. [at] are the filaments it is about. */
    data class Note(val how: How, val title: String, val text: String, val at: Set<Int>)
    enum class How { Block, Ask, Say }

    companion object {
        /** Empty when the file doesn't say what it uses. */
        fun needs(m: Meta?): List<Need> {
            if (m == null) return emptyList()
            val used = m.used.indices.filter { m.used[it] > 0.0001 }.ifEmpty { if (m.materials.size == 1) listOf(0) else return emptyList() }
            val grams = Roll.needs(m, emptyList())
            // Files sliced here before 2.1.30, and some others, call every filament white because nobody told the slicer.
            val told = m.colours.takeUnless { l -> l.all { it == 0xFFFFFF } }.orEmpty()
            return used.map { n -> Need(n, (m.materials.getOrNull(n) ?: m.materials.singleOrNull()).orEmpty(), told.getOrNull(n), grams[n], (m.sizes.getOrNull(n) ?: m.sizes.distinct().singleOrNull())?.takeIf { it > 0 }) }
        }

        /** As it was sliced: every filament at the nozzle of its own number, and null where the printer has no such nozzle. */
        fun sliced(needs: List<Need>, count: Int): Map<Int, Int?> = needs.associate { f -> f.n to f.n.takeIf { it < count } }

        fun differs(a: Double?, b: Double?) = a != null && b != null && a > 0 && b > 0 && Math.abs(a - b) > 0.01
        private fun mm(d: Double) = "${Labels.num(d)} mm"

        fun check(needs: List<Need>, to: Map<Int, Int?>, slots: List<Slot>, fitted: Map<Int, Fitted>): List<Note> {
            val out = ArrayList<Note>()
            for (f in needs) {
                val at = to[f.n]; val me = setOf(f.n); fun note(how: How, title: String, text: String) { out += Note(how, title, text, me) }
                if (at == null) { note(How.Block, "Choose a nozzle for filament ${f.n + 1}", "This file has more filaments than the printer has nozzles."); continue }
                val slot = slots.getOrNull(at); val size = fitted[at]?.size
                if (slot?.present != true) { note(How.Block, "Nothing is loaded in nozzle ${at + 1}", "Pick another nozzle, or load filament there first."); continue }
                if (differs(f.size, size)) { note(How.Block, "Nozzle ${at + 1} is ${mm(size!!)}", "This file was sliced for ${mm(f.size!!)}. Pick another nozzle, or slice it again for ${mm(size)}."); continue }
                if (f.type.isBlank()) note(How.Say, "Check the spool in nozzle ${at + 1}", "This file doesn't say which material it was sliced for.")
                else if (slot.type.isEmpty()) note(How.Say, "Check the spool in nozzle ${at + 1}", "The printer doesn't say what it is. This file needs ${f.type}.")
                else if (FilamentCheck.family(slot.type) != FilamentCheck.family(f.type)) note(How.Ask, "Sliced for ${f.type}, but nozzle ${at + 1} has ${slot.type}", "Temperatures and flow come from the original slice, so it may not stick or could clog. Slicing again for ${slot.type} is better.")
            }
            for ((at, l) in needs.filter { to[it.n] != null }.groupBy { to.getValue(it.n)!! }) if (l.size > 1) {
                val slot = slots.getOrNull(at)?.takeIf { it.present } ?: continue
                val name = slot.color?.let { c -> Filaments.colour(c)?.name?.lowercase() }; val sum = l.mapNotNull { it.grams }.takeIf { it.size == l.size }?.sum()
                out += Note(How.Say, if (l.size == 2) "These two will be one color" else "These ${l.size} will be one color",
                    "${if (l.size == 2) "Both" else "All"} print from nozzle ${at + 1}" + (name?.let { ", in $it" } ?: "") + "." + (sum?.let { " ${Math.round(it)} g of that spool is needed." } ?: ""), l.map { it.n }.toSet())
            }
            if (out.none { it.how == How.Block } && needs.any { it.size == null || (fitted[to[it.n]]?.size ?: 0.0) <= 0 })
                out += Note(How.Say, "Check the nozzle size", if (needs.any { it.size == null }) "This file doesn't say which size it was sliced for." else "The printer doesn't say which size it has.", emptySet())
            return out.distinctBy { it.title to it.text }.sortedBy { it.how }
        }
    }
}
