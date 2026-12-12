package com.roadguard.core

enum class EnforcementCategory { RADAR, CAMERA, CONTROL }

enum class SpeedLimitKind { GENERAL, SPECIFIC, TEMPORARY, VARIABLE, UNKNOWN }

enum class SignCategory { STOP, GIVE_WAY, PEDESTRIAN_CROSSING, TRAFFIC_LIGHT, SPEED_LIMIT, DANGER, OTHER }

enum class SourceKind { OFFICIAL, OPEN_MAP, COMMUNITY, INFERRED, VISUAL_AI }

enum class VerificationState { CONFIRMED, PENDING, INFERRED }

enum class AlertPriority { CRITICAL_NAV_HAZARD, RELEVANT_SIGN, RADAR_AND_SPEED, SECONDARY_INFO }

enum class RoadProfile { URBAN, CONVENTIONAL, DUAL_CARRIAGEWAY, MOTORWAY, NIGHT, CUSTOM }

enum class GeoCountry { ES, FR, DE, CH }

enum class AudioOutputMode { AUTO_A2DP, BLUETOOTH_HFP_SCO, PHONE_SPEAKER }

data class GeoPoint(
    val lat: Double,
    val lon: Double,
    val altitudeMeters: Double? = null
)

data class RoadElement(
    val id: String,
    val category: SignCategory,
    val enforcementCategory: EnforcementCategory? = null,
    val position: GeoPoint,
    val bearingDegrees: Double?,
    val bidirectional: Boolean,
    val roadName: String,
    val speedLimitKmh: Int?,
    val speedLimitKind: SpeedLimitKind,
    val source: SourceKind,
    val sourceLabel: String,
    val verificationState: VerificationState,
    val confidenceScore: Double,
    val updatedAtIso: String
)

data class ActiveAlert(
    val element: RoadElement,
    val distanceMeters: Double,
    val priority: AlertPriority,
    val messageEs: String,
    val triggeredAtEpochMs: Long
)

data class SpeedEvaluation(
    val currentSpeedKmh: Int,
    val limitKmh: Int?,
    val limitKind: SpeedLimitKind,
    val excessKmh: Int?,
    val isOverThreshold: Boolean,
    val marginKmh: Int
)

data class AlertPreferences(
    val enabledCategories: Set<SignCategory> = setOf(
        SignCategory.STOP,
        SignCategory.GIVE_WAY,
        SignCategory.PEDESTRIAN_CROSSING,
        SignCategory.TRAFFIC_LIGHT,
        SignCategory.SPEED_LIMIT
    ),
    val enforcementAlertsEnabled: Boolean = true,
    val cameraAlertsEnabled: Boolean = false,
    val distanceMeters: Int? = null,
    val speedMarginKmh: Int = 5,
    val voiceEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val activeRouteOnly: Boolean = true,
    val directionOnly: Boolean = true,
    val minCooldownSeconds: Int = 20,
    val profile: RoadProfile = RoadProfile.URBAN,
    val darkModePreferred: Boolean = true
)

data class SegmentProjection(
    val lateralDistanceMeters: Double,
    val segmentBearingDegrees: Double,
    val projectedPoint: GeoPoint,
    val segmentProgressRatio: Double
)

data class RouteProjection(
    val alongTrackMeters: Double,
    val lateralDistanceMeters: Double,
    val segmentBearingDegrees: Double,
    val nearestPoint: GeoPoint,
    val segmentIndex: Int
)
