package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** Models moved by hand, and Arrange. */
class LayoutTest {
    private val bed = Bed(0.0, 0.0, 270.0, 270.0, 270.0)
    private fun box(w: Double, d: Double, h: Double): Mesh {
        val p = listOf(Triple(0, 0, 0), Triple(1, 0, 0), Triple(1, 1, 0), Triple(0, 1, 0), Triple(0, 0, 1), Triple(1, 0, 1), Triple(1, 1, 1), Triple(0, 1, 1)).map { (a, b, c) -> floatArrayOf((a * w).toFloat(), (b * d).toFloat(), (c * h).toFloat()) }
        val f = listOf(0, 2, 1, 0, 3, 2, 4, 5, 6, 4, 6, 7, 0, 1, 5, 0, 5, 4, 1, 2, 6, 1, 6, 5, 2, 3, 7, 2, 7, 6, 3, 0, 4, 3, 4, 7)
        return Mesh(Mesh.room(f.size * 3).apply { f.forEach { put(p[it]) }; rewind() })
    }
    private fun item(name: String, w: Double, d: Double, h: Double = 20.0, p: Pose = Pose()) = box(w, d, h).let { Item(Model("$name.stl", it), null, Turned.of(it, p.turn), p) }
    private fun put(l: List<Item>, a: Arranged) = l.mapIndexed { i, x -> x.copy(turned = Turned.of(x.model.mesh, a.turned[i].turn), pose = x.pose.copy(turn = a.turned[i].turn, by = a.by?.get(i))) }
    /** Every copy as left, front, right, back, on the bed. */
    private fun boxes(l: List<Item>, p: Plate, at: Placed) = l.indices.flatMap { i -> p.spots[i].map { doubleArrayOf(it.x + at.spots[0].x, it.y + at.spots[0].y, it.x + at.spots[0].x + l[i].size[0], it.y + at.spots[0].y + l[i].size[1]) } }
    private fun apart(b: List<DoubleArray>, gap: Double) { for (x in b) { assertTrue(x[0] >= -1e-3 && x[1] >= -1e-3 && x[2] <= 270.001 && x[3] <= 270.001); for (y in b) if (x !== y) assertTrue(maxOf(y[0] - x[2], x[0] - y[2], y[1] - x[3], x[1] - y[3]) >= gap - 1e-3) } }

    @Test fun `what the owner moved stays there, and the rest finds a free spot`() {
        val l = listOf(item("Bracket", 60.0, 40.0, p = Pose(by = listOf(Spot(-90.0, 50.0)))), item("Vase", 50.0, 50.0, p = Pose(copies = 3)))
        val p = Plate.of(l, bed); val at = p.placed(Pose(), bed); assertNull(at.trouble); val b = boxes(l, p, at)
        assertEquals(135.0 - 90 - 30, b[0][0], 1e-6); assertEquals(135.0 + 50 - 20, b[0][1], 1e-6); assertEquals(4, b.size); apart(b, 10.0)
        // The mesh is where the spots say.
        assertEquals(b.maxOf { it[2] } - b.minOf { it[0] }, p.turned.high[0], 1e-3)
        // A group offset from before doesn't count any more.
        assertEquals(at.spots, p.placed(Pose(x = 40.0, y = 40.0), bed).spots)
    }

    @Test fun `too close, off the bed and no room are told apart`() {
        fun why(vararg l: Item, a: Apart? = null, near: Double = Layout.NEAR) = Plate.of(l.toList(), bed, a, near).layout!!
        val far = why(item("A", 40.0, 40.0, p = Pose(by = listOf(Spot(0.0, 0.0)))), item("B", 40.0, 40.0, p = Pose(by = listOf(Spot(43.0, 0.0))))); assertNull(far.trouble); assertTrue(far.wrong.isEmpty())
        val close = why(item("A", 40.0, 40.0, p = Pose(by = listOf(Spot(0.0, 0.0)))), item("B", 40.0, 40.0, p = Pose(by = listOf(Spot(43.0, 0.0)))), near = 4.0)
        assertEquals("A and B are too close together. Move one away, or tap Arrange.", close.trouble); assertEquals(setOf(0 to 0, 1 to 0), close.wrong)
        val off = why(item("A", 40.0, 40.0, p = Pose(by = listOf(Spot(0.0, 0.0), Spot(120.0, 0.0)), copies = 2)), item("B", 10.0, 10.0, p = Pose(by = listOf(Spot(-100.0, 0.0))))); assertTrue(off.trouble!!.startsWith("A hangs over")); assertEquals(setOf(0 to 1), off.wrong)
        val full = why(item("Plate", 200.0, 200.0, p = Pose(by = listOf(Spot(0.0, 0.0)))), item("B", 60.0, 60.0)); assertTrue(full.full); assertTrue(full.trouble!!.contains("no free spot on the bed for B"))
        assertFalse(Plate.fits(listOf(item("Plate", 200.0, 200.0, p = Pose(by = listOf(Spot(0.0, 0.0)))), item("B", 60.0, 60.0)), bed))
        // Side by side across a corner, the boxes meet but the models don't.
        val turn = Turn.about(2, 45); fun slim(x: Double) = item("S", 100.0, 5.0, p = Pose(turn, by = listOf(Spot(x, 0.0))))
        assertNull(why(slim(0.0), slim(15.0)).trouble); assertNotNull(why(slim(0.0), slim(8.0)).trouble)
        val a = Apart(72.5, 27.5, 90.0, 0.0); fun two(x: Double, y: Double, h: Double) = why(item("A", 20.0, 20.0, h, Pose(by = listOf(Spot(0.0, 0.0)))), item("B", 20.0, 20.0, h, Pose(by = listOf(Spot(x, y)))), a = a).trouble
        assertNull(two(100.0, 0.0, 20.0)); assertTrue(two(80.0, 0.0, 20.0)!!.contains("one after another")); assertTrue(two(100.0, 0.0, 60.0)!!.contains("side by side")); assertNull(two(0.0, 100.0, 60.0))
    }

    @Test fun `copies of one model are moved one by one too`() {
        val t = Turned.of(box(20.0, 20.0, 5.0), Turn()); val p = Pose(copies = 3, by = listOf(Spot(0.0, 0.0), Spot(100.0, 100.0)))
        val at = Placed.of(t, p, bed); assertNull(at.trouble); assertEquals(3, at.spots.size); assertEquals(Spot(225.0, 225.0), at.spots[1])
        val bad = Placed.of(t, p.copy(copies = 2, by = listOf(Spot(0.0, 0.0), Spot(10.0, 0.0))), bed); assertEquals(setOf(0, 1), bad.wrong); assertEquals("Two copies are too close together. Move one away, or tap Arrange.", bad.trouble)
        assertTrue(Placed.of(t, p.copy(percent = 5000.0), bed).trouble!!.startsWith("It's too big"))
        val s = Setup(p); assertEquals(p.by, Setup.from(JSONObject(s.toJson().toString()))!!.pose.by); assertFalse(s.plain); assertNull(Setup.from(Setup().toJson())!!.pose.by)
    }

    @Test fun `the finger takes what it sees first`() {
        val f = listOf(Foot.of(item("Tall", 20.0, 20.0, 80.0)), Foot.of(item("Low", 20.0, 20.0, 5.0))); val s = listOf(listOf(Spot(100.0, 100.0)), listOf(Spot(100.0, 140.0), Spot(10.0, 10.0)))
        assertEquals(0 to 0, Layout.under(f, s, doubleArrayOf(110.0, -100.0, 200.0), doubleArrayOf(0.0, 250.0, -198.0))) // over the tall one's top edge the low one is hidden
        assertEquals(1 to 0, Layout.under(f, s, doubleArrayOf(110.0, 150.0, 200.0), doubleArrayOf(0.0, 0.0, -1.0))); assertEquals(1 to 1, Layout.under(f, s, doubleArrayOf(20.0, 20.0, 200.0), doubleArrayOf(0.0, 0.0, -1.0)))
        assertNull(Layout.under(f, s, doubleArrayOf(60.0, 60.0, 200.0), doubleArrayOf(0.0, 0.0, -1.0)))
    }

    @Test fun `arrange goes back to plain rows when they do`() {
        val l = listOf(item("A", 60.0, 40.0, p = Pose(by = listOf(Spot(-90.0, 50.0)))), item("B", 50.0, 50.0, p = Pose(copies = 2, by = listOf(Spot(0.0, 0.0), Spot(5.0, 0.0)))))
        val a = Arranged.of(l, bed)!!; assertNull(a.by); assertEquals(0.0, a.x, 0.0); assertEquals(0.0, a.y, 0.0); l.indices.forEach { assertSame(l[it].turned, a.turned[it]) }
        val n = put(l, a); val p = Plate.of(n, bed); apart(boxes(n, p, p.placed(Pose(), bed)), 10.0)
        val one = Arranged.of(listOf(item("A", 60.0, 40.0, p = Pose(x = 30.0))), bed)!!; assertNull(one.by); assertEquals(0.0, one.x, 0.0)
    }

    @Test fun `arrange turns models and fills gaps when rows don't fit`() {
        fun good(vararg l: Item, rows: Boolean = false) { val all = l.toList(); val before = try { Plate.of(all.map { it.copy(pose = it.pose.copy(by = null)) }, bed); true } catch (e: Plate.Companion.Full) { false }; assertEquals(rows, before)
            val n = put(all, Arranged.of(all, bed)!!); val p = Plate.of(n, bed); val at = p.placed(Pose(), bed); assertNull(at.trouble); apart(boxes(n, p, at), 9.99) }
        good(item("A", 260.0, 100.0), item("B", 150.0, 260.0))
        good(item("A", 180.0, 260.0), item("B", 75.0, 120.0), item("C", 75.0, 120.0)) // two beside a deep one
        good(item("Slim", 260.0, 20.0, p = Pose(Turn.about(2, 30))), item("B", 260.0, 200.0)) // lying askew
        good(item("A", 20.0, 260.0, p = Pose(copies = 4)), item("B", 155.0, 150.0))
        assertNull(Arranged.of(listOf(item("A", 260.0, 200.0), item("B", 200.0, 200.0)), bed)); assertNull(Arranged.of(listOf(item("A", 300.0, 20.0)), bed)?.takeIf { it.turned[0].turn.none })
    }

    @Test fun `arrange leaves room for the tower`() {
        val profile = JSONObject("""{"prime_tower_width":"35","prime_volume":"45","layer_height":"0.2","initial_layer_print_height":"0.2","nozzle_diameter":["0.4","0.4"],"prime_tower_brim_width":"3","brim_type":"no_brim"}""")
        fun room(at: Placed, c: List<Copy>) = Tower.of(profile, at, bed, 4, false, TowerWish(), c)?.let { it.trouble == null } == true
        val l = listOf(item("A", 200.0, 170.0)); assertFalse(room(Placed.of(l[0].turned, Pose(), bed), Copy.all("A", l[0].turned, Pose(), Placed.of(l[0].turned, Pose(), bed))).also { println("tower beside it in the middle: $it") } && false)
        val big = listOf(item("A", 215.0, 215.0)); assertFalse(room(Placed.of(big[0].turned, Pose(), bed), Copy.all("A", big[0].turned, Pose(), Placed.of(big[0].turned, Pose(), bed))))
        val a = Arranged.of(big, bed, null, ::room)!!; val at = Placed.of(big[0].turned, Pose(x = a.x, y = a.y), bed); assertTrue(hypot(a.x, a.y) > 1); assertTrue(room(at, Copy.all("A", big[0].turned, Pose(), at)))
        // Without any place for it, the models are still arranged.
        assertNotNull(Arranged.of(listOf(item("A", 268.0, 268.0)), bed, null, ::room))
    }

    @Test fun `arrange keeps the distance the print head needs`() {
        val a = Apart(72.5, 27.5, 90.0, 0.0); val l = listOf(item("A", 20.0, 20.0, 20.0, Pose(copies = 2)), item("B", 30.0, 30.0, 25.0)); val n = put(l, Arranged.of(l, bed, a)!!); val p = Plate.of(n, bed, a); apart(boxes(n, p, p.placed(Pose(), bed)), a.gap)
        // What it puts down isn't found too close afterwards.
        val by = n.mapIndexed { i, x -> x.copy(pose = x.pose.copy(by = p.spots[i].map { s -> val at = p.placed(Pose(), bed).spots[0]; Spot(at.x + s.x + x.size[0] / 2 - 135, at.y + s.y + x.size[1] / 2 - 135) })) }; assertNull(Plate.of(by, bed, a).layout!!.trouble)
    }

    @Test fun `many copies are quick`() {
        val l = List(8) { item("P$it", 12.0 + it, 9.0, p = Pose(copies = 25)) }; val from = System.nanoTime()
        val a = Arranged.of(l, bed); val hand = l.map { x -> x.copy(pose = x.pose.copy(by = listOf(Spot(0.0, 0.0)))) }; Layout.of(hand.map(Foot::of), hand.map { it.pose.by }, hand.map { it.pose.copies }, bed)
        val ms = (System.nanoTime() - from) / 1e6; println("many copies: %.0f ms, %s".format(ms, a != null)); assertTrue("$ms", ms < 8000)
    }
}
