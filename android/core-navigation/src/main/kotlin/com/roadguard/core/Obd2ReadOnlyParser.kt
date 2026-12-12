package com.roadguard.core

/**
 * Parser puro Kotlin de tramas hexadecimales ELM327 de SOLO LECTURA (Fase 6).
 * Soporta exclusivamente los PIDs pasivos 010D, 010C, 0105, 012F y 0142.
 * Rechaza de forma estricta cualquier comando de escritura, borrado de DTC o control activo.
 */
object Obd2ReadOnlyParser {

    val READ_ONLY_PIDS: List<String> = listOf("010D", "010C", "0105", "012F", "0142")
    val SAFE_AT_INIT_COMMANDS: Set<String> = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")

    sealed class Obd2Reading {
        data class SpeedKmh(val kmh: Int) : Obd2Reading()
        data class EngineRpm(val rpm: Int) : Obd2Reading()
        data class CoolantTempCelsius(val celsius: Int) : Obd2Reading()
        data class FuelLevelPercent(val percent: Double) : Obd2Reading()
        data class ControlModuleVoltage(val volts: Double) : Obd2Reading()
    }

    data class Obd2TelemetryState(
        val connected: Boolean = false,
        val deviceName: String? = null,
        val speedKmh: Int? = null,
        val rpm: Int? = null,
        val coolantTempCelsius: Int? = null,
        val fuelLevelPercent: Double? = null,
        val batteryVoltage: Double? = null,
        val lastUpdatedEpochMs: Long? = null,
        val readOnlyEnforced: Boolean = true
    )

    fun isAllowedOutboundCommand(rawCommand: String): Boolean {
        val normalized = rawCommand
            .replace("\r", "")
            .replace("\n", "")
            .replace(" ", "")
            .uppercase()
        if (normalized.isEmpty()) return false
        return normalized in READ_ONLY_PIDS || normalized in SAFE_AT_INIT_COMMANDS
    }

    fun parseHexFrame(rawResponse: String): Obd2Reading? {
        val cleaned = rawResponse
            .uppercase()
            .replace(">", " ")
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()

        if (cleaned.isEmpty() ||
            cleaned.contains("NO DATA") ||
            cleaned.contains("SEARCHING") ||
            cleaned.contains("UNABLE TO CONNECT") ||
            cleaned.contains("STOPPED") ||
            cleaned == "?"
        ) {
            return null
        }

        val tokens = cleaned
            .split(Regex("\\s+"))
            .filter { it.matches(Regex("[0-9A-F]{2}")) }
            .map { it.toInt(16) }

        if (tokens.size < 3) return null

        // Localizar cabecera de respuesta estándar Modo 01 -> 0x41 seguido del PID
        val modeIdx = tokens.indexOfFirst { it == 0x41 }
        if (modeIdx < 0 || modeIdx + 2 >= tokens.size) return null

        val pid = tokens[modeIdx + 1]
        val a = tokens[modeIdx + 2]
        val b = tokens.getOrNull(modeIdx + 3)

        return when (pid) {
            0x0D -> Obd2Reading.SpeedKmh(kmh = a.coerceIn(0, 255))
            0x0C -> {
                if (b == null) return null
                Obd2Reading.EngineRpm(rpm = ((a * 256) + b) / 4)
            }
            0x05 -> Obd2Reading.CoolantTempCelsius(celsius = a - 40)
            0x2F -> Obd2Reading.FuelLevelPercent(percent = (a * 100.0) / 255.0)
            0x42 -> {
                if (b == null) return null
                Obd2Reading.ControlModuleVoltage(volts = ((a * 256) + b) / 1000.0)
            }
            else -> null
        }
    }
}
