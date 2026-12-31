@file:Suppress("DEPRECATION")

package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Density
import app.printdeck.R

private val drawn = HashMap<Int, ImageVector>()
private val bean by lazy { BitmapPainter(R.bytes(R.drawable.bean).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)!! }.skia.asComposeImageBitmap()) }

private fun vector(id: Int) = drawn.getOrPut(id) { loadXmlImageVector(org.xml.sax.InputSource(R.bytes(id).inputStream()), Density(1f)) }

@Composable
fun painterResource(id: Int): Painter = if (id == R.drawable.bean) remember { bean } else rememberVectorPainter(vector(id))

@Composable
fun ImageVector.Companion.vectorResource(id: Int): ImageVector = vector(id)
