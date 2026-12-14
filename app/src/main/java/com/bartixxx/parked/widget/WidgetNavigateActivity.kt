package com.bartixxx.parked.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.bartixxx.parked.MainActivity
import com.bartixxx.parked.util.AppIntents

/**
 * Invisible trampoline for the widget's "Walk" button. Broadcast receivers cannot start
 * activities from the background on Android 10+, but an activity started from a
 * PendingIntent can. Falls back to opening the app when the coordinates are missing.
 */
class WidgetNavigateActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val lat = intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN)
            val lon = intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN)
            val launched = WidgetContent.isValidCoordinate(lat, lon) &&
                AppIntents.navigateTo(
                    this,
                    lat,
                    lon,
                    label = "",
                    walking = true,
                )
            if (!launched) {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
        } finally {
            finish()
        }
    }

    companion object {
        const val EXTRA_LATITUDE = "widget_latitude"
        const val EXTRA_LONGITUDE = "widget_longitude"
    }
}
