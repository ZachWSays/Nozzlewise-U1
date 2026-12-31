package app.printdeck

import android.content.Context
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** On a phone this keeps the app alive during a print. Here the app stays by itself, and only the quick look-ins while nothing prints are left. */
object WatchService {
    private var ticking: Job? = null
    fun wanted(r: Repo) = r.settings.value.watch && r.printers.value.isNotEmpty()
    fun sync(ctx: Context, r: Repo) {
        if (!wanted(r)) { ticking?.cancel(); ticking = null } else if (ticking?.isActive != true) ticking = r.scope.launch { while (true) { delay(60_000); if (!r.seen && !r.printing()) r.lookIn() } }
    }
}
