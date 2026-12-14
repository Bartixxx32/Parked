package com.bartixxx.parked.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.bartixxx.parked.ParkedApp
import kotlinx.coroutines.launch

/**
 * Home screen widget showing the latest parking spot. Later changes are pushed by
 * [ParkedApp] observing the repository; this draws on add / restart, and again when
 * the locale, time zone or clock changes so the formatted save time stays correct.
 */
class ParkedWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in FORMAT_CHANGE_ACTIONS) {
            redraw(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        redraw(context)
    }

    private fun redraw(context: Context) {
        val pendingResult = goAsync()
        val app = context.applicationContext as ParkedApp
        app.container.applicationScope.launch {
            try {
                ParkedWidgetUpdater.refresh(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        val FORMAT_CHANGE_ACTIONS = setOf(
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
        )
    }
}
