package app.printdeck

import android.content.Context

/** Everything there is one of. */
class App : Context() {
    override val applicationContext: Context get() = this
    val repo by lazy { Repo(this) }
    val presets by lazy { PresetStore(this) }
    val slicer by lazy { Slicer(this) }
    val fetcher by lazy { Fetcher(this) }
    val updater by lazy { Updater(this) }
    val remote by lazy { RemoteAccess(this) }
    val haul by lazy { Haul(java.io.File(filesDir, "haul").apply { mkdirs() }) }
}

val Context.repo get() = (applicationContext as App).repo
val Context.presets get() = (applicationContext as App).presets
val Context.slicer get() = (applicationContext as App).slicer
val Context.fetcher get() = (applicationContext as App).fetcher
val Context.updater get() = (applicationContext as App).updater
val Context.remote get() = (applicationContext as App).remote
val Context.haul get() = (applicationContext as App).haul

/** There is no home screen to put printers on. */
object Widget { fun follow(vararg all: Any?) {} }
