package com.example.temupikmin

import com.example.temupikmin.data.TrackingPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingPreferencesTest {
    @Test
    fun acceptsIntervalBoundariesAndDefault() {
        assertTrue(TrackingPreferences.isValidIntervalSeconds(1))
        assertTrue(TrackingPreferences.isValidIntervalSeconds(15))
        assertTrue(TrackingPreferences.isValidIntervalSeconds(3600))
    }

    @Test
    fun rejectsIntervalsOutsideSupportedRange() {
        assertFalse(TrackingPreferences.isValidIntervalSeconds(0))
        assertFalse(TrackingPreferences.isValidIntervalSeconds(3601))
    }
}
