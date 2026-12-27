package app.printdeck

import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** How the app looks. A colour left null is automatic. Colours are 0xRRGGBB. */
data class Look(
    val text: Int? = null, val background: Int? = null, val box: Int? = null, val accent: Int? = null,
    val font: String = "barlow", val corner: Int = 20, val logo: Boolean = true,
    /** The font to go back to when a theme that brings its own is taken off. */
    val oldFont: String? = null,
    val picture: Picture? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("font", font).put("corner", corner).put("logo", logo).apply {
        text?.let { put("text", it) }; background?.let { put("background", it) }; box?.let { put("box", it) }; accent?.let { put("accent", it) }; oldFont?.let { put("oldFont", it) }; picture?.let { put("picture", it.toJson()) }
    }
    /** With this background comes a sunset. Another background, however close, is plain. */
    val vice get() = background == Vice.SKY
    /** Likewise for the lava lamp. */
    val seventies get() = background == Seventies.BROWN
    /** And for see-through boxes over streaks of light. */
    val glass get() = background == Glass.NIGHT
    /** And for the island. */
    val island get() = background == Island.SKY
    /** And for the cat. */
    val bean get() = background == Bean.NIGHT
    /** And for the old game. */
    val arcade get() = background == Arcade.NIGHT
    /** And for the fairy village. */
    val quest get() = background == Quest.NIGHT
    /** Not a picture but Google's own Material look: its buttons are fully rounded, and it reads in the phone's lettering. */
    val material get() = background == Material.DARK || background == Material.LIGHT
    /** Where a theme draws a picture behind the page: the colour in it that is hardest to read on, the brightest or, under dark text, the darkest. */
    val limit get() = when { vice -> Vice.SUN; seventies -> Seventies.ORANGE; glass -> Glass.SHINE; island -> Island.LEAF; bean -> Bean.FUR; arcade -> Arcade.YELLOW; quest -> Quest.GOLD; else -> null }
    /** The same for whatever is behind a page of colour [bg], a picture of one's own included. */
    fun behind(bg: Int) = picture?.takeIf { it.on }?.worst(bg) ?: limit
    /** The lettering that a theme brings along. */
    private val ownFont get() = when { seventies -> Seventies.FONT; island || bean -> Island.FONT; arcade -> Arcade.FONT; quest -> Quest.FONT; material -> Material.FONT; else -> null }
    /** This look in the colours of [t]. A theme's own lettering comes and goes with it, unless another font was picked since. A theme with a picture shows that one instead of yours. */
    fun wear(t: Look): Look = copy(text = t.text, background = t.background, box = t.box, accent = t.accent, picture = if (t.limit != null) picture?.copy(on = false) else picture).let {
        if (t.ownFont == ownFont) return it
        val mine = if (font == ownFont) oldFont ?: "barlow" else font
        it.copy(font = t.ownFont ?: mine, oldFont = mine.takeIf { t.ownFont != null })
    }
    val plain get() = text == null && background == null && box == null && accent == null
    fun sameColors(o: Look) = text == o.text && background == o.background && box == o.box && accent == o.accent

    companion object {
        const val MAX_CORNER = 36
        fun from(o: JSONObject): Look {
            fun c(k: String) = if (o.has(k)) o.optInt(k) and 0xFFFFFF else null
            return Look(c("text"), c("background"), c("box"), c("accent"), o.optString("font", "barlow"), o.optInt("corner", 20).coerceIn(0, MAX_CORNER), o.optBoolean("logo", true), o.optString("oldFont").ifEmpty { null }, o.optJSONObject("picture")?.let(Picture::from))
        }
        val THEMES = listOf(
            // the ones that draw a picture come first
            "Vice" to Look(0xFFF1FB, Vice.SKY, 0x2A1652, Vice.PINK),
            "Seventies" to Look(0xFFF6E6, Seventies.BROWN, 0x2A1B16, Seventies.YELLOW),
            "Glass" to Look(0xFFFFFF, Glass.NIGHT, 0x0A2C56, 0x9ADBFF),
            "Island" to Look(0x4E3A2A, Island.SKY, 0xFFFAE8, 0x197A6B),
            *EXTRA.toTypedArray(),
            "Arcade" to Look(0xF6F5FF, Arcade.NIGHT, 0x1A1A3C, 0x55F0B0),
            "Quest" to Look(0xFAF3DE, Quest.NIGHT, 0x16342D, 0xF2CC58),
            "Original" to Look(),
            "Graphite" to Look(0xECEEF0, 0x17191C, 0x24282D, 0x6FB7FF),
            "Black" to Look(0xF2F2F2, 0x000000, 0x161616, 0xFF9F43),
            "Workshop" to Look(0xE8F2EC, 0x12201B, 0x1D3029, 0xF2C14E),
            "Blueprint" to Look(0xEAF2FF, 0x10294A, 0x1A3A64, 0xFFD166),
            "Daylight" to Look(0x1D2321, 0xE9EDEB, 0xFFFFFF, 0x0B6E4F),
            "Material dark" to Look(0xE6E0E9, Material.DARK, 0x211F26, 0xD0BCFF),
            "Material light" to Look(0x1D1B20, Material.LIGHT, 0xF3EDF7, 0x6750A4),
        )
    }
}

/** The pages of Material Design 3's standard colours, dark and light. The rest of them come with Compose. */
object Material { const val FONT = "phone"; const val DARK = 0x141218; const val LIGHT = 0xFEF7FF }

/** The colours of the Vice theme's sunset, dim enough that text can stand on them. [SUN] is the brightest. */
object Vice {
    const val SKY = 0x170B36; const val DUSK = 0x3A1460; const val GLOW = 0x85265F
    const val SUN = 0xBC4A1A; const val MID_SUN = 0xB0405A; const val LOW_SUN = 0x9A2A78; const val HORIZON = 0xB04420
    const val SEA = 0x1A2B66; const val DEEP = 0x0B0F33; const val WAVE = 0x1B6F7C; const val PALM = 0x0C0524
    const val PINK = 0xFF5CAB; const val VIOLET = 0x8A6BFF; const val CYAN = 0x3FE0E8; const val ORANGE = 0xFF9A3D
    val scene = listOf(SKY, DUSK, GLOW, HORIZON, SUN, MID_SUN, LOW_SUN, SEA, DEEP, WAVE, PALM)
}

/** The colours of the Seventies theme. Those on the page are dimmed until text can stand on them, [ORANGE] being the brightest; [edge] has them in full. */
object Seventies {
    const val FONT = "groovy"
    const val BROWN = 0x412E27; const val PLUM = 0x4F2A4F; const val OLIVE = 0x4D4F2A
    const val ORANGE = 0xBC4A19; const val MUSTARD = 0x8B6613; const val GREEN = 0x6B7331; const val TEAL = 0x487480; const val ROSE = 0x946159
    const val YELLOW = 0xE5BC10
    val bands = listOf(PLUM, TEAL, GREEN, MUSTARD, ORANGE, ROSE)
    val scene = bands + listOf(BROWN, OLIVE)
    val edge = listOf(0xCC511C, 0xCC961C, YELLOW, 0x737C35, 0x4F7F8C)
}

/** The colours of the Glass theme's page, [SHINE] being the brightest, and how its boxes are laid over them. */
object Glass {
    const val NIGHT = 0x062350; const val DEEP = 0x04152F; const val BLUE = 0x083266; const val SEA = 0x0A4A7E
    const val SHINE = 0x1F70B5; const val TEAL = 0x187688
    val scene = listOf(NIGHT, DEEP, BLUE, SEA, SHINE, TEAL)
    /** How much of a box is its own colour, and how much white the light on it adds. */
    const val FILL = 0.55f; const val GLOSS = 0.18f
    /** [page] as seen through the brightest part of a box coloured [box]. */
    fun through(page: Int, box: Int) = Tint.mix(Tint.mix(page, box, FILL), 0xFFFFFF, GLOSS)
}

/** The colours of the Island theme, light enough for dark text, [LEAF] being the darkest. */
object Island {
    const val FONT = "cosy"
    const val SKY = 0xA6E0EC; const val HAZE = 0xE2F7F0; const val CLOUD = 0xFFFFFF; const val SEA = 0x86D3DE; const val SAND = 0xF6E3B4
    const val GRASS = 0xA4D783; const val BLADE = 0x98CE78; const val TREE = 0x92C974; const val LEAF = 0x82BC68; const val BARK = 0xD2AA7E
    const val PEACH = 0xF7A294; const val LEMON = 0xFFD768; const val PINK = 0xF5AAC6
    const val RIM = 0xEBDDB4
    val scene = listOf(SKY, HAZE, CLOUD, SEA, SAND, GRASS, BLADE, TREE, LEAF, BARK, PEACH, LEMON, PINK)
}

/** The colours of the Arcade theme, dim enough that text can stand on them, [YELLOW] being the brightest. */
object Arcade {
    const val FONT = "pixel"
    const val NIGHT = 0x0B0B1E; const val DUSK = 0x14133A; const val HAZE = 0x231A55; const val STAR = 0x6A6A8C; const val PEAK = 0x33297A; const val HILL = 0x1D4A55; const val SNOW = 0x6660A8
    const val PINK = 0xB0408A; const val VIOLET = 0x7A44B8; const val BLUE = 0x4455C8; const val CYAN = 0x1F7488; const val GREEN = 0x23773C; const val RED = 0xB8323E; const val YELLOW = 0x8C6A10
    const val ORANGE = 0xA85A1E; const val PALE = 0x6A6A8E; const val BRICK = 0x7A3420; const val MORTAR = 0x4A1F1E; const val EARTH = 0x5A2E1E; const val RIM = 0x5A66E0
    val scene = listOf(NIGHT, DUSK, HAZE, STAR, PEAK, HILL, SNOW, PINK, VIOLET, BLUE, CYAN, GREEN, RED, YELLOW, ORANGE, PALE, BRICK, MORTAR, EARTH)
}

/** The colours of the Quest theme, likewise, [GOLD] being the brightest. */
object Quest {
    const val FONT = "legend"
    const val NIGHT = 0x0D211F; const val SKY = 0x14403E; const val GLOW = 0x2B6152; const val PEAK = 0x1F544E; const val FAR = 0x1A473F; const val MEADOW = 0x1E5234; const val GRASS = 0x235C2C; const val LIGHT = 0x5F7434
    const val BLADES = 0x35762F; const val TRACK = 0x5A4A2C; const val BARK = 0x2E2118; const val WOOD = 0x60432A; const val DOOR = 0x7A3E1E; const val SHADE = 0x123322; const val LEAF = 0x22592D; const val STEM = 0x77684C
    const val GEM = 0x9A3038; const val SPOT = 0x85685A; const val GOLD = 0x8C6A14; const val CYAN = 0x28777E; const val ROSE = 0xA04A78; const val WING = 0x587175; const val OWL = 0x6E6238; const val RIM = 0x9A7A30
    val scene = listOf(NIGHT, SKY, GLOW, PEAK, FAR, MEADOW, GRASS, LIGHT, BLADES, TRACK, BARK, WOOD, DOOR, SHADE, LEAF, STEM, GEM, SPOT, GOLD, CYAN, ROSE, WING, OWL)
}

/** Colour sums, kept free of Android so they can be tested. */
object Tint {
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * t).roundToInt()
        return ch(16) shl 16 or (ch(8) shl 8) or ch(0)
    }
    fun luminance(c: Int): Double {
        fun ch(s: Int) = ((c shr s and 255) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }
    fun contrast(a: Int, b: Int): Double { val x = luminance(a); val y = luminance(b); return (max(x, y) + 0.05) / (min(x, y) + 0.05) }
    /** True when black reads better on it than white. */
    fun isLight(c: Int) = contrast(c, 0) > contrast(c, 0xFFFFFF)

    /** [c], moved toward white or black only as far as it takes to be readable on every colour in [on]. */
    fun readable(c: Int, target: Double, vararg on: Int): Int {
        fun worst(x: Int) = on.minOf { contrast(x, it) }
        for (i in 0..25) listOf(0xFFFFFF, 0).map { mix(c, it, i / 25f) }.filter { worst(it) >= target }.maxByOrNull { worst(it) }?.let { return it }
        return if (worst(0) > worst(0xFFFFFF)) 0 else 0xFFFFFF
    }
    fun hex(c: Int) = "#%06X".format(c)
    fun parse(s: String): Int? {
        val h = s.trim().removePrefix("#")
        if (!h.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
        return when (h.length) { 6 -> h.toInt(16); 3 -> h.map { "$it$it" }.joinToString("").toInt(16); else -> null }
    }
}

/** Every colour the app draws with, worked out from the few a person picks. */
data class Palette(
    val background: Int, val onBackground: Int, val quietOnBackground: Int, val accentOnBackground: Int,
    val box: Int, val onBox: Int, val quiet: Int, val accent: Int, val onAccent: Int,
    val raised: Int, val raisedMore: Int, val soft: Int, val onSoft: Int, val outline: Int, val line: Int, val boxLight: Boolean, val backgroundLight: Boolean,
    /** Names of picked colours that had to shift to stay readable. */
    val shifted: List<String>,
) {
    companion object {
        private class Base(val bg: Int, val box: Int, val text: Int, val accent: Int)
        private val DARK = Base(0x1E1429, 0x2B1F39, 0xF3EBF7, 0xE4CDA4)
        private val LIGHT = Base(0xF1ECF6, 0xFBF8FD, 0x25182F, 0x6B4632)
        private fun base(light: Boolean) = if (light) LIGHT else DARK

        fun of(k: Look, systemDark: Boolean): Palette {
            val bg = k.background ?: base(!systemDark).bg
            val bgLight = Tint.isLight(bg)
            val box = k.box ?: if (k.background == null) base(!systemDark).box else Tint.mix(bg, 0xFFFFFF, if (bgLight) 0.6f else 0.08f)
            val boxLight = Tint.isLight(box)
            val wantBox = k.text ?: base(boxLight).text; val wantBg = k.text ?: base(bgLight).text
            // Dialogs and fields sit a little above the box colour, so text has to work there too.
            // Mid tones have no contrast to spare, so there they step away from the text instead of toward it.
            val far = if (boxLight) 0 else 0xFFFFFF; val step = if (Tint.contrast(box, far) < 7) 0xFFFFFF - far else base(boxLight).text
            val raised = Tint.mix(box, step, 0.06f); val raisedMore = Tint.mix(box, step, 0.11f)
            val behind = k.behind(bg); val page = behind?.let { intArrayOf(bg, it) } ?: intArrayOf(bg) // everything that text on the page may stand on
            val boxes = if (k.glass) intArrayOf(box, raised, Glass.through(Glass.SHINE, box)) else intArrayOf(box, raised)
            val onBox = Tint.readable(wantBox, 4.5, *boxes); val onBg = Tint.readable(wantBg, 4.5, *page)
            val wantAccent = k.accent ?: base(boxLight).accent
            val accent = Tint.readable(wantAccent, 3.0, *boxes)
            val soft = Tint.mix(box, accent, 0.24f)
            return Palette(
                bg, onBg, Tint.readable(Tint.mix(onBg, bg, if (behind != null) 0.1f else 0.28f), 4.5, *page), Tint.readable(k.accent ?: base(bgLight).accent, 3.0, *page),
                box, onBox, Tint.readable(Tint.mix(onBox, box, if (k.glass) 0.1f else 0.28f), 4.5, *boxes), accent, if (Tint.isLight(accent)) Tint.mix(accent, 0, 0.85f).let { Tint.readable(it, 4.5, accent) } else 0xFFFFFF,
                raised, raisedMore, soft, Tint.readable(onBox, 4.5, soft), Tint.mix(box, onBox, 0.42f), Tint.mix(box, onBox, 0.16f), boxLight, bgLight,
                listOfNotNull("text".takeIf { k.text != null && (onBox != k.text || onBg != k.text) }, "accent".takeIf { k.accent != null && accent != k.accent }),
            )
        }
    }
}
