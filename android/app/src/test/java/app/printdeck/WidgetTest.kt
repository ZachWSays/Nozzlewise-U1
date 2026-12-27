package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetTest {
    private val u1 = Printer("u", "U1", "h", 7125)
    @Test fun `a printer on the home screen`() {
        val busy = PrinterState(u1, Link.Online, Snapshot(phase = Phase.Printing, filename = "box.gcode", progress = 0.437))
        val t = Tile.of(listOf(busy), emptyList()).single(); assertEquals(43, t.progress); assertEquals("43%", t.line); assertEquals(fileTitle("box.gcode"), t.file); assertEquals(t, Tile.from(t.toJson()))
        assertEquals("nothing known yet, so what it was stays", t.copy(name = "New name"), Tile.of(listOf(PrinterState(u1.copy(name = "New name"))), listOf(t)).single())
        val off = Tile.of(listOf(busy.copy(link = Link.Offline)), listOf(t)).single(); assertEquals(null, off.progress); assertEquals("", off.file); assertEquals("Can't be reached", off.line); assertEquals(off, Tile.from(off.toJson()))
        assertEquals("Connecting", Tile.of(listOf(PrinterState(u1)), emptyList()).single().line); assertEquals(emptyList<Tile>(), Tile.of(emptyList(), listOf(t)))
    }
}
