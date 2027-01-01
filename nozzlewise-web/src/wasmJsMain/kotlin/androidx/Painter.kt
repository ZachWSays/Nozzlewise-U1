package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Density
import app.printdeck.R
import org.jetbrains.compose.resources.decodeToImageVector

private val drawn = HashMap<Int, ImageVector>()
private fun vector(id: Int) = drawn.getOrPut(id) { R.bytes(id).decodeToImageVector(Density(1f)) }

@Composable
fun painterResource(id: Int): Painter = rememberVectorPainter(vector(id))
@Composable
fun ImageVector.Companion.vectorResource(id: Int): ImageVector = vector(id)
