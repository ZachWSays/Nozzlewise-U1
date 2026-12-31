package app.printdeck

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

private val read = HashMap<Int, ByteArray>()

fun DeskFont(id: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal, variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style)): Font =
    androidx.compose.ui.text.platform.Font(R.name(id) + weight.weight, synchronized(read) { read.getOrPut(id) { R.bytes(id) } }, weight, style, variationSettings)
