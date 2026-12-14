package com.bartixxx.parked.widget

import com.bartixxx.parked.data.db.ParkingSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetContentTest {

    private fun spot(
        lat: Double = 52.1,
        lon: Double = 21.0,
        note: String = "",
        savedAt: Long = 1_000L,
    ) = ParkingSpot(
        latitude = lat,
        longitude = lon,
        savedAtEpochMs = savedAt,
        fixTimeEpochMs = savedAt,
        note = note,
    )

    private val format: (Long) -> String = { "t=$it" }

    @Test
    fun nullSpotIsEmpty() {
        val content = WidgetContent.from(null, format)
        assertTrue(content.isEmpty)
        assertFalse(content.hasCoordinates)
    }

    @Test
    fun spotMapsTimeNoteAndCoordinates() {
        val content = WidgetContent.from(spot(note = "Level 2", savedAt = 42L), format)
        assertFalse(content.isEmpty)
        assertEquals("t=42", content.timeText)
        assertEquals("Level 2", content.note)
        assertEquals(52.1, content.latitude!!, 0.0)
        assertEquals(21.0, content.longitude!!, 0.0)
        assertTrue(content.hasCoordinates)
    }

    @Test
    fun noteUsesFirstLineOnly() {
        val content = WidgetContent.from(spot(note = "  Row B \nnear the lift"), format)
        assertEquals("Row B", content.note)
    }

    @Test
    fun blankNoteIsEmptyString() {
        assertEquals("", WidgetContent.from(spot(note = "  \n "), format).note)
    }

    @Test
    fun invalidCoordinatesAreDropped() {
        val content = WidgetContent.from(spot(lat = 123.0), format)
        assertFalse(content.isEmpty)
        assertNull(content.latitude)
        assertNull(content.longitude)
        assertFalse(content.hasCoordinates)

        val nan = WidgetContent.from(spot(lon = Double.NaN), format)
        assertNull(nan.latitude)
        assertNull(nan.longitude)
        assertFalse(nan.hasCoordinates)
    }
}
