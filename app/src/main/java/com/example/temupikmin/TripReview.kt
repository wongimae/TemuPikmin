package com.example.temupikmin

/**
 * Pure rules for the end-of-trip review: which distance each planned leg reports
 * and which mode its picker starts on. Kept free of Android and org.json types
 * so it can be unit tested on the JVM.
 */
object TripReview {
    /** Picker order on the review screen; the server accepts the same codes. */
    val MODES = listOf("WALK", "BICYCLE", "BUS", "RAIL", "DRIVE", "SKIP")

    /** A planned leg, with offsets in ms from the itinerary start and the GPS totals so far. */
    data class Leg(
        val mode: String,
        val startMs: Long,
        val endMs: Long,
        val plannedMetres: Int,
        val coveredMs: Long = 0L,
        val observedMetres: Double = 0.0,
    )

    data class Evidence(val gps: Boolean, val metres: Int, val defaultMode: String)

    /**
     * How long the trip was running during leg [index]. The last leg stays open
     * until the trip ends, so a late arrival still counts towards it.
     */
    fun span(leg: Leg, index: Int, count: Int, elapsedMs: Long): Long {
        val end = if (index == count - 1) elapsedMs else minOf(elapsedMs, leg.endMs)
        return end - leg.startMs
    }

    /**
     * GPS distance is used only when GPS was on, it covered at least 80% of the
     * leg's time, and the reading is plausible (at most 3x the plan, or 2 km);
     * otherwise the planned distance is reported.
     */
    fun evidence(leg: Leg, index: Int, count: Int, elapsedMs: Long, gpsEnabled: Boolean): Evidence {
        val span = span(leg, index, count, elapsedMs)
        val observed = kotlin.math.round(leg.observedMetres).toInt()
        val gps = gpsEnabled && span > 0 && leg.coveredMs >= span * 0.8 &&
            observed <= maxOf(2000, leg.plannedMetres * 3)
        val initial = when (leg.mode) {
            "SUBWAY", "TRAM" -> "RAIL"
            else -> leg.mode
        }
        val mode = if (span <= 0 || initial !in MODES) "SKIP" else initial
        return Evidence(gps, if (gps) observed else leg.plannedMetres, mode)
    }
}
