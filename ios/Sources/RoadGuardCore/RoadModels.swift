import Foundation

public enum EnforcementCategory: String, Codable, CaseIterable, Sendable {
    case RADAR
    case CAMERA
    case CONTROL
}

public enum SpeedLimitKind: String, Codable, CaseIterable, Sendable {
    case GENERAL
    case SPECIFIC
    case TEMPORARY
    case VARIABLE
    case UNKNOWN
}

public enum SignCategory: String, Codable, CaseIterable, Sendable {
    case STOP
    case GIVE_WAY
    case PEDESTRIAN_CROSSING
    case TRAFFIC_LIGHT
    case SPEED_LIMIT
    case DANGER
    case OTHER
}

public enum SourceKind: String, Codable, CaseIterable, Sendable {
    case OFFICIAL
    case OPEN_MAP
    case COMMUNITY
    case INFERRED
    case VISUAL_AI
}

public enum VerificationState: String, Codable, CaseIterable, Sendable {
    case CONFIRMED
    case PENDING
    case INFERRED
}

public enum AlertPriority: Int, Codable, CaseIterable, Comparable, Sendable {
    case CRITICAL_NAV_HAZARD = 0
    case RELEVANT_SIGN = 1
    case RADAR_AND_SPEED = 2
    case SECONDARY_INFO = 3

    public static func < (lhs: AlertPriority, rhs: AlertPriority) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

public enum RoadProfile: String, Codable, CaseIterable, Sendable {
    case URBAN
    case CONVENTIONAL
    case DUAL_CARRIAGEWAY
    case MOTORWAY
    case NIGHT
    case CUSTOM
}

public enum GeoCountry: String, Codable, CaseIterable, Sendable {
    case ES
    case FR
    case DE
    case CH
}

public enum AudioOutputMode: String, Codable, CaseIterable, Sendable {
    case AUTO_A2DP
    case BLUETOOTH_HFP_SCO
    case PHONE_SPEAKER
}

public struct GeoPoint: Equatable, Hashable, Codable, Sendable {
    public let lat: Double
    public let lon: Double
    public let altitudeMeters: Double?

    public init(lat: Double, lon: Double, altitudeMeters: Double? = nil) {
        self.lat = lat
        self.lon = lon
        self.altitudeMeters = altitudeMeters
    }
}

public struct RoadElement: Identifiable, Equatable, Codable, Sendable {
    public let id: String
    public let category: SignCategory
    public let enforcementCategory: EnforcementCategory?
    public let position: GeoPoint
    public let bearingDegrees: Double?
    public let bidirectional: Bool
    public let roadName: String
    public let speedLimitKmh: Int?
    public let speedLimitKind: SpeedLimitKind
    public let source: SourceKind
    public let sourceLabel: String
    public let verificationState: VerificationState
    public let confidenceScore: Double
    public let updatedAtIso: String

    public init(
        id: String,
        category: SignCategory,
        enforcementCategory: EnforcementCategory? = nil,
        position: GeoPoint,
        bearingDegrees: Double? = nil,
        bidirectional: Bool = false,
        roadName: String,
        speedLimitKmh: Int? = nil,
        speedLimitKind: SpeedLimitKind,
        source: SourceKind,
        sourceLabel: String,
        verificationState: VerificationState,
        confidenceScore: Double,
        updatedAtIso: String
    ) {
        self.id = id
        self.category = category
        self.enforcementCategory = enforcementCategory
        self.position = position
        self.bearingDegrees = bearingDegrees
        self.bidirectional = bidirectional
        self.roadName = roadName
        self.speedLimitKmh = speedLimitKmh
        self.speedLimitKind = speedLimitKind
        self.source = source
        self.sourceLabel = sourceLabel
        self.verificationState = verificationState
        self.confidenceScore = confidenceScore
        self.updatedAtIso = updatedAtIso
    }
}

public struct ActiveAlert: Identifiable, Equatable, Codable, Sendable {
    public let element: RoadElement
    public let distanceMeters: Double
    public let priority: AlertPriority
    public let messageEs: String
    public let triggeredAtEpochMs: Int64

    public var id: String {
        "\(element.id)-\(priority.rawValue)"
    }

    public init(
        element: RoadElement,
        distanceMeters: Double,
        priority: AlertPriority,
        messageEs: String,
        triggeredAtEpochMs: Int64
    ) {
        self.element = element
        self.distanceMeters = distanceMeters
        self.priority = priority
        self.messageEs = messageEs
        self.triggeredAtEpochMs = triggeredAtEpochMs
    }
}

public struct SpeedEvaluation: Equatable, Codable, Sendable {
    public let currentSpeedKmh: Int
    public let limitKmh: Int?
    public let limitKind: SpeedLimitKind
    public let excessKmh: Int?
    public let isOverThreshold: Bool
    public let marginKmh: Int

    public init(
        currentSpeedKmh: Int,
        limitKmh: Int?,
        limitKind: SpeedLimitKind,
        excessKmh: Int?,
        isOverThreshold: Bool,
        marginKmh: Int
    ) {
        self.currentSpeedKmh = currentSpeedKmh
        self.limitKmh = limitKmh
        self.limitKind = limitKind
        self.excessKmh = excessKmh
        self.isOverThreshold = isOverThreshold
        self.marginKmh = marginKmh
    }
}

public struct AlertPreferences: Equatable, Codable, Sendable {
    public var enabledCategories: Set<SignCategory>
    public var enforcementAlertsEnabled: Bool
    public var cameraAlertsEnabled: Bool
    public var distanceMeters: Int?
    public var speedMarginKmh: Int
    public var voiceEnabled: Bool
    public var soundEnabled: Bool
    public var vibrationEnabled: Bool
    public var activeRouteOnly: Bool
    public var directionOnly: Bool
    public var minCooldownSeconds: Int
    public var profile: RoadProfile
    public var darkModePreferred: Bool

    public init(
        enabledCategories: Set<SignCategory> = [
            .STOP,
            .GIVE_WAY,
            .PEDESTRIAN_CROSSING,
            .TRAFFIC_LIGHT,
            .SPEED_LIMIT
        ],
        enforcementAlertsEnabled: Bool = true,
        cameraAlertsEnabled: Bool = false,
        distanceMeters: Int? = nil,
        speedMarginKmh: Int = 5,
        voiceEnabled: Bool = true,
        soundEnabled: Bool = true,
        vibrationEnabled: Bool = true,
        activeRouteOnly: Bool = true,
        directionOnly: Bool = true,
        minCooldownSeconds: Int = 20,
        profile: RoadProfile = .URBAN,
        darkModePreferred: Bool = true
    ) {
        self.enabledCategories = enabledCategories
        self.enforcementAlertsEnabled = enforcementAlertsEnabled
        self.cameraAlertsEnabled = cameraAlertsEnabled
        self.distanceMeters = distanceMeters
        self.speedMarginKmh = speedMarginKmh
        self.voiceEnabled = voiceEnabled
        self.soundEnabled = soundEnabled
        self.vibrationEnabled = vibrationEnabled
        self.activeRouteOnly = activeRouteOnly
        self.directionOnly = directionOnly
        self.minCooldownSeconds = minCooldownSeconds
        self.profile = profile
        self.darkModePreferred = darkModePreferred
    }
}

public struct SegmentProjection: Equatable, Sendable {
    public let lateralDistanceMeters: Double
    public let segmentBearingDegrees: Double
    public let projectedPoint: GeoPoint
    public let segmentProgressRatio: Double

    public init(
        lateralDistanceMeters: Double,
        segmentBearingDegrees: Double,
        projectedPoint: GeoPoint,
        segmentProgressRatio: Double
    ) {
        self.lateralDistanceMeters = lateralDistanceMeters
        self.segmentBearingDegrees = segmentBearingDegrees
        self.projectedPoint = projectedPoint
        self.segmentProgressRatio = segmentProgressRatio
    }
}

public struct RouteProjection: Equatable, Sendable {
    public let alongTrackMeters: Double
    public let lateralDistanceMeters: Double
    public let segmentBearingDegrees: Double
    public let nearestPoint: GeoPoint
    public let segmentIndex: Int

    public init(
        alongTrackMeters: Double,
        lateralDistanceMeters: Double,
        segmentBearingDegrees: Double,
        nearestPoint: GeoPoint,
        segmentIndex: Int
    ) {
        self.alongTrackMeters = alongTrackMeters
        self.lateralDistanceMeters = lateralDistanceMeters
        self.segmentBearingDegrees = segmentBearingDegrees
        self.nearestPoint = nearestPoint
        self.segmentIndex = segmentIndex
    }
}

public struct HeadingProjection: Equatable, Sendable {
    public let alongForwardMeters: Double
    public let signedLateralMeters: Double

    public init(alongForwardMeters: Double, signedLateralMeters: Double) {
        self.alongForwardMeters = alongForwardMeters
        self.signedLateralMeters = signedLateralMeters
    }
}

// MARK: - Modelos ROADGUARD PREDICT y OBD-II solo lectura

public enum PredictRiskLevel: String, Codable, CaseIterable, Sendable {
    case LOW
    case MODERATE
    case HIGH
}

public enum PredictHazardKind: String, Codable, CaseIterable, Sendable {
    case SHARP_CURVE
    case INVIVE_CORRIDOR
    case CONGESTION_PATTERN
    case ADVERSE_WEATHER
    case NOMINAL
}

public struct RoadPredictAssessment: Equatable, Sendable {
    public let riskLevel: PredictRiskLevel
    public let riskScore: Double
    public let hazardKind: PredictHazardKind
    public let minCurveRadiusMeters: Double?
    public let maxCurvaturePerMeter: Double
    public let recommendedCurveSpeedKmh: Int?
    public let source: SourceKind
    public let verificationState: VerificationState
    public let isInferredOnly: Bool
    public let claimsConfirmedRadar: Bool
    public let advisoryMessageEs: String

    public init(
        riskLevel: PredictRiskLevel,
        riskScore: Double,
        hazardKind: PredictHazardKind,
        minCurveRadiusMeters: Double?,
        maxCurvaturePerMeter: Double,
        recommendedCurveSpeedKmh: Int?,
        advisoryMessageEs: String
    ) {
        self.riskLevel = riskLevel
        self.riskScore = riskScore
        self.hazardKind = hazardKind
        self.minCurveRadiusMeters = minCurveRadiusMeters
        self.maxCurvaturePerMeter = maxCurvaturePerMeter
        self.recommendedCurveSpeedKmh = recommendedCurveSpeedKmh
        self.source = .INFERRED
        self.verificationState = .INFERRED
        self.isInferredOnly = true
        self.claimsConfirmedRadar = false
        self.advisoryMessageEs = advisoryMessageEs
    }
}

public enum Obd2PidKind: String, Codable, CaseIterable, Sendable {
    case SPEED_KMH
    case ENGINE_RPM
    case COOLANT_TEMP_C
    case BATTERY_VOLTAGE_V
}

public enum Obd2Reading: Equatable, Sendable {
    case speedKmh(Int)
    case engineRpm(Double)
    case coolantTempCelsius(Int)
    case batteryVoltage(Double)
    case supportedPidsMask(String)
}

public enum Obd2FailureReason: String, Equatable, Sendable {
    case WRITE_COMMAND_BLOCKED
    case NO_DATA
    case BUS_OR_CAN_ERROR
    case UNABLE_TO_CONNECT
    case MALFORMED_RESPONSE
}

public enum Obd2ParseOutcome: Equatable, Sendable {
    case success(Obd2Reading)
    case failure(reason: Obd2FailureReason, shouldFallbackToGnss: Bool)
}
