package com.roadguard.core

import kotlin.math.roundToInt

enum class ManeuverType {
    DEPART,
    STRAIGHT,
    SLIGHT_LEFT,
    LEFT,
    SHARP_LEFT,
    SLIGHT_RIGHT,
    RIGHT,
    SHARP_RIGHT,
    ROUNDABOUT,
    HIGHWAY_EXIT,
    ARRIVE
}

data class RouteStep(
    val index: Int,
    val instructionEs: String,
    val maneuverType: ManeuverType,
    val startAlongMeters: Double,
    val endAlongMeters: Double,
    val roadName: String = "",
    val roundaboutExitNumber: Int? = null,
    val lanesCount: Int? = null,
    val recommendedLaneIndices: Set<Int> = emptySet()
)

data class TurnByTurnProgress(
    val currentRoadName: String,
    val nextManeuverText: String,
    val nextManeuverDistanceMeters: Int,
    val remainingDistanceMeters: Int,
    val etaMinutes: Int,
    val currentStepIndex: Int,
    val activeStep: RouteStep?,
    val laneGuidance: List<Boolean>,
    val roundaboutExitNumber: Int?,
    val isOffRoute: Boolean,
    val lateralErrorMeters: Double,
    val shouldRecalculateRoute: Boolean
)

/**
 * Seguimiento paso a paso (turn-by-turn), salida de glorietas, guía de carriles
 * y detección de desvío fuera de ruta (> 45 m) para recálculo automático.
 */
class TurnByTurnTracker(
    private val offRouteThresholdMeters: Double = DEFAULT_OFF_ROUTE_THRESHOLD_METERS,
    private val recalculateCooldownMs: Long = DEFAULT_RECALC_COOLDOWN_MS
) {

    private var lastRecalculateEpochMs: Long = 0L

    fun evaluateProgress(
        position: GeoPoint,
        speedKmh: Int,
        polyline: List<GeoPoint>,
        steps: List<RouteStep> = emptyList(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): TurnByTurnProgress {
        if (polyline.size < 2) {
            return TurnByTurnProgress(
                currentRoadName = "Vía sin identificar",
                nextManeuverText = "Sin ruta activa",
                nextManeuverDistanceMeters = 0,
                remainingDistanceMeters = 0,
                etaMinutes = 0,
                currentStepIndex = 0,
                activeStep = null,
                laneGuidance = emptyList(),
                roundaboutExitNumber = null,
                isOffRoute = false,
                lateralErrorMeters = 0.0,
                shouldRecalculateRoute = false
            )
        }

        val proj = SpatialMath.projectOntoPolyline(position, polyline)
        val alongMeters = proj?.alongTrackMeters ?: 0.0
        val lateralError = proj?.lateralDistanceMeters ?: 0.0
        val totalLength = SpatialMath.totalPolylineLengthMeters(polyline)
        val remainingMeters = (totalLength - alongMeters).coerceAtLeast(0.0).roundToInt()

        val isOffRoute = lateralError > offRouteThresholdMeters
        val shouldRecalculate = if (isOffRoute && (nowEpochMs - lastRecalculateEpochMs) >= recalculateCooldownMs) {
            lastRecalculateEpochMs = nowEpochMs
            true
        } else {
            false
        }

        val resolvedSteps = if (steps.isNotEmpty()) steps else buildFallbackStepsFromPolyline(polyline)
        val activeStep = resolvedSteps.firstOrNull { alongMeters <= it.endAlongMeters }
            ?: resolvedSteps.lastOrNull()
        val nextStep = activeStep?.let { step ->
            resolvedSteps.getOrNull(step.index + 1) ?: step
        }

        val distToManeuver = if (activeStep != null) {
            (activeStep.endAlongMeters - alongMeters).coerceAtLeast(0.0).roundToInt()
        } else {
            remainingMeters
        }

        val maneuverText = when {
            isOffRoute -> "Fuera de ruta · Recalculando trayecto"
            nextStep?.maneuverType == ManeuverType.ROUNDABOUT && nextStep.roundaboutExitNumber != null ->
                "En glorieta, tome la salida ${nextStep.roundaboutExitNumber}${if (nextStep.roadName.isNotBlank()) " hacia ${nextStep.roadName}" else ""}"
            activeStep != null -> activeStep.instructionEs
            else -> "Continúe por la ruta indicada"
        }

        val laneSource = nextStep?.takeIf { (it.lanesCount ?: 0) > 0 } ?: activeStep
        val laneGuidance = buildLaneGuidanceMask(laneSource)
        val effectiveSpeed = speedKmh.coerceAtLeast(MIN_ETA_SPEED_KMH)
        val etaMinutes = ((remainingMeters / 1000.0) / effectiveSpeed * 60.0)
            .roundToInt()
            .coerceAtLeast(if (remainingMeters > 0) 1 else 0)

        return TurnByTurnProgress(
            currentRoadName = activeStep?.roadName?.takeIf { it.isNotBlank() } ?: "Ruta activa",
            nextManeuverText = maneuverText,
            nextManeuverDistanceMeters = distToManeuver,
            remainingDistanceMeters = remainingMeters,
            etaMinutes = etaMinutes,
            currentStepIndex = activeStep?.index ?: 0,
            activeStep = activeStep,
            laneGuidance = laneGuidance,
            roundaboutExitNumber = nextStep?.roundaboutExitNumber ?: activeStep?.roundaboutExitNumber,
            isOffRoute = isOffRoute,
            lateralErrorMeters = lateralError,
            shouldRecalculateRoute = shouldRecalculate
        )
    }

    fun resetRecalculateTimer() {
        lastRecalculateEpochMs = 0L
    }

    private fun buildLaneGuidanceMask(step: RouteStep?): List<Boolean> {
        val count = step?.lanesCount ?: return emptyList()
        if (count <= 0) return emptyList()
        return List(count) { idx -> idx in step.recommendedLaneIndices }
    }

    companion object {
        const val DEFAULT_OFF_ROUTE_THRESHOLD_METERS = 45.0
        const val DEFAULT_RECALC_COOLDOWN_MS = 8_000L
        private const val MIN_ETA_SPEED_KMH = 30

        fun buildFallbackStepsFromPolyline(
            polyline: List<GeoPoint>,
            roadName: String = ""
        ): List<RouteStep> {
            if (polyline.size < 2) return emptyList()
            val totalLength = SpatialMath.totalPolylineLengthMeters(polyline)
            if (polyline.size == 2) {
                return listOf(
                    RouteStep(
                        index = 0,
                        instructionEs = "Siga recto hacia el destino",
                        maneuverType = ManeuverType.ARRIVE,
                        startAlongMeters = 0.0,
                        endAlongMeters = totalLength,
                        roadName = roadName
                    )
                )
            }

            val steps = mutableListOf<RouteStep>()
            var along = 0.0
            var legStart = 0.0
            var stepIndex = 0

            for (i in 0 until polyline.lastIndex) {
                val segLen = SpatialMath.haversineMeters(polyline[i], polyline[i + 1])
                along += segLen
                val isLast = i == polyline.lastIndex - 1
                val maneuver = if (isLast) {
                    ManeuverType.ARRIVE
                } else {
                    val b1 = SpatialMath.initialBearingDegrees(polyline[i], polyline[i + 1])
                    val b2 = SpatialMath.initialBearingDegrees(polyline[i + 1], polyline[i + 2])
                    val signedTurn = ((b2 - b1 + 540.0) % 360.0) - 180.0
                    when {
                        signedTurn > 110.0 -> ManeuverType.SHARP_RIGHT
                        signedTurn > 40.0 -> ManeuverType.RIGHT
                        signedTurn > 15.0 -> ManeuverType.SLIGHT_RIGHT
                        signedTurn < -110.0 -> ManeuverType.SHARP_LEFT
                        signedTurn < -40.0 -> ManeuverType.LEFT
                        signedTurn < -15.0 -> ManeuverType.SLIGHT_LEFT
                        else -> ManeuverType.STRAIGHT
                    }
                }

                // Agrupa los tramos rectos: un aviso por cada giro real, no por cada punto.
                val closesLeg = isLast || maneuver != ManeuverType.STRAIGHT
                if (closesLeg) {
                    val instruction = when (maneuver) {
                        ManeuverType.ARRIVE -> "Llegada al destino"
                        ManeuverType.RIGHT -> "Gire a la derecha"
                        ManeuverType.SLIGHT_RIGHT -> "Manténgase ligeramente a la derecha"
                        ManeuverType.SHARP_RIGHT -> "Gire cerrado a la derecha"
                        ManeuverType.LEFT -> "Gire a la izquierda"
                        ManeuverType.SLIGHT_LEFT -> "Manténgase ligeramente a la izquierda"
                        ManeuverType.SHARP_LEFT -> "Gire cerrado a la izquierda"
                        else -> if (roadName.isBlank()) "Continúe recto" else "Continúe recto por $roadName"
                    }
                    steps += RouteStep(
                        index = stepIndex,
                        instructionEs = instruction,
                        maneuverType = maneuver,
                        startAlongMeters = legStart,
                        endAlongMeters = along,
                        roadName = roadName
                    )
                    stepIndex++
                    legStart = along
                }
            }

            if (steps.size == 1 && steps[0].maneuverType == ManeuverType.ARRIVE) {
                val split = (steps[0].endAlongMeters - 50.0).coerceAtLeast(1.0)
                return listOf(
                    RouteStep(
                        index = 0,
                        instructionEs = if (roadName.isBlank()) "Continúe recto" else "Continúe recto por $roadName",
                        maneuverType = ManeuverType.STRAIGHT,
                        startAlongMeters = 0.0,
                        endAlongMeters = split,
                        roadName = roadName
                    ),
                    RouteStep(
                        index = 1,
                        instructionEs = "Llegada al destino",
                        maneuverType = ManeuverType.ARRIVE,
                        startAlongMeters = split,
                        endAlongMeters = steps[0].endAlongMeters,
                        roadName = roadName
                    )
                )
            }
            return steps
        }
    }
}
