package app.printdeck.ui

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.LayoutDirection
import app.printdeck.Arcade

/** Corners cut in two steps, like a box in an old game. */
class PixelCorners(a: CornerSize, b: CornerSize, c: CornerSize, d: CornerSize) : CornerBasedShape(a, b, c, d) {
    override fun createOutline(size: Size, topStart: Float, topEnd: Float, bottomEnd: Float, bottomStart: Float, layoutDirection: LayoutDirection): Outline {
        if (topStart + topEnd + bottomEnd + bottomStart == 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        val ltr = layoutDirection == LayoutDirection.Ltr; val w = size.width; val h = size.height
        val tl = (if (ltr) topStart else topEnd) * 0.25f; val tr = (if (ltr) topEnd else topStart) * 0.25f; val br = (if (ltr) bottomEnd else bottomStart) * 0.25f; val bl = (if (ltr) bottomStart else bottomEnd) * 0.25f
        return Outline.Generic(Path().apply {
            moveTo(0f, 2 * tl); lineTo(tl, 2 * tl); lineTo(tl, tl); lineTo(2 * tl, tl); lineTo(2 * tl, 0f)
            lineTo(w - 2 * tr, 0f); lineTo(w - 2 * tr, tr); lineTo(w - tr, tr); lineTo(w - tr, 2 * tr); lineTo(w, 2 * tr)
            lineTo(w, h - 2 * br); lineTo(w - br, h - 2 * br); lineTo(w - br, h - br); lineTo(w - 2 * br, h - br); lineTo(w - 2 * br, h)
            lineTo(2 * bl, h); lineTo(2 * bl, h - bl); lineTo(bl, h - bl); lineTo(bl, h - 2 * bl); lineTo(0f, h - 2 * bl); close()
        })
    }
    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) = PixelCorners(topStart, topEnd, bottomEnd, bottomStart)
    override fun equals(other: Any?) = other is PixelCorners && topStart == other.topStart && topEnd == other.topEnd && bottomEnd == other.bottomEnd && bottomStart == other.bottomStart
    override fun hashCode() = ((topStart.hashCode() * 31 + topEnd.hashCode()) * 31 + bottomEnd.hashCode()) * 31 + bottomStart.hashCode()
}

// One letter is one square, see `paint` below.
private val OWL = listOf(
    "pp........pp", "ppp......ppp", "pppppppppppp", "pwwwwppwwwwp", "pwkkwppwkkwp", "pwkkwyywkkwp", "pwwwwyywwwwp",
    "vvvvvyyvvvvv", "vvcvvvvvvcvv", "vvvcvvvvcvvv", "bbbbbbbbbbbb", ".bbbbbbbbbb.", "..yy....yy..",
)
private val BLOB = listOf("....gggg....", "..gggggggg..", ".gggggggggg.", ".gwkggggwkg.", "ggwkggggwkgg", "gggkggggkggg", "ggggkkkkgggg", "gggggggggggg", ".gg.gggg.gg.")
private val SHIP = listOf("....cc....", "....cc....", "...cccc...", "...cwwc...", "..ccwwcc..", "..cccccc..", "rrccccccrr", "rr.cccc.rr", "r...yy...r", "....oo....")
private val COIN = listOf(".yyyy.", "yyooyy", "yoyyoy", "yoyyoy", "yoyyoy", "yyooyy", ".yyyy.")
private val HEART = listOf(".rr.rr.", "rwrrrrr", "rrrrrrr", ".rrrrr.", "..rrr..", "...r...")

private fun paint(c: Char) = when (c) {
    'p' -> Arcade.PINK; 'v' -> Arcade.VIOLET; 'b' -> Arcade.BLUE; 'c' -> Arcade.CYAN; 'g' -> Arcade.GREEN; 'r' -> Arcade.RED
    'y' -> Arcade.YELLOW; 'o' -> Arcade.ORANGE; 'w' -> Arcade.PALE; else -> Arcade.NIGHT
}

/** A level of an old game at night, all in squares. The [owl] is its hero. Text may stand anywhere on it, so nothing is brighter than [Arcade.YELLOW]. */
fun DrawScope.arcade(owl: Boolean) {
    val w = size.width; val h = size.height; val u = minOf(w, h * 0.6f) / 72f; val across = (w / u).toInt() + 1; val ground = h * 0.83f
    // Whole squares are a touch larger than their place, or hairlines show between them.
    fun cell(x: Float, y: Float, a: Float, b: Float, c: Int) = drawRect(rgb(c), Offset(x, y), Size(a + 0.6f, b + 0.6f))
    fun sprite(s: List<String>, x: Float, y: Float, k: Float = 1f) = s.forEachIndexed { j, row -> var i = 0; while (i < row.length) { var n = i; while (n < row.length && row[n] == row[i]) n++; if (row[i] != '.') cell(x + i * u * k, y + j * u * k, (n - i) * u * k, u * k, paint(row[i])); i = n } }
    drawRect(rgb(Arcade.NIGHT))
    // The sky lightens in bands towards the ground.
    for ((y, c) in listOf(0.42f to Arcade.DUSK, 0.58f to Arcade.HAZE)) { cell(0f, h * y, w, ground - h * y, c); for (i in 0 until across step 4) cell(i * u, h * y - u * 2, u * 2, u * 2, c) }
    for (i in 0 until 46) { val x = (i * 37 + 11) % 72; val y = (i * 53 + 7) % 97; cell(w * x / 72f, h * 0.56f * y / 97f, u, u, if (i % 3 == 0) Arcade.CYAN else if (i % 3 == 1) Arcade.STAR else Arcade.VIOLET) }
    // Two rows of stepped mountains with snow on the far ones.
    fun hill(mid: Float, top: Int, c: Int, snow: Int?) { for (j in 0 until top) { val half = (top - j) * 1.25f; val y = ground - (j + 1) * u * 2; cell(w * mid - half.toInt() * u * 2, y, half.toInt() * u * 4, u * 2, if (snow != null && j > top - 5) snow else c) } }
    hill(0.2f, 17, Arcade.PEAK, Arcade.SNOW); hill(0.74f, 21, Arcade.PEAK, Arcade.SNOW); hill(0.47f, 11, Arcade.HILL, null); hill(1f, 10, Arcade.HILL, null); hill(0f, 8, Arcade.HILL, null)
    // Bricks and coins in the air.
    fun bricks(x: Float, y: Float, n: Int) { for (i in 0 until n) { val a = x + i * u * 7; cell(a, y, u * 7, u * 6, Arcade.BRICK); cell(a, y, u * 7, u, Arcade.ORANGE); cell(a + u * 6, y, u, u * 6, Arcade.MORTAR); cell(a, y + u * 5, u * 7, u, Arcade.MORTAR) } }
    bricks(w * 0.5f, h * 0.665f, 4); for (i in 0..2) sprite(COIN, w * 0.5f + (4 + i * 8) * u, h * 0.665f - u * 10)
    bricks(-u * 2, h * 0.58f, 3); sprite(HEART, u * 6, h * 0.58f - u * 8)
    sprite(SHIP, w * 0.76f, h * 0.47f); for (i in 1..3) cell(w * 0.76f + u * 4, h * 0.47f + u * (9 + i * 3), u * 2, u, if (i == 1) Arcade.ORANGE else Arcade.MORTAR)
    // The ground: grass on earth.
    cell(0f, ground, w, h - ground, Arcade.EARTH); cell(0f, ground, w, u * 3, Arcade.GREEN); for (i in 0 until across step 6) { cell(i * u, ground + u * 3, u * 3, u * 2, Arcade.GREEN); cell((i + 1) * u, ground + u * (8 + i % 4), u * 2, u * 2, Arcade.MORTAR) }
    sprite(BLOB, w * 0.72f, ground - u * 9 * 1.2f, 1.2f)
    if (owl) sprite(OWL, w * 0.2f, ground - u * 13 * 1.6f, 1.6f)
}
