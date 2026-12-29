package app.printdeck

import kotlin.math.abs
import kotlin.math.hypot

/** What the printer says about its nozzle at one moment. [at] is in seconds on the printer's own clock, [speed] in mm/s, [byte] how far the file was read, which is ahead of the nozzle. */
data class Motion(val at: Double, val x: Double, val y: Double, val z: Double, val speed: Double, val byte: Long, val tool: Int)

/** Where the nozzle is drawn: [part] of the way along line [line]. Before it, everything is printed. [hot] while filament comes out. [tool] is the file's number for it, and [head] the toolhead the printer names, when it is off the path. */
data class Now(val line: Int, val part: Float, val x: Double, val y: Double, val z: Double, val hot: Boolean, val tool: Int, val head: Int? = null)

/**
 * Turns what the printer says a few times a second into a nozzle that moves smoothly along the lines of the file. It shows what
 * was [LAG] seconds ago, so that there is always a next place to move to. The printer reads its file a second or two ahead of the
 * nozzle, so each place is looked up among the lines just before the one it read last. Layers look alike, so more than one place
 * can fit. All that do are followed, and what is shown is the way that fitted best so far.
 */
class Follow(private val path: Toolpath) {
    private class Stop(val m: Motion, val line: Int, val part: Float, val on: Boolean, var from: Stop?, val cost: Double)
    private var ways = emptyList<Stop>(); private var stops = emptyList<Stop>(); private var clock = Double.MAX_VALUE

    /** [now] is the phone's clock, in seconds. */
    @Synchronized fun heard(m: Motion, now: Double) {
        val last = stops.lastOrNull(); if (last != null && m.at <= last.m.at) { if (m.at > last.m.at - 5) return; forget() } // it was restarted
        val read = path.readBy(m.byte)
        ways = ways.filter { it.line <= read }; if (ways.isEmpty()) forget() // another print of the same file
        clock = minOf(clock + 0.002, now - m.at)
        ways = next(m, minOf(read, path.total - 1)); var s: Stop? = ways.minBy { it.cost }; val l = ArrayList<Stop>()
        while (s != null) { l += s; if (l.size == 12) s.from = null; s = s.from }
        stops = l.asReversed()
    }
    @Synchronized fun forget() { ways = emptyList(); stops = emptyList(); clock = Double.MAX_VALUE }

    private fun next(m: Motion, most: Int): List<Stop> {
        val known = ways.isNotEmpty() && m.at - ways[0].m.at < 5 && most - ways.minOf { it.line } < MANY; val before = if (known) ways else emptyList(); val reach = 3 * maxOf(m.speed, 150.0)
        // How far along the path each line begins, counted backwards from what was read last.
        val least = if (known) ways.minOf { it.line } else { var d = 0.0; var i = most; while (i > 0 && most - i < MANY && d < reach) { d += long(i); i--; d += gap(i) }; i }
        val far = DoubleArray(most - least + 2); for (i in least..most) far[i - least + 1] = far[i - least] + long(i) + (if (i < path.total - 1) gap(i) else 0.0)
        fun far(line: Int, part: Float) = far[line - least] + long(line) * part
        class Place(val line: Int, val part: Float, val off: Double)
        val places = ArrayList<Place>()
        for (i in least..most) {
            val x0 = path.end(i, 0).toDouble(); val y0 = path.end(i, 1).toDouble(); val dx = path.end(i, 2) - x0; val dy = path.end(i, 3) - y0; val sq = dx * dx + dy * dy
            val t = if (sq > 0) (((m.x - x0) * dx + (m.y - y0) * dy) / sq).coerceIn(0.0, 1.0) else 1.0; val off = hypot(x0 + dx * t - m.x, y0 + dy * t - m.y)
            if (off < NEAR) places += Place(i, t.toFloat(), off + minOf(abs(path.top(i) - m.z), 1.0))
        }
        // Lifted, on its way to another part, or at the dock for another toolhead: nothing is printed there.
        if (places.isEmpty()) return if (known) before.map { Stop(m, it.line, it.part, false, it, it.cost) } else listOf(Stop(m, (if (m.speed > 0) least else most).coerceAtLeast(0), 0f, false, null, 0.0)) // standing still, it has printed all it read
        val best = places.sortedBy { it.off }.take(60)
        if (!known) return best.map { Stop(m, it.line, it.part, true, null, it.off + abs(far(most, 1f) - far(it.line, it.part) - m.speed) * 0.002) }
        return best.mapNotNull { p ->
            var from: Stop? = null; var cost = Double.MAX_VALUE
            for (b in before) {
                val went = far(p.line, p.part) - far(b.line, b.part); if (went < -0.3) continue
                val c = b.cost * 0.85 + if (b.on) minOf(abs(went - (b.m.speed + m.speed) / 2 * (m.at - b.m.at)) * 0.02, 3.0) else minOf(went.coerceAtLeast(0.0) * 0.002, 3.0)
                if (c < cost) { cost = c; from = b }
            }
            from?.let { b -> Stop(m, p.line, if (p.line == b.line) maxOf(p.part, b.part) else p.part, true, b, cost + p.off) }
        }.ifEmpty { before.map { Stop(m, it.line, it.part, false, it, it.cost) } }
    }
    private fun long(i: Int) = hypot((path.end(i, 2) - path.end(i, 0)).toDouble(), (path.end(i, 3) - path.end(i, 1)).toDouble())

    /** From one place on the path to a later one, in mm. More than [many] lines count as endless. */
    private fun length(a: Int, from: Float, b: Int, to: Float, many: Int): Double {
        if (b < a) return 0.0; if (b - a > many) return 1e9
        if (a == b) return long(a) * (to - from)
        var d = long(a) * (1 - from) + long(b) * to
        for (i in a + 1 until b) d += long(i)
        for (i in a until b) d += gap(i)
        return d
    }
    /** The way from the end of line [i] to the next one. */
    private fun gap(i: Int) = hypot((path.end(i + 1, 0) - path.end(i, 2)).toDouble(), (path.end(i + 1, 1) - path.end(i, 3)).toDouble())

    @Synchronized fun at(now: Double): Now? {
        if (stops.isEmpty()) return null
        val t = now - clock - LAG; val b = stops.indexOfFirst { it.m.at > t }
        if (b <= 0) return still(if (b < 0) stops.last() else stops.first())
        val from = stops[b - 1]; val to = stops[b]; val u = ((t - from.m.at) / (to.m.at - from.m.at)).coerceIn(0.0, 1.0)
        val all = if (from.on && to.on) length(from.line, from.part, to.line, to.part, 4_000) else 1e9
        if (all > 4_000) { // through the air, or too much was missed to follow each line
            val a = still(from); val z = still(to); fun mix(p: Double, q: Double) = p + (q - p) * u
            return Now(from.line, from.part, mix(a.x, z.x), mix(a.y, z.y), mix(a.z, z.z), false, if (u < 0.5) a.tool else z.tool, if (u < 0.5) a.head else z.head)
        }
        var left = all * u; var i = from.line; var p = from.part
        while (true) {
            val x0 = path.end(i, 0).toDouble(); val y0 = path.end(i, 1).toDouble(); val x1 = path.end(i, 2).toDouble(); val y1 = path.end(i, 3).toDouble(); val long = hypot(x1 - x0, y1 - y0)
            val stop = if (i == to.line) to.part else 1f; val here = long * (stop - p)
            if (left <= here || i >= to.line) { val q = if (long > 0) (p + left / long).coerceAtMost(stop.toDouble()) else stop.toDouble(); return Now(i, q.toFloat(), x0 + (x1 - x0) * q, y0 + (y1 - y0) * q, path.top(i).toDouble(), from !== to && all > 0.01, path.tool(i)) }
            left -= here; val g = gap(i)
            if (left < g) { val q = left / g; return Now(i, 1f, x1 + (path.end(i + 1, 0) - x1) * q, y1 + (path.end(i + 1, 1) - y1) * q, path.top(i) + 0.0, g < 0.5, path.tool(i)) }
            left -= g; i++; p = 0f
        }
    }
    private fun still(s: Stop): Now {
        if (!s.on) return Now(s.line, s.part, s.m.x, s.m.y, s.m.z, false, path.tool(s.line), s.m.tool)
        val x = path.end(s.line, 0); val y = path.end(s.line, 1)
        return Now(s.line, s.part, x + (path.end(s.line, 2) - x) * s.part.toDouble(), y + (path.end(s.line, 3) - y) * s.part.toDouble(), path.top(s.line).toDouble(), false, path.tool(s.line))
    }

    companion object { const val LAG = 0.75; private const val NEAR = 2.5; private const val MANY = 12_000 }
}
