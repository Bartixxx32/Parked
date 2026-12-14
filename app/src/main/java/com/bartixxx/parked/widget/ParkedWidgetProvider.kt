package com.bartixxx.parked.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import com.bartixxx.parked.ParkedApp
import kotlinx.coroutines.launch

/**
 * Home screen widget showing the latest parking spot. Later changes are pushed by
 * [ParkedApp] observing the repository; this only draws on add / restart.
 */
class ParkedWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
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
}
