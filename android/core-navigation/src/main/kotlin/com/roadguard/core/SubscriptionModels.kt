package com.roadguard.core

enum class SubscriptionTier {
    FREE,
    PREMIUM,
    PREMIUM_PLUS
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
    PREDICT_CORRIDOR,
    ROAD_AI_VISION,
    OBD2_TELEMETRY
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

    private val FREE_FEATURES: Set<FeatureKey> = setOf(
        FeatureKey.BASIC_SAFETY_ALERTS,
        FeatureKey.SPEED_LIMITS_DISPLAY,
        FeatureKey.FIXED_RADARS,
        FeatureKey.NAVIGATION_CORE
    )

    private val PREMIUM_FEATURES: Set<FeatureKey> = FREE_FEATURES + setOf(
        FeatureKey.MULTI_ROUTE_COMPARISON,
        FeatureKey.OFFLINE_REGIONS,
        FeatureKey.VEHICLE_RESTRICTIONS_ZBE,
        FeatureKey.ANDROID_AUTO_ADVANCED,
        FeatureKey.ROAD_STATS_EXPORT,
        FeatureKey.PREDICT_CORRIDOR
    )

    private val PREMIUM_PLUS_FEATURES: Set<FeatureKey> = PREMIUM_FEATURES + setOf(
        FeatureKey.ROAD_AI_VISION,
        FeatureKey.OBD2_TELEMETRY
    )

    fun isFeatureEnabled(tier: SubscriptionTier, feature: FeatureKey): Boolean {
        if (feature in FREE_FEATURES) return true
        return when (tier) {
            SubscriptionTier.FREE -> false
            SubscriptionTier.PREMIUM -> feature in PREMIUM_FEATURES
            SubscriptionTier.PREMIUM_PLUS -> feature in PREMIUM_PLUS_FEATURES
        }
    }

    fun isSafetyCoreGuaranteed(tier: SubscriptionTier): Boolean = true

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
