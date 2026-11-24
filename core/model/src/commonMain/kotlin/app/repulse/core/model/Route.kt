package app.repulse.core.model

/** One accepted GPS fix of an outdoor workout's route. */
data class RoutePoint(
    val epochMs: Long,
    val latitude: Double,
    val longitude: Double,
    /** Horizontal accuracy in metres (68% radius). */
    val accuracyM: Float,
    /** Height above the WGS84 ellipsoid in metres, when the fix had one. */
    val altitudeM: Double? = null,
) {
    val plausible: Boolean
        get() = latitude in -90.0..90.0 && longitude in -180.0..180.0 && latitude.isFinite() && longitude.isFinite() &&
            accuracyM.isFinite() && accuracyM in 0f..200f && (altitudeM == null || altitudeM in -500.0..9_000.0)
}
