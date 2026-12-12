import Foundation

/// Evalúa la velocidad del vehículo frente al límite vigente aplicando márgenes permitidos
/// (0, 3, 5, 10, 15 km/h) con histéresis anti-parpadeo y prohibición estricta de inventar
/// límites cuando el estado es `UNKNOWN` (Regla RV-01).
public final class SpeedLimitEvaluator {

    public static let defaultHysteresisKmh = 2
    public static let allowedMarginsKmh: [Int] = [0, 3, 5, 10, 15]

    private let hysteresisKmh: Int
    private var wasOverThreshold: Bool = false
    private var lastThresholdKmh: Int?

    public init(hysteresisKmh: Int = SpeedLimitEvaluator.defaultHysteresisKmh) {
        self.hysteresisKmh = max(0, hysteresisKmh)
    }

    public func evaluate(
        currentSpeedKmh: Int,
        limitKmh: Int?,
        limitKind: SpeedLimitKind,
        marginKmh: Int
    ) -> SpeedEvaluation {
        let safeSpeed = max(0, currentSpeedKmh)
        let validMargin = Self.sanitizeMarginKmh(marginKmh)

        guard limitKind != .UNKNOWN, let validLimit = limitKmh, validLimit > 0 else {
            reset()
            return SpeedEvaluation(
                currentSpeedKmh: safeSpeed,
                limitKmh: nil,
                limitKind: .UNKNOWN,
                excessKmh: nil,
                isOverThreshold: false,
                marginKmh: validMargin
            )
        }

        let threshold = validLimit + validMargin
        if let previousThreshold = lastThresholdKmh, previousThreshold != threshold {
            wasOverThreshold = false
        }
        lastThresholdKmh = threshold

        let isOver: Bool
        if !wasOverThreshold {
            isOver = safeSpeed > threshold
        } else {
            let exitFloor = max(threshold - hysteresisKmh, validLimit)
            isOver = safeSpeed > exitFloor
        }
        wasOverThreshold = isOver

        let excess = safeSpeed > validLimit ? (safeSpeed - validLimit) : nil
        return SpeedEvaluation(
            currentSpeedKmh: safeSpeed,
            limitKmh: validLimit,
            limitKind: limitKind,
            excessKmh: excess,
            isOverThreshold: isOver,
            marginKmh: validMargin
        )
    }

    public func reset() {
        wasOverThreshold = false
        lastThresholdKmh = nil
    }

    public static func sanitizeMarginKmh(_ marginKmh: Int) -> Int {
        if allowedMarginsKmh.contains(marginKmh) {
            return marginKmh
        }
        return allowedMarginsKmh.min(by: { abs($0 - marginKmh) < abs($1 - marginKmh) }) ?? 5
    }

    /// Resuelve la precedencia normativa española entre candidatos de límite:
    /// `TEMPORARY > VARIABLE > SPECIFIC > GENERAL > UNKNOWN`.
    public static func resolveHighestPriorityLimit(
        _ candidates: [(limitKmh: Int?, kind: SpeedLimitKind)]
    ) -> (limitKmh: Int?, kind: SpeedLimitKind) {
        let priorityOrder: [SpeedLimitKind] = [.TEMPORARY, .VARIABLE, .SPECIFIC, .GENERAL]
        for kind in priorityOrder {
            if let match = candidates.first(where: { $0.kind == kind && ($0.limitKmh ?? 0) > 0 }) {
                return match
            }
        }
        return (nil, .UNKNOWN)
    }
}
