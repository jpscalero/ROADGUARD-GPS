package com.roadguard.core

enum class SubscriptionTier {
    FREE,
    PREMIUM,
    PREMIUM_PLUS
}

enum class BillingPeriod {
    NONE,
    MONTHLY,
    ANNUAL
}

data class SubscriptionPlanSpec(
    val tier: SubscriptionTier,
    val titleEs: String,
    val monthlyPriceEur: Double,
    val annualPriceEur: Double,
    val netMonthlyEstEur: Double,
    val netAnnualMonthlyEqEur: Double,
    val maxVehicles: Int?,
    val productIdMonthly: String?,
    val productIdAnnual: String?,
    val highlightsEs: List<String>
)

object SubscriptionCatalog {

    val PLANS: List<SubscriptionPlanSpec> = listOf(
        SubscriptionPlanSpec(
            tier = SubscriptionTier.FREE,
            titleEs = "Gratis (FREE)",
            monthlyPriceEur = 0.0,
            annualPriceEur = 0.0,
            netMonthlyEstEur = 0.0,
            netAnnualMonthlyEqEur = 0.0,
            maxVehicles = 1,
            productIdMonthly = null,
            productIdAnnual = null,
            highlightsEs = listOf(
                "Seguridad vial esencial 100 % desbloqueada (STOP, Ceda el paso, pasos de peatones y semáforos)",
                "Límites de velocidad, radares fijos oficiales, alertas SRTI críticas y peligros comunitarios",
                "Navegación núcleo con cumplimiento geovallado ES / FR / DE / CH y cero publicidad invasiva",
                "1 vehículo estándar incluido"
            )
        ),
        SubscriptionPlanSpec(
            tier = SubscriptionTier.PREMIUM,
            titleEs = "Premium",
            monthlyPriceEur = 2.99,
            annualPriceEur = 24.99,
            netMonthlyEstEur = 2.10,
            netAnnualMonthlyEqEur = 1.76,
            maxVehicles = 3,
            productIdMonthly = "roadguard_premium_monthly",
            productIdAnnual = "roadguard_premium_annual",
            highlightsEs = listOf(
                "Mapas offline verificados gzip + SHA-256",
                "Perfiles pesados (gálibo/masa/ZBE) para hasta 3 vehículos",
                "Comparador multi-ruta avanzado y corredor AEMET completo",
                "Estadísticas exportables y Android Auto avanzado"
            )
        ),
        SubscriptionPlanSpec(
            tier = SubscriptionTier.PREMIUM_PLUS,
            titleEs = "Premium Plus",
            monthlyPriceEur = 5.99,
            annualPriceEur = 49.99,
            netMonthlyEstEur = 4.20,
            netAnnualMonthlyEqEur = 3.51,
            maxVehicles = null,
            productIdMonthly = "roadguard_premium_plus_monthly",
            productIdAnnual = "roadguard_premium_plus_annual",
            highlightsEs = listOf(
                "Todo lo incluido en Premium",
                "ROADGUARD PREDICT completo en corredor",
                "ROAD AI en vivo con procesamiento local y 0 bytes de vídeo almacenados",
                "Telemetría pasiva OBD-II Bluetooth solo lectura y vehículos ilimitados"
            )
        )
    )

    val ALL_SUBSCRIPTION_PRODUCT_IDS: List<String> = PLANS.flatMap {
        listOfNotNull(it.productIdMonthly, it.productIdAnnual)
    }

    fun planFor(tier: SubscriptionTier): SubscriptionPlanSpec =
        PLANS.first { it.tier == tier }

    fun productIdFor(tier: SubscriptionTier, period: BillingPeriod): String? {
        val spec = planFor(tier)
        return when (period) {
            BillingPeriod.MONTHLY -> spec.productIdMonthly
            BillingPeriod.ANNUAL -> spec.productIdAnnual
            BillingPeriod.NONE -> null
        }
    }

    fun tierAndPeriodForProductId(productId: String): Pair<SubscriptionTier, BillingPeriod>? {
        PLANS.forEach { spec ->
            if (spec.productIdMonthly == productId) return spec.tier to BillingPeriod.MONTHLY
            if (spec.productIdAnnual == productId) return spec.tier to BillingPeriod.ANNUAL
        }
        return null
    }
}

enum class FeatureKey {
    BASIC_SAFETY_ALERTS,
    SPEED_LIMITS_DISPLAY,
    FIXED_RADARS,
    NAVIGATION_CORE,
    MULTI_ROUTE_COMPARISON,
    OFFLINE_REGIONS,
    VEHICLE_RESTRICTIONS_ZBE,
    ANDROID_AUTO_ADVANCED,
    ROAD_STATS_EXPORT,
    AEMET_FULL_CORRIDOR,
    PREDICT_CORRIDOR,
    ROAD_AI_VISION,
    OBD2_TELEMETRY,
    UNLIMITED_VEHICLES
}

/**
 * Política ética de monetización (Parte 20):
 * Las alertas esenciales de seguridad vial (STOP, Ceda el paso, Pasos de peatones,
 * Semáforos, radares fijos básicos y límites de velocidad) permanecen siempre activas
 * en el nivel FREE sin muros de pago ni anuncios invasivos.
 */
object EntitlementPolicy {

    val ESSENTIAL_SAFETY_CATEGORIES: Set<SignCategory> = setOf(
        SignCategory.STOP,
        SignCategory.GIVE_WAY,
        SignCategory.PEDESTRIAN_CROSSING,
        SignCategory.TRAFFIC_LIGHT,
        SignCategory.SPEED_LIMIT,
        SignCategory.DANGER
    )

    val FREE_FEATURES: Set<FeatureKey> = setOf(
        FeatureKey.BASIC_SAFETY_ALERTS,
        FeatureKey.SPEED_LIMITS_DISPLAY,
        FeatureKey.FIXED_RADARS,
        FeatureKey.NAVIGATION_CORE
    )

    val PREMIUM_FEATURES: Set<FeatureKey> = FREE_FEATURES + setOf(
        FeatureKey.MULTI_ROUTE_COMPARISON,
        FeatureKey.OFFLINE_REGIONS,
        FeatureKey.VEHICLE_RESTRICTIONS_ZBE,
        FeatureKey.ANDROID_AUTO_ADVANCED,
        FeatureKey.ROAD_STATS_EXPORT,
        FeatureKey.AEMET_FULL_CORRIDOR
    )

    val PREMIUM_PLUS_FEATURES: Set<FeatureKey> = PREMIUM_FEATURES + setOf(
        FeatureKey.PREDICT_CORRIDOR,
        FeatureKey.ROAD_AI_VISION,
        FeatureKey.OBD2_TELEMETRY,
        FeatureKey.UNLIMITED_VEHICLES
    )

    fun isFeatureEnabled(tier: SubscriptionTier, feature: FeatureKey): Boolean {
        if (feature in FREE_FEATURES) return true
        return when (tier) {
            SubscriptionTier.FREE -> false
            SubscriptionTier.PREMIUM -> feature in PREMIUM_FEATURES
            SubscriptionTier.PREMIUM_PLUS -> feature in PREMIUM_PLUS_FEATURES
        }
    }

    fun maxVehicles(tier: SubscriptionTier): Int? = when (tier) {
        SubscriptionTier.FREE -> 1
        SubscriptionTier.PREMIUM -> 3
        SubscriptionTier.PREMIUM_PLUS -> null
    }

    fun requiredTier(feature: FeatureKey): SubscriptionTier = when {
        feature in FREE_FEATURES -> SubscriptionTier.FREE
        feature in PREMIUM_FEATURES -> SubscriptionTier.PREMIUM
        else -> SubscriptionTier.PREMIUM_PLUS
    }

    fun planFor(tier: SubscriptionTier): SubscriptionPlanSpec = SubscriptionCatalog.planFor(tier)

    fun isSafetyCoreGuaranteed(@Suppress("UNUSED_PARAMETER") tier: SubscriptionTier): Boolean = true

    fun enforceSafetyBaseline(
        @Suppress("UNUSED_PARAMETER") tier: SubscriptionTier,
        selectedCategories: Set<SignCategory>
    ): Set<SignCategory> {
        return selectedCategories + setOf(
            SignCategory.STOP,
            SignCategory.GIVE_WAY,
            SignCategory.PEDESTRIAN_CROSSING,
            SignCategory.TRAFFIC_LIGHT
        )
    }
}
