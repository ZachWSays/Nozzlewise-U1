package app.printdeck

import org.junit.Assert.assertEquals
import org.junit.Test

class SizingTest {
    @Test fun `the desktop's dots per inch become a size`() {
        assertEquals(listOf(100, 200, 150, 110, 100, 400, 100), listOf(96.0, 192.0, 144.0, 105.6, 72.0, 960.0, null).map { Sizing.percent(it) })
    }
    @Test fun `the screen's resources are read`() {
        assertEquals(144.0, Sizing.resource("Xft.antialias:\t1\nXft.dpi:\t144\nXft.rgba:\tnone"))
        assertEquals(null, Sizing.resource("Xcursor.size:\t24")); assertEquals(null, Sizing.resource(null)); assertEquals(null, Sizing.resource("Xft.dpi:\tlots"))
    }
}
