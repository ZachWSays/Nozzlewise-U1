package app.printdeck

import org.json.JSONObject

enum class Kind(val title: String) {
    Started("Print started"), Finished("Print finished"), ThirdLayer("Third layer done"),
    Paused("Paused"), Cancelled("Cancelled"), Problem("Problem"), Care("Maintenance"), Hands("Needs you"),
}

data class Event(val kind: Kind, val title: String, val text: String, val fromCamera: Boolean = false, val offerPause: Boolean = false, val until: Until = Until.Tap, val what: String = "")

/** The newest entry in Moonraker's print history. It also knows about prints that came and went between two checks. */
data class Job(val id: String, val status: String, val filename: String, val seconds: Double)

/**
 * Turns a series of readings into the handful of moments worth telling someone about.
 * Pure logic with an explicit clock, so every rule is unit tested.
 */
class PrintWatcher(private var lastPhase: Phase? = null, private var lastFile: String = "", private var lastJob: String? = null) {
    private data class Reach(val target: Double, var reached: Boolean = false, var offSince: Long = 0)

    private val heaters = HashMap<String, Reach>()
    private var knownFaults: Set<String>? = null
    private var feeders = emptyMap<Int, Feeder>()
    private var fedAt = -FEED_FAULT; private var faultAt = -FEED_FAULT
    private var thirdSince = 0L
    private var thirdLayerSent = lastPhase == Phase.Printing || lastPhase == Phase.Paused
    private var movedAt = 0L
    private var moveMark: Any? = null
    private var stallSent = false
    private var heaterSent = false
    private var lostSince = 0L
    private var lostSent = false
    private var badFrames = 0
    private var cameraQuietUntil = 0L
    private var expectUntil = 0L
    private var lastProgress: Double? = null; private var lastShown = 0.0
    private var lastSeconds = 0.0
    private var endReported = false

    val watching get() = lastPhase == Phase.Printing
    val busy get() = lastPhase == Phase.Printing || lastPhase == Phase.Paused

    /** The person pressed pause or restart here, so there is no need to tell them about it. */
    fun expectChange(now: Long) { expectUntil = now + 90_000 }
    fun ignoreCamera(now: Long) { cameraQuietUntil = now + 12 * 3600_000L; badFrames = 0 }

    /** @param latest the newest history entry, given when the printer isn't printing and keeps a history. */
    fun onReading(s: Snapshot, now: Long, latest: Job? = null): List<Event> {
        val out = ArrayList<Event>()
        val was = lastPhase
        val job = fileTitle(s.filename.ifEmpty { lastFile })
        val expected = now < expectUntil
        lostSince = 0; lostSent = false

        val fed = if (was == null || was == Phase.Printing || was == Phase.Paused || s.busy) emptyList() else feeding(s, now); if (s.feeders.isNotEmpty()) feeders = s.feeders
        val seen = knownFaults
        val newFaults = if (seen == null) emptyList() else s.faults.filter { it.key !in seen }
        knownFaults = s.faults.map { it.key }.toSet()

        val active = was == Phase.Printing || was == Phase.Paused
        // A clock that jumps back means the same file was cancelled and started again between two checks.
        val restarted = active && s.totalSeconds + 30 < lastSeconds
        val newJob = s.phase == Phase.Printing && was != null && (!active || restarted || s.filename != lastFile && lastFile.isNotEmpty())
        if (newJob) {
            resetJob(now)
            out += Event(Kind.Started, "Print started", buildString {
                append(job)
                s.remaining?.let { append(", about ${duration(it)}") }
            })
        }
        val fresh = latest?.takeIf { it.id != lastJob && it.status != "in_progress" }
        val end: Event? = when {
            s.phase == Phase.Complete && was != null && was != Phase.Complete && (active || latest == null) -> Event(Kind.Finished, "Print finished", "$job, took ${duration(s.totalSeconds)}")
            s.phase == Phase.Cancelled && active -> Event(Kind.Cancelled, "Print cancelled", job)
            s.phase == Phase.Failed && active -> Event(Kind.Problem, "Print failed", s.message.ifBlank { newFaults.firstOrNull()?.message ?: job }, until = Until.NewPrint)
            s.phase == Phase.Down && active -> Event(Kind.Problem, "Print stopped: Klipper shut down", firstLine(s.message), until = Until.NewPrint)
            s.phase == Phase.Starting && active && !expected -> Event(Kind.Problem, "Print stopped: Klipper restarted", job, until = Until.NewPrint)
            // Many cancel and end macros clear the job at once, so all we see is a printer that is suddenly ready.
            // Moonraker calls every such job cancelled, even one that had reached its last line.
            s.phase == Phase.Idle && active && (lastProgress ?: 0.0) >= 0.99 -> Event(Kind.Finished, "Print finished", job)
            s.phase == Phase.Idle && active && fresh != null -> ended(fresh)
            s.phase == Phase.Idle && active -> lastProgress?.let { Event(Kind.Cancelled, "Print cancelled", "$job at ${(lastShown * 100).toInt()}%") } ?: Event(Kind.Finished, "Print ended", job)
            // A print nobody saw: it started and ended while the phone was asleep, offline or between two checks.
            !active && fresh != null && lastJob != null && !endReported -> ended(fresh)
            else -> null
        }
        when {
            end != null -> { out += end; endReported = true }
            s.phase == Phase.Paused && was != null && was != Phase.Paused -> {
                val e = when {
                    newFaults.isNotEmpty() -> Event(Kind.Problem, "Paused by the printer", newFaults.joinToString(". ") { it.message }, until = Until.Resumed)
                    s.filamentOut.isNotEmpty() -> Event(Kind.Problem, "Paused: filament ran out", "$job needs filament (${s.filamentOut.joinToString()})", until = Until.Resumed)
                    else -> Event(Kind.Paused, "Print paused", "$job at ${(s.progress * 100).toInt()}%", until = Until.Resumed)
                }
                if (!expected || e.kind == Kind.Problem) out += e
                expectUntil = 0
            }
            newFaults.isNotEmpty() && (s.busy || now - fedAt >= FEED_FAULT) -> { faultAt = now; out += Event(Kind.Problem, "The printer reports a problem", newFaults.joinToString(". ") { it.message }, until = Until.Fixed, what = newFaults.joinToString("|") { it.key }) }
        }
        if (fresh == null) out += fed // after a print that nobody saw, it was the printer's own doing
        if (latest != null && latest.id != lastJob && latest.status != "in_progress") { lastJob = latest.id; endReported = false }

        if (s.phase == Phase.Printing) {
            // The layer may be worked out from the nozzle's height, so a brief lift must not count: it has to last a few seconds.
            if (s.layer < 4) thirdSince = 0
            else if (!thirdLayerSent) {
                if (thirdSince == 0L) thirdSince = now
                else if (now - thirdSince >= 6_000) { thirdLayerSent = true; if (was != null) out += Event(Kind.ThirdLayer, "Third layer done", job) }
            }
            heaterProblem(s, now)?.let(out::add)
            stalled(s, now)?.let(out::add)
        } else {
            heaters.clear(); moveMark = null; badFrames = 0
        }
        lastPhase = s.phase
        lastProgress = if (s.busy) s.fileProgress else null; lastShown = s.progress
        lastSeconds = if (s.busy) s.totalSeconds else 0.0
        if (s.filename.isNotEmpty()) lastFile = s.filename
        return out
    }

    /** What the U1's feeders did since the last reading. What they do by themselves at the end of a print happens while it still counts as printing, and isn't asked about. */
    private fun feeding(s: Snapshot, now: Long): List<Event> = s.feeders.mapNotNull { (n, f) ->
        val o = feeders[n] ?: return@mapNotNull null
        when {
            f.state == Feeder.UNLOADED && o.state != Feeder.UNLOADED -> Event(Kind.Hands, "Pull the filament out now", "Nozzle ${n + 1} is unloaded. Take its filament out at feeder ${n + 1}.", until = Until.Pulled, what = "$n")
            f.failed && !o.failed -> { fedAt = now; if (now - faultAt < FEED_FAULT) null else Event(Kind.Problem, (if (f.state.startsWith("unload")) "Unloading" else if ("load" in f.state) "Loading" else "Feeding") + " nozzle ${n + 1} failed", f.trouble.orEmpty(), until = Until.Retry, what = "$n") }
            else -> null
        }
    }

    private fun ended(j: Job): Event {
        val name = fileTitle(j.filename)
        return when (j.status) {
            "completed" -> Event(Kind.Finished, "Print finished", "$name, took ${duration(j.seconds)}")
            "cancelled" -> Event(Kind.Cancelled, "Print cancelled", name)
            "error" -> Event(Kind.Problem, "Print failed", name, until = Until.NewPrint)
            else -> Event(Kind.Problem, "Print stopped early", "$name was interrupted by a restart or power loss", until = Until.NewPrint) // klippy_shutdown, klippy_disconnect, interrupted, server_exit
        }
    }

    private fun resetJob(now: Long) {
        endReported = false
        thirdLayerSent = false; thirdSince = 0; stallSent = false; heaterSent = false; badFrames = 0; cameraQuietUntil = 0; movedAt = now; heaters.clear(); moveMark = null
    }

    /** A heater that had reached its target and then drifts well off it for a minute. */
    private fun heaterProblem(s: Snapshot, now: Long): Event? {
        for (h in s.heaters) {
            val r = heaters[h.name]?.takeIf { it.target == h.target } ?: Reach(h.target).also { heaters[h.name] = it }
            if (h.target <= 0) continue
            val off = h.temp - h.target
            if (kotlin.math.abs(off) < 5) { r.reached = true; r.offSince = 0; continue }
            if (!r.reached || kotlin.math.abs(off) < 15) { r.offSince = 0; continue }
            if (r.offSince == 0L) r.offSince = now
            else if (now - r.offSince >= 60_000 && !heaterSent) {
                heaterSent = true
                return Event(Kind.Problem, "${h.label} temperature is off", "${h.temp.toInt()}° when it should be ${h.target.toInt()}°", until = Until.Over)
            }
        }
        return null
    }

    /** Nothing has moved, extruded or been read from the file for ten minutes of a running print. A chamber heater may never quite reach its target, so it doesn't count as heating up. */
    private fun stalled(s: Snapshot, now: Long): Event? {
        val mark = listOf(s.filePosition, s.filamentUsed, s.pos)
        if (mark != moveMark || s.heaters.any { it.target > 0 && it.temp < it.target - 5 && !it.name.startsWith("heater_generic") }) { moveMark = mark; movedAt = now; stallSent = false; return null }
        if (stallSent || now - movedAt < 10 * 60_000) return null
        stallSent = true
        return Event(Kind.Problem, "The print looks stuck", "No movement for 10 minutes at ${(s.progress * 100).toInt()}%", until = Until.Over)
    }

    /** Call when the printer can't be reached although the phone itself is online. */
    fun onUnreachable(now: Long): Event? {
        if (lastPhase != Phase.Printing) return null
        if (lostSince == 0L) { lostSince = now; return null }
        if (lostSent || now - lostSince < 3 * 60_000) return null
        lostSent = true
        return Event(Kind.Problem, "Lost contact while printing", "The printer hasn't answered for 3 minutes. It may have lost power or Wi-Fi.", until = Until.Answer)
    }

    /** The plug was switched off, here or in another app. Only news if it ended a print. */
    fun onPowerOff(): Event? {
        val job = lastPhase == Phase.Printing || lastPhase == Phase.Paused
        lastPhase = Phase.Idle; lostSince = 0; lostSent = false; heaters.clear(); moveMark = null
        if (!job) return null
        endReported = true
        return Event(Kind.Problem, "Power went off during a print", "${fileTitle(lastFile)} stopped because its smart plug was switched off.", until = Until.NewPrint)
    }

    /** The phone is offline, so silence says nothing about the printer. */
    fun phoneOffline() { lostSince = 0 }

    /** Three risky camera frames in a row raise the alarm; one clear frame resets it. */
    fun onCameraRisk(risk: Float, threshold: Float, now: Long): Event? {
        if (lastPhase != Phase.Printing || now < cameraQuietUntil) { badFrames = 0; return null }
        if (risk < threshold) { badFrames = 0; return null }
        if (++badFrames < 3) return null
        badFrames = 0
        cameraQuietUntil = now + 15 * 60_000
        return Event(Kind.Problem, "This print may be failing", "The camera check is ${(risk * 100).toInt()}% sure something is wrong. Take a look.", fromCamera = true, until = Until.Over)
    }

    fun save(): JSONObject = JSONObject().put("phase", lastPhase?.name).put("file", lastFile).put("job", lastJob)

    companion object {
        /** A feeder that gives up also shows up as a fault. That close together it is one thing. */
        private const val FEED_FAULT = 15_000L
        fun restore(o: JSONObject?) = PrintWatcher(o?.str("phase")?.let { n -> Phase.entries.find { it.name == n } }, o?.str("file").orEmpty(), o?.str("job")?.ifEmpty { null })
        fun firstLine(s: String) = s.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "Open the app to see why"
        fun duration(sec: Double): String {
            val m = (sec / 60).toLong().coerceAtLeast(0)
            return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
        }
    }
}
