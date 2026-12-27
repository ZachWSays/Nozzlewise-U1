package app.printdeck

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTest {
    /** Whatever is picked, nobody can end up unable to read the screen that would undo it. */
    @Test fun `any mix of colours stays readable`() {
        val r = java.util.Random(7)
        val edge = listOf(null, 0x000000, 0xFFFFFF, 0x777777, 0xFF0000, 0xFFFF00, 0x0000FF)
        fun any() = if (r.nextBoolean()) edge[r.nextInt(edge.size)] else r.nextInt(0x1000000)
        repeat(20_000) {
            val k = Look(any(), any(), any(), any()); val p = Palette.of(k, r.nextBoolean())
            fun ok(a: Int, b: Int, min: Double, what: String) = assertTrue("$what ${Tint.contrast(a, b)} for $k", Tint.contrast(a, b) >= min)
            ok(p.onBox, p.box, 4.4, "text on box"); ok(p.onBox, p.raised, 3.9, "text on dialog"); ok(p.onBackground, p.background, 4.4, "text on page")
            ok(p.quiet, p.box, 4.4, "quiet on box"); ok(p.quietOnBackground, p.background, 4.4, "quiet on page"); ok(p.accent, p.box, 2.9, "accent on box")
            ok(p.onAccent, p.accent, 4.4, "button text"); ok(p.onSoft, p.soft, 4.4, "tonal button text")
        }
    }
    @Test fun `readable picks are left alone and bad ones reported`() {
        Look.THEMES.forEach { (n, k) -> val p = Palette.of(k, true); assertEquals(n, emptyList<String>(), p.shifted); k.text?.let { assertEquals(it, p.onBox) }; k.accent?.let { assertEquals(it, p.accent) } }
        assertEquals(listOf("text", "accent"), Palette.of(Look(text = 0x101010, background = 0, box = 0x111111, accent = 0x111111), true).shifted)
        assertEquals(0x1E1429, Palette.of(Look(), true).background); assertEquals(0xF1ECF6, Palette.of(Look(), false).background)
    }
    @Test fun `Material brings the phone's lettering and gives yours back`() {
        val t = Look.THEMES.toMap(); val dark = t.getValue("Material dark"); val light = t.getValue("Material light"); assertEquals(2, Look.THEMES.count { it.second.material })
        assertFalse(Palette.of(dark, false).boxLight); assertTrue(Palette.of(light, true).backgroundLight)
        for (mine in listOf("barlow", "nunito", "phone")) { val on = Look(font = mine).wear(dark).wear(light); assertEquals("phone", on.font); assertEquals(Look(font = mine), on.wear(Look())); assertEquals(mine, on.wear(t.getValue("Seventies")).wear(Look()).font) }
    }
    @Test fun `text is readable on any picture of one's own`() {
        for ((n, t) in Look.THEMES) for (dark in listOf(true, false)) for ((lo, hi) in listOf(0 to 0xFFFFFF, 0xF0F0F0 to 0xFFFFFF, 0 to 0x101010, 0x2040FF to 0xFFFF00, 0x707070 to 0x909090)) {
            val k = t.copy(picture = Picture("background-1.webp", lo, hi, fade = 0)); val p = Palette.of(k, dark); val worst = k.behind(p.background)!!
            assertTrue("$n ${Tint.hex(worst)}", Tint.contrast(p.onBackground, worst) >= 4.5 && Tint.contrast(p.quietOnBackground, worst) >= 4.5 && Tint.contrast(p.accentOnBackground, worst) >= 3.0)
            assertEquals(Palette.of(t, dark).onBox, p.onBox)
        }
        val dim = Picture("background-1.webp", 0, 0x303030, fade = 10); assertEquals(0, dim.least(0)); assertEquals(10, dim.faded(0))
    }
    @Test fun `a picture is placed, moved and resized`() {
        val p = Picture("background-1.webp", 0, 0xFFFFFF)
        assertEquals(Picture.Spot(-500f, 0f, 2000f, 2000f), p.place(1000f, 2000f, 500, 500)); assertEquals(0.5f, Picture.whole(1000f, 2000f, 500, 500), 1e-6f)
        val right = p.moved(1000f, 2000f, 500, 500, 9999f, 50f, 1f); assertEquals(0f, right.place(1000f, 2000f, 500, 500).left, 1e-3f); assertEquals(0f, right.place(1000f, 2000f, 500, 500).top, 1e-3f)
        assertEquals(-10f, right.moved(1000f, 2000f, 500, 500, -10f, 0f, 1f).place(1000f, 2000f, 500, 500).left, 1e-2f)
        val big = p.moved(1000f, 2000f, 500, 500, 0f, 0f, 2f, 100f, 300f).place(1000f, 2000f, 500, 500); assertEquals(100 - 600 * 2f, big.left, 1e-2f); assertEquals(300 - 300 * 2f, big.top, 1e-2f) // what is under the fingers stays there
        val all = p.moved(1000f, 2000f, 500, 500, 0f, -9999f, 0.01f); assertEquals(Picture.Spot(0f, 0f, 1000f, 1000f), all.place(1000f, 2000f, 500, 500)); assertEquals(Picture.MOST, p.moved(1f, 1f, 5, 5, 0f, 0f, 99f).zoom)
    }
    @Test fun `a picture is kept, and steps aside for a theme that has its own`() {
        val k = Look(picture = Picture("background-12.webp", 0x101112, 0xF0F1F2, false, 1.5f, 0.25f, 0.75f, 44)); assertEquals(k, Look.from(JSONObject(k.toJson().toString())))
        assertNull(Picture.from(JSONObject("""{"file":"../shared_prefs/x.xml"}"""))); val on = k.copy(picture = k.picture!!.copy(on = true)); val t = Look.THEMES.toMap()
        assertTrue(on.wear(t.getValue("Black")).picture!!.on); assertFalse(on.wear(t.getValue("Glass")).picture!!.on); assertEquals(Glass.SHINE, on.wear(t.getValue("Glass")).behind(Glass.NIGHT))
    }
    @Test fun `choices survive saving`() {
        val k = Look(0, 0xFFFFFF, null, 0x123456, "mono", 7, false)
        assertEquals(k, Look.from(JSONObject(k.toJson().toString()))); assertEquals(Look(), Look.from(JSONObject()))
        assertEquals(Look.MAX_CORNER, Look.from(JSONObject("""{"corner":900}""")).corner)
    }
    @Test fun `colour codes`() {
        assertEquals(0xFF8800, Tint.parse("#ff8800")); assertEquals(0xFF8800, Tint.parse("F80")); assertNull(Tint.parse("#12345")); assertNull(Tint.parse("zzzzzz")); assertEquals("#00000A", Tint.hex(10))
    }

    @Test fun `text is readable everywhere on the Vice sunset`() {
        val look = Look.THEMES.toMap().getValue("Vice"); val p = Palette.of(look, true); assertTrue(look.vice); assertFalse(look.copy(background = 0x170B37).vice); assertEquals(1, Look.THEMES.count { it.second.vice })
        for (c in Vice.scene) { assertTrue(Tint.hex(c), Tint.luminance(c) <= Tint.luminance(Vice.SUN) + 1e-9); assertTrue(Tint.hex(c), Tint.contrast(p.onBackground, c) >= 4.5 && Tint.contrast(p.quietOnBackground, c) >= 4.5 && Tint.contrast(p.accentOnBackground, c) >= 3.0) }
        assertEquals(emptyList<String>(), p.shifted)
    }

    @Test fun `text is readable everywhere on the Seventies waves`() {
        val look = Look.THEMES.toMap().getValue("Seventies"); val p = Palette.of(look, true); assertTrue(look.seventies); assertEquals(1, Look.THEMES.count { it.second.seventies })
        for (c in Seventies.scene) assertTrue(Tint.hex(c), Tint.luminance(c) <= Tint.luminance(Seventies.ORANGE) + 1e-9 && Tint.contrast(p.onBackground, c) >= 4.5 && Tint.contrast(p.quietOnBackground, c) >= 4.5 && Tint.contrast(p.accentOnBackground, c) >= 3.0)
        assertEquals(emptyList<String>(), p.shifted)
    }
    @Test fun `the Seventies lettering comes and goes with its theme`() {
        val t = Look.THEMES.toMap(); val seventies = t.getValue("Seventies"); val black = t.getValue("Black"); val mine = Look(font = "nunito", corner = 8)
        val on = mine.wear(seventies); assertEquals("groovy", on.font); assertEquals(on, Look.from(JSONObject(on.toJson().toString()))); assertEquals(on, on.wear(seventies))
        assertEquals("nunito", on.wear(black).font); assertEquals(mine, on.wear(Look())); assertEquals("mono", on.copy(font = "mono").wear(black).font)
        assertEquals("nunito", mine.wear(black).font); assertEquals("barlow", Look().wear(seventies).wear(t.getValue("Vice")).font)
    }

    @Test fun `text is readable on and through the Glass theme`() {
        val look = Look.THEMES.toMap().getValue("Glass"); val p = Palette.of(look, true); assertTrue(look.glass); assertEquals(1, Look.THEMES.count { it.second.glass })
        for (c in Glass.scene) {
            assertTrue(Tint.hex(c), Tint.luminance(c) <= Tint.luminance(Glass.SHINE) + 1e-9 && Tint.contrast(p.onBackground, c) >= 4.5 && Tint.contrast(p.quietOnBackground, c) >= 4.5 && Tint.contrast(p.accentOnBackground, c) >= 3.0)
            val seen = Glass.through(c, p.box); assertTrue(Tint.hex(seen), Tint.contrast(p.onBox, seen) >= 4.5 && Tint.contrast(p.quiet, seen) >= 4.5 && Tint.contrast(p.accent, seen) >= 3.0)
        }
        for (fill in listOf(p.soft, 0x8C1D22)) assertTrue(Tint.contrast(p.onSoft, Tint.mix(fill, 0xFFFFFF, Glass.GLOSS)) >= 4.5) // a chosen box and the quieter buttons
        assertEquals(emptyList<String>(), p.shifted)
    }

    @Test fun `text is readable everywhere on the Island`() {
        val look = Look.THEMES.toMap().getValue("Island"); assertTrue(look.island); assertEquals(1, Look.THEMES.count { it.second.island })
        for (dark in listOf(true, false)) { val p = Palette.of(look, dark); assertTrue(p.boxLight && p.backgroundLight); assertEquals(emptyList<String>(), p.shifted)
            for (c in Island.scene) assertTrue(Tint.hex(c), Tint.luminance(c) >= Tint.luminance(Island.LEAF) - 1e-9 && Tint.contrast(p.onBackground, c) >= 4.5 && Tint.contrast(p.quietOnBackground, c) >= 4.5 && Tint.contrast(p.accentOnBackground, c) >= 3.0) }
        val seventies = Look.THEMES.toMap().getValue("Seventies"); val both = Look(font = "nunito").wear(seventies).wear(look)
        assertEquals("cosy", both.font); assertEquals("nunito", both.oldFont); assertEquals(Look(font = "nunito"), both.wear(Look()))
    }


    @Test fun `text is readable in the arcade and the fairy village`() {
        for ((name, scene, top) in listOf(Triple("Arcade", Arcade.scene, Arcade.YELLOW), Triple("Quest", Quest.scene, Quest.GOLD))) {
            val look = Look.THEMES.toMap().getValue(name); val p = Palette.of(look, true); assertEquals(top, look.limit)
            for (c in scene) assertTrue(name + Tint.hex(c), Tint.luminance(c) <= Tint.luminance(top) + 1e-9 && Tint.contrast(p.onBackground, c) >= 4.5 && Tint.contrast(p.quietOnBackground, c) >= 4.5 && Tint.contrast(p.accentOnBackground, c) >= 3.0)
            assertEquals(name, emptyList<String>(), p.shifted); assertEquals(Look(), Look().wear(look).wear(Look()))
        }
        assertEquals(1, Look.THEMES.count { it.second.arcade }); assertEquals(1, Look.THEMES.count { it.second.quest })
        assertEquals("legend", Look().wear(Look.THEMES.toMap().getValue("Arcade")).wear(Look.THEMES.toMap().getValue("Quest")).font)
    }
}
