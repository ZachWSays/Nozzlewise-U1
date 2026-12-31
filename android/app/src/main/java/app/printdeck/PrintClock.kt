package app.printdeck

import java.io.InputStream

/**
 * How far a print is by the slicer's own clock, and how much longer it takes.
 *
 * The bytes of a file say little about time: supports and small layers take many bytes a minute, long walls few.
 * Orca writes its own time into the file as "M73 P(percent done) R(minutes left)", so that is read once per print.
 * On top of that this learns how much slower or faster the printer really is, and what a change of nozzle costs it,
 * which the slicer puts at a fixed few seconds.
 */
class PrintClock(private val marks: Marks, private val total: Double) {
    /** What a file says. [at] and [done] (0 to 1) are its time marks. [swapAt] and [swapped] say how many nozzle changes lie before a place, exactly or, when [rough], about. */
    class Marks(val at: LongArray, val done: DoubleArray, val swapAt: LongArray, val swapped: DoubleArray, val rough: Boolean, val primeAt: LongArray, val first: Long, val minutes: Double) {
        fun done(p: Long) = between(at, done, p)
        fun swaps(p: Long) = if (rough) between(swapAt, swapped, p) else swapAt.binarySearch(p).let { if (it >= 0) it + 1 else -it - 1 }.toDouble()
        val allSwaps get() = if (rough) swapped.lastOrNull() ?: 0.0 else swapAt.size.toDouble()
        fun primes(p: Long) = primeAt.count { it <= p }

        private fun between(x: LongArray, y: DoubleArray, p: Long): Double {
            if (x.isEmpty()) return 0.0
            val i = x.binarySearch(p); if (i >= 0) return y[i]
            val n = -i - 1; if (n == 0) return if (p <= 0) 0.0 else y[0] * p / x[0]; if (n == x.size) return y.last()
            return y[n - 1] + (y[n] - y[n - 1]) * (p - x[n - 1]) / (x[n] - x[n - 1])
        }
    }

    private var from: Snapshot? = null; private var last = 0L; private var shown = 0.0
    // Sums for the least squares below: slicer seconds, real seconds, changes, and those per slicer second.
    private var s = 0.0; private var r = 0.0; private var n = 0.0; private var nn = 0.0; private var rn = 0.0

    /** Real seconds for one of the slicer's, and the extra seconds a nozzle change takes. What a print hasn't shown yet is assumed. */
    private fun learned(): Pair<Double, Double> {
        val a = s + PACE; val d = nn + SURE; val b = r + PACE; val e = rn + SURE * SWAP
        val det = a * d - n * n; if (det <= 1e-9) return 1.0 to SWAP
        val swap = ((a * e - n * b) / det).coerceIn(0.0, 90.0)
        return ((b - swap * n) / a).coerceIn(0.5, 3.0) to swap
    }

    private fun learn(slicer: Double, real: Double, swaps: Double, weight: Double = 1.0) {
        val by = slicer.coerceAtLeast(5.0)
        s += slicer * weight; r += real * weight; n += swaps * weight; nn += swaps * swaps / by * weight; rn += real * swaps / by * weight
    }

    /** The same reading with its time and percentage by this clock. */
    @Synchronized fun on(x: Snapshot): Snapshot {
        if (x.phase != Phase.Printing && x.phase != Phase.Paused) return x
        val p = x.filePosition; val speed = x.speed.takeIf { it > 0.05 } ?: 1.0
        if (p < last - 100_000 || p < last && p <= marks.first) { from = null; shown = 0.0; s = 0.0; r = 0.0; n = 0.0; nn = 0.0; rn = 0.0 } // printed once more
        last = p
        val done = marks.done(p) * total; val swaps = marks.swaps(p)
        if (x.phase == Phase.Printing && p > marks.first) {
            val f = from
            if (f == null) {
                from = x
                // Joined halfway. What came before also holds levelling and purging, so it only counts once that is a small part, and then for half.
                if (done >= 3600 && x.printSeconds > done / 2) learn(done, x.printSeconds - marks.primes(p) * PRIME, swaps, 0.5)
            } else if (x.printSeconds - f.printSeconds >= 20) {
                from = x
                val real = x.printSeconds - f.printSeconds - (marks.primes(p) - marks.primes(f.filePosition)) * PRIME
                learn((done - marks.done(f.filePosition) * total).coerceAtLeast(0.0) / speed, real.coerceAtLeast(0.0), swaps - marks.swaps(f.filePosition))
            }
        } else if (x.phase == Phase.Paused) from = null
        val (pace, swap) = learned()
        val primes = marks.primes(p)
        val left = (total - done) * pace / speed + (marks.allSwaps - swaps).coerceAtLeast(0.0) * swap + (marks.primeAt.size - primes) * PRIME
        val spent = done * pace + swaps * swap + primes * PRIME
        shown = maxOf(shown, (if (spent + left > 0) spent / (spent + left) else 0.0).coerceIn(0.0, 0.99))
        return x.copy(progress = shown, remaining = left, through = x.fileProgress)
    }

    /** Picks the marks out of a file, or out of pieces of it. */
    class Reader {
        private class Mark(val at: Long, val percent: Int, val left: Int, val new: Boolean)
        private val marks = ArrayList<Mark>(); private val swaps = ArrayList<Long>(); private val primes = LinkedHashMap<String, Long>()
        private var tool = ""; private var first = -1L; private var total = -1; private var percent = -1
        private val pieces = ArrayList<Pair<Long, Int>>()

        /** Reads what [i] gives, which starts [at] this byte of the file. [whole] when that is the start of a line too. An [extra] look only counts for the time. */
        fun read(i: InputStream, at: Long, whole: Boolean, extra: Boolean = false) {
            val buf = ByteArray(1 shl 16); val line = ByteArray(48); var len = 0; var p = at; var skip = !whole; val before = swaps.size
            if (!whole) { percent = -1; tool = "" }
            while (true) {
                val k = i.read(buf); if (k < 0) break
                for (j in 0 until k) {
                    val b = buf[j]
                    if (b == '\n'.code.toByte()) { if (!skip && len > 1) line(line, len, p + j + 1); skip = false; len = 0 }
                    else if (len < line.size) line[len++] = b
                }
                p += k
            }
            if (!extra) pieces += at + (p - at) / 2 to swaps.size - before
        }

        private fun line(l: ByteArray, n: Int, end: Long) {
            when (l[0].toInt().toChar()) {
                'M' -> if (n > 4 && l[1] == '7'.code.toByte() && l[2] == '3'.code.toByte()) M73.find(String(l, 0, n, Charsets.ISO_8859_1))?.let { m ->
                    val v = m.groupValues[1].toInt(); marks += Mark(end, v, m.groupValues[2].toInt(), percent >= 0 && v != percent || v == 0 && percent < 0); percent = v }
                'T' -> if (l[1] in 48..57) { val t = String(l, 0, n, Charsets.ISO_8859_1).trim().substringBefore(' '); if (first >= 0 && tool.isNotEmpty() && t != tool) swaps += end; tool = t }
                'S' -> if (n > 20) String(l, 0, n, Charsets.ISO_8859_1).trim().let { if (it.startsWith("SM_PRINT_PREEXTRUDE")) primes.putIfAbsent(it, if (first < 0) -1 else end) }
                ';' -> if (n >= 12) { val t = String(l, 0, n, Charsets.ISO_8859_1)
                    if (first < 0 && (t.startsWith(";LAYER_CHANGE") || t.startsWith("; CHANGE_LAYER"))) first = end
                    else if (t.startsWith(CHANGES)) total = t.substring(CHANGES.length).trim().toIntOrNull() ?: -1 }
            }
        }

        /** What was found, or null when the file has no time of its own. [estimated] is the slicer's time in seconds, if known. [size] is the file's when only pieces of it were read. */
        fun marks(estimated: Double, size: Long? = null): Marks? {
            val sorted = marks.sortedBy { it.at }; val all = estimated.takeIf { it > 0 } ?: ((sorted.firstOrNull { it.percent == 0 }?.left ?: 0) * 60.0)
            if (all <= 0 || sorted.size < 4 || sorted.last().percent < 50) return null
            val at = ArrayList<Long>(); val done = ArrayList<Double>()
            for (m in sorted) {
                // Where the percentage changes, that is the time to the point. Anywhere else the minutes narrow it down.
                val d = if (m.new) m.percent / 100.0 else if (size == null) continue else (1 - m.left * 60 / all).coerceIn(m.percent / 100.0, (m.percent + 1) / 100.0).coerceAtMost(1.0)
                if (at.isEmpty() || m.at > at.last() && d >= done.last()) { at += m.at; done += d }
            }
            if (at.size < 3) return null
            if (size == null) return Marks(at.toLongArray(), done.toDoubleArray(), swaps.toLongArray(), DoubleArray(0), false, primes.values.filter { it >= 0 }.toLongArray(), first.coerceAtLeast(at[0]), all / 60)
            // Only pieces were read: the changes counted in them say where they are, and the slicer's note at the end how many.
            val parts = pieces.sortedBy { it.first }.filter { it.first in at.first()..at.last() }; val seen = parts.sumOf { it.second }
            val sum = if (total >= 0) total.toDouble() else 0.0; val cumulated = ArrayList<Double>(); var c = 0.0
            for ((_, k) in parts) { cumulated += c + (if (seen > 0) sum * k / seen else sum / parts.size) / 2; c += if (seen > 0) sum * k / seen else sum / parts.size }
            return Marks(at.toLongArray(), done.toDoubleArray(), parts.map { it.first }.toLongArray() + at.last().coerceAtLeast((parts.lastOrNull()?.first ?: 0) + 1), (cumulated + sum).toDoubleArray(), true, LongArray(0), first.coerceAtLeast(at[0]), all / 60)
        }
    }

    companion object {
        /** Where to look again: in the middle of the stretches that took the longest. */
        fun wide(m: Marks) = (1 until m.at.size).filter { m.done[it] - m.done[it - 1] > 0.02 && m.at[it] - m.at[it - 1] > 2 * PIECE }
            .sortedByDescending { m.done[it] - m.done[it - 1] }.take(PIECES / 4).map { (m.at[it] + m.at[it - 1] - PIECE) / 2 }

        private val M73 = Regex("^M73 P(\\d+) R(\\d+)")
        private const val CHANGES = "; total filament change ="
        /** Seconds of printing that the slicer's own pace weighs as much as. */
        private const val PACE = 300.0
        /** What a change of nozzle is taken to cost beyond the slicer's few seconds, until the print has shown it, and how firmly. */
        private const val SWAP = 8.0
        private const val SURE = 0.1
        /** The U1 pushes out filament and cleans a nozzle the first time a print uses it. */
        private const val PRIME = 20.0
        /** Files up to this size are read whole, once per print. Of larger ones, and on mobile data, [PIECES] pieces of [PIECE] bytes. */
        const val WHOLE = 24_000_000L
        const val WHOLE_MOBILE = 2_000_000L
        const val PIECES = 48
        const val PIECE = 64 * 1024
    }
}
