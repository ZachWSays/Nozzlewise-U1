package app.printdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedTest {
    private fun printer(loaded: String, at: Long, colour: Int? = null) = Printer("x", "Creator Pro", "h", 7125, loaded = loaded, loadedColour = colour, loadedAt = at)
    private fun doc(p: Printer, more: String = "{}") = Shared.of(p, true, JSONObject(more))

    @Test fun `the newest change counts on both phones`() {
        val mine = printer("PETG", 200, 0xFF0000); val hers = printer("PLA", 100)
        val a = Shared.merge(doc(mine), doc(hers)); val b = Shared.merge(doc(hers), doc(mine)); assertTrue(Shared.same(a, b))
        assertNull(Shared.loaded(mine, a)); Shared.loaded(hers, a)!!.let { assertEquals("PETG", it.loaded); assertEquals(0xFF0000, it.loadedColour); assertEquals(200, it.loadedAt); assertNull(Shared.loaded(it, a)); assertTrue(Shared.same(Shared.merge(doc(it), a), a)) }
        // Taken off again: the other phone hears that too, and the colour goes with it.
        val none = mine.copy(loaded = "", loadedColour = null, loadedAt = 300); assertEquals("", Shared.loaded(mine, Shared.merge(doc(none), a))!!.loaded); assertNull(Shared.loaded(mine, Shared.merge(doc(none), a))!!.loadedColour)
    }
    @Test fun `what was there before gives way to the printer's`() {
        val old = printer("PLA", 0); assertEquals("PETG", Shared.loaded(old, Shared.merge(doc(old), doc(printer("PETG", 0))))!!.loaded)
        assertFalse(doc(printer("", 0)).has("loaded")); assertEquals("PLA", Shared.merge(doc(old), JSONObject()).getJSONObject("loaded").str("name")); assertFalse(Shared.of(old, false, JSONObject()).has("loaded"))
    }
    @Test fun `hardened nozzles go from one to the other, each by itself`() {
        fun of(p: Printer) = Shared.of(p, false, JSONObject())
        val plain = printer("", 0)
        // Marked before marks had a time: a computer that knows nothing takes them over, and says nothing of its own.
        val phone = plain.copy(hardened = setOf(0, 2)); assertFalse(of(plain).has("hardened")); val all = Shared.merge(of(plain), of(phone))
        assertNull(Shared.hardened(phone, all)); val pc = Shared.hardened(plain, all)!!; assertEquals(setOf(0, 2), pc.hardened); assertNull(Shared.hardened(pc, all)); assertTrue(Shared.same(Shared.merge(of(pc), all), all))
        // One off here and another on there, at the same time: both hold.
        val off = pc.harden(2, false); val on = phone.harden(3, true); val both = Shared.merge(of(off), Shared.merge(of(on), all))
        assertEquals(setOf(0, 3), Shared.hardened(on, both)!!.hardened); assertEquals(setOf(0, 3), Shared.hardened(off, both)!!.hardened)
        // The mark that was taken off doesn't come back from an old one.
        assertEquals(setOf(0, 3), Shared.hardened(phone, Shared.merge(of(phone), both))!!.hardened)
        // Something older than what is here changes nothing.
        assertNull(Shared.hardened(off, all)); assertEquals(off, Printer.from(JSONObject(off.toJson().toString())))
    }
    @Test fun `each nozzle and spool goes by itself`() {
        val a = JSONObject("""{"nozzles":{"0":{"filament":"A","at":5},"1":{"filament":"B","at":9}},"spools":{"U1":{"PLA|1.5":{"filament":"A","at":1}}}}"""); val b = JSONObject("""{"nozzles":{"0":{"filament":"C","at":7},"3":{"filament":"D","at":2}},"later":{"x":1}}""")
        val m = Shared.merge(a, b); fun at(n: String) = m.getJSONObject("nozzles").getJSONObject(n).str("filament")
        assertEquals(listOf("C", "B", "D"), listOf("0", "1", "3").map(::at)); assertTrue(m.has("later")); assertTrue(m.getJSONObject("spools").getJSONObject("U1").has("PLA|1.5")); assertFalse(m.has("v")); assertFalse(m.getJSONObject("nozzles").has("v"))
        assertTrue(Shared.same(m, Shared.merge(m, JSONObject(m.toString())))); assertFalse(Shared.same(m, a))
    }
    @Test fun `a change is later than what it replaces, even with a clock behind`() { val ahead = System.currentTimeMillis() + 9_000_000; assertEquals(ahead + 1, Shared.now(ahead)); assertTrue(Shared.now(0) > 1_700_000_000_000); assertFalse(Shared.readable(JSONObject("""{"v":2}"""))); assertTrue(Shared.readable(JSONObject())) }
    @Test fun `a printer keeps the time over a restart`() { val p = printer("PETG", 1_798_000_000_123, 5); assertEquals(p, Printer.from(JSONObject(p.toJson().toString()))); assertFalse("." in Shared.bodyKey("U1 0.4")) }
}
