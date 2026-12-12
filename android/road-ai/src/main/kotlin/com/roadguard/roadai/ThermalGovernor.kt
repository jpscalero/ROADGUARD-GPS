package com.roadguard.roadai

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlin.math.roundToLong

/**
 * Gobernador térmico y energético de ROAD AI (Fase 5).
 *
 * Reglas vinculantes de seguridad operativa:
 * - Temperatura < 38 °C y batería válida: régimen nominal (8 FPS).
 * - Temperatura >= 38 °C (y < 43 °C) o estado térmico moderado: reduce FPS de inferencia (3 FPS).
 * - Temperatura >= 43 °C o estado térmico severo+: suspende la cámara ROAD AI por completo,
 *   protegiendo siempre el GPS y el núcleo de navegación.
 * - Batería < 15 % sin alimentación externa: bloquea la cámara para preservar autonomía de navegación.
 */
class ThermalGovernor(
    private val nominalFps: Double = DEFAULT_NOMINAL_FPS,
    private val throttledFps: Double = DEFAULT_THROTTLED_FPS,
    private val throttleTempCelsius: Double = THROTTLE_TEMPERATURE_CELSIUS,
    private val suspendTempCelsius: Double = SUSPEND_TEMPERATURE_CELSIUS,
    private val minBatteryWithoutChargingPercent: Int = MIN_BATTERY_UNCHARGED_PERCENT
) {

    @Volatile
    private var lastAnalyzedFrameEpochMs: Long = 0L

    fun evaluate(
        temperatureCelsius: Double,
        batteryPercent: Int,
        isCharging: Boolean,
        osThermalStatus: Int = THERMAL_STATUS_NONE
    ): ThermalState {
        val safeBattery = batteryPercent.coerceIn(0, 100)

        if (safeBattery < minBatteryWithoutChargingPercent && !isCharging) {
            return ThermalState(
                temperatureCelsius = temperatureCelsius,
                batteryPercent = safeBattery,
                isCharging = isCharging,
                osThermalStatus = osThermalStatus,
                level = ThermalLevel.SUSPENDED,
                targetInferenceFps = 0.0,
                isCameraAllowed = false,
                isGpsProtected = true,
                suspensionReasonEs = "Batería baja ($safeBattery %) sin carga: cámara ROAD AI bloqueada para proteger GPS y navegación."
            )
        }

        if (temperatureCelsius >= suspendTempCelsius || osThermalStatus >= THERMAL_STATUS_SEVERE) {
            return ThermalState(
                temperatureCelsius = temperatureCelsius,
                batteryPercent = safeBattery,
                isCharging = isCharging,
                osThermalStatus = osThermalStatus,
                level = ThermalLevel.SUSPENDED,
                targetInferenceFps = 0.0,
                isCameraAllowed = false,
                isGpsProtected = true,
                suspensionReasonEs = "Temperatura crítica (${formatTemp(temperatureCelsius)} °C): cámara ROAD AI suspendida para proteger GPS."
            )
        }

        if (temperatureCelsius >= throttleTempCelsius || osThermalStatus >= THERMAL_STATUS_MODERATE) {
            return ThermalState(
                temperatureCelsius = temperatureCelsius,
                batteryPercent = safeBattery,
                isCharging = isCharging,
                osThermalStatus = osThermalStatus,
                level = ThermalLevel.THROTTLED,
                targetInferenceFps = throttledFps,
                isCameraAllowed = true,
                isGpsProtected = true,
                suspensionReasonEs = "Temperatura elevada (${formatTemp(temperatureCelsius)} °C): inferencia reducida a ${throttledFps.toInt()} FPS."
            )
        }

        return ThermalState(
            temperatureCelsius = temperatureCelsius,
            batteryPercent = safeBattery,
            isCharging = isCharging,
            osThermalStatus = osThermalStatus,
            level = ThermalLevel.NOMINAL,
            targetInferenceFps = nominalFps,
            isCameraAllowed = true,
            isGpsProtected = true,
            suspensionReasonEs = null
        )
    }

    fun evaluateFromSystem(context: Context): ThermalState {
        val appContext = context.applicationContext
        val batteryIntent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )

        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val tempCelsius = tempTenths / 10.0

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val batteryPct = ((level * 100f) / scale).toInt().coerceIn(0, 100)

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged > 0

        val osThermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            powerManager?.currentThermalStatus ?: THERMAL_STATUS_NONE
        } else {
            THERMAL_STATUS_NONE
        }

        return evaluate(
            temperatureCelsius = tempCelsius,
            batteryPercent = batteryPct,
            isCharging = isCharging,
            osThermalStatus = osThermalStatus
        )
    }

    fun minFrameIntervalMs(state: ThermalState): Long {
        if (!state.isCameraAllowed || state.targetInferenceFps <= 0.0) {
            return Long.MAX_VALUE
        }
        return (1000.0 / state.targetInferenceFps).roundToLong().coerceAtLeast(1L)
    }

    @Synchronized
    fun shouldProcessFrame(nowEpochMs: Long, state: ThermalState): Boolean {
        if (!state.isCameraAllowed || state.targetInferenceFps <= 0.0) {
            return false
        }
        val minInterval = minFrameIntervalMs(state)
        if (lastAnalyzedFrameEpochMs > 0L && (nowEpochMs - lastAnalyzedFrameEpochMs) < minInterval) {
            return false
        }
        lastAnalyzedFrameEpochMs = nowEpochMs
        return true
    }

    @Synchronized
    fun resetFramePacing() {
        lastAnalyzedFrameEpochMs = 0L
    }

    private fun formatTemp(temp: Double): String {
        val rounded = (temp * 10.0).roundToLong() / 10.0
        return rounded.toString()
    }

    companion object {
        const val DEFAULT_NOMINAL_FPS = 8.0
        const val DEFAULT_THROTTLED_FPS = 3.0
        const val THROTTLE_TEMPERATURE_CELSIUS = 38.0
        const val SUSPEND_TEMPERATURE_CELSIUS = 43.0
        const val MIN_BATTERY_UNCHARGED_PERCENT = 15

        const val THERMAL_STATUS_NONE = 0
        const val THERMAL_STATUS_MODERATE = 2
        const val THERMAL_STATUS_SEVERE = 3
    }
}
