package app.printdeck

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Keeps the process and its polling loops alive while a print runs, or filament is loaded or unloaded from here, and the app is closed. */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var lock: PowerManager.WakeLock
    private var extra = emptySet<String>()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "printdeck:printing").apply { setReferenceCounted(false) }
        show()
        scope.launch {
            combine(repo.printers, repo.tail, repo.pictures, repo.feeding, repo.calibrating) { p, t, pics, f, k -> listOf(!t.needsLogin, pics, f, k) + p.map { Notifier.line(it) + it.printer.name + (it.offlineSince > 0 && System.currentTimeMillis() - it.offlineSince >= 10 * 60_000) + it.snap?.filename } }
                .distinctUntilChanged()
                .collect {
                    show()
                    // Stay awake only while something is printing, and a moment longer to send the last alert.
                    if (repo.printers.value.any { it.snap?.phase == Phase.Printing && (it.offlineSince == 0L || System.currentTimeMillis() - it.offlineSince < 10 * 60_000) }) lock.acquire(48 * 3600_000L) else if (repo.calibrating.value.isNotEmpty()) lock.acquire(2 * 3600_000L) else if (repo.feeding.value.isNotEmpty()) lock.acquire(16 * 60_000L) else if (lock.isHeld) lock.acquire(25_000)
                }
        }
    }

    /** The service's own notification shows the first print; any further ones get their own beside it. */
    private fun show() {
        val nm = getSystemService(NotificationManager::class.java)
        val busy = repo.printers.value.filter { it.snap?.busy == true }
        val signedIn = BuildConfig.U1 || !repo.tail.value.needsLogin; val pics = repo.pictures.value
        ServiceCompat.startForeground(this, ID, Notifier.ongoing(this, repo.printers.value, busy.firstOrNull(), signedIn, pics[busy.firstOrNull()?.printer?.id]), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        val more = if (signedIn) busy.drop(1) else emptyList()
        more.forEach { nm.notify(it.printer.id, ID, Notifier.ongoing(this, repo.printers.value, it, true, pics[it.printer.id])) }
        val ids = more.map { it.printer.id }.toSet()
        (extra - ids).forEach { nm.cancel(it, ID) }; extra = ids
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        show()
        if (!needed(this, repo)) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel(); if (lock.isHeld) lock.release()
        extra.forEach { getSystemService(NotificationManager::class.java).cancel(it, ID) }
        super.onDestroy()
    }

    companion object {
        private const val ID = 100
        fun wanted(r: Repo) = r.settings.value.watch && r.printers.value.isNotEmpty()
        /** Without the background-use permission Android would not let the short look-ins below run on time, so then the service has to stay. */
        private fun needed(ctx: Context, r: Repo) = r.printers.value.isNotEmpty() && (r.feeding.value.isNotEmpty() || r.calibrating.value.isNotEmpty()) || wanted(r) && (r.printing() || !free(ctx)) // loading, unloading and calibrations are followed to the end
        private fun free(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

        fun sync(ctx: Context, r: Repo) {
            val i = Intent(ctx, WatchService::class.java)
            tick(ctx, r)
            if (!needed(ctx, r)) { ctx.stopService(i); return }
            try { ContextCompat.startForegroundService(ctx, i) } catch (e: IllegalStateException) { Log.w("PrintDeck", "Watching resumes when the app is next opened", e) }
        }

        /**
         * While nothing prints there is no service, only a quick look at the printers so a new print is noticed:
         * every minute while the phone is in use, every three while it sleeps, and every quarter of an hour while all printers are off.
         */
        fun tick(ctx: Context, r: Repo) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            fun pi(n: Int) = PendingIntent.getBroadcast(ctx, n, Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.TICK), PendingIntent.FLAG_IMMUTABLE)
            if (!wanted(r)) { am.cancel(pi(1)); am.cancel(pi(2)); return }
            val now = SystemClock.elapsedRealtime()
            if (free(ctx) && !r.printing()) try {
                if (r.resting()) { am.cancel(pi(2)); am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + Repo.REST, pi(1)); return }
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + 3 * 60_000, pi(1))
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, now + 60_000, pi(2))
                return
            } catch (e: SecurityException) { Log.w("PrintDeck", "No exact alarms", e) }
            am.cancel(pi(2))
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + 10 * 60_000, pi(1))
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val id = i.getStringExtra("printer")
        when (i.action) {
            TICK -> lookIn(ctx)
            PAUSE -> if (id != null) { ctx.repo.command(id, quiet = true) { pause() }; ctx.repo.ignoreCamera(id) }
            HOLD -> if (id != null) ctx.repo.hold(id)
            IGNORE -> if (id != null) ctx.repo.ignoreCamera(id)
        }
    }
    companion object {
        fun BroadcastReceiver.lookIn(ctx: Context) {
            val repo = ctx.repo
            WatchService.tick(ctx, repo)
            if (!WatchService.wanted(repo)) return
            val lock = ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "printdeck:tick").apply { acquire(28_000) }
            val done = goAsync()
            repo.scope.launch { try { repo.lookIn() } finally { done.finish(); if (lock.isHeld) lock.release() } }
        }
        const val TICK = "app.printdeck.TICK"; const val PAUSE = "app.printdeck.PAUSE"; const val HOLD = "app.printdeck.HOLD"; const val IGNORE = "app.printdeck.IGNORE"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) { if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updater.clean(ctx); WatchService.sync(ctx, ctx.repo); ctx.updater.plan(); with(ActionReceiver) { lookIn(ctx) } }
}
