// The boxes and menus that open over a page, as Material has them. A browser only tells them of Escape while something in them has the focus, so the demo does it here.
package app.printdeck.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Color


@Composable
fun AlertDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null, title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null) {
    BackHandler(onBack = onDismissRequest); androidx.compose.material3.AlertDialog(onDismissRequest, confirmButton, dismissButton = dismissButton, title = title, text = text)
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalBottomSheet(onDismissRequest: () -> Unit, sheetState: SheetState, containerColor: Color, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onDismissRequest); androidx.compose.material3.ModalBottomSheet(onDismissRequest, sheetState = sheetState, containerColor = containerColor, content = content)
}
@Composable
fun DropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(expanded, onDismissRequest); androidx.compose.material3.DropdownMenu(expanded, onDismissRequest, content = content)
}
