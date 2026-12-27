package app.printdeck

import android.app.Application
import android.content.Context

class App : Application() {
    val repo by lazy { Repo(this) }
    val slicer by lazy { Slicer(this) }
    val haul by lazy { Haul(java.io.File(filesDir, "haul").apply { mkdirs() }) }
    val fetcher by lazy { Fetcher(this) }
    val updater by lazy { Updater(this) }
    val presets by lazy { PresetStore(this) }
    val remote by lazy { RemoteAccess(this) }
    override fun onCreate() { super.onCreate(); Notifier.createChannels(this) }
}

val Context.repo get() = (applicationContext as App).repo
val Context.slicer get() = (applicationContext as App).slicer
val Context.haul get() = (applicationContext as App).haul
val Context.fetcher get() = (applicationContext as App).fetcher
val Context.updater get() = (applicationContext as App).updater
val Context.remote get() = (applicationContext as App).remote
val Context.presets get() = (applicationContext as App).presets
