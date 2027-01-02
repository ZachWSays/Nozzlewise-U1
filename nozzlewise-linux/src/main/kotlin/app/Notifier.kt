package app.printdeck

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The desktop's own notifications, through notify-send. A click on one opens the printer it is about. */
class Notifier(private val ctx: Context) {
    fun show(p: Printer, e: Event, photo: Bitmap?) {
        val problem = e.kind == Kind.Problem; val hands = e.kind == Kind.Hands; val urgent = problem || hands || e.kind == Kind.Paused
        val does = LinkedHashMap<String, Pair<String, () -> Unit>>()
        if (e.fromCamera) {
            if (!p.autoPause) does["pause"] = "Pause print" to { ctx.repo.command(p.id, quiet = true) { pause() }; ctx.repo.ignoreCamera(p.id) }
            does["fine"] = "It's fine" to { ctx.repo.ignoreCamera(p.id) }
        }
        if (e.offerPause) does["hold"] = "Pause print" to { ctx.repo.hold(p.id) }
        post(p.id to if (problem) 2 else if (e.kind == Kind.Care) 4 else if (hands) HAND else 1, "${p.name}: ${e.title.replaceFirstChar { it.lowercase() }}", e.text, urgent, photo, does) { Desk.show("printer/${p.id}") }
    }
    fun signedOut() = post("tailscale" to 3, "Nozzlewise was signed out of Tailscale", if (BuildConfig.U1) "Your printer is only watched while you're at home. Set up remote access again in Settings." else "Your printers aren't being watched. Click to sign in again.", true) { Desk.show() }
    fun update(r: Release) = post("update" to 5, "Nozzlewise ${r.version} is here", "Click to see what's new and install it.", false) { Desk.show("updates") }
    /** A newer Tailscale for a printer. */
    fun tailscale(p: Printer, version: String) = post("tailscale" to 7, "Update for remote access", "Tailscale $version is out for your ${p.name}. Install it when you're at home.", false) { Desk.show("remote/${p.id}") }
    fun clearTailscale() = cancel("tailscale" to 7)
    fun clearUpdate() = cancel("update" to 5)
    /** Once, the first time the window is closed and the app stays. */
    fun staying() = post("app" to 8, "Nozzlewise is still watching your printers", if (Tray.here) "Its icon in the tray opens it again. Right-click the icon to quit." else "Open it again from your apps. To end it, choose Quit in its window or press Ctrl+Q.", false) { Desk.show() }

    fun clearSignedOut() = cancel("tailscale" to 3)
    fun clear(id: String) { cancel(id to 1); cancel(id to 2); cancel(id to HAND) }
    /** The person has seen it in the app. News of a finished print may stay. */
    fun settle(id: String) { cancel(id to 2); cancel(id to HAND) }
    fun settleHands(id: String) = cancel(id to HAND)

    private fun post(at: Pair<String, Int>, title: String, text: String, urgent: Boolean, photo: Bitmap? = null, does: Map<String, Pair<String, () -> Unit>> = emptyMap(), open: () -> Unit) = work.execute {
        if (WINDOWS) return@execute toast(at, title, text, urgent, photo, does, open)
        val picture = photo?.let { b -> runCatching { File(ctx.cacheDir, "alert-${at.first.hashCode()}-${at.second}.png").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } } }.getOrNull() }
        val c = mutableListOf("notify-send", "--app-name=${BuildConfig.NAME}", "--icon=${BuildConfig.APP}", "--urgency=" + if (urgent) "critical" else "normal", "--hint=string:desktop-entry:${BuildConfig.APP}")
        if (picture != null) c += "--hint=string:image-path:${picture.toURI()}"
        if (able) { shown[at]?.let { c += "--replace-id=$it" }; c += "--print-id"; c += "--action=default=Open"; does.forEach { (k, v) -> c += "--action=$k=${v.first}" } }
        c += "--"; c += title; c += text.replace("&", "&amp;").replace("<", "&lt;")
        try {
            val p = started(c).redirectError(ProcessBuilder.Redirect.DISCARD).start(); p.outputStream.close(); waiting.removeIf { !it.isAlive }; waiting += p
            if (able) { val r = p.inputStream.bufferedReader(); r.readLine()?.trim()?.toIntOrNull()?.let { shown[at] = it }
                // It stays until the notification is clicked or gone.
                Thread({ val said = runCatching { r.readLine()?.trim() }.getOrNull(); if (said != null) java.awt.EventQueue.invokeLater { if (said == "default") open() else does[said]?.second?.invoke() } }, "notification").apply { isDaemon = true; start() } }
        } catch (e: java.io.IOException) { Log.w("PrintDeck", "No notifications: notify-send is missing", e) }
    }
    /** On Windows the program of the tray icon shows it. A click comes back as a word that only this copy knows: see [Desk.offers]. */
    private fun toast(at: Pair<String, Int>, title: String, text: String, urgent: Boolean, photo: Bitmap?, does: Map<String, Pair<String, () -> Unit>>, open: () -> Unit) {
        val name = "${Integer.toHexString(at.first.hashCode())}-${at.second}"; old.remove(name)?.forEach(Desk.offers::remove)
        val words = ArrayList<String>(); fun offer(f: () -> Unit) = java.util.UUID.randomUUID().toString().also { words += it; Desk.offers[it] = f }
        // Windows shows a picture it has seen under the same name again, so each gets its own.
        ctx.cacheDir.listFiles { f -> f.name.startsWith("alert-$name-") }?.forEach { it.delete() }
        val picture = photo?.let { b -> runCatching { File(ctx.cacheDir, "alert-$name-${System.currentTimeMillis()}.png").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } } }.getOrNull() }
        val o = org.json.JSONObject().put("tag", name).put("title", title).put("text", text).put("urgent", urgent).put("open", offer(open)).put("buttons", org.json.JSONArray(does.values.map { (t, f) -> org.json.JSONObject().put("text", t).put("word", offer(f)) }))
        if (picture != null) o.put("picture", picture.path); old[name] = words; Tray.notice(org.json.JSONObject().put("toast", o))
    }
    private fun cancel(at: Pair<String, Int>) = work.execute {
        if (WINDOWS) { val name = "${Integer.toHexString(at.first.hashCode())}-${at.second}"; old.remove(name)?.let { it.forEach(Desk.offers::remove); Tray.notice(org.json.JSONObject().put("gone", name)) }; return@execute }
        val id = shown.remove(at) ?: return@execute
        runCatching { started("gdbus", "call", "--session", "--dest=org.freedesktop.Notifications", "--object-path=/org/freedesktop/Notifications", "--method=org.freedesktop.Notifications.CloseNotification", "$id")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor(5, TimeUnit.SECONDS) }
    }

    companion object {
        private const val HAND = 6
        private val work = Executors.newSingleThreadExecutor { Thread(it, "notifications").apply { isDaemon = true } }
        private val waiting = java.util.concurrent.CopyOnWriteArrayList<Process>()
        /** Nothing is left to hear a click once the app ends. Some desktops keep a notification for days, and notify-send with it. */
        fun finish() = waiting.forEach { it.destroy() }
        private val old = HashMap<String, List<String>>() // the same
        private val shown = HashMap<Pair<String, Int>, Int>() // only touched by [work]
        /** Versions before 0.8, as on Mint 21, can only show, not take back or be clicked. */
        private val able by lazy { runCatching { started("notify-send", "--help").start().inputStream.bufferedReader().readText().contains("--action") }.getOrDefault(false) }
        fun finishTime(remaining: Double): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (remaining * 1000).toLong()))
    }
}
