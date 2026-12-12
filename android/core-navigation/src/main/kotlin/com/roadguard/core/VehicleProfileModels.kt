package com.roadguard.core

enum class VehicleType {
    CAR,
    MOTORCYCLE,
    VAN,
    TRUCK,
    BICYCLE
}

enum class ZbeBadge(val rank: Int) {
    ZERO(4),
    ECO(3),
    C(2),
    B(1),
    NONE(0)
}

enum class FuelType {
    GASOLINE,
    DIESEL,
    HYBRID,
    ELECTRIC,
    LPG_CNG,
    HUMAN
}

data class VehicleProfile(
    val id: String,
    val name: String,
    val type: VehicleType = VehicleType.CAR,
    val heightMeters: Double = 1.65,
    val widthMeters: Double = 1.95,
    val lengthMeters: Double = 4.45,
    val weightKg: Int = 1600,
    val fuelType: FuelType = FuelType.GASOLINE,
    val consumptionLPer100Km: Double? = 6.2,
    val zbeBadge: ZbeBadge = ZbeBadge.C,
    val avoidTolls: Boolean = false,
    val avoidMotorways: Boolean = false,
    val avoidFerries: Boolean = false,
    val isDefault: Boolean = false
) {
    fun allowsZbeAccess(minimumRequiredBadge: ZbeBadge): Boolean {
        return zbeBadge.rank >= minimumRequiredBadge.rank
    }

    fun hasHeavyVehicleDimensions(): Boolean {
        return type == VehicleType.TRUCK || type == VehicleType.VAN ||
            heightMeters > 2.6 || widthMeters > 2.2 || weightKg > 3500
    }
}
