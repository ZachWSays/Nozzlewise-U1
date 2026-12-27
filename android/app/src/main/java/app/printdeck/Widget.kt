package app.printdeck

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** What the home screen shows of one printer. [progress] is null while nothing prints. */
data class Tile(val id: String, val name: String, val line: String, val file: String, val progress: Int?) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("line", line).put("file", file).put("progress", progress ?: -1)
    companion object {
        fun from(o: JSONObject) = Tile(o.str("id"), o.str("name"), o.str("line"), o.str("file"), o.optInt("progress", -1).takeIf { it >= 0 })
        /** The app starts anew for each look at the printers, not knowing anything yet. Until a printer has answered, what was known before [was] better than "Connecting". */
        fun of(now: List<PrinterState>, was: List<Tile>) = now.map { s ->
            val old = was.find { it.id == s.printer.id }
            if (s.link == Link.Connecting && old != null) old.copy(name = s.printer.name)
            else { val n = s.snap?.takeIf { s.link == Link.Online && it.busy }; Tile(s.printer.id, s.printer.name, Notifier.line(s), n?.let { fileTitle(it.filename) }.orEmpty(), n?.let { (it.progress * 100).toInt().coerceIn(0, 100) }) }
        }
    }
}

/** The printers on the home screen. It has no loop of its own: it follows what the app learns while watching, and Android asks it to look every half hour. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) {
        draw(ctx, ctx.repo.look.value, ids)
        val done = goAsync(); val repo = ctx.repo
        repo.scope.launch { try { if (repo.printers.value.isNotEmpty()) repo.lookIn() } finally { done.finish() } }
    }

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)
        private fun ids(ctx: Context) = AppWidgetManager.getInstance(ctx)?.getAppWidgetIds(ComponentName(ctx, Widget::class.java)) ?: IntArray(0)
        private fun kept(ctx: Context) = runCatching { JSONArray(prefs(ctx).getString("tiles", "[]")).objects().map(Tile::from) }.getOrDefault(emptyList())

        fun follow(ctx: Context, scope: CoroutineScope, printers: Flow<List<PrinterState>>, look: Flow<Look>, checked: Flow<Map<String, Long>>) = scope.launch {
            var last = kept(ctx)
            // The time is that of the last definite answer, to the minute, so it doesn't redraw at every one.
            combine(printers, look, checked) { p, l, c -> Tile.of(p, last).also { last = it } to (l to (c.values.maxOrNull() ?: 0L) / 60_000) }.distinctUntilChanged().conflate().collect { (tiles, how) ->
                val e = prefs(ctx).edit().putString("tiles", JSONArray(tiles.map { it.toJson() }).toString()); if (how.second > 0) e.putLong("at", System.currentTimeMillis() - SystemClock.elapsedRealtime() + how.second * 60_000); e.apply()
                val ids = ids(ctx); if (ids.isNotEmpty()) draw(ctx, how.first, ids)
            }
        }

        private fun draw(ctx: Context, look: Look, ids: IntArray) {
            val dark = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            // A widget that can't be drawn must not take the watching down with it.
            runCatching { AppWidgetManager.getInstance(ctx).updateAppWidget(ids, views(ctx, kept(ctx), prefs(ctx).getLong("at", 0), Palette.of(look, dark))) }
        }

        fun views(ctx: Context, tiles: List<Tile>, at: Long, c: Palette): RemoteViews {
            fun full(x: Int) = x or (255 shl 24)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setInt(R.id.back, "setColorFilter", full(c.box)); v.setOnClickPendingIntent(R.id.all, Notifier.open(ctx, null)); v.removeAllViews(R.id.rows)
            tiles.forEach { t ->
                val r = RemoteViews(ctx.packageName, R.layout.widget_row)
                r.setTextViewText(R.id.name, t.name); r.setTextColor(R.id.name, full(c.onBox)); r.setTextViewText(R.id.line, t.line); r.setTextColor(R.id.line, full(if (t.progress != null) c.accent else c.quiet))
                r.setViewVisibility(R.id.file, if (t.file.isEmpty()) View.GONE else View.VISIBLE); r.setTextViewText(R.id.file, t.file); r.setTextColor(R.id.file, full(c.quiet))
                r.setViewVisibility(R.id.bar, if (t.progress == null) View.GONE else View.VISIBLE); r.setProgressBar(R.id.bar, 100, t.progress ?: 0, false)
                if (Build.VERSION.SDK_INT >= 31) { r.setColorStateList(R.id.bar, "setProgressTintList", ColorStateList.valueOf(full(c.accent))); r.setColorStateList(R.id.bar, "setProgressBackgroundTintList", ColorStateList.valueOf(full(c.outline))) }
                r.setOnClickPendingIntent(R.id.row, Notifier.open(ctx, t.id))
                v.addView(R.id.rows, r)
            }
            v.setTextViewText(R.id.at, if (tiles.isEmpty()) "Open Nozzlewise to add a printer" else if (at > 0) "Checked ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))}" else ""); v.setTextColor(R.id.at, full(c.quiet))
            return v
        }
    }
}
