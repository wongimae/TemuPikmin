package com.example.temupikmin

import com.example.temupikmin.TripReview.Leg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripReviewTest {
    private val walk = Leg("WALK", startMs = 0, endMs = 600_000, plannedMetres = 800)
    private val bus = Leg("BUS", startMs = 600_000, endMs = 1_800_000, plannedMetres = 5_000)

    @Test
    fun spanIsCutAtTripEndExceptForTheOpenLastLeg() {
        assertEquals(600_000L, TripReview.span(walk, 0, 2, elapsedMs = 2_000_000))
        assertEquals(300_000L, TripReview.span(walk, 0, 2, elapsedMs = 300_000))
        // The last leg keeps counting after its planned end.
        assertEquals(1_900_000L, TripReview.span(bus, 1, 2, elapsedMs = 2_500_000))
    }

    @Test
    fun withoutGpsThePlannedDistanceIsReported() {
        val result = TripReview.evidence(walk.copy(coveredMs = 600_000, observedMetres = 500.0), 0, 2, 2_000_000, gpsEnabled = false)
        assertFalse(result.gps)
        assertEquals(800, result.metres)
        assertEquals("WALK", result.defaultMode)
    }

    @Test
    fun gpsDistanceIsUsedWhenItCoversEightyPercentOfTheLeg() {
        val leg = walk.copy(coveredMs = 480_000, observedMetres = 650.4)
        val result = TripReview.evidence(leg, 0, 2, 2_000_000, gpsEnabled = true)
        assertTrue(result.gps)
        assertEquals(650, result.metres)
    }

    @Test
    fun sparseGpsFallsBackToThePlan() {
        val leg = walk.copy(coveredMs = 479_999, observedMetres = 650.0)
        val result = TripReview.evidence(leg, 0, 2, 2_000_000, gpsEnabled = true)
        assertFalse(result.gps)
        assertEquals(800, result.metres)
    }

    @Test
    fun implausibleGpsDistanceFallsBackToThePlan() {
        // Short legs may read up to 2 km; longer legs up to three times the plan.
        val shortLeg = walk.copy(plannedMetres = 500, coveredMs = 600_000, observedMetres = 2_000.0)
        assertTrue(TripReview.evidence(shortLeg, 0, 2, 2_000_000, true).gps)
        assertFalse(TripReview.evidence(shortLeg.copy(observedMetres = 2_001.0), 0, 2, 2_000_000, true).gps)
        val longLeg = bus.copy(coveredMs = 1_200_000, observedMetres = 15_001.0)
        assertFalse(TripReview.evidence(longLeg, 1, 2, 1_800_000, true).gps)
        assertTrue(TripReview.evidence(longLeg.copy(observedMetres = 15_000.0), 1, 2, 1_800_000, true).gps)
    }

    @Test
    fun legsNotReachedBeforeTheTripEndedDefaultToSkip() {
        val result = TripReview.evidence(bus.copy(coveredMs = 0), 1, 2, elapsedMs = 300_000, gpsEnabled = true)
        assertFalse(result.gps)
        assertEquals("SKIP", result.defaultMode)
        assertEquals(5_000, result.metres)
    }

    @Test
    fun railVariantsMapToRailAndUnknownModesToSkip() {
        assertEquals("RAIL", TripReview.evidence(bus.copy(mode = "SUBWAY"), 1, 2, 1_800_000, false).defaultMode)
        assertEquals("RAIL", TripReview.evidence(bus.copy(mode = "TRAM"), 1, 2, 1_800_000, false).defaultMode)
        assertEquals("SKIP", TripReview.evidence(bus.copy(mode = "FERRY"), 1, 2, 1_800_000, false).defaultMode)
        assertTrue(TripReview.MODES.containsAll(listOf("WALK", "BICYCLE", "BUS", "RAIL", "DRIVE", "SKIP")))
    }
}
