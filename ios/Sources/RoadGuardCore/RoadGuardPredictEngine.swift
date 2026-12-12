import Foundation

/// Motor predictivo contextual `ROADGUARD PREDICT` (RF-053 a RF-055).
///
/// Calcula curvatura de Menger sobre la geometría futura de la vía y la combina con
/// tramos INVIVE oficiales, historial agregado de retenciones y riesgo meteorológico AEMET.
///
/// Reglas vinculantes:
/// - Toda salida se etiqueta obligatoriamente como `INFERRED` (nunca `CONFIRMED`).
/// - Prohibido afirmar presencia efectiva de un radar o inventar un límite legal (`SpeedLimitKind.UNKNOWN`).
public final class RoadGuardPredictEngine {

    private static let gravityMps2 = 9.81
    private static let dryLateralGripFactor = 0.28
    private static let wetLateralGripFactor = 0.16

    public init() {}

    public func assessUpcomingCorridor(
        upcomingPolyline: [GeoPoint],
        currentSpeedKmh: Int = 0,
        isInviveCorridor: Bool = false,
        historicalIncidentDensity: Double = 0.0,
        weatherRiskFactor: Double = 0.0
    ) -> RoadPredictAssessment {
        let clampedHistory = min(1.0, max(0.0, historicalIncidentDensity))
        let clampedWeather = min(1.0, max(0.0, weatherRiskFactor))

        var maxCurvature = 0.0
        var minRadiusMeters: Double?

        if upcomingPolyline.count >= 3 {
            for i in 0..<(upcomingPolyline.count - 2) {
                let kappa = SpatialMath.mengerCurvature(
                    p1: upcomingPolyline[i],
                    p2: upcomingPolyline[i + 1],
                    p3: upcomingPolyline[i + 2]
                )
                if kappa > maxCurvature {
                    maxCurvature = kappa
                }
                if let radius = SpatialMath.mengerRadiusMeters(
                    p1: upcomingPolyline[i],
                    p2: upcomingPolyline[i + 1],
                    p3: upcomingPolyline[i + 2]
                ) {
                    if let currentMin = minRadiusMeters {
                        minRadiusMeters = min(currentMin, radius)
                    } else {
                        minRadiusMeters = radius
                    }
                }
            }
        }

        let grip = clampedWeather >= 0.35 ? Self.wetLateralGripFactor : Self.dryLateralGripFactor
        let recommendedCurveSpeed: Int?
        if let r = minRadiusMeters, r < 350.0 {
            let vMps = sqrt(Self.gravityMps2 * r * grip)
            let vKmh = Int((vMps * 3.6 / 5.0).rounded()) * 5
            recommendedCurveSpeed = min(120, max(20, vKmh))
        } else {
            recommendedCurveSpeed = nil
        }

        let curveRisk: Double
        if let r = minRadiusMeters {
            if r <= 60.0 {
                curveRisk = 0.92
            } else if r <= 120.0 {
                curveRisk = 0.72
            } else if r <= 220.0 {
                curveRisk = 0.45
            } else {
                curveRisk = 0.10
            }
        } else {
            curveRisk = 0.0
        }

        let speedPenalty: Double
        if let advisory = recommendedCurveSpeed, currentSpeedKmh > advisory + 10 {
            speedPenalty = 0.15
        } else {
            speedPenalty = 0.0
        }

        let inviveFactor = isInviveCorridor ? 0.55 : 0.0
        let weightedScore = min(
            1.0,
            max(
                0.0,
                0.42 * curveRisk +
                0.23 * clampedHistory +
                0.20 * clampedWeather +
                0.15 * inviveFactor +
                speedPenalty
            )
        )

        let dominantKind: PredictHazardKind
        if curveRisk >= 0.45 && curveRisk >= clampedWeather {
            dominantKind = .SHARP_CURVE
        } else if clampedWeather >= 0.50 {
            dominantKind = .ADVERSE_WEATHER
        } else if isInviveCorridor && weightedScore >= 0.35 {
            dominantKind = .INVIVE_CORRIDOR
        } else if clampedHistory >= 0.45 {
            dominantKind = .CONGESTION_PATTERN
        } else {
            dominantKind = .NOMINAL
        }

        let riskLevel: PredictRiskLevel
        if weightedScore >= 0.62 {
            riskLevel = .HIGH
        } else if weightedScore >= 0.32 {
            riskLevel = .MODERATE
        } else {
            riskLevel = .LOW
        }

        let message = buildInferredAdvisoryMessage(
            kind: dominantKind,
            minRadius: minRadiusMeters,
            recommendedSpeed: recommendedCurveSpeed,
            riskScore: weightedScore
        )

        return RoadPredictAssessment(
            riskLevel: riskLevel,
            riskScore: weightedScore,
            hazardKind: dominantKind,
            minCurveRadiusMeters: minRadiusMeters,
            maxCurvaturePerMeter: maxCurvature,
            recommendedCurveSpeedKmh: recommendedCurveSpeed,
            advisoryMessageEs: message
        )
    }

    /// Convierte una evaluación predictiva relevante en un `RoadElement` estrictamente `INFERRED`
    /// sin afirmar radares ni inventar límites reglamentarios (`speedLimitKind = .UNKNOWN`).
    public func buildInferredRoadElement(
        id: String,
        position: GeoPoint,
        bearingDegrees: Double?,
        roadName: String,
        assessment: RoadPredictAssessment,
        updatedAtIso: String
    ) -> RoadElement? {
        guard assessment.riskLevel != .LOW else { return nil }
        return RoadElement(
            id: id,
            category: .DANGER,
            enforcementCategory: nil,
            position: position,
            bearingDegrees: bearingDegrees,
            bidirectional: false,
            roadName: roadName,
            speedLimitKmh: nil,
            speedLimitKind: .UNKNOWN,
            source: .INFERRED,
            sourceLabel: "ROADGUARD PREDICT (Inferido)",
            verificationState: .INFERRED,
            confidenceScore: assessment.riskScore,
            updatedAtIso: updatedAtIso
        )
    }

    private func buildInferredAdvisoryMessage(
        kind: PredictHazardKind,
        minRadius: Double?,
        recommendedSpeed: Int?,
        riskScore: Double
    ) -> String {
        let pct = Int((riskScore * 100.0).rounded())
        switch kind {
        case .SHARP_CURVE:
            let radiusText = minRadius.map { "radio estimado \(Int($0.rounded())) m" } ?? "trazado cerrado"
            let speedText = recommendedSpeed.map { ", confort estimado \($0) km/h" } ?? ""
            return "Predicción inferida: curva cerrada (\(radiusText)\(speedText)). Prevalece la señalización física."
        case .INVIVE_CORRIDOR:
            return "Tramo INVIVE de vigilancia intensiva habitual (probabilidad contextual \(pct) %, estado inferido)."
        case .CONGESTION_PATTERN:
            return "Zona inferida con retenciones frecuentes en esta franja (\(pct) %)."
        case .ADVERSE_WEATHER:
            return "Precaución inferida por meteorología adversa AEMET y adherencia reducida (\(pct) %)."
        case .NOMINAL:
            return "Riesgo predictivo bajo en el corredor (\(pct) %)."
        }
    }
}
