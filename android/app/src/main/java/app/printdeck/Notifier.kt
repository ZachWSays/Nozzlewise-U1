package app.printdeck

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date

class Notifier(private val ctx: Context) {
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    fun show(p: Printer, e: Event, photo: Bitmap?) {
        val problem = e.kind == Kind.Problem; val hands = e.kind == Kind.Hands
        val n = NotificationCompat.Builder(ctx, if (problem) PROBLEMS else if (hands || e.kind == Kind.Paused) HANDS else PRINTS)
            .setSmallIcon(R.drawable.ic_stat).setColor(if (problem) 0xFFD9483B.toInt() else 0xFF7B5BE0.toInt())
            .setContentTitle("${p.name}: ${e.title.replaceFirstChar { it.lowercase() }}").setContentText(e.text)
            .setContentIntent(open(ctx, p.id)).setAutoCancel(true)
            .setPriority(if (problem || hands || e.kind == Kind.Paused) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (problem) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
        if (photo != null) n.setLargeIcon(photo).setStyle(NotificationCompat.BigPictureStyle().bigPicture(photo).bigLargeIcon(null as Bitmap?).setSummaryText(e.text))
        else n.setStyle(NotificationCompat.BigTextStyle().bigText(e.text))
        if (e.fromCamera) {
            if (!p.autoPause) n.addAction(0, "Pause print", action(ActionReceiver.PAUSE, p.id))
            n.addAction(0, "It's fine", action(ActionReceiver.IGNORE, p.id))
        }
        if (e.offerPause) n.addAction(0, "Pause print", action(ActionReceiver.HOLD, p.id))
        post(p.id, if (problem) 2 else if (e.kind == Kind.Care) 4 else if (hands) HAND else 1, n) // beside the news that the print is done, not in its place
    }

    fun signedOut() = post("tailscale", 3, NotificationCompat.Builder(ctx, PROBLEMS).setSmallIcon(R.drawable.ic_stat).setColor(0xFFD9483B.toInt())
        .setContentTitle("Nozzlewise was signed out of Tailscale").setContentText(if (BuildConfig.U1) "Your printer is only watched while you're at home. Set up remote access again in Settings." else "Your printers aren't being watched. Tap to sign in again.")
        .setStyle(NotificationCompat.BigTextStyle()).setContentIntent(open(ctx, null)).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH))

    /** A newer Nozzlewise. A tap opens the page that installs it. */
    fun update(r: Release) = post("update", 5, NotificationCompat.Builder(ctx, UPDATES).setSmallIcon(R.drawable.ic_stat).setColor(0xFF7B5BE0.toInt())
        .setContentTitle("Nozzlewise ${r.version} is here").setContentText("Tap to see what's new and install it")
        .setStyle(NotificationCompat.BigTextStyle().bigText(r.notes.take(600).ifEmpty { "Tap to install it." })).setContentIntent(open(ctx, null, "updates")).setAutoCancel(true))

    /** A newer Tailscale for a printer. A tap opens the page that installs it. */
    fun tailscale(p: Printer, version: String) = post("tailscale", 7, NotificationCompat.Builder(ctx, UPDATES).setSmallIcon(R.drawable.ic_stat).setColor(0xFF7B5BE0.toInt())
        .setContentTitle("Update for remote access").setContentText("Tailscale $version is out for your ${p.name}. Install it when you're at home.").setStyle(NotificationCompat.BigTextStyle())
        .setContentIntent(open(ctx, null, "remote/${p.id}")).setAutoCancel(true))
    fun clearTailscale() = nm.cancel("tailscale", 7)

    fun clearUpdate() = nm.cancel("update", 5)

    fun clearSignedOut() = nm.cancel("tailscale", 3)

    private fun post(tag: String, id: Int, b: NotificationCompat.Builder) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        nm.notify(tag, id, b.build())
    }

    fun clear(id: String) { nm.cancel(id, 1); nm.cancel(id, 2); nm.cancel(id, HAND) }
    /** The person has seen it in the app. News of a finished print may stay. */
    fun settle(id: String) { nm.cancel(id, 2); nm.cancel(id, HAND) }
    fun settleHands(id: String) = nm.cancel(id, HAND)

    private fun action(a: String, id: String) = PendingIntent.getBroadcast(ctx, (a + id).hashCode(),
        Intent(ctx, ActionReceiver::class.java).setAction(a).putExtra("printer", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        private const val HAND = 6; const val PRINTS = "prints"; const val HANDS = "hands"; const val PROBLEMS = "problems"; const val ONGOING = "ongoing"; const val UPDATES = "updates"

        fun createChannels(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(PRINTS, "Print updates", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(PROBLEMS, "Problems", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(HANDS, "The printer needs you", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(UPDATES, "New versions of Nozzlewise", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(ONGOING, "Current progress", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        ))

        fun open(ctx: Context, printer: String?, page: String? = null): PendingIntent = PendingIntent.getActivity(ctx, (page ?: printer).hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra("printer", printer).putExtra("page", page).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun finishTime(remaining: Double): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (remaining * 1000).toLong()))

        fun line(s: PrinterState): String {
            val n = s.snap
            return when {
                s.link == Link.NeedsKey -> "Needs permission"
                s.powerStep != null -> "Switching off"
                s.switchedOff -> "Switched off"
                s.booting -> "Starting up"
                s.link == Link.Offline -> if (s.away) "This phone isn't on its Wi-Fi" else "Can't be reached"
                n == null -> "Connecting"
                n.phase == Phase.Printing -> "${(n.progress * 100).toInt()}%" + (n.remaining?.let { ", done ${finishTime(it)}" } ?: "")
                n.phase == Phase.Paused -> "Paused at ${(n.progress * 100).toInt()}%"
                n.phase == Phase.Down || n.phase == Phase.Failed -> "Stopped"
                n.phase == Phase.Starting -> "Starting up"
                n.phase == Phase.Complete -> "Finished"
                else -> "Ready"
            }
        }

        /** What shows while the service runs: [s] is the print it is about, with the newest [photo] from its camera. */
        fun ongoing(ctx: Context, all: List<PrinterState>, s: PrinterState?, signedIn: Boolean, photo: Bitmap?): Notification {
            val b = NotificationCompat.Builder(ctx, ONGOING).setSmallIcon(R.drawable.ic_stat).setColor(0xFF7B5BE0.toInt()).setOngoing(true).setOnlyAlertOnce(true)
                .setShowWhen(false).setContentIntent(open(ctx, s?.printer?.id)).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            if (!signedIn && !BuildConfig.U1) return b.setContentTitle("Not connected to Tailscale").setContentText("Open Nozzlewise to sign in").build()
            val n = s?.snap
            if (n != null) {
                b.setContentTitle("${s.printer.name}: ${line(s)}").setContentText(fileTitle(n.filename)).setProgress(100, (n.progress * 100).toInt(), false)
                if (photo != null) b.setLargeIcon(photo).setStyle(NotificationCompat.BigPictureStyle().bigPicture(photo).bigLargeIcon(null as Bitmap?).setSummaryText(fileTitle(n.filename)))
                return b.build()
            }
            val lines = all.map { "${it.printer.name}: ${line(it)}" }
            return b.setContentTitle("Watching your printers").setContentText(lines.joinToString("  "))
                .setStyle(NotificationCompat.InboxStyle().also { st -> lines.forEach(st::addLine) }).build()
        }
    }
}
