import XCTest
@testable import RoadGuardCore

final class RoadGuardCoreTests: XCTestCase {

    private let origin = GeoPoint(lat: 40.4500, lon: -3.7500)

    private func offsetMeters(
        from base: GeoPoint,
        northMeters: Double = 0.0,
        eastMeters: Double = 0.0
    ) -> GeoPoint {
        let metersPerDegLat = SpatialMath.earthRadiusMeters * Double.pi / 180.0
        let metersPerDegLon = metersPerDegLat * cos(base.lat * Double.pi / 180.0)
        return GeoPoint(
            lat: base.lat + northMeters / metersPerDegLat,
            lon: base.lon + eastMeters / metersPerDegLon
        )
    }

    private func makeElement(
        id: String = "elem-1",
        category: SignCategory = .OTHER,
        enforcementCategory: EnforcementCategory? = .RADAR,
        position: GeoPoint,
        bearingDegrees: Double? = 0.0,
        bidirectional: Bool = false,
        roadName: String = "A-6",
        speedLimitKmh: Int? = 120,
        speedLimitKind: SpeedLimitKind = .SPECIFIC,
        source: SourceKind = .OFFICIAL,
        sourceLabel: String = "DGT",
        verificationState: VerificationState = .CONFIRMED,
        confidenceScore: Double = 0.98
    ) -> RoadElement {
        RoadElement(
            id: id,
            category: category,
            enforcementCategory: enforcementCategory,
            position: position,
            bearingDegrees: bearingDegrees,
            bidirectional: bidirectional,
            roadName: roadName,
            speedLimitKmh: speedLimitKmh,
            speedLimitKind: speedLimitKind,
            source: source,
            sourceLabel: sourceLabel,
            verificationState: verificationState,
            confidenceScore: confidenceScore,
            updatedAtIso: "2026-12-11T12:00:00Z"
        )
    }

    private func makeSpeedEval(
        speedKmh: Int = 100,
        limitKmh: Int? = 120,
        limitKind: SpeedLimitKind = .SPECIFIC,
        isOver: Bool = false,
        marginKmh: Int = 5
    ) -> SpeedEvaluation {
        let excess = (limitKmh != nil && speedKmh > limitKmh!) ? (speedKmh - limitKmh!) : nil
        return SpeedEvaluation(
            currentSpeedKmh: speedKmh,
            limitKmh: limitKmh,
            limitKind: limitKind,
            excessKmh: excess,
            isOverThreshold: isOver,
            marginKmh: marginKmh
        )
    }

    // MARK: - SpatialMath

    func testSpatialMathHaversineBearingProjectionAndMengerRadius() {
        XCTAssertEqual(SpatialMath.haversineMeters(origin, origin), 0.0, accuracy: 1e-6)

        let north1Km = offsetMeters(from: origin, northMeters: 1000.0)
        XCTAssertEqual(SpatialMath.haversineMeters(origin, north1Km), 1000.0, accuracy: 0.5)

        let east500 = offsetMeters(from: origin, eastMeters: 500.0)
        XCTAssertEqual(SpatialMath.initialBearingDegrees(from: origin, to: north1Km), 0.0, accuracy: 0.1)
        XCTAssertEqual(SpatialMath.initialBearingDegrees(from: origin, to: east500), 90.0, accuracy: 0.1)
        XCTAssertEqual(SpatialMath.angularDifferenceDegrees(355.0, 5.0), 10.0, accuracy: 1e-6)
        XCTAssertEqual(SpatialMath.angularDifferenceDegrees(0.0, 180.0), 180.0, accuracy: 1e-6)

        // Proyección sobre polilínea en L (1 km Norte + 1 km Este)
        let corner = offsetMeters(from: origin, northMeters: 1000.0)
        let endEast = offsetMeters(from: corner, eastMeters: 1000.0)
        let lRoute = [origin, corner, endEast]
        XCTAssertNil(SpatialMath.projectOntoPolyline(point: origin, polyline: [origin]))

        let probe = offsetMeters(from: corner, northMeters: 15.0, eastMeters: 300.0)
        let proj = SpatialMath.projectOntoPolyline(point: probe, polyline: lRoute)
        XCTAssertNotNil(proj)
        XCTAssertEqual(proj?.segmentIndex, 1)
        XCTAssertEqual(proj?.lateralDistanceMeters ?? -1, 15.0, accuracy: 0.5)
        XCTAssertEqual(proj?.alongTrackMeters ?? -1, 1300.0, accuracy: 2.5)
        XCTAssertEqual(SpatialMath.totalPolylineLengthMeters(lRoute), 2000.0, accuracy: 2.0)

        // Curvatura de Menger: tramo recto -> nil; arco de radio conocido ~50 m -> ~50 m
        let straightMid = offsetMeters(from: origin, northMeters: 100.0)
        let straightEnd = offsetMeters(from: origin, northMeters: 200.0)
        XCTAssertNil(SpatialMath.mengerRadiusMeters(p1: origin, p2: straightMid, p3: straightEnd))

        let rTarget = 50.0
        let c1 = offsetMeters(from: origin, northMeters: 0.0, eastMeters: -rTarget)
        let c2 = offsetMeters(from: origin, northMeters: rTarget, eastMeters: 0.0)
        let c3 = offsetMeters(from: origin, northMeters: 0.0, eastMeters: rTarget)
        let radius = SpatialMath.mengerRadiusMeters(p1: c1, p2: c2, p3: c3)
        XCTAssertNotNil(radius)
        XCTAssertEqual(radius ?? 0.0, rTarget, accuracy: 1.5)
    }

    // MARK: - AlertFilterEngine

    func testAlertFilterRejectsParallelOppositeDeduplicatesAndAppliesGeoCompliance() {
        let engine = AlertFilterEngine()
        let northRoute = [
            origin,
            offsetMeters(from: origin, northMeters: 1000.0),
            offsetMeters(from: origin, northMeters: 2500.0)
        ]

        // 1. Rechazo paralelas (> 15 m en MOTORWAY) y sentido contrario (180°)
        let parallelRadar = makeElement(
            id: "parallel-20m",
            position: offsetMeters(from: origin, northMeters: 300.0, eastMeters: 20.0),
            bearingDegrees: 0.0
        )
        let oppositeRadar = makeElement(
            id: "opposite-180",
            position: offsetMeters(from: origin, northMeters: 350.0),
            bearingDegrees: 180.0,
            bidirectional: false
        )
        let mainOfficialRadar = makeElement(
            id: "main-official",
            position: offsetMeters(from: origin, northMeters: 400.0, eastMeters: 3.0),
            bearingDegrees: 0.0,
            source: .OFFICIAL,
            confidenceScore: 0.99
        )
        let communityDupRadar = makeElement(
            id: "main-community-dup",
            position: offsetMeters(from: origin, northMeters: 415.0, eastMeters: 4.0),
            bearingDegrees: 0.0,
            source: .COMMUNITY,
            verificationState: .PENDING,
            confidenceScore: 0.72
        )

        let motorwayPrefs = AlertPreferences(
            distanceMeters: 1000,
            minCooldownSeconds: 20,
            profile: .MOTORWAY
        )
        let esAlerts = engine.evaluate(
            elements: [parallelRadar, oppositeRadar, communityDupRadar, mainOfficialRadar],
            vehiclePosition: origin,
            vehicleBearingDegrees: 0.0,
            currentSpeedKmh: 120,
            routePolyline: northRoute,
            preferences: motorwayPrefs,
            geoCountry: .ES,
            speedEvaluation: makeSpeedEval(speedKmh: 120),
            nowEpochMs: 1_000_000,
            respectCooldown: true
        )
        XCTAssertEqual(esAlerts.map(\.element.id), ["main-official"])
        XCTAssertTrue(esAlerts.first?.messageEs.contains("Radar a ") ?? false)

        // Cooldown activo a +10s
        let suppressed = engine.evaluate(
            elements: [mainOfficialRadar],
            vehiclePosition: origin,
            vehicleBearingDegrees: 0.0,
            currentSpeedKmh: 120,
            routePolyline: northRoute,
            preferences: motorwayPrefs,
            geoCountry: .ES,
            speedEvaluation: makeSpeedEval(speedKmh: 120),
            nowEpochMs: 1_010_000,
            respectCooldown: true
        )
        XCTAssertTrue(suppressed.isEmpty)

        // Distancias configurables 100..2000 m + AUTO dependiente de velocidad
        XCTAssertEqual(AlertFilterEngine.resolveAlertDistanceMeters(configuredMeters: 100, speedKmh: 80, profile: .URBAN), 100.0)
        XCTAssertEqual(AlertFilterEngine.resolveAlertDistanceMeters(configuredMeters: 2000, speedKmh: 120, profile: .MOTORWAY), 2000.0)
        let autoUrban = AlertFilterEngine.resolveAlertDistanceMeters(configuredMeters: nil, speedKmh: 30, profile: .URBAN)
        let autoMotorway = AlertFilterEngine.resolveAlertDistanceMeters(configuredMeters: nil, speedKmh: 120, profile: .MOTORWAY)
        XCTAssertEqual(autoUrban, 150.0, accuracy: 0.1)
        XCTAssertEqual(autoMotorway, (120.0 / 3.6) * 17.0, accuracy: 0.5)
        XCTAssertGreaterThan(autoMotorway, autoUrban)

        // Geo-cumplimiento ES / FR / DE / CH
        let camera = makeElement(
            id: "cam-cctv",
            category: .OTHER,
            enforcementCategory: .CAMERA,
            position: offsetMeters(from: origin, northMeters: 300.0),
            speedLimitKmh: nil,
            speedLimitKind: .UNKNOWN
        )
        let controlZbe = makeElement(
            id: "ctrl-zbe",
            category: .OTHER,
            enforcementCategory: .CONTROL,
            position: offsetMeters(from: origin, northMeters: 350.0),
            speedLimitKmh: nil,
            speedLimitKind: .UNKNOWN
        )
        let stopSign = makeElement(
            id: "sign-stop",
            category: .STOP,
            enforcementCategory: nil,
            position: offsetMeters(from: origin, northMeters: 450.0),
            speedLimitKmh: nil,
            speedLimitKind: .UNKNOWN
        )
        let geoPrefs = AlertPreferences(
            enabledCategories: [.STOP],
            enforcementAlertsEnabled: true,
            cameraAlertsEnabled: true,
            distanceMeters: 1000
        )
        let geoElements = [mainOfficialRadar, camera, controlZbe, stopSign]

        let frAlerts = engine.evaluate(
            elements: geoElements,
            vehiclePosition: origin,
            vehicleBearingDegrees: 0.0,
            currentSpeedKmh: 90,
            routePolyline: northRoute,
            preferences: geoPrefs,
            geoCountry: .FR,
            speedEvaluation: makeSpeedEval(speedKmh: 90),
            nowEpochMs: 2_000_000,
            respectCooldown: false
        )
        let frRadarMsg = frAlerts.first(where: { $0.element.id == "main-official" })?.messageEs ?? ""
        XCTAssertTrue(frRadarMsg.hasPrefix("Zona de peligro"))
        XCTAssertFalse(frRadarMsg.contains("Radar a "))

        let deAlerts = engine.evaluate(
            elements: geoElements,
            vehiclePosition: origin,
            vehicleBearingDegrees: 0.0,
            currentSpeedKmh: 90,
            routePolyline: northRoute,
            preferences: geoPrefs,
            geoCountry: .DE,
            speedEvaluation: makeSpeedEval(speedKmh: 90),
            nowEpochMs: 2_000_000,
            respectCooldown: false
        )
        XCTAssertEqual(Set(deAlerts.map(\.element.id)), Set(["ctrl-zbe", "sign-stop"]))

        let chAlerts = engine.evaluate(
            elements: geoElements,
            vehiclePosition: origin,
            vehicleBearingDegrees: 0.0,
            currentSpeedKmh: 90,
            routePolyline: northRoute,
            preferences: geoPrefs,
            geoCountry: .CH,
            speedEvaluation: makeSpeedEval(speedKmh: 90),
            nowEpochMs: 2_000_000,
            respectCooldown: false
        )
        XCTAssertEqual(chAlerts.map(\.element.id), ["sign-stop"])
    }

    // MARK: - SpeedLimitEvaluator

    func testSpeedLimitEvaluatorUnknownAndAllMarginsWithHysteresis() {
        let evaluator = SpeedLimitEvaluator()
        XCTAssertEqual(SpeedLimitEvaluator.allowedMarginsKmh, [0, 3, 5, 10, 15])

        let unknownRes = evaluator.evaluate(
            currentSpeedKmh: 135,
            limitKmh: nil,
            limitKind: .UNKNOWN,
            marginKmh: 5
        )
        XCTAssertNil(unknownRes.limitKmh)
        XCTAssertEqual(unknownRes.limitKind, .UNKNOWN)
        XCTAssertNil(unknownRes.excessKmh)
        XCTAssertFalse(unknownRes.isOverThreshold)

        // Incluso si llega un valor con kind UNKNOWN, no inventa ni alerta
        let unknownResidual = evaluator.evaluate(
            currentSpeedKmh: 120,
            limitKmh: 50,
            limitKind: .UNKNOWN,
            marginKmh: 0
        )
        XCTAssertNil(unknownResidual.limitKmh)
        XCTAssertEqual(unknownResidual.limitKind, .UNKNOWN)
        XCTAssertFalse(unknownResidual.isOverThreshold)

        let limit = 100
        for margin in SpeedLimitEvaluator.allowedMarginsKmh {
            evaluator.reset()
            let threshold = limit + margin

            let atEdge = evaluator.evaluate(currentSpeedKmh: threshold, limitKmh: limit, limitKind: .SPECIFIC, marginKmh: margin)
            XCTAssertFalse(atEdge.isOverThreshold)

            let above = evaluator.evaluate(currentSpeedKmh: threshold + 1, limitKmh: limit, limitKind: .SPECIFIC, marginKmh: margin)
            XCTAssertTrue(above.isOverThreshold)
            XCTAssertEqual(above.excessKmh, margin + 1)

            let exitFloor = max(threshold - SpeedLimitEvaluator.defaultHysteresisKmh, limit)
            if threshold > exitFloor {
                let insideBand = evaluator.evaluate(currentSpeedKmh: exitFloor + 1, limitKmh: limit, limitKind: .SPECIFIC, marginKmh: margin)
                XCTAssertTrue(insideBand.isOverThreshold)
            }
            let cleared = evaluator.evaluate(currentSpeedKmh: exitFloor, limitKmh: limit, limitKind: .SPECIFIC, marginKmh: margin)
            XCTAssertFalse(cleared.isOverThreshold)
        }
    }

    // MARK: - RoadGuardPredictEngine

    func testPredictEngineComputesMengerCurveAndAlwaysMarksInferred() {
        let predict = RoadGuardPredictEngine()
        let curvePolyline = [
            offsetMeters(from: origin, northMeters: 0.0, eastMeters: -45.0),
            offsetMeters(from: origin, northMeters: 45.0, eastMeters: 0.0),
            offsetMeters(from: origin, northMeters: 0.0, eastMeters: 45.0)
        ]

        let assessment = predict.assessUpcomingCorridor(
            upcomingPolyline: curvePolyline,
            currentSpeedKmh: 90,
            isInviveCorridor: false,
            historicalIncidentDensity: 0.2,
            weatherRiskFactor: 0.1
        )
        XCTAssertEqual(assessment.hazardKind, .SHARP_CURVE)
        XCTAssertEqual(assessment.source, .INFERRED)
        XCTAssertEqual(assessment.verificationState, .INFERRED)
        XCTAssertTrue(assessment.isInferredOnly)
        XCTAssertFalse(assessment.claimsConfirmedRadar)
        XCTAssertNotNil(assessment.minCurveRadiusMeters)
        XCTAssertEqual(assessment.minCurveRadiusMeters ?? 0.0, 45.0, accuracy: 2.0)
        XCTAssertGreaterThan(assessment.maxCurvaturePerMeter, 0.015)
        XCTAssertNotNil(assessment.recommendedCurveSpeedKmh)
        XCTAssertNotEqual(assessment.riskLevel, .LOW)

        let inferredElem = predict.buildInferredRoadElement(
            id: "pred-curve-1",
            position: curvePolyline[1],
            bearingDegrees: 90.0,
            roadName: "M-607",
            assessment: assessment,
            updatedAtIso: "2026-12-11T12:00:00Z"
        )
        XCTAssertNotNil(inferredElem)
        XCTAssertEqual(inferredElem?.source, .INFERRED)
        XCTAssertEqual(inferredElem?.verificationState, .INFERRED)
        XCTAssertEqual(inferredElem?.speedLimitKind, .UNKNOWN)
        XCTAssertNil(inferredElem?.speedLimitKmh)
        XCTAssertNil(inferredElem?.enforcementCategory)
    }

    // MARK: - Obd2ReadOnlyParser

    func testObd2ReadOnlyParserReadsMode01AndBlocksWriteCommands() {
        XCTAssertTrue(Obd2ReadOnlyParser.isReadOnlyCommandAllowed("010D"))
        XCTAssertTrue(Obd2ReadOnlyParser.isReadOnlyCommandAllowed("01 0C"))
        XCTAssertEqual(Obd2ReadOnlyParser.buildReadOnlyCommandPayload("010d"), "010D\r")

        // Rechazo estricto de escritura / borrado DTC / set header / UDS
        for forbidden in ["04", "ATSH7E0", "2E0100", "2F1234", "3101", "ATPP01"] {
            XCTAssertFalse(Obd2ReadOnlyParser.isReadOnlyCommandAllowed(forbidden), "Debe bloquear \(forbidden)")
            XCTAssertNil(Obd2ReadOnlyParser.buildReadOnlyCommandPayload(forbidden))
            let blockedOutcome = Obd2ReadOnlyParser.parseResponse(rawResponse: "OK", forCommand: forbidden)
            XCTAssertEqual(blockedOutcome, .failure(reason: .WRITE_COMMAND_BLOCKED, shouldFallbackToGnss: true))
        }

        // Decodificación válida Modo 01 (010D velocidad, 010C RPM, 0105 temperatura, ATRV batería)
        XCTAssertEqual(
            Obd2ReadOnlyParser.parseResponse(rawResponse: "41 0D 5A\r>", forCommand: "010D"),
            .success(.speedKmh(90))
        )
        XCTAssertEqual(
            Obd2ReadOnlyParser.parseResponse(rawResponse: "41 0C 1F 40\r>", forCommand: "010C"),
            .success(.engineRpm(2000.0))
        )
        XCTAssertEqual(
            Obd2ReadOnlyParser.parseResponse(rawResponse: "41 05 82\r>", forCommand: "0105"),
            .success(.coolantTempCelsius(90))
        )
        XCTAssertEqual(
            Obd2ReadOnlyParser.parseResponse(rawResponse: "12.6V\r>", forCommand: "ATRV"),
            .success(.batteryVoltage(12.6))
        )

        // Fallo de dongle clon -> fallback inmediato a GNSS
        XCTAssertEqual(
            Obd2ReadOnlyParser.parseResponse(rawResponse: "NO DATA\r>", forCommand: "010D"),
            .failure(reason: .NO_DATA, shouldFallbackToGnss: true)
        )
        XCTAssertEqual(
            Obd2ReadOnlyParser.parseResponse(rawResponse: "CAN ERROR\r>", forCommand: "010D"),
            .failure(reason: .BUS_OR_CAN_ERROR, shouldFallbackToGnss: true)
        )
    }
}
