package app.printdeck

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class ShapeTest {
    private fun mesh(f: List<Float>) = Mesh(Mesh.room(f.size).apply { f.forEach(::put); rewind() })
    private fun box(x: Double, y: Double, z: Double, a: Double, b: Double, c: Double, inward: Boolean = false): List<Float> {
        val v = listOf(x, y, z, a, b, c); fun p(i: Int) = listOf(v[if (i and 1 == 0) 0 else 3], v[if (i and 2 == 0) 1 else 4], v[if (i and 4 == 0) 2 else 5])
        return listOf(0, 2, 3, 0, 3, 1, 4, 5, 7, 4, 7, 6, 0, 1, 5, 0, 5, 4, 2, 6, 7, 2, 7, 3, 0, 4, 6, 0, 6, 2, 1, 3, 7, 1, 7, 5).let { if (inward) it.chunked(3).flatMap { (i, j, k) -> listOf(i, k, j) } else it }.flatMap { p(it).map(Double::toFloat) }
    }
    /** A ring lying flat, with many small sides. */
    private fun ring(big: Double, small: Double, n: Int, m: Int): List<Float> { val out = ArrayList<Float>()
        fun p(i: Int, j: Int): List<Float> { val a = (i % n) * 2 * PI / n; val b = (j % m) * 2 * PI / m; val r = big + small * cos(b); return listOf(r * cos(a), r * sin(a), small * sin(b)).map(Double::toFloat) }
        for (i in 0 until n) for (j in 0 until m) { out += p(i, j) + p(i + 1, j) + p(i + 1, j + 1); out += p(i, j) + p(i + 1, j + 1) + p(i, j + 1) }; return out }
    private fun volume(m: Mesh): Double { var s = 0.0; val v = DoubleArray(9); for (t in 0 until m.triangles) { for (k in 0..8) v[k] = m.xyz.get(9 * t + k).toDouble(); s += v[0] * (v[4] * v[8] - v[5] * v[7]) - v[1] * (v[3] * v[8] - v[5] * v[6]) + v[2] * (v[3] * v[7] - v[4] * v[6]) }; return s / 6 }
    /** Every side of every triangle is met by one that runs the other way. */
    private fun loose(m: Mesh): Int { val n = HashMap<List<Float>, Int>(); fun p(i: Int) = List(3) { m.xyz.get(3 * i + it) + 0f }
        for (t in 0 until m.triangles) for (k in 0..2) { val a = p(3 * t + k); val b = p(3 * t + (k + 1) % 3); if (a == b) continue; n.merge(a + b, 1, Int::plus); n.merge(b + a, -1, Int::plus) }; return n.values.count { it > 0 } }
    private val shapes by lazy { mapOf("box" to mesh(box(0.0, 0.0, 0.0, 40.0, 30.0, 20.0)), "tee" to mesh(box(0.0, 0.0, 0.0, 60.0, 20.0, 8.0) + box(20.0, 0.0, 8.0, 40.0, 20.0, 30.0) + box(0.0, 0.0, 30.0, 60.0, 20.0, 40.0)), "hollow" to mesh(box(0.0, 0.0, 0.0, 40.0, 40.0, 40.0) + box(5.0, 5.0, 5.0, 35.0, 35.0, 35.0, true) + box(12.0, 12.0, 12.0, 20.0, 20.0, 20.0)), "ring" to mesh(ring(30.0, 8.0, 90, 40)), "two" to mesh(box(0.0, 0.0, 0.0, 20.0, 20.0, 20.0) + box(10.0, 10.0, -5.0, 30.0, 30.0, 25.0)), "inside out" to mesh(box(0.0, 0.0, 0.0, 40.0, 30.0, 20.0, true)), "far" to mesh(box(1000.0, 2000.0, -500.0, 1040.0, 2030.0, -480.0))) }
    private val turns = listOf(Turn(), Turn.about(0, 90), Turn.about(1, 30).then(Turn.about(2, 45)), Turn.stretch(-1.0, 1.0, 1.0), Turn.about(0, 35).then(Turn.stretch(1.0, 2.0, 0.5)))

    @Test fun `both halves are closed and together as big as the model`() {
        for ((name, m) in shapes) for ((n, turn) in turns.withIndex()) for (axis in 0..2) for (part in listOf(0.1, 0.25, 0.5, 0.731)) {
            val what = "$name $n $axis $part"; val t = Turned.of(m, turn); val at = (t.high[axis] - t.low[axis]) * part; val (a, b) = Cutter.cut(m, null, t, axis, at); a!!; b!!
            assertEquals(what, 0, loose(a) + loose(b)); assertEquals(what, volume(m), volume(a) + volume(b), abs(volume(m)) * 1e-4 + 0.01)
            val low = Turned.of(a, turn); val high = Turned.of(b, turn); assertEquals(what, t.low[axis] + at, low.high[axis], 1e-3); assertEquals(what, t.low[axis] + at, high.low[axis], 1e-3); assertEquals(what, t.low[axis], low.low[axis], 1e-3)
        }
    }

    @Test fun `a cut along a face that is there takes it to one side`() {
        val m = shapes.getValue("tee"); val t = Turned.of(m, Turn())
        for ((at, low) in listOf(8.0 to 60.0 * 20 * 8, 30.0 to 60.0 * 20 * 8 + 20 * 20 * 22)) { val (a, b) = Cutter.cut(m, null, t, 2, at); assertEquals(low, volume(a!!), 0.01); assertEquals(volume(m) - low, volume(b!!), 0.01); assertEquals(0, loose(a) + loose(b)) }
        val (none, all) = Cutter.cut(m, null, t, 2, 0.0); assertNull(none); assertEquals(m.triangles, all!!.triangles); assertNull(Cutter.cut(m, null, t, 2, 20.0, high = false).second)
    }

    @Test fun `pins and their holes are part of closed halves`() {
        for ((n, turn) in turns.withIndex()) for (axis in 0..2) for (percent in listOf(100.0, 250.0)) for (loose in listOf(false, true)) for (name in listOf("box", "inside out", "ring")) {
            val m = shapes.getValue(name); val t = Turned.of(m, turn); val k = percent / 100; val high = (t.high[axis] - t.low[axis]) * k; val s = Slash(axis, high / 2); val what = "$name $n $axis $percent $loose"
            val pin = Pinning(m, t, percent, s, 3.0, 4.0, 0.15, loose); val at = pin.best(3); if (at.isEmpty()) { assertTrue(what, pin.short || name != "box" || n == 4); continue }
            for (i in at.indices) assertTrue(what, pin.fits(at[i], at.filterIndexed { j, _ -> j != i }))
            val pins = Pins(at, 3.0, 4.0, 0.15, loose); val (a, b) = Cutter.cut(m, null, t, axis, s.at / k, pins = pins, percent = percent); val (c, d) = Cutter.cut(m, null, t, axis, s.at / k)
            assertEquals(what, 0, loose(a!!) + loose(b!!)); val real = k * k * k * abs(turn.m.let { q -> q[0] * (q[4] * q[8] - q[5] * q[7]) - q[1] * (q[3] * q[8] - q[5] * q[6]) + q[2] * (q[3] * q[7] - q[4] * q[6]) }) * if (name == "inside out") -1 else 1
            val hole = PI * 1.65 * 1.65 * 4.4 * at.size; val solid = PI * 1.5 * 1.5 * 4.0 * at.size
            assertEquals(what, -hole, (volume(b) - volume(d!!)) * real, hole * 0.08); assertEquals(what, if (loose) -hole else solid, (volume(a) - volume(c!!)) * real, hole * 0.08)
        }
        val one = Pins(emptyList(), 4.0, 6.0, 0.15, true).one(); assertEquals(0, loose(one)); assertEquals(PI * 4 * 12, volume(one), 8.0)
        // Nowhere to put one in a thin wall, or in a half that is too low.
        val thin = mesh(box(0.0, 0.0, 0.0, 60.0, 4.0, 40.0)); assertTrue(Pinning(thin, Turned.of(thin, Turn()), 100.0, Slash(2, 20.0), 4.0, 6.0, 0.15, false).best(2).isEmpty())
        val flat = shapes.getValue("box"); assertTrue(Pinning(flat, Turned.of(flat, Turn()), 100.0, Slash(2, 17.0), 4.0, 6.0, 0.15, false).short)
        // Not where the model is hollow a little further up.
        val lid = mesh(box(0.0, 0.0, 0.0, 40.0, 40.0, 30.0) + box(4.0, 4.0, 12.0, 36.0, 36.0, 26.0, true)); assertFalse(Pinning(lid, Turned.of(lid, Turn()), 100.0, Slash(2, 10.0), 4.0, 6.0, 0.15, false).fits(20.0, 20.0))
    }

    /** How much of the model is painted with each mark or color. */
    private fun painted(m: Mesh, d: Drawn?): Map<Int, Double> { val out = HashMap<Int, Double>(); if (d != null) for (t in d.tone.indices) { val v = DoubleArray(9) { d.xyz.get(9 * t + it).toDouble() }; val u = DoubleArray(3) { v[3 + it] - v[it] }; val w = DoubleArray(3) { v[6 + it] - v[it] }
        out.merge(d.tone[t].toInt(), Math.sqrt((u[1] * w[2] - u[2] * w[1]).let { it * it } + (u[2] * w[0] - u[0] * w[2]).let { it * it } + (u[0] * w[1] - u[1] * w[0]).let { it * it }) / 2, Double::plus) }; return out }

    @Test fun `paint stays where it was`() {
        for (over in listOf(false, true)) {
            val xyz = box(0.0, 0.0, 0.0, 40.0, 30.0, 20.0).toFloatArray(); val at = if (over) doubleArrayOf(-1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 5.0, 6.0, 7.0) else Piece.HERE
            val r = java.util.Random(3); fun tree(deep: Int): String { if (deep == 0 || r.nextInt(4) == 0) { val f = r.nextInt(5); return if (f < 3) "048"[f].toString() else "C" + (f - 3) }; val n = 1 + r.nextInt(3); return "${"0123456789ABCDEF"[n or ((if (n == 3) 0 else r.nextInt(3)) shl 2)]}" + (0..n).joinToString("") { tree(deep - 1) } }
            val paint = Array<String?>(12) { tree(4).reversed() }; val piece = Piece(Role.Solid, 1, xyz, IntArray(36) { it }, paint, at); val make = Make(listOf(piece), listOf(1, 2, 3, 4))
            val f = ArrayList<Float>(); for (t in 0..11) for (k in 0..2) piece.point(3 * t + if (over && k > 0) 3 - k else k).toList().forEach { f += it.toFloat() }
            val plain = mesh(f); val hand = Surface(plain).Hand(null); hand.dab(0, doubleArrayOf(f[0].toDouble(), f[1].toDouble(), f[2].toDouble()), doubleArrayOf(0.0, 0.0, 1.0), 14.0, 0.4, 1); hand.dab(4, DoubleArray(3) { f[36 + it].toDouble() }, doubleArrayOf(0.0, 1.0, 0.0), 9.0, 0.4, 2)
            val marks = hand.marks(); val m = Mesh(plain.xyz, make); val t = Turned.of(m, Turn.about(2, 20))
            for (axis in 0..2) { val (a, b) = Cutter.cut(m, marks, t, axis, (t.high[axis] - t.low[axis]) * 0.4)
                val names = make.filaments; val was = painted(m, make.drawn).mapKeys { names[it.key] }; val now = HashMap<Int, Double>(); for (h in listOf(a!!, b!!)) { assertEquals(0, loose(h)); painted(h, (h.make ?: make.of(emptyList())).takeIf { h.make != null }?.drawn).forEach { (k, v) -> now.merge(h.make!!.filaments[k], v, Double::plus) } }
                val cap = painted(a, Drawn(a.xyz, ByteArray(a.triangles))).values.sum() + painted(b, Drawn(b.xyz, ByteArray(b.triangles))).values.sum() - painted(m, Drawn(m.xyz, ByteArray(m.triangles))).values.sum()
                for ((k, v) in was) assertEquals("$over $axis color $k", v + if (k == 1) cap else 0.0, now[k] ?: 0.0, v * 0.01 + 5)
                val old = painted(m, marks.drawn(m)); val new = listOf(a, b).map { painted(it, it.painted?.drawn(it)) }; for (k in 0..1) assertEquals("$over $axis mark $k", old[k] ?: 0.0, new.sumOf { it[k] ?: 0.0 }, 4.0) }
        }
    }

    @Test fun `a shape that cuts and one with several parts are cut as well`() {
        fun piece(role: Role, f: List<Float>, colour: Int = 1) = Piece(role, colour, f.toFloatArray(), IntArray(f.size / 3) { it }, null, Piece.HERE)
        val a = box(0.0, 0.0, 0.0, 30.0, 30.0, 20.0); val b = box(30.0, 0.0, 0.0, 60.0, 30.0, 10.0); val c = box(10.0, 10.0, -1.0, 20.0, 20.0, 5.0)
        val m = Mesh(mesh(a + b).xyz, Make(listOf(piece(Role.Solid, a), piece(Role.Solid, b, 2), piece(Role.Cut, c)), listOf(1, 2))); val t = Turned.of(m, Turn()); val (low, high) = Cutter.cut(m, null, t, 2, 12.0)
        assertEquals(3, low!!.make!!.pieces.size); assertNull(high!!.make); assertEquals(30.0 * 30 * 8, volume(high), 0.1)
        val pin = Pinning(m, t, 100.0, Slash(2, 3.0), 3.0, 3.0, 0.1, false); assertFalse(pin.fits(15.0, 15.0)); assertFalse(pin.fits(30.0, 5.0)); assertTrue(pin.fits(45.0, 15.0)); assertTrue(pin.fits(4.0, 25.0))
    }

    @Test fun `what is painted on a part of a triangle can be written again`() {
        // All in one color, or in none, takes no smaller triangles.
        assertNull(Regrow.paint("0", doubleArrayOf(0.1, 0.1, 0.5, 0.1, 0.1, 0.5), 10.0)); assertEquals("1C", Regrow.paint("1C", doubleArrayOf(0.1, 0.1, 0.5, 0.1, 0.1, 0.5), 10.0))
        assertEquals(setOf(0, 1), Paint.filaments(Regrow.paint("401", doubleArrayOf(0.0, 0.0, 1.0, 0.0, 0.0, 1.0), 40.0)!!))
    }

    @Test fun `the best side goes down`() {
        fun lies(m: Mesh, from: Turn): Triple<Double, Double, Double> { val t = LayFlat.of(m, from)?.let(from::then) ?: from; val x = Turned.of(m, t); return Triple(x.high[0] - x.low[0], x.high[1] - x.low[1], x.high[2] - x.low[2]) }
        val ell = mesh(box(0.0, 0.0, 0.0, 60.0, 20.0, 5.0) + box(0.0, 0.0, 5.0, 5.0, 20.0, 60.0)); val slab = mesh(box(0.0, 0.0, 0.0, 80.0, 50.0, 4.0))
        for (turn in listOf(Turn(), Turn.about(0, 90), Turn.about(1, 90), Turn.about(0, 180), Turn.about(1, 37).then(Turn.about(0, 20)))) { assertEquals(20.0, lies(ell, turn).third, 0.05); assertEquals(4.0, lies(slab, turn).third, 0.05) }
        // One that lies well is left alone, however it is turned on the bed.
        assertNull(LayFlat.of(slab, Turn.about(2, 30))); assertNull(LayFlat.of(ell, Turn.about(0, 90)))
        // A table stands on its top.
        val table = mesh(box(0.0, 0.0, 30.0, 60.0, 60.0, 34.0) + listOf(0.0 to 0.0, 54.0 to 0.0, 0.0 to 54.0, 54.0 to 54.0).flatMap { (x, y) -> box(x, y, 0.0, x + 6, y + 6, 30.0) })
        val down = LayFlat.of(table, Turn())!!; assertEquals(-1.0, down.m[8], 1e-6)
    }

    @Test fun `stretched and mirrored`() {
        val m = shapes.getValue("tee"); val t = Turned.of(m, Turn.about(2, 90).then(Turn.stretch(1.0, 1.5, 2.0))); assertEquals(listOf(20.0, 90.0, 80.0), List(3) { t.high[it] - t.low[it] }.map { Math.round(it * 1000) / 1000.0 })
        assertFalse(t.turn.rigid); assertFalse(t.turn.mirrored); assertTrue(Turn.stretch(-1.0, 1.0, 1.0).let { it.rigid && it.mirrored && it.upright }); assertTrue(Turn.about(1, 37).then(Turn.about(0, 20)).rigid)
        // A line of sight meets a stretched model where it is drawn, and sees the way its side really faces.
        val flat = mesh(box(0.0, 0.0, 0.0, 10.0, 10.0, 10.0)); val lean = Turned.of(flat, Turn.about(1, 45).then(Turn.stretch(1.0, 1.0, 3.0))); val n = flat.face(lean, 100.0, listOf(Spot(0.0, 0.0)), doubleArrayOf(3.0, 5.0, 200.0), doubleArrayOf(0.0, 0.0, -1.0))!!
        assertEquals(3.0, abs(n[0] / n[2]), 1e-3); assertTrue(n[2] > 0)
        for (turn in turns + Turn.stretch(1.0, -2.0, 1.0)) { val f = File.createTempFile("shape", ".stl"); m.write(f, Turned.of(m, turn), 100.0); val back = Mesh.read(f)!!; f.delete(); assertTrue(volume(back) > 0); val b = m.standing(Turned.of(m, turn), 100.0); assertEquals(abs(volume(b)), volume(back), 1.0) }
    }

    /** Runs only here: every model in the folder MODELS, cut in all directions. */
    @Test fun `real models`() {
        for (f in File(System.getenv("MODELS") ?: return).listFiles()!!.filter { it.extension == "stl" }.sorted()) {
            val m = Mesh.read(f)!!; val t = Turned.of(m, Turn()); val open = loose(m)
            for (axis in 0..2) for (part in listOf(0.2, 0.5, 0.8)) { val size = t.high[axis] - t.low[axis]; val began = System.nanoTime(); val pin = Pinning(m, t, 100.0, Slash(axis, size * part), 4.0, 5.0, 0.15, true); val at = pin.best(2); val mid = System.nanoTime()
                val (a, b) = Cutter.cut(m, null, t, axis, size * part, pins = Pins(at, 4.0, 5.0, 0.15, true)); val ms = (System.nanoTime() - mid) / 1000000; val (c, d) = Cutter.cut(m, null, t, axis, size * part)
                println("CUT ${f.name} $axis $part: ${m.triangles} open $open, now ${loose(a!!) + loose(b!!)}, volume %.1f of %.1f, ${at.size} pins ${(mid - began) / 1000000} ms, cut $ms ms".format(volume(c!!) + volume(d!!), volume(m))) }
            val began = System.nanoTime(); val l = LayFlat.of(m, Turn()); println("CUT ${f.name} lay flat ${l?.m?.map { "%.2f".format(it) }} ${(System.nanoTime() - began) / 1000000} ms"); val o = LayFlat.of(m, Turn.about(0, 110)); println("CUT ${f.name} from a tilt: up is ${o?.let { Turn.about(0, 110).then(it) }?.m?.drop(6)?.map { "%.2f".format(it) }}")
        }
    }
}
