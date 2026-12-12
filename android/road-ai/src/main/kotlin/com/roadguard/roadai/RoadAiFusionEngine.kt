package com.roadguard.roadai

import com.roadguard.core.AlertPriority
import com.roadguard.core.GeoPoint
import com.roadguard.core.RoadElement
import com.roadguard.core.SignCategory
import com.roadguard.core.SourceKind
import com.roadguard.core.SpatialMath
import com.roadguard.core.SpeedLimitKind
import com.roadguard.core.VerificationState
import kotlin.math.roundToInt

/**
 * Motor de fusión contextual de ROAD AI (Fase 5).
 *
 * Combina señales visuales locales (`VISUAL_RECOGNIZED` / `UNVERIFIED`) con datos de
 * mapa/oficiales (`MAP_REGISTERED`), comunidad (`COMMUNITY_REPORTED`), predicciones
 * (`INFERRED`), incidencias de tráfico y meteorología adversa (AEMET).
 *
 * Principios rectores:
 * - Nunca sustituye a la señalización física de la vía (art. 18 RGC).
 * - Nunca toma el control del vehículo (`takesVehicleControl = false`, `isAdvisoryOnly = true`).
 * - Mantiene estrictamente diferenciadas las 5 categorías de origen de la Parte 5.2.
 */
class RoadAiFusionEngine {

    enum class WeatherCondition {
        CLEAR,
        RAIN,
        HEAVY_RAIN,
        FOG,
        SNOW_OR_ICE
    }

    data class WeatherHazardContext(
        val condition: WeatherCondition,
        val aemetSeverityLabelEs: String,
        val reducesOpticalReliability: Boolean = condition != WeatherCondition.CLEAR
    )

    data class RoadAiFusionContext(
        val visualDetections: List<DetectedRoadObject>,
        val mapAndCommunityElements: List<RoadElement> = emptyList(),
        val weatherHazards: List<WeatherHazardContext> = emptyList(),
        val vehiclePosition: GeoPoint? = null,
        val vehicleSpeedKmh: Int = 0,
        val currentMapSpeedLimitKmh: Int? = null,
        val evaluatedAtEpochMs: Long
    )

    data class FusedRoadEvent(
        val id: String,
        val titleEs: String,
        val detailEs: String,
        val sourceClassification: AiSourceClassification,
        val priority: AlertPriority,
        val confidence: Double,
        val hasMapConflict: Boolean,
        val isAdvisoryOnly: Boolean = true,
        val replacesPhysicalSign: Boolean = false,
        val takesVehicleControl: Boolean = false,
        val coreRoadElement: RoadElement? = null
    )

    data class RoadAiFusionResult(
        val events: List<FusedRoadEvent>,
        val visualMapDiscrepancyDetected: Boolean,
        val weatherVisibilityWarningEs: String?,
        val legalNoticeEs: String = PHYSICAL_SIGN_PRIMACY_NOTICE,
        val isAdvisoryOnly: Boolean = true,
        val takesVehicleControl: Boolean = false
    )

    fun fuse(context: RoadAiFusionContext): RoadAiFusionResult {
        val events = mutableListOf<FusedRoadEvent>()
        var hasDiscrepancy = false

        val adverseWeather = context.weatherHazards.firstOrNull {
            it.condition != WeatherCondition.CLEAR
        }
        val weatherPenalty = if (adverseWeather?.reducesOpticalReliability == true) 0.08 else 0.0

        // 1. Evaluar detecciones visuales locales diferenciando VISUAL_RECOGNIZED vs UNVERIFIED
        for ((index, visual) in context.visualDetections.withIndex()) {
            val isConfirmedMultiFrame =
                visual.sourceClassification == AiSourceClassification.VISUAL_RECOGNIZED &&
                    visual.consecutiveFrames >= FrameDeduplicator.DEFAULT_REQUIRED_COHERENT_FRAMES &&
                    visual.confidence >= TrafficSignClassifier.MIN_CONFIDENCE_THRESHOLD

            val effectiveClassification = if (isConfirmedMultiFrame) {
                AiSourceClassification.VISUAL_RECOGNIZED
            } else {
                AiSourceClassification.UNVERIFIED
            }

            val mapConflict = isConfirmedMultiFrame &&
                visual.speedLimitKmh != null &&
                context.currentMapSpeedLimitKmh != null &&
                visual.speedLimitKmh != context.currentMapSpeedLimitKmh

            if (mapConflict) {
                hasDiscrepancy = true
            }

            val priority = determineVisualPriority(
                visual = visual,
                classification = effectiveClassification,
                hasMapConflict = mapConflict,
                adverseWeather = adverseWeather,
                vehicleSpeedKmh = context.vehicleSpeedKmh
            )

            val adjustedConfidence = (visual.confidence.toDouble() - weatherPenalty).coerceIn(0.0, 0.99)
            val detail = buildVisualDetailMessage(
                visual = visual,
                classification = effectiveClassification,
                mapConflict = mapConflict,
                currentMapLimit = context.currentMapSpeedLimitKmh,
                adverseWeather = adverseWeather
            )

            val mappedCoreElement = visual.estimatedPosition?.let { pos ->
                RoadElement(
                    id = "roadai-${visual.dgtCode}-${context.evaluatedAtEpochMs}-$index",
                    category = visual.objectClass.coreCategory,
                    enforcementCategory = null,
                    position = pos,
                    bearingDegrees = visual.estimatedBearingDegrees,
                    bidirectional = false,
                    roadName = "Detección visual local",
                    speedLimitKmh = visual.speedLimitKmh,
                    speedLimitKind = when {
                        visual.objectClass == RoadObjectClass.ROADWORKS_P18 -> SpeedLimitKind.TEMPORARY
                        visual.speedLimitKmh != null -> SpeedLimitKind.SPECIFIC
                        else -> SpeedLimitKind.UNKNOWN
                    },
                    source = effectiveClassification.toCoreSourceKind(),
                    sourceLabel = effectiveClassification.labelEs,
                    verificationState = if (effectiveClassification == AiSourceClassification.VISUAL_RECOGNIZED) {
                        VerificationState.CONFIRMED
                    } else {
                        VerificationState.PENDING
                    },
                    confidenceScore = adjustedConfidence,
                    updatedAtIso = ""
                )
            }

            events += FusedRoadEvent(
                id = "fusion-visual-${visual.dgtCode}-$index",
                titleEs = visual.labelEs,
                detailEs = detail,
                sourceClassification = effectiveClassification,
                priority = priority,
                confidence = adjustedConfidence,
                hasMapConflict = mapConflict,
                coreRoadElement = mappedCoreElement
            )
        }

        // 2. Incorporar elementos de mapa/oficiales, comunidad e inferidos preservando origen estricto
        for (element in context.mapAndCommunityElements) {
            val classification = AiSourceClassification.fromCoreElement(element)
            val distMeters = context.vehiclePosition?.let {
                SpatialMath.haversineMeters(it, element.position).roundToInt()
            }
            val priority = determineCoreElementPriority(element, classification, adverseWeather)
            val distSuffix = distMeters?.let { " a $it m" } ?: ""
            val detail = "${classification.labelEs}: ${element.roadName}$distSuffix. $PHYSICAL_SIGN_PRIMACY_NOTICE"

            events += FusedRoadEvent(
                id = "fusion-core-${element.id}",
                titleEs = element.sourceLabel.ifBlank { element.roadName },
                detailEs = detail,
                sourceClassification = classification,
                priority = priority,
                confidence = element.confidenceScore.coerceIn(0.0, 1.0),
                hasMapConflict = false,
                coreRoadElement = element
            )
        }

        val sorted = events.sortedWith(
            compareBy<FusedRoadEvent> { it.priority.ordinal }
                .thenBy { sourceClassificationRank(it.sourceClassification) }
                .thenByDescending { it.confidence }
        )

        val weatherNotice = adverseWeather?.let {
            "Meteorología adversa (${it.aemetSeverityLabelEs}): visibilidad óptica reducida; extreme la atención."
        }

        return RoadAiFusionResult(
            events = sorted,
            visualMapDiscrepancyDetected = hasDiscrepancy,
            weatherVisibilityWarningEs = weatherNotice
        )
    }

    private fun determineVisualPriority(
        visual: DetectedRoadObject,
        classification: AiSourceClassification,
        hasMapConflict: Boolean,
        adverseWeather: WeatherHazardContext?,
        vehicleSpeedKmh: Int
    ): AlertPriority {
        if (classification == AiSourceClassification.UNVERIFIED) {
            return AlertPriority.SECONDARY_INFO
        }
        if (visual.objectClass.isVulnerableRoadUserOrHazard) {
            return AlertPriority.CRITICAL_NAV_HAZARD
        }
        if (visual.objectClass == RoadObjectClass.STOP_R2 && vehicleSpeedKmh >= 25) {
            return AlertPriority.CRITICAL_NAV_HAZARD
        }
        if (hasMapConflict || adverseWeather != null) {
            return AlertPriority.RELEVANT_SIGN
        }
        return when (visual.objectClass.coreCategory) {
            SignCategory.SPEED_LIMIT -> AlertPriority.RADAR_AND_SPEED
            SignCategory.STOP,
            SignCategory.GIVE_WAY,
            SignCategory.PEDESTRIAN_CROSSING,
            SignCategory.TRAFFIC_LIGHT -> AlertPriority.RELEVANT_SIGN
            SignCategory.DANGER -> AlertPriority.CRITICAL_NAV_HAZARD
            SignCategory.OTHER -> AlertPriority.SECONDARY_INFO
        }
    }

    private fun determineCoreElementPriority(
        element: RoadElement,
        classification: AiSourceClassification,
        adverseWeather: WeatherHazardContext?
    ): AlertPriority {
        if (classification == AiSourceClassification.INFERRED ||
            classification == AiSourceClassification.UNVERIFIED
        ) {
            return AlertPriority.SECONDARY_INFO
        }
        if (element.category == SignCategory.DANGER) {
            return if (adverseWeather != null || classification == AiSourceClassification.MAP_REGISTERED) {
                AlertPriority.CRITICAL_NAV_HAZARD
            } else {
                AlertPriority.RELEVANT_SIGN
            }
        }
        if (element.category == SignCategory.SPEED_LIMIT || element.enforcementCategory != null) {
            return AlertPriority.RADAR_AND_SPEED
        }
        return AlertPriority.RELEVANT_SIGN
    }

    private fun buildVisualDetailMessage(
        visual: DetectedRoadObject,
        classification: AiSourceClassification,
        mapConflict: Boolean,
        currentMapLimit: Int?,
        adverseWeather: WeatherHazardContext?
    ): String {
        val base = if (classification == AiSourceClassification.UNVERIFIED) {
            "Detección preliminar sin confirmar (${visual.consecutiveFrames} fotogramas). "
        } else {
            "Confirmado localmente en ${visual.consecutiveFrames} fotogramas (${(visual.confidence * 100).roundToInt()} %). "
        }
        val conflictNote = if (mapConflict && visual.speedLimitKmh != null && currentMapLimit != null) {
            "Discrepancia Mapa (${currentMapLimit} km/h) vs Señal física detectada (${visual.speedLimitKmh} km/h). "
        } else {
            ""
        }
        val weatherNote = adverseWeather?.let {
            "Condición ${it.aemetSeverityLabelEs}. "
        } ?: ""

        return "$base$conflictNote$weatherNote$PHYSICAL_SIGN_PRIMACY_NOTICE"
    }

    private fun sourceClassificationRank(classification: AiSourceClassification): Int = when (classification) {
        AiSourceClassification.MAP_REGISTERED -> 0
        AiSourceClassification.VISUAL_RECOGNIZED -> 1
        AiSourceClassification.COMMUNITY_REPORTED -> 2
        AiSourceClassification.INFERRED -> 3
        AiSourceClassification.UNVERIFIED -> 4
    }

    companion object {
        const val PHYSICAL_SIGN_PRIMACY_NOTICE =
            "Aviso informativo: prevalece siempre la señalización física de la vía."
    }
}
