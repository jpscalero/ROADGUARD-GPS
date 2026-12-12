import Foundation

/// Motor de filtrado espacial, direccional, anti-duplicados, cooldown y cumplimiento
/// geo-legal (`ES / FR / DE / CH`) para alertas viales en tiempo real.
public final class AlertFilterEngine {

    public static let allowedDistancesMeters: [Int] = [100, 150, 250, 300, 500, 750, 1000, 1500, 2000]

    private static let maxVehicleOnRouteMeters = 45.0
    private static let maxBearingDiffDegrees = 35.0
    private static let maxBearingDiffWithCurveDegrees = 45.0
    private static let minSpeedForReliableBearingKmh = 8
    private static let dedupClusterRadiusMeters = 85.0
    private static let minNonOfficialConfidence = 0.40

    private struct CandidateAlert {
        let element: RoadElement
        let distanceMeters: Double
    }

    private var lastTriggeredByClusterEpochMs: [String: Int64] = [:]

    public init() {}

    public func evaluate(
        elements: [RoadElement],
        vehiclePosition: GeoPoint,
        vehicleBearingDegrees: Double?,
        currentSpeedKmh: Int,
        routePolyline: [GeoPoint],
        preferences: AlertPreferences,
        geoCountry: GeoCountry,
        speedEvaluation: SpeedEvaluation,
        nowEpochMs: Int64,
        respectCooldown: Bool = true
    ) -> [ActiveAlert] {
        guard !elements.isEmpty else { return [] }

        let maxDistanceMeters = Self.resolveAlertDistanceMeters(
            configuredMeters: preferences.distanceMeters,
            speedKmh: currentSpeedKmh,
            profile: preferences.profile
        )
        let lateralCorridorMeters = maxLateralCorridorMeters(profile: preferences.profile)
        let hasActiveRoute = routePolyline.count >= 2
        let vehicleProj = hasActiveRoute ? SpatialMath.projectOntoPolyline(point: vehiclePosition, polyline: routePolyline) : nil

        var spatialCandidates: [CandidateAlert] = []

        for element in elements {
            guard isAllowedByGeoCompliance(element: element, geoCountry: geoCountry) else { continue }
            guard isAllowedByUserPreferences(element: element, prefs: preferences) else { continue }
            guard isReliableEnough(element: element) else { continue }

            guard let distanceMeters = computeValidatedForwardDistance(
                element: element,
                vehiclePosition: vehiclePosition,
                vehicleBearingDegrees: vehicleBearingDegrees,
                currentSpeedKmh: currentSpeedKmh,
                hasActiveRoute: hasActiveRoute,
                vehicleProj: vehicleProj,
                routePolyline: routePolyline,
                preferences: preferences,
                maxDistanceMeters: maxDistanceMeters,
                lateralCorridorMeters: lateralCorridorMeters
            ) else {
                continue
            }

            spatialCandidates.append(CandidateAlert(element: element, distanceMeters: distanceMeters))
        }

        guard !spatialCandidates.isEmpty else { return [] }

        let deduplicated = deduplicateCandidates(spatialCandidates)
        var alerts: [ActiveAlert] = []

        for candidate in deduplicated {
            let clusterKey = buildCooldownKey(element: candidate.element)
            if respectCooldown {
                let cooldownMs = Int64(max(0, preferences.minCooldownSeconds)) * 1000
                if let lastTriggered = lastTriggeredByClusterEpochMs[clusterKey],
                   (nowEpochMs - lastTriggered) < cooldownMs {
                    continue
                }
                lastTriggeredByClusterEpochMs[clusterKey] = nowEpochMs
            }

            let priority = determinePriority(element: candidate.element, speedEvaluation: speedEvaluation)
            let message = buildSpanishMessage(
                element: candidate.element,
                distanceMeters: candidate.distanceMeters,
                geoCountry: geoCountry,
                speedEvaluation: speedEvaluation
            )

            alerts.append(
                ActiveAlert(
                    element: candidate.element,
                    distanceMeters: candidate.distanceMeters,
                    priority: priority,
                    messageEs: message,
                    triggeredAtEpochMs: nowEpochMs
                )
            )
        }

        return alerts.sorted { lhs, rhs in
            if lhs.priority != rhs.priority {
                return lhs.priority < rhs.priority
            }
            return lhs.distanceMeters < rhs.distanceMeters
        }
    }

    public func clearCooldowns() {
        lastTriggeredByClusterEpochMs.removeAll()
    }

    public static func resolveAlertDistanceMeters(
        configuredMeters: Int?,
        speedKmh: Int,
        profile: RoadProfile
    ) -> Double {
        if let configuredMeters {
            let snapped = allowedDistancesMeters.min(by: { abs($0 - configuredMeters) < abs($1 - configuredMeters) })
                ?? min(2000, max(100, configuredMeters))
            return Double(snapped)
        }

        let speedMps = Double(max(0, speedKmh)) / 3.6
        let leadSeconds: Double
        switch profile {
        case .MOTORWAY:
            leadSeconds = 17.0
        case .DUAL_CARRIAGEWAY:
            leadSeconds = 16.0
        case .NIGHT:
            leadSeconds = 15.0
        case .CONVENTIONAL, .CUSTOM:
            leadSeconds = 14.0
        case .URBAN:
            leadSeconds = 12.0
        }
        return min(1200.0, max(150.0, speedMps * leadSeconds))
    }

    private func computeValidatedForwardDistance(
        element: RoadElement,
        vehiclePosition: GeoPoint,
        vehicleBearingDegrees: Double?,
        currentSpeedKmh: Int,
        hasActiveRoute: Bool,
        vehicleProj: RouteProjection?,
        routePolyline: [GeoPoint],
        preferences: AlertPreferences,
        maxDistanceMeters: Double,
        lateralCorridorMeters: Double
    ) -> Double? {
        if hasActiveRoute, let vehicleProj, vehicleProj.lateralDistanceMeters <= Self.maxVehicleOnRouteMeters {
            guard let elemProj = SpatialMath.projectOntoPolyline(point: element.position, polyline: routePolyline) else {
                return nil
            }
            if elemProj.lateralDistanceMeters > lateralCorridorMeters {
                return nil
            }
            let alongDiff = elemProj.alongTrackMeters - vehicleProj.alongTrackMeters
            if alongDiff <= 0.0 || alongDiff > maxDistanceMeters {
                return nil
            }
            if preferences.directionOnly, !element.bidirectional, let elemBearing = element.bearingDegrees {
                let segmentDelta = SpatialMath.angularDifferenceDegrees(elemBearing, elemProj.segmentBearingDegrees)
                if segmentDelta > Self.maxBearingDiffDegrees {
                    return nil
                }
                if currentSpeedKmh >= Self.minSpeedForReliableBearingKmh, let vehicleBearing = vehicleBearingDegrees {
                    let vehicleDelta = SpatialMath.angularDifferenceDegrees(elemBearing, vehicleBearing)
                    if vehicleDelta > Self.maxBearingDiffWithCurveDegrees {
                        return nil
                    }
                }
            }
            return alongDiff
        }

        if hasActiveRoute && preferences.activeRouteOnly {
            return nil
        }

        if let vehicleBearing = vehicleBearingDegrees {
            let headingProj = SpatialMath.projectOntoHeadingVector(
                origin: vehiclePosition,
                headingDegrees: vehicleBearing,
                target: element.position
            )
            if headingProj.alongForwardMeters <= 0.0 || headingProj.alongForwardMeters > maxDistanceMeters {
                return nil
            }
            if abs(headingProj.signedLateralMeters) > lateralCorridorMeters {
                return nil
            }
            if preferences.directionOnly, !element.bidirectional, let elemBearing = element.bearingDegrees {
                let angleDiff = SpatialMath.angularDifferenceDegrees(vehicleBearing, elemBearing)
                if angleDiff > Self.maxBearingDiffDegrees {
                    return nil
                }
            }
            return SpatialMath.haversineMeters(vehiclePosition, element.position)
        }

        let rawDist = SpatialMath.haversineMeters(vehiclePosition, element.position)
        if rawDist <= 0.0 || rawDist > maxDistanceMeters {
            return nil
        }
        if preferences.directionOnly && !element.bidirectional {
            return nil
        }
        return rawDist
    }

    private func isAllowedByGeoCompliance(element: RoadElement, geoCountry: GeoCountry) -> Bool {
        switch geoCountry {
        case .ES:
            return true
        case .FR:
            return true
        case .DE:
            return element.enforcementCategory != .RADAR && element.enforcementCategory != .CAMERA
        case .CH:
            return element.enforcementCategory == nil
        }
    }

    private func isAllowedByUserPreferences(element: RoadElement, prefs: AlertPreferences) -> Bool {
        switch element.enforcementCategory {
        case .RADAR, .CONTROL:
            return prefs.enforcementAlertsEnabled
        case .CAMERA:
            return prefs.cameraAlertsEnabled
        case .none:
            return prefs.enabledCategories.contains(element.category)
        }
    }

    private func isReliableEnough(element: RoadElement) -> Bool {
        if element.source == .OFFICIAL {
            return true
        }
        return element.confidenceScore >= Self.minNonOfficialConfidence
    }

    private func deduplicateCandidates(_ candidates: [CandidateAlert]) -> [CandidateAlert] {
        let sortedByTrust = candidates.sorted { lhs, rhs in
            let rankL = sourcePriorityRank(lhs.element.source)
            let rankR = sourcePriorityRank(rhs.element.source)
            if rankL != rankR { return rankL < rankR }
            if lhs.element.confidenceScore != rhs.element.confidenceScore {
                return lhs.element.confidenceScore > rhs.element.confidenceScore
            }
            return lhs.distanceMeters < rhs.distanceMeters
        }

        var winners: [CandidateAlert] = []
        for candidate in sortedByTrust {
            let isDuplicate = winners.contains { existing in
                let sameKind = existing.element.category == candidate.element.category &&
                    existing.element.enforcementCategory == candidate.element.enforcementCategory
                guard sameKind else { return false }

                let distBetween = SpatialMath.haversineMeters(existing.element.position, candidate.element.position)
                guard distBetween <= Self.dedupClusterRadiusMeters else { return false }

                guard let b1 = existing.element.bearingDegrees,
                      let b2 = candidate.element.bearingDegrees,
                      !existing.element.bidirectional,
                      !candidate.element.bidirectional else {
                    return true
                }
                return SpatialMath.angularDifferenceDegrees(b1, b2) <= 30.0
            }
            if !isDuplicate {
                winners.append(candidate)
            }
        }
        return winners
    }

    private func determinePriority(
        element: RoadElement,
        speedEvaluation: SpeedEvaluation
    ) -> AlertPriority {
        if element.category == .DANGER && element.verificationState != .INFERRED {
            return .CRITICAL_NAV_HAZARD
        }
        if element.enforcementCategory == .RADAR && speedEvaluation.isOverThreshold {
            return .CRITICAL_NAV_HAZARD
        }
        if element.enforcementCategory == .RADAR || element.category == .SPEED_LIMIT {
            return .RADAR_AND_SPEED
        }
        if element.category == .STOP ||
            element.category == .GIVE_WAY ||
            element.category == .PEDESTRIAN_CROSSING ||
            element.category == .TRAFFIC_LIGHT {
            return .RELEVANT_SIGN
        }
        return .SECONDARY_INFO
    }

    private func buildSpanishMessage(
        element: RoadElement,
        distanceMeters: Double,
        geoCountry: GeoCountry,
        speedEvaluation: SpeedEvaluation
    ) -> String {
        let roundedDist = max(10, Int((distanceMeters / 10.0).rounded()) * 10)
        let prefix: String
        switch element.verificationState {
        case .INFERRED:
            prefix = "Posible "
        case .PENDING:
            prefix = "Aviso pendiente de verificación: "
        case .CONFIRMED:
            prefix = ""
        }

        if geoCountry == .FR && element.enforcementCategory == .RADAR {
            return "Zona de peligro en \(element.roadName). Mantenga la atención"
        }

        switch element.enforcementCategory {
        case .RADAR:
            let limitText: String
            if let speedLimit = element.speedLimitKmh, element.speedLimitKind != .UNKNOWN {
                limitText = ", límite \(speedLimit) kilómetros por hora"
            } else {
                limitText = ""
            }
            let speedWarning = speedEvaluation.isOverThreshold ? " Reduzca velocidad." : ""
            return "\(prefix)Radar a \(roundedDist) metros\(limitText).\(speedWarning)"
        case .CAMERA:
            return "\(prefix)Cámara de control de tráfico a \(roundedDist) metros en \(element.roadName)"
        case .CONTROL:
            return "\(prefix)Zona de control o acceso restringido a \(roundedDist) metros en \(element.roadName)"
        case .none:
            switch element.category {
            case .STOP:
                return "\(prefix)Señal de STOP a \(roundedDist) metros"
            case .GIVE_WAY:
                return "\(prefix)Ceda el paso a \(roundedDist) metros"
            case .PEDESTRIAN_CROSSING:
                return "\(prefix)Paso de peatones a \(roundedDist) metros"
            case .TRAFFIC_LIGHT:
                return "\(prefix)Semáforo a \(roundedDist) metros"
            case .SPEED_LIMIT:
                if let speedLimit = element.speedLimitKmh, element.speedLimitKind != .UNKNOWN {
                    return "\(prefix)Límite de \(speedLimit) a \(roundedDist) metros"
                } else {
                    return "\(prefix)Cambio de límite de velocidad a \(roundedDist) metros"
                }
            case .DANGER:
                return "\(prefix)Peligro en la vía a \(roundedDist) metros"
            case .OTHER:
                return "\(prefix)Señal vial en \(element.roadName) a \(roundedDist) metros"
            }
        }
    }

    private func buildCooldownKey(element: RoadElement) -> String {
        let latBucket = Int((element.position.lat * 1000.0).rounded())
        let lonBucket = Int((element.position.lon * 1000.0).rounded())
        let enfTag = element.enforcementCategory?.rawValue ?? "NONE"
        return "\(element.id):\(element.category.rawValue):\(enfTag):\(latBucket):\(lonBucket)"
    }

    private func sourcePriorityRank(_ source: SourceKind) -> Int {
        switch source {
        case .OFFICIAL: return 0
        case .OPEN_MAP: return 1
        case .COMMUNITY: return 2
        case .VISUAL_AI: return 3
        case .INFERRED: return 4
        }
    }

    private func maxLateralCorridorMeters(profile: RoadProfile) -> Double {
        switch profile {
        case .MOTORWAY, .DUAL_CARRIAGEWAY:
            return 15.0
        case .URBAN, .CONVENTIONAL, .NIGHT, .CUSTOM:
            return 22.0
        }
    }
}
