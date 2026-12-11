package app.biohacker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import app.biohacker.MainActivity
import app.biohacker.R
import app.biohacker.container
import app.biohacker.domain.Mod
import app.biohacker.domain.State
import app.biohacker.domain.Sys
import app.biohacker.domain.Trial
import app.biohacker.localized
import app.biohacker.ru
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Today's trials on the home screen (#1): every mod on trial with its day, in a list that scrolls, and a
 * box to tick it done for today without opening the lab; below, whether today's readings are taken. The
 * title and the readings line open the app.
 */
class TrialsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val co = context.container
        co.scope.launch {
            try { draw(context, co.repo.refresh()) } finally { pending.finish() }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TOGGLE) return super.onReceive(context, intent)
        val mod = intent.getStringExtra(MOD) ?: return
        val pending = goAsync()
        val co = context.container
        co.scope.launch {
            try {
                val s = co.repo.state.value ?: co.repo.refresh()
                val today = co.repo.today()
                // the trial may have ended since the widget was drawn: only a running one is ticked
                if (s.running.any { it.mod == mod && !it.ready(today) }) co.repo.mark(today, mod, !s.done(today, mod))
                co.repo.state.value?.let { draw(context, it) }
            } finally { pending.finish() }
        }
    }

    companion object {
        private const val TOGGLE = "app.biohacker.widget.TOGGLE"
        internal const val MOD = "mod"

        /** Redraws every placed widget from [s]: the frame here, the list through [RowsService]. */
        fun draw(context: Context, s: State) {
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, TrialsWidget::class.java))
            if (ids.isEmpty()) return
            for (id in ids) m.updateAppWidget(id, views(context, s, id))
            @Suppress("DEPRECATION") m.notifyAppWidgetViewDataChanged(ids, R.id.widget_rows)
        }

        internal fun views(context: Context, s: State, id: Int = 0): RemoteViews {
            val c = context.localized()
            val co = context.container
            val today = co.repo.today()
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val v = RemoteViews(context.packageName, R.layout.widget_trials)
            v.setOnClickPendingIntent(R.id.widget_root, open)
            v.setOnClickPendingIntent(R.id.widget_title, open)
            v.setOnClickPendingIntent(R.id.widget_readings, open)
            v.setOnClickPendingIntent(R.id.widget_empty, open)
            v.setTextViewText(R.id.widget_title, c.getString(R.string.widget_title))
            val trials = rows(context, s)
            val done = trials.count { (t, _) -> s.done(today, t.mod) }
            v.setTextViewText(R.id.widget_count, if (trials.isEmpty()) "" else "$done/${trials.size}")
            v.setTextViewText(R.id.widget_empty, c.getString(R.string.widget_empty))
            v.setViewVisibility(R.id.widget_empty, if (trials.isEmpty()) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_rows, if (trials.isEmpty()) View.GONE else View.VISIBLE)
            // the list comes from the service; the uri keeps each placed widget's list its own
            val svc = Intent(context, RowsService::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            svc.data = Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME))
            @Suppress("DEPRECATION") v.setRemoteAdapter(R.id.widget_rows, svc)
            // a tick on a row: the row fills in which mod (a template must be mutable to take it)
            val tick = Intent(context, TrialsWidget::class.java).setAction(TOGGLE)
            v.setPendingIntentTemplate(R.id.widget_rows, PendingIntent.getBroadcast(context, 1, tick, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val taken = s.reading(today) != null
            v.setTextViewText(R.id.widget_readings, c.getString(if (taken) R.string.widget_readings_done else R.string.widget_readings_due))
            v.setTextColor(R.id.widget_readings, if (taken) 0xFF5BE39A.toInt() else 0xFFFFB547.toInt())
            return v
        }

        /** The mods on trial, in the order they were put on. */
        internal fun rows(context: Context, s: State): List<Pair<Trial, Mod>> {
            val cat = context.container.catalog
            return s.running.mapNotNull { t -> cat[t.mod]?.let { t to it } }
        }

        /** One row: the system's lamp, the mod, its day, and the box. */
        internal fun row(context: Context, s: State, t: Trial, mod: Mod): RemoteViews {
            val c = context.localized()
            val today = context.container.repo.today()
            val r = RemoteViews(context.packageName, R.layout.widget_row)
            r.setTextColor(R.id.row_dot, sysColor(mod.sys))
            r.setTextViewText(R.id.row_name, mod.name(c.ru))
            val ready = t.ready(today)
            r.setTextViewText(R.id.row_day, if (ready) c.getString(R.string.widget_ready, mod.code) else c.getString(R.string.widget_day, mod.code, t.day(today), t.days))
            if (ready) {
                // the protocol is waiting in the lab: nothing to tick
                r.setInt(R.id.row_box, "setBackgroundResource", R.drawable.widget_box_ready)
                r.setTextViewText(R.id.row_box, "")
            } else {
                val on = s.done(today, t.mod)
                r.setInt(R.id.row_box, "setBackgroundResource", if (on) R.drawable.widget_box_on else R.drawable.widget_box_off)
                r.setTextViewText(R.id.row_box, if (on) "✓" else "")
                r.setTextColor(R.id.row_box, 0xFF0B2240.toInt())
                // the whole row ticks, not only the box: easier to hit with a thumb
                r.setOnClickFillInIntent(R.id.row, Intent().putExtra(MOD, t.mod))
            }
            return r
        }

        /** The system's lamp, as on the blueprint. */
        private fun sysColor(s: Sys): Int = app.biohacker.ui.theme.C.sys(s).let {
            android.graphics.Color.argb((it.alpha * 255).toInt(), (it.red * 255).toInt(), (it.green * 255).toInt(), (it.blue * 255).toInt())
        }
    }
}

/** The widget's list, row by row, so it can scroll however many mods are on trial. */
class RowsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Rows(applicationContext)
}

private class Rows(private val c: Context) : RemoteViewsService.RemoteViewsFactory {
    private var state: State? = null
    private var items: List<Pair<Trial, Mod>> = emptyList()

    override fun onCreate() {}
    override fun onDataSetChanged() {
        val repo = c.container.repo
        val s = repo.state.value ?: runBlocking { repo.refresh() }
        state = s
        items = TrialsWidget.rows(c, s)
    }
    override fun onDestroy() {}
    override fun getCount() = items.size
    override fun getViewAt(position: Int): RemoteViews? {
        val s = state ?: return null
        val (t, m) = items.getOrNull(position) ?: return null
        return TrialsWidget.row(c, s, t, m)
    }
    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount() = 1
    override fun getItemId(position: Int) = items.getOrNull(position)?.first?.id ?: position.toLong()
    override fun hasStableIds() = true
}
