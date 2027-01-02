package app.printdeck

/**
 * Colors the owner painted on a model. [marks] has the filament's number for each place, counted from 1 as files do, and 0 for whatever the part is
 * printed in anyway. [inks] are the colors of the filaments that the model's own file has none for.
 */
class Dye(val marks: Marks, val inks: Map<Int, Int>) {
    companion object {
        /** The highest number a filament can have. */
        const val MOST = 32
    }
}

/** What there is to paint with: a filament by its [number], and what it is printed with. */
data class Ink(val number: Int, val colour: Int, /** From 0, or null for one that is mixed. */ val nozzle: Int?, val words: String, val mix: Mix? = null, /** Whether it can be chosen, or is only on the model already. */ val offered: Boolean = true)

/** What is needed to paint colors on a model. [base] is the color that most of it has, which is drawn under the paint. */
class Paints(val inks: List<Ink>, val base: Int, /** The filaments of its parts. */ private val parts: Set<Int>, /** The one of each triangle where nothing is painted. */ val own: (Int) -> Int, /** What is painted on it already. */ val before: () -> Marks) {
    private val place = inks.withIndex().associate { (i, k) -> k.number to i }
    fun colour(number: Int) = place[number]?.let { inks[it].colour }
    /** The place in [inks] of what is drawn on this triangle, or -1 for nothing. */
    fun tone(triangle: Int, mark: Int): Int { val f = if (mark == 0) own(triangle) else mark; return if (f == base) -1 else place[f] ?: -1 }

    /** The colors for filaments that are in use and that the model's file has none for. */
    fun named(file: Make?, marks: Marks) = inks.filter { k -> file?.colour(k.number) == null && (k.number in parts || marks.has(k.number)) }.associate { it.number to it.colour }

    companion object {
        private val STAND = listOf(0x3D7EDB, 0xE8842A, 0x3FA34D, 0xC2408F)
        /**
         * For a model whose filaments are printed as [now] says, or all with nozzle [main]. [slots] are the loaded spools by nozzle, null where there's none,
         * or empty when nobody knows.
         */
        fun of(mesh: Mesh, now: Colouring?, main: Int, whole: Mix?, slots: List<Slot?>, count: Int): Paints {
            val make = mesh.make; val used = make?.filaments ?: listOf(1); fun tint(n: Int) = slots.getOrNull(n)?.color ?: STAND[n % STAND.size]
            fun words(n: Int) = slots.getOrNull(n)?.words.orEmpty()
            val inks = used.map { f -> val x = if (now != null) now.mixes[f] else whole; val n = if (now != null) now.nozzles[f] ?: main else main
                if (x != null) Ink(f, x.colour(::tint), null, "Mix", x) else Ink(f, slots.getOrNull(n)?.color ?: make?.colour(f) ?: tint(n), n, words(n)) }.toMutableList()
            // A spool that already prints a color of the model is that color. The others get numbers nobody uses.
            val first = HashSet<Int>(); for (i in inks.indices) if (inks[i].nozzle.let { it != null && !first.add(it) }) inks[i] = inks[i].copy(offered = false)
            var free = 1; for (n in 0 until count) if (n !in first && (slots.isEmpty() || slots.getOrNull(n) != null)) { while (inks.any { it.number == free }) free++; if (free <= Dye.MOST) inks += Ink(free, tint(n), n, words(n)) }
            val solid = make?.pieces.orEmpty().filter { it.role == Role.Solid }; val much = solid.groupBy { it.filament }.mapValues { (_, l) -> l.sumOf { it.corners.size / 3 } }; val base = much.maxByOrNull { it.value }?.key ?: used[0]
            val own = if (much.size < 2) null else ByteArray(mesh.triangles).also { o -> var n = 0; for (p in solid) { val m = p.corners.size / 3; o.fill(p.filament.toByte(), n, n + m); n += m } }
            return Paints(inks.take(Dye.MOST), base, much.keys.ifEmpty { setOf(base) }, { t -> own?.get(t)?.toInt() ?: base }) { mesh.dyed() }
        }
    }
}

/** The colors that are painted on it now, to go on from. */
fun Mesh.dyed(): Marks {
    val said = ArrayList<Twig?>(triangles); val same = HashMap<String, Twig?>()
    for (p in make?.pieces.orEmpty()) if (p.role == Role.Solid) for (t in 0 until p.corners.size / 3) said += p.paint?.get(t)?.let { s -> same.getOrPut(s) { Twig.of(s, Dye.MOST) } }?.let { if (p.mirrored) it.turnedOver() else it }
    return if (said.isEmpty()) Marks.blank(triangles) else Marks.made(said)
}

/** The same shape in the colors of [d], which take the place of all that was painted on it. */
fun Mesh.dyed(d: Dye): Mesh {
    val from = make; val pieces = from?.pieces?.takeIf { it.isNotEmpty() } ?: listOf(Piece(Role.Solid, 1, FloatArray(xyz.capacity()) { xyz.get(it) }, IntArray(triangles * 3) { it }, null, Piece.HERE)); var before = 0
    val now = pieces.map { p -> if (p.role != Role.Solid) p else { val n = p.corners.size / 3; val at = before; before += n; val over = p.mirrored; var some = false
        val paint = Array(n) { t -> d.marks.text(at + t, over)?.also { some = true } }; Piece(p.role, p.filament, p.xyz, p.corners, paint.takeIf { some }, p.at, p.set) } }
    return Mesh(xyz, (from ?: Make(emptyList(), emptyList())).of(now, d.inks).takeIf { it.cuts || it.filaments.size > 1 }, painted)
}
