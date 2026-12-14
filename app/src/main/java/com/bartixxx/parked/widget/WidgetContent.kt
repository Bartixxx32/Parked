package com.bartixxx.parked.widget

import com.bartixxx.parked.data.db.ParkingSpot

/**
 * What the home screen widget shows, derived from the latest saved spot.
 * Kept free of Android classes so it can be unit tested on the JVM.
 *
 * The time is absolute (not "2 h ago") so the widget never needs periodic updates.
 */
data class WidgetContent(
    val isEmpty: Boolean,
    val timeText: String = "",
    val note: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    val hasCoordinates: Boolean get() = latitude != null && longitude != null

    companion object {
        val EMPTY = WidgetContent(isEmpty = true)

        fun from(spot: ParkingSpot?, formatTime: (Long) -> String): WidgetContent {
            if (spot == null) return EMPTY
            val validCoordinates = isValidCoordinate(spot.latitude, spot.longitude)
            return WidgetContent(
                isEmpty = false,
                timeText = formatTime(spot.savedAtEpochMs),
                note = spot.note.trim().lineSequence().firstOrNull().orEmpty().trim(),
                latitude = spot.latitude.takeIf { validCoordinates },
                longitude = spot.longitude.takeIf { validCoordinates },
            )
        }

        fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
            latitude.isFinite() && longitude.isFinite() &&
                latitude in -90.0..90.0 && longitude in -180.0..180.0
    }
}
