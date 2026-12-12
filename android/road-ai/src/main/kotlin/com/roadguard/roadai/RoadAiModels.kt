package com.roadguard.roadai

import com.roadguard.core.GeoPoint
import com.roadguard.core.RoadElement
import com.roadguard.core.SignCategory
import com.roadguard.core.SourceKind
import com.roadguard.core.VerificationState

/**
 * Clasificación estricta de origen de datos según Parte 5.2 de ROADGUARD GPS.
 * Impide mezclar detecciones visuales locales, datos oficiales de mapa, reportes
 * comunitarios, estimaciones predictivas y candidatos aún sin verificar.
 */
enum class AiSourceClassification(
    val labelEs: String,
    val isConfirmedSource: Boolean,
    val isAdvisoryOnly: Boolean
) {
    VISUAL_RECOGNIZED(
        labelEs = "Reconocido visualmente (ROAD AI local)",
        isConfirmedSource = true,
        isAdvisoryOnly = true
    ),
    MAP_REGISTERED(
        labelEs = "Registrado en mapa / fuente oficial",
        isConfirmedSource = true,
        isAdvisoryOnly = false
    ),
    COMMUNITY_REPORTED(
        labelEs = "Reportado por la comunidad",
        isConfirmedSource = false,
        isAdvisoryOnly = true
    ),
    INFERRED(
        labelEs = "Inferido (ROADGUARD PREDICT)",
        isConfirmedSource = false,
        isAdvisoryOnly = true
    ),
    UNVERIFIED(
        labelEs = "Sin verificar (pendiente o confianza insuficiente)",
        isConfirmedSource = false,
        isAdvisoryOnly = true
    );

    fun toCoreSourceKind(): SourceKind = when (this) {
        VISUAL_RECOGNIZED -> SourceKind.VISUAL_AI
        MAP_REGISTERED -> SourceKind.OFFICIAL
        COMMUNITY_REPORTED -> SourceKind.COMMUNITY
        INFERRED -> SourceKind.INFERRED
        UNVERIFIED -> SourceKind.VISUAL_AI
    }

    companion object {
        fun fromCoreElement(element: RoadElement): AiSourceClassification {
            if (element.verificationState == VerificationState.PENDING &&
                element.source != SourceKind.COMMUNITY
            ) {
                return UNVERIFIED
            }
            return when (element.source) {
                SourceKind.OFFICIAL, SourceKind.OPEN_MAP -> MAP_REGISTERED
                SourceKind.COMMUNITY -> COMMUNITY_REPORTED
                SourceKind.INFERRED -> INFERRED
                SourceKind.VISUAL_AI -> {
                    if (element.verificationState == VerificationState.CONFIRMED) {
                        VISUAL_RECOGNIZED
                    } else {
                        UNVERIFIED
                    }
                }
            }
        }
    }
}

/**
 * Clases viales soportadas por el clasificador ROAD AI (catálogo español DGT + usuarios vulnerables).
 */
enum class RoadObjectClass(
    val dgtCode: String,
    val labelEs: String,
    val coreCategory: SignCategory,
    val speedLimitKmh: Int? = null,
    val isVulnerableRoadUserOrHazard: Boolean = false
) {
    STOP_R2("ES:R-2", "STOP obligatorio (R-2)", SignCategory.STOP),
    GIVE_WAY_R1("ES:R-1", "Ceda el paso (R-1)", SignCategory.GIVE_WAY),
    SPEED_LIMIT_30("ES:R-301-30", "Límite 30 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 30),
    SPEED_LIMIT_40("ES:R-301-40", "Límite 40 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 40),
    SPEED_LIMIT_50("ES:R-301-50", "Límite 50 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 50),
    SPEED_LIMIT_60("ES:R-301-60", "Límite 60 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 60),
    SPEED_LIMIT_70("ES:R-301-70", "Límite 70 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 70),
    SPEED_LIMIT_80("ES:R-301-80", "Límite 80 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 80),
    SPEED_LIMIT_90("ES:R-301-90", "Límite 90 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 90),
    SPEED_LIMIT_100("ES:R-301-100", "Límite 100 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 100),
    SPEED_LIMIT_110("ES:R-301-110", "Límite 110 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 110),
    SPEED_LIMIT_120("ES:R-301-120", "Límite 120 km/h (R-301)", SignCategory.SPEED_LIMIT, speedLimitKmh = 120),
    ROADWORKS_P18("ES:P-18", "Obras en la calzada (P-18)", SignCategory.DANGER, isVulnerableRoadUserOrHazard = true),
    PEDESTRIAN_CROSSING_P20("ES:P-20", "Peligro paso de peatones (P-20)", SignCategory.PEDESTRIAN_CROSSING),
    TRAFFIC_LIGHT_P3("ES:P-3", "Semáforo (P-3)", SignCategory.TRAFFIC_LIGHT),
    PEDESTRIAN("OBS:PEDESTRIAN", "Peatón próximo a la calzada", SignCategory.DANGER, isVulnerableRoadUserOrHazard = true),
    CYCLIST("OBS:CYCLIST", "Ciclista en la vía", SignCategory.DANGER, isVulnerableRoadUserOrHazard = true),
    STOPPED_VEHICLE("OBS:STOPPED_VEHICLE", "Vehículo detenido en la vía", SignCategory.DANGER, isVulnerableRoadUserOrHazard = true)
}

/**
 * Caja delimitadora normalizada [0.0, 1.0] en coordenadas de imagen.
 */
data class NormalizedBoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val area: Float get() = (right - left).coerceAtLeast(0f) * (bottom - top).coerceAtLeast(0f)

    fun iou(other: NormalizedBoundingBox): Float {
        val interLeft = maxOf(left, other.left)
        val interTop = maxOf(top, other.top)
        val interRight = minOf(right, other.right)
        val interBottom = minOf(bottom, other.bottom)
        val interArea = (interRight - interLeft).coerceAtLeast(0f) *
            (interBottom - interTop).coerceAtLeast(0f)
        val unionArea = area + other.area - interArea
        return if (unionArea <= 1e-6f) 0f else interArea / unionArea
    }
}

/**
 * Objeto vial detectado localmente por ROAD AI en memoria volátil.
 */
data class DetectedRoadObject(
    val objectClass: RoadObjectClass,
    val dgtCode: String = objectClass.dgtCode,
    val labelEs: String = objectClass.labelEs,
    val confidence: Float,
    val boundingBox: NormalizedBoundingBox,
    val sourceClassification: AiSourceClassification = AiSourceClassification.UNVERIFIED,
    val speedLimitKmh: Int? = objectClass.speedLimitKmh,
    val consecutiveFrames: Int = 1,
    val detectedAtEpochMs: Long,
    val estimatedPosition: GeoPoint? = null,
    val estimatedBearingDegrees: Double? = null
)

enum class ThermalLevel {
    NOMINAL,
    THROTTLED,
    SUSPENDED
}

/**
 * Estado térmico y energético de ROAD AI. Garantiza que el GPS y el núcleo de
 * navegación permanecen protegidos aunque la cámara se degrade o suspenda.
 */
data class ThermalState(
    val temperatureCelsius: Double,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val osThermalStatus: Int = 0,
    val level: ThermalLevel,
    val targetInferenceFps: Double,
    val isCameraAllowed: Boolean,
    val isGpsProtected: Boolean = true,
    val suspensionReasonEs: String? = null
)

/**
 * Telemetría agregada de ejecución local de ROAD AI (sin grabación ni subida de imágenes).
 */
data class RoadAiTelemetry(
    val isEnabledByUser: Boolean,
    val isModelLoaded: Boolean,
    val modelDescription: String,
    val thermalState: ThermalState,
    val framesAnalyzed: Long,
    val framesDroppedThermalOrInterval: Long,
    val lastInferenceLatencyMs: Long,
    val activeConfirmedCount: Int,
    val suppressedDuplicatesCount: Long,
    val zeroContinuousRecordingVerified: Boolean = true,
    val zeroImageUploadVerified: Boolean = true,
    val updatedAtEpochMs: Long
)
