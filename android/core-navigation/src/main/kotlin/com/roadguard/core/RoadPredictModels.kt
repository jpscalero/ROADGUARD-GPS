package com.roadguard.core

enum class PredictEventKind {
    SHARP_CURVE,
    SPEED_TRANSITION,
    TUNNEL_AHEAD,
    BRIDGE_AHEAD,
    ROADWORKS_ZONE,
    URBAN_ENTRY,
    STEEP_GRADE
}

enum class PredictSeverity {
    INFO,
    CAUTION,
    HIGH_ATTENTION
}

data class RoadSegmentHint(
    val startAlongMeters: Double,
    val endAlongMeters: Double,
    val roadName: String = "",
    val speedLimitKmh: Int? = null,
    val speedLimitKind: SpeedLimitKind = SpeedLimitKind.UNKNOWN,
    val isTunnel: Boolean = false,
    val isBridge: Boolean = false,
    val hasRoadworks: Boolean = false,
    val isUrbanArea: Boolean = false
)

data class PredictEvent(
    val id: String,
    val kind: PredictEventKind,
    val severity: PredictSeverity,
    val position: GeoPoint,
    val distanceAheadMeters: Double,
    val curvatureRadiusMeters: Double? = null,
    val slopePercent: Double? = null,
    val targetSpeedLimitKmh: Int? = null,
    val messageEs: String,
    val verificationState: VerificationState = VerificationState.INFERRED,
    val source: SourceKind = SourceKind.INFERRED
)
