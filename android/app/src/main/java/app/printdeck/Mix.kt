package app.printdeck

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A colour made of two or three loaded filaments that take turns, layer by layer. Each part is a nozzle, from 0, and how many layers in a row are its share. */
data class Mix(val parts: List<Pair<Int, Int>>) {
    val nozzles get() = parts.map { it.first }.toSet()
    private val all get() = parts.sumOf { it.second }
    /** The same mix in the smallest whole numbers, in the order of the nozzles. */
    fun tidy(): Mix { val d = parts.map { it.second }.reduce(::gcd); return Mix(parts.map { it.first to it.second / d }.sortedBy { it.first }) }
    /** Whether a printer with [count] nozzles can print it. */
    fun fits(count: Int) = parts.size in 2..3 && nozzles.size == parts.size && parts.all { it.first in 0 until count && it.second in 1..9 }
    val name get() = "Mix of " + parts.map { "${it.first + 1}" }.let { it.dropLast(1).joinToString() + " and " + it.last() }
    /** "2 layers red, 1 layer yellow", with the nozzle for a colour that has no name or that two of them share. */
    fun words(colours: (Int) -> Int?): String {
        val called = parts.map { (n, _) -> colours(n)?.let(Filaments::colour)?.name?.lowercase() }
        return parts.indices.joinToString { i -> val k = parts[i].second; "$k ${if (k == 1) "layer" else "layers"} " + (called[i]?.takeIf { w -> called.count { it == w } == 1 } ?: "from nozzle ${parts[i].first + 1}") }
    }
    /** Which part comes on each layer, spread out evenly, for one round. */
    val order: List<Int> get() { val owed = DoubleArray(parts.size); return List(all) { parts.indices.forEach { i -> owed[i] += parts[i].second.toDouble() / all }; owed.indices.maxBy { owed[it] }.also { owed[it] -= 1.0 } } }
    /** About how it looks from a distance. */
    fun colour(tint: (Int) -> Int) = Blend.of(parts.map { tint(it.first) to it.second })

    /** Shares in whole percents that add up to 100. */
    private fun percents(): List<Int> { val p = parts.map { it.second * 100 / all }.toMutableList(); parts.indices.sortedByDescending { parts[it].second * 100 % all }.take(100 - p.sum()).forEach { p[it]++ }; return p }

    companion object {
        /** In [Colouring.mixes], the key of the mix for a model that is printed in one colour. */
        const val WHOLE = 0
        private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
        /** What two filaments can be mixed as, from most of the first to most of the second. */
        val RATIOS = listOf(3 to 1, 2 to 1, 1 to 1, 1 to 2, 1 to 3)
        const val UNLIKE = "Only filaments of the same kind can be mixed. These are different, so their layers may not hold together."

        /**
         * Tells the phone's engine about [mixes]. They become filaments that follow the real ones: with four nozzles, the first is number 5.
         * The words are those of its MixedFilament.cpp: both first nozzles, on, chosen by a person, the second's percentage, then the nozzles and their shares.
         */
        fun into(p: JSONObject, mixes: List<Mix>): JSONObject = if (mixes.isEmpty()) p else p.put("mixed_filament_definitions", mixes.mapIndexed { i, m ->
            val share = m.percents(); "${m.parts[0].first + 1},${m.parts[1].first + 1},1,1,${share[1]},0,g${m.parts.joinToString("") { "${it.first + 1}" }},w${share.joinToString("/")},m0,z0,xa0,xb0,d0,o0,t0,f0,i0,u${1001 + i}" }.joinToString(";"))

        /**
         * The mix that comes closest to [want], where that is clearly closer than any one filament, or null.
         * [colours] are the nozzles that can be used with their colours, and [kind] tells which of them go together.
         */
        fun closest(want: Int, colours: Map<Int, Int>, kind: (Int) -> String): Mix? {
            val single = colours.values.minOfOrNull { Blend.apart(want, it) } ?: return null; if (single < 14) return null
            val n = colours.keys.sorted(); val all = ArrayList<Mix>()
            for (i in n.indices) for (j in i + 1 until n.size) if (kind(n[i]) == kind(n[j])) {
                RATIOS.forEach { (a, b) -> all += Mix(listOf(n[i] to a, n[j] to b)) }
                for (k in j + 1 until n.size) if (kind(n[k]) == kind(n[i])) for ((a, b, c) in listOf(Triple(1, 1, 1), Triple(2, 1, 1), Triple(1, 2, 1), Triple(1, 1, 2))) all += Mix(listOf(n[i] to a, n[j] to b, n[k] to c))
            }
            // Three nozzles cost more than two, so they have to be worth it.
            val best = all.minByOrNull { Blend.apart(want, it.colour(colours::getValue)) + if (it.parts.size > 2) 6 else 0 } ?: return null
            return best.takeIf { Blend.apart(want, it.colour(colours::getValue)) < single * 0.65 }
        }
    }
}

/**
 * Guesses what stacked layers of different filaments look like together. The sums are those of prusa-fdm-mixer (MIT, see licenses/Mixing.md), which were fitted
 * to printed PLA. How see-through a filament is makes a difference that nobody knows here, so it stays a guess.
 */
object Blend {
    fun of(parts: List<Pair<Int, Int>>): Int {
        val sum = parts.sumOf { it.second }.toDouble(); val share = parts.map { it.second / sum }; parts.find { it.second / sum > 0.9999 }?.let { return it.first and 0xFFFFFF }
        val base = lab(DoubleArray(3) { c -> parts.indices.sumOf { i -> linear(parts[i].first shr 16 - 8 * c and 255).pow(1 / 3.0) * share[i] }.pow(3) })
        val even = (parts.size.toDouble().pow(parts.size) * share.fold(1.0, Double::times)).coerceIn(0.0, 1.0); val k = even * 1.375
        val light = parts.map { lab(it.first)[0] }; val gap = light.max() - light.min()
        val l = base[0] + (-0.0477 * gap - 2.112 - if (gap > 15) 0.060 * (gap - 15) else 0.0) * k
        val c = hypot(base[1], base[2]); val strong = if (c < 0.01) c else max(0.0, c + (0.2780 * l - 15.580) * k); var hue = Math.toDegrees(atan2(base[2], base[1])).let { if (it < 0) it + 360 else it }
        if (strong >= 1 && abs(hue - 210) < 30) hue += 10.38 * (1 - abs(hue - 210) / 30) * even
        return rgb(l, strong * cos(Math.toRadians(hue)), strong * sin(Math.toRadians(hue)))
    }
    /** How different two colours look: up to about 2 can't be seen, and from 10 it's plain. */
    fun apart(a: Int, b: Int): Double { val x = lab(a); val y = lab(b); return sqrt((0..2).sumOf { (x[it] - y[it]).pow(2) }) }

    private fun linear(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun lab(rgb: Int) = lab(DoubleArray(3) { linear(rgb shr 16 - 8 * it and 255) })
    private fun lab(c: DoubleArray): DoubleArray {
        fun f(t: Double) = if (t > 0.008856) Math.cbrt(t) else 7.787 * t + 16 / 116.0
        val (r, g, b) = c
        val x = f((r * 0.4124564 + g * 0.3575761 + b * 0.1804375) / 0.95047); val y = f(r * 0.2126729 + g * 0.7151522 + b * 0.0721750); val z = f((r * 0.0193339 + g * 0.1191920 + b * 0.9503041) / 1.08883)
        return doubleArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }
    private fun rgb(l: Double, a: Double, b: Double): Int {
        fun f(t: Double) = if (t * t * t > 0.008856) t * t * t else (t - 16 / 116.0) / 7.787
        val m = (l + 16) / 116; val x = f(m + a / 500) * 0.95047; val y = f(m); val z = f(m - b / 200) * 1.08883
        return listOf(x * 3.2404542 - y * 1.5371385 - z * 0.4985314, -x * 0.9692660 + y * 1.8760108 + z * 0.0415560, x * 0.0556434 - y * 0.2040259 + z * 1.0572252)
            .fold(0) { all, v -> val s = v.coerceIn(0.0, 1.0).let { if (it <= 0.0031308) 12.92 * it else 1.055 * it.pow(1 / 2.4) - 0.055 }; all shl 8 or Math.round(s * 255).toInt() }
    }
}
