package androidx.activity.result.contract

import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

abstract class ActivityResultContract<I> { abstract fun ask(i: I): Uri? }

object ActivityResultContracts {
    /** The system's own window for choosing a file. */
    private fun choose(title: String, mode: Int, name: String? = null, only: ((File) -> Boolean)? = null): Uri? {
        val d = FileDialog(null as Frame?, title, mode); if (name != null) d.file = name; if (only != null) d.setFilenameFilter { dir, n -> only(File(dir, n)) }
        d.isVisible = true; return d.file?.let { Uri.fromFile(File(d.directory, it)) }
    }
    class CreateDocument(type: String) : ActivityResultContract<String>() { override fun ask(i: String) = choose("Save", FileDialog.SAVE, i) }
    class OpenDocument : ActivityResultContract<Array<String>>() { override fun ask(i: Array<String>) = choose("Open", FileDialog.LOAD) }
    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest>() {
        override fun ask(i: PickVisualMediaRequest) = choose("Choose a picture", FileDialog.LOAD) { it.isDirectory || it.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") }
        object ImageOnly
    }
}
