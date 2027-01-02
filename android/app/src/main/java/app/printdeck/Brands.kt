package app.printdeck

/** Sorts filament presets for the list they are chosen from: by brand, and within a brand by material. */
object Brands {
    class Kind(val name: String, val filaments: List<String>)
    class Brand(val name: String, val kinds: List<Kind>) { val count = kinds.sumOf { it.filaments.size }; fun has(f: String) = kinds.any { f in it.filaments } }
    const val CUSTOM = "Custom"
    private val POLYMAKER = setOf("Polymaker", "PolyLite", "PolyTerra", "Panchroma", "Fiberon")
    private val FIRST = listOf(CUSTOM, "Elegoo", "Overture", "Generic", "Snapmaker", "Polymaker")
    private val KINDS = listOf("PLA", "PETG", "ABS and ASA", "Flexible", "Nylon and other strong ones", "Supports", "Other")

    private val KNOWN = setOf("PLA", "PETG", "PCTG", "ABS", "ASA", "TPU", "TPE", "PEBA", "PA", "PPA", "PC", "PPS", "PET", "PVA", "BVOH", "HIPS")

    /** The name goes before the material: a few presets say another one, to get its print order or warnings. */
    fun kind(name: String, material: String) = if (Regex("support|breakaway", RegexOption.IGNORE_CASE).containsMatchIn(name)) "Supports" else when (FilamentCheck.family(name.substringAfter(' ')).takeIf { it in KNOWN } ?: FilamentCheck.family(material)) {
        "PLA" -> "PLA"; "PETG", "PCTG" -> "PETG"; "ABS", "ASA" -> "ABS and ASA"; "TPU", "TPE", "PEBA" -> "Flexible"; "PA", "PPA", "PC", "PPS", "PET" -> "Nylon and other strong ones"; "PVA", "BVOH", "HIPS" -> "Supports"; else -> "Other"
    }
    /** [custom] are the person's own. They keep together, whatever brand they name. */
    fun of(names: List<String>, materials: Map<String, String>, custom: Set<String>): List<Brand> = names.groupBy { n -> if (n in custom) CUSTOM else n.substringBefore(' ').let { if (it in POLYMAKER) "Polymaker" else it } }
        .map { (b, all) -> Brand(b, all.groupBy { kind(it, materials[it].orEmpty()) }.map { (k, l) -> Kind(k, l) }.sortedBy { KINDS.indexOf(it.name) }) }
        .sortedWith(compareBy({ FIRST.indexOf(it.name).let { i -> if (i < 0) FIRST.size else i } }, { it.name.lowercase() }))
    private fun words(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    private val STUFF = KNOWN.map { it.lowercase() }.toSet()
    /** The one of [names] that a new filament called [title] most likely resembles, or null when its name doesn't say what it is made of. */
    fun closest(title: String, names: List<String>): String? { val w = words(title).toSet(); if (w.none { it in STUFF }) return null
        return names.map { n -> val x = words(n.substringBefore(" @")); n to x.sumOf { if (it !in w) (if (it in STUFF) -6.0 else -0.1) else if (it in STUFF) 6.0 else if (it == x.first()) 2.0 else 1.0 } + (if (x.firstOrNull() == "generic") 0.5 else 0.0) }.filter { it.second > 3 }.maxByOrNull { it.second }?.first }
    fun search(all: List<Brand>, what: String): List<String> = what.lowercase().split(' ').filter { it.isNotEmpty() }.let { w -> all.flatMap { b -> b.kinds.flatMap { it.filaments }.filter { f -> w.all { it in "${b.name} $f".lowercase() } } } }
}
