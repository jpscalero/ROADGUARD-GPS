import Foundation

public enum SubscriptionTier: String, Codable, CaseIterable, Comparable, Sendable {
    case FREE
    case PREMIUM
    case PREMIUM_PLUS

    public var rank: Int {
        switch self {
        case .FREE: return 0
        case .PREMIUM: return 1
        case .PREMIUM_PLUS: return 2
        }
    }

    public static func < (lhs: SubscriptionTier, rhs: SubscriptionTier) -> Bool {
        lhs.rank < rhs.rank
    }
}

public enum BillingPeriod: String, Codable, CaseIterable, Sendable {
    case NONE
    case MONTHLY
    case ANNUAL
}

public enum FeatureKey: String, Codable, CaseIterable, Sendable {
    case BASIC_SAFETY_ALERTS
    case SPEED_LIMITS_DISPLAY
    case FIXED_RADARS
    case NAVIGATION_CORE
    case MULTI_ROUTE_COMPARISON
    case OFFLINE_REGIONS
    case VEHICLE_RESTRICTIONS_ZBE
    case CARPLAY_ADVANCED
    case ROAD_STATS_EXPORT
    case AEMET_FULL_CORRIDOR
    case PREDICT_CORRIDOR
    case ROAD_AI_VISION
    case OBD2_TELEMETRY
    case UNLIMITED_VEHICLES
}

public struct SubscriptionPlanSpec: Codable, Equatable, Identifiable, Sendable {
    public let tier: SubscriptionTier
    public let titleEs: String
    public let subtitleEs: String
    public let monthlyPriceEur: Double
    public let annualPriceEur: Double
    public let netMonthlyEstEur: Double
    public let netAnnualMonthlyEqEur: Double
    public let maxVehicles: Int?
    public let monthlyProductId: String?
    public let annualProductId: String?
    public let includedFeatures: Set<FeatureKey>
    public let highlightsEs: [String]

    public var id: SubscriptionTier { tier }

    public init(
        tier: SubscriptionTier,
        titleEs: String,
        subtitleEs: String,
        monthlyPriceEur: Double,
        annualPriceEur: Double,
        netMonthlyEstEur: Double,
        netAnnualMonthlyEqEur: Double,
        maxVehicles: Int?,
        monthlyProductId: String?,
        annualProductId: String?,
        includedFeatures: Set<FeatureKey>,
        highlightsEs: [String]
    ) {
        self.tier = tier
        self.titleEs = titleEs
        self.subtitleEs = subtitleEs
        self.monthlyPriceEur = monthlyPriceEur
        self.annualPriceEur = annualPriceEur
        self.netMonthlyEstEur = netMonthlyEstEur
        self.netAnnualMonthlyEqEur = netAnnualMonthlyEqEur
        self.maxVehicles = maxVehicles
        self.monthlyProductId = monthlyProductId
        self.annualProductId = annualProductId
        self.includedFeatures = includedFeatures
        self.highlightsEs = highlightsEs
    }

    public func productId(for period: BillingPeriod) -> String? {
        switch period {
        case .NONE:
            return nil
        case .MONTHLY:
            return monthlyProductId
        case .ANNUAL:
            return annualProductId
        }
    }

    public func priceEur(for period: BillingPeriod) -> Double {
        switch period {
        case .NONE:
            return 0.0
        case .MONTHLY:
            return monthlyPriceEur
        case .ANNUAL:
            return annualPriceEur
        }
    }
}

public enum SubscriptionCatalog {

    public static let freeFeatures: Set<FeatureKey> = [
        .BASIC_SAFETY_ALERTS,
        .SPEED_LIMITS_DISPLAY,
        .FIXED_RADARS,
        .NAVIGATION_CORE
    ]

    public static let premiumFeatures: Set<FeatureKey> = freeFeatures.union([
        .MULTI_ROUTE_COMPARISON,
        .OFFLINE_REGIONS,
        .VEHICLE_RESTRICTIONS_ZBE,
        .CARPLAY_ADVANCED,
        .ROAD_STATS_EXPORT,
        .AEMET_FULL_CORRIDOR
    ])

    public static let premiumPlusFeatures: Set<FeatureKey> = premiumFeatures.union([
        .PREDICT_CORRIDOR,
        .ROAD_AI_VISION,
        .OBD2_TELEMETRY,
        .UNLIMITED_VEHICLES
    ])

    public static let plans: [SubscriptionPlanSpec] = [
        SubscriptionPlanSpec(
            tier: .FREE,
            titleEs: "Gratis (FREE)",
            subtitleEs: "Seguridad vial esencial 100 % desbloqueada y cero publicidad invasiva.",
            monthlyPriceEur: 0.0,
            annualPriceEur: 0.0,
            netMonthlyEstEur: 0.0,
            netAnnualMonthlyEqEur: 0.0,
            maxVehicles: 1,
            monthlyProductId: nil,
            annualProductId: nil,
            includedFeatures: freeFeatures,
            highlightsEs: [
                "Alertas esenciales (STOP, Ceda, Peatones, Semáforos, Peligros)",
                "Límites de velocidad R-301 y regla UNKNOWN sin invención",
                "Radares fijos oficiales y cumplimiento ES / FR / DE / CH",
                "Navegación núcleo GPS (1 vehículo)"
            ]
        ),
        SubscriptionPlanSpec(
            tier: .PREMIUM,
            titleEs: "Premium",
            subtitleEs: "Cartografía offline, perfiles pesados ZBE, comparador multi-ruta y CarPlay avanzado.",
            monthlyPriceEur: 2.99,
            annualPriceEur: 24.99,
            netMonthlyEstEur: 2.10,
            netAnnualMonthlyEqEur: 1.76,
            maxVehicles: 3,
            monthlyProductId: "roadguard_premium_monthly",
            annualProductId: "roadguard_premium_annual",
            includedFeatures: premiumFeatures,
            highlightsEs: [
                "Descarga de mapas y señales offline por CC. AA. con SHA-256",
                "Perfiles de vehículo y restricciones físicas / ZBE (hasta 3 vehículos)",
                "Comparador multi-ruta (hasta 3 alternativas) y CarPlay avanzado",
                "Avisos meteorológicos AEMET completos en corredor y estadísticas exportables"
            ]
        ),
        SubscriptionPlanSpec(
            tier: .PREMIUM_PLUS,
            titleEs: "Premium Plus",
            subtitleEs: "Inteligencia predictiva completa, visión local ROAD AI, telemetría OBD-II y flota ilimitada.",
            monthlyPriceEur: 5.99,
            annualPriceEur: 49.99,
            netMonthlyEstEur: 4.20,
            netAnnualMonthlyEqEur: 3.51,
            maxVehicles: nil,
            monthlyProductId: "roadguard_premium_plus_monthly",
            annualProductId: "roadguard_premium_plus_annual",
            includedFeatures: premiumPlusFeatures,
            highlightsEs: [
                "ROADGUARD PREDICT completo (curvatura de Menger e INVIVE)",
                "ROAD AI en vivo 100 % local en dispositivo",
                "Telemetría OBD-II ELM327 de solo lectura para túneles",
                "Vehículos y perfiles ilimitados"
            ]
        )
    ]

    public static var allStoreKitProductIds: [String] {
        plans.flatMap { spec in
            [spec.monthlyProductId, spec.annualProductId].compactMap { $0 }
        }
    }

    public static func plan(for tier: SubscriptionTier) -> SubscriptionPlanSpec {
        plans.first { $0.tier == tier } ?? plans[0]
    }

    public static func tierAndPeriod(forProductId productId: String) -> (tier: SubscriptionTier, period: BillingPeriod)? {
        for spec in plans {
            if spec.monthlyProductId == productId {
                return (spec.tier, .MONTHLY)
            }
            if spec.annualProductId == productId {
                return (spec.tier, .ANNUAL)
            }
        }
        return nil
    }
}

/// Política ética de monetización (Parte 20):
/// Las alertas esenciales de seguridad vial permanecen siempre desbloqueadas en FREE
/// sin muros de pago ni publicidad invasiva.
public enum EntitlementPolicy {

    public static let essentialSafetyCategories: Set<SignCategory> = [
        .STOP,
        .GIVE_WAY,
        .PEDESTRIAN_CROSSING,
        .TRAFFIC_LIGHT,
        .SPEED_LIMIT,
        .DANGER
    ]

    public static func isFeatureEnabled(tier: SubscriptionTier, feature: FeatureKey) -> Bool {
        if SubscriptionCatalog.freeFeatures.contains(feature) {
            return true
        }
        switch tier {
        case .FREE:
            return false
        case .PREMIUM:
            return SubscriptionCatalog.premiumFeatures.contains(feature)
        case .PREMIUM_PLUS:
            return SubscriptionCatalog.premiumPlusFeatures.contains(feature)
        }
    }

    public static func isSafetyCoreGuaranteed(_ tier: SubscriptionTier) -> Bool {
        true
    }

    public static func maxVehicles(for tier: SubscriptionTier) -> Int? {
        SubscriptionCatalog.plan(for: tier).maxVehicles
    }

    public static func requiredTier(for feature: FeatureKey) -> SubscriptionTier {
        if SubscriptionCatalog.freeFeatures.contains(feature) {
            return .FREE
        }
        if SubscriptionCatalog.premiumFeatures.contains(feature) {
            return .PREMIUM
        }
        return .PREMIUM_PLUS
    }

    public static func enforceSafetyBaseline(
        tier: SubscriptionTier,
        selectedCategories: Set<SignCategory>
    ) -> Set<SignCategory> {
        selectedCategories.union([
            .STOP,
            .GIVE_WAY,
            .PEDESTRIAN_CROSSING,
            .TRAFFIC_LIGHT
        ])
    }
}
