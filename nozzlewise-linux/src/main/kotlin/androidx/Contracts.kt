package androidx.activity.result.contract

import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import org.lwjgl.system.MemoryStack
import org.lwjgl.util.nfd.NFDFilterItem
import org.lwjgl.util.nfd.NFDOpenDialogArgs
import org.lwjgl.util.nfd.NFDSaveDialogArgs
import org.lwjgl.util.nfd.NFDWindowHandle
import org.lwjgl.util.nfd.NativeFileDialog.*
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

abstract class ActivityResultContract<I> { abstract fun ask(i: I): Uri? }

object ActivityResultContracts {
    /** The system's own window for choosing a file. */
    private fun choose(title: String, mode: Int, name: String? = null, only: ((File) -> Boolean)? = null): Uri? {
        if (app.printdeck.WINDOWS) runCatching { return windows(mode, name, if (only != null) "png,jpg,jpeg,webp,gif,bmp" else null) }.onFailure { android.util.Log.w("PrintDeck", "The plain window for files", it) }
        val d = FileDialog(null as Frame?, title, mode); if (name != null) d.file = name; if (only != null) d.setFilenameFilter { dir, n -> only(File(dir, n)) }
        d.isVisible = true; return d.file?.let { Uri.fromFile(File(d.directory, it)) }
    }
    /** Windows' own window for files of today. Java only has the one from twenty years ago. It waits on a thread of its own, so that the app goes on being drawn. */
    private fun windows(mode: Int, name: String?, pictures: String?): Uri? {
        val loop = java.awt.Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop(); var got: Result<String?> = Result.success(null)
        val over = (app.printdeck.Desk.window as? androidx.compose.ui.awt.ComposeWindow)?.windowHandle ?: 0L
        Thread({ got = runCatching { MemoryStack.stackPush().use { m ->
            check(NFD_Init() == NFD_OKAY) { "not started" }
            try {
                val p = m.mallocPointer(1); val kinds = pictures?.let { k -> NFDFilterItem.calloc(1, m).also { it[0].name(m.UTF8("Pictures")).spec(m.UTF8(k)) } }
                fun owner(w: NFDWindowHandle) { if (over != 0L) w.type(NFD_WINDOW_HANDLE_TYPE_WINDOWS.toLong()).handle(over) }
                val r = if (mode == FileDialog.SAVE) NFD_SaveDialog_With(p, NFDSaveDialogArgs.calloc(m).defaultName(name?.let { m.UTF8(it) }).parentWindow { owner(it) })
                    else NFD_OpenDialog_With(p, NFDOpenDialogArgs.calloc(m).filterList(kinds).parentWindow { owner(it) })
                if (r == NFD_ERROR) error(NFD_GetError() ?: "unknown"); if (r == NFD_OKAY) p.getStringUTF8(0).also { NFD_FreePath(p[0]) } else null
            } finally { NFD_Quit() }
        } }; while (!loop.exit()) Thread.sleep(20) }, "files").apply { isDaemon = true; start() }
        loop.enter(); return got.getOrThrow()?.let { Uri.fromFile(File(it)) }
    }
    class CreateDocument(type: String) : ActivityResultContract<String>() { override fun ask(i: String) = choose("Save", FileDialog.SAVE, i) }
    class OpenDocument : ActivityResultContract<Array<String>>() { override fun ask(i: Array<String>) = choose("Open", FileDialog.LOAD) }
    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest>() {
        override fun ask(i: PickVisualMediaRequest) = choose("Choose a picture", FileDialog.LOAD) { it.isDirectory || it.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") }
        object ImageOnly
    }
}
