package app.printdeck

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class Plug(val sku: String, val device: String, val name: String) {
    fun toJson(): JSONObject = JSONObject().put("sku", sku).put("device", device).put("name", name)
    companion object { fun from(o: JSONObject?) = o?.takeIf { it.str("device").isNotEmpty() }?.let { Plug(it.str("sku"), it.str("device"), it.str("name")) } }
}

enum class Power { On, Off }

class GoveeError(message: String) : IOException(message)

/** Govee's official cloud API. It is called directly rather than through the tailnet, so it works while a printer is off. */
class Govee(private val key: String, private val base: String = "https://openapi.api.govee.com") {
    private fun call(b: Request.Builder): JSONObject = http.newCall(b.header("Govee-API-Key", key).build()).execute().use { r ->
        val o = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull()
        val code = if (r.isSuccessful) o?.optInt("code", 200) ?: 0 else r.code
        when {
            code == 200 -> o!!
            code == 401 || code == 403 -> throw GoveeError("Govee didn't accept the key. Check it in Settings.")
            code == 429 -> throw GoveeError("Govee is getting too many requests. Try again in a minute.")
            else -> throw GoveeError("Govee answered with an error ($code)" + (o?.str("message")?.ifEmpty { o.str("msg") }?.takeIf { it.isNotEmpty() }?.let { ": $it" } ?: ""))
        }
    }

    private fun post(path: String, p: Plug, extra: JSONObject.() -> Unit = {}): JSONObject {
        val body = JSONObject().put("requestId", UUID.randomUUID().toString()).put("payload", JSONObject().put("sku", p.sku).put("device", p.device).apply(extra))
        return call(Request.Builder().url("$base/router/api/v1/device/$path").post(body.toString().toRequestBody("application/json".toMediaType())))
    }

    /** Single-outlet plugs on the account. Lights and other devices are left out. */
    suspend fun plugs(): List<Plug> = withContext(Dispatchers.IO) {
        call(Request.Builder().url("$base/router/api/v1/user/devices")).optJSONArray("data").objects().filter { d ->
            val caps = d.optJSONArray("capabilities").objects().map { it.str("instance") }
            "powerSwitch" in caps && (d.str("type") == "devices.types.socket" || d.str("type").isEmpty() && d.str("sku").startsWith("H508"))
        }.map { Plug(it.str("sku"), it.str("device"), it.str("deviceName").ifEmpty { "Plug ${it.str("device").takeLast(5)}" }) }
    }

    /** Null when the plug itself is off Wi-Fi, since Govee then only repeats old values. */
    suspend fun state(p: Plug): Power? = withContext(Dispatchers.IO) {
        val caps = post("state", p).optJSONObject("payload")?.optJSONArray("capabilities").objects()
        fun value(i: String) = caps.find { it.str("instance") == i }?.optJSONObject("state")?.opt("value")
        if (value("online") == false) null else when (value("powerSwitch")) { 1, true -> Power.On; 0, false -> Power.Off; else -> null }
    }

    suspend fun set(p: Plug, to: Power): Unit = withContext(Dispatchers.IO) {
        post("control", p) { put("capability", JSONObject().put("type", "devices.capabilities.on_off").put("instance", "powerSwitch").put("value", if (to == Power.On) 1 else 0)) }
    }

    companion object {
        // Requests are rare, and a kept connection may have died unnoticed while the phone slept, which would stall a switch-off. Open a new one each time.
        private val http = OkHttpClient.Builder().connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS)).connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
        fun explain(e: Exception) = if (e is GoveeError) e.message!! else "Can't reach Govee"
    }
}

/** The rules for cutting power, kept apart from the app so each one is tested. */
object PowerOff {
    private const val COOL = 50.0

    /** Why the plug must stay on for now, or null if it's safe to cut. */
    fun blocker(s: Snapshot): String? {
        if (s.phase == Phase.Printing) return "Locked while printing"
        if (s.phase == Phase.Paused) return "Locked while a print is paused"
        val nozzles = s.heaters.filter { it.name.startsWith("extruder") }
        nozzles.filter { it.temp >= COOL }.maxByOrNull { it.temp }?.let { return "${it.label} is ${Math.round(it.temp)}°. Ready below 50°." }
        nozzles.firstOrNull { it.target > 0 }?.let { return "${it.label} is heating" }
        if (s.heaters.any { it.name == "heater_generic dragonbreath" && it.target > 0 }) return "The chamber heater is on"
        return when (s.filters.firstOrNull { it.dragon && it.connected }?.reason) {
            "heater" -> "DragonBreath is heating"
            "thermal_purge" -> "DragonBreath is still cooling down"
            else -> null
        }
    }

    /** Whether the readings can be trusted. A stopped Klipper repeats its last temperatures forever. */
    fun known(s: Snapshot?) = s != null && s.phase != Phase.Down && s.phase != Phase.Starting && s.heaters.any { it.name.startsWith("extruder") }

    sealed interface Result { data object Done : Result; data class Kept(val why: String) : Result }

    /**
     * Switches a printer off after a tap. Unless [blind], everything is read afresh first, and a Raspberry Pi is shut down
     * and seen to go quiet before the plug is cut. Whenever something is unclear the plug stays on.
     */
    suspend fun run(c: Moonraker, cut: suspend () -> Unit, blind: Boolean, step: (String) -> Unit, pause: suspend (Long) -> Unit = { delay(it) }): Result {
        if (!blind) {
            step("Checking the printer")
            val s = try { c.poll() } catch (e: CancellationException) { throw e } catch (e: Exception) { return Result.Kept("The printer didn't answer, so nothing was switched off.") }
            if (!known(s)) return Result.Kept("The printer can't report its temperatures, so nothing was switched off.")
            blocker(s)?.let { return Result.Kept("${it.trimEnd('.')}. Nothing was switched off.") }
            // The U1's firmware has no remote shutdown. Its own power switch cuts it the same way.
            if (!c.isU1) {
                step("Shutting down the Pi")
                when (c.shutdownHost()) {
                    is Moonraker.Shutdown.Refused -> return Result.Kept("The Pi wouldn't shut down, so nothing was switched off.")
                    Moonraker.Shutdown.Unclear -> return Result.Kept("The Pi didn't confirm the shutdown, so the plug was left on.")
                    Moonraker.Shutdown.Accepted -> {}
                }
                var quiet = 0; var tries = 0
                while (quiet < 3) {
                    if (++tries > 45) return Result.Kept("The Pi is still running, so the plug was left on.")
                    pause(2_000)
                    quiet = if (c.answers()) 0 else quiet + 1
                }
                step("Letting the Pi finish")
                pause(12_000) // the network stops before the last files are written
            }
        }
        step("Switching off")
        // Repeating "off" is harmless, and by now the Pi may already be down, so one lost request shouldn't leave the job half done.
        for (attempt in 1..3) {
            try { cut(); return Result.Done } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (attempt == 3) return Result.Kept("${Govee.explain(e)}. The plug may still be on${if (blind || c.isU1) "" else ", but the Pi is shut down"}.")
                pause(3_000)
            }
        }
        error("unreachable")
    }
}
