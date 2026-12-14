package com.bartixxx.parked.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.bartixxx.parked.MainActivity
import com.bartixxx.parked.ParkedApp
import com.bartixxx.parked.R
import com.bartixxx.parked.ui.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Builds the widget RemoteViews and pushes them to every widget instance. */
object ParkedWidgetUpdater {

    private const val TAG = "Widget"
    private const val REQUEST_OPEN = 1
    private const val REQUEST_WALK = 2

    /** Serializes redraws so a slow, older read can never overwrite a newer one. */
    private val mutex = Mutex()

    private fun widgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, ParkedWidgetProvider::class.java))

    /**
     * Reads the latest spot and redraws every widget instance. All callers go through
     * this single locked path and read the database inside the lock, so the last
     * refresh always shows the current state. Failures are logged and swallowed, or
     * rethrown when [rethrow] is set so the caller can retry.
     */
    suspend fun refresh(context: Context, rethrow: Boolean = false) {
        val app = context.applicationContext as ParkedApp
        try {
            mutex.withLock {
                val ids = widgetIds(context)
                if (ids.isEmpty()) return
                val spot = app.container.parkingRepository.latestSpot()
                val views = build(context, WidgetContent.from(spot, Formatters::dateTime))
                AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (rethrow) throw e
            app.container.diagnosticsRepository
                .error(TAG, "Widget update failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun build(context: Context, content: WidgetContent): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_parked)
        val openIntent = openAppIntent(context)
        views.setOnClickPendingIntent(R.id.widget_root, openIntent)
        views.setOnClickPendingIntent(R.id.widget_open, openIntent)

        if (content.isEmpty) {
            views.setViewVisibility(R.id.widget_details, View.GONE)
            views.setViewVisibility(R.id.widget_actions, View.GONE)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            return views
        }

        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setViewVisibility(R.id.widget_details, View.VISIBLE)
        views.setViewVisibility(R.id.widget_actions, View.VISIBLE)
        views.setTextViewText(R.id.widget_time, content.timeText)
        if (content.note.isBlank()) {
            views.setViewVisibility(R.id.widget_note, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_note, View.VISIBLE)
            views.setTextViewText(R.id.widget_note, content.note)
        }
        views.setOnClickPendingIntent(R.id.widget_walk, walkIntent(context, content))
        return views
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun walkIntent(context: Context, content: WidgetContent): PendingIntent {
        val intent = Intent(context, WidgetNavigateActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val lat = content.latitude
        val lon = content.longitude
        if (lat != null && lon != null) {
            intent.putExtra(WidgetNavigateActivity.EXTRA_LATITUDE, lat)
            intent.putExtra(WidgetNavigateActivity.EXTRA_LONGITUDE, lon)
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_WALK,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
