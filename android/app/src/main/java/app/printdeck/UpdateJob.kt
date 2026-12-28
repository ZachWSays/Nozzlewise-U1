package app.printdeck

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Looks for a newer Nozzlewise every few hours, also with the app closed and "Watch my printers" off. GitHub has no way to reach
 * the phone by itself without a server in between, so the phone asks. Android picks the moment, to go with other work.
 */
class UpdateJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(p: JobParameters): Boolean {
        job = MainScope().launch { try { updater.look(); remote.look() } finally { jobFinished(p, false) } }
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean { job?.cancel(); return false }

    companion object {
        const val ID = 21; const val EVERY = 3 * 3600_000L
        /** Android keeps it through a restart. Setting it again would start the wait over, so that is only done when something changed. */
        fun plan(ctx: Context, on: Boolean) {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (!on) return js.cancel(ID)
            if (js.getPendingJob(ID)?.intervalMillis != EVERY) js.schedule(JobInfo.Builder(ID, ComponentName(ctx, UpdateJob::class.java)).setPeriodic(EVERY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
        }
    }
}
