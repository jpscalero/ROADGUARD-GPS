package com.roadguard.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Motor de filtrado espacial, direccional, anti-duplicados, cooldown y cumplimiento
 * geo-legal (ES / FR / DE / CH) para alertas viales en tiempo real.
 */
class AlertFilterEngine {

    private val lastTriggeredByClusterEpochMs = mutableMapOf<String, Long>()

    fun evaluate(
        elements: List<RoadElement>,
        vehiclePosition: GeoPoint,
        vehicleBearingDegrees: Double?,
        currentSpeedKmh: Int,
        routePolyline: List<GeoPoint>,
        preferences: AlertPreferences,
        geoCountry: GeoCountry,
        speedEvaluation: SpeedEvaluation,
        nowEpochMs: Long,
        respectCooldown: Boolean = true
    ): List<ActiveAlert> {
        if (elements.isEmpty()) return emptyList()

        val maxDistanceMeters = resolveAlertDistanceMeters(
            configuredMeters = preferences.distanceMeters,
            speedKmh = currentSpeedKmh,
            profile = preferences.profile
        )
        val lateralCorridorMeters = maxLateralCorridorMeters(preferences.profile)
        val hasActiveRoute = routePolyline.size >= 2
        val vehicleProj = if (hasActiveRoute) SpatialMath.projectOntoPolyline(vehiclePosition, routePolyline) else null

        val spatialCandidates = mutableListOf<CandidateAlert>()

        for (element in elements) {
            if (!isAllowedByGeoCompliance(element, geoCountry)) continue
            if (!isAllowedByUserPreferences(element, preferences)) continue
            if (!isReliableEnough(element)) continue

            val distanceMeters = computeValidatedForwardDistance(
                element = element,
                vehiclePosition = vehiclePosition,
                vehicleBearingDegrees = vehicleBearingDegrees,
                currentSpeedKmh = currentSpeedKmh,
                hasActiveRoute = hasActiveRoute,
                vehicleProj = vehicleProj,
                routePolyline = routePolyline,
                preferences = preferences,
                maxDistanceMeters = maxDistanceMeters,
                lateralCorridorMeters = lateralCorridorMeters
            ) ?: continue

            spatialCandidates += CandidateAlert(element = element, distanceMeters = distanceMeters)
        }

        if (spatialCandidates.isEmpty()) return emptyList()

        val deduplicated = deduplicateCandidates(spatialCandidates)
        val alerts = mutableListOf<ActiveAlert>()

        for (candidate in deduplicated) {
            val clusterKey = buildCooldownKey(candidate.element)
            if (respectCooldown) {
                val cooldownMs = preferences.minCooldownSeconds.coerceAtLeast(0) * 1000L
                val lastTriggered = lastTriggeredByClusterEpochMs[clusterKey]
                if (lastTriggered != null && (nowEpochMs - lastTriggered) < cooldownMs) {
                    continue
                }
                lastTriggeredByClusterEpochMs[clusterKey] = nowEpochMs
            }

            val priority = determinePriority(candidate.element, speedEvaluation)
            val message = buildSpanishMessage(
                element = candidate.element,
                distanceMeters = candidate.distanceMeters,
                geoCountry = geoCountry,
                speedEvaluation = speedEvaluation
            )

            alerts += ActiveAlert(
                element = candidate.element,
                distanceMeters = candidate.distanceMeters,
                priority = priority,
                messageEs = message,
                triggeredAtEpochMs = nowEpochMs
            )
        }

        return alerts.sortedWith(
            compareBy<ActiveAlert> { it.priority.ordinal }
                .thenBy { it.distanceMeters }
        )
    }

    fun clearCooldowns() {
        lastTriggeredByClusterEpochMs.clear()
    }

    private fun computeValidatedForwardDistance(
        element: RoadElement,
        vehiclePosition: GeoPoint,
        vehicleBearingDegrees: Double?,
        currentSpeedKmh: Int,
        hasActiveRoute: Boolean,
        vehicleProj: RouteProjection?,
        routePolyline: List<GeoPoint>,
        preferences: AlertPreferences,
        maxDistanceMeters: Double,
        lateralCorridorMeters: Double
    ): Double? {
        if (hasActiveRoute && vehicleProj != null && vehicleProj.lateralDistanceMeters <= MAX_VEHICLE_ON_ROUTE_METERS) {
            val elemProj = SpatialMath.projectOntoPolyline(element.position, routePolyline) ?: return null
            if (elemProj.lateralDistanceMeters > lateralCorridorMeters) {
                return null
            }
            val alongDiff = elemProj.alongTrackMeters - vehicleProj.alongTrackMeters
            if (alongDiff <= 0.0 || alongDiff > maxDistanceMeters) {
                return null
            }
            if (preferences.directionOnly && !element.bidirectional && element.bearingDegrees != null) {
                val segmentDelta = SpatialMath.angularDifferenceDegrees(
                    element.bearingDegrees,
                    elemProj.segmentBearingDegrees
                )
                if (segmentDelta > MAX_BEARING_DIFF_DEGREES) {
                    return null
                }
                if (currentSpeedKmh >= MIN_SPEED_FOR_RELIABLE_BEARING_KMH && vehicleBearingDegrees != null) {
                    val vehicleDelta = SpatialMath.angularDifferenceDegrees(
                        element.bearingDegrees,
                        vehicleBearingDegrees
                    )
                    if (vehicleDelta > MAX_BEARING_DIFF_WITH_CURVE_DEGREES) {
                        return null
                    }
                }
            }
            return alongDiff
        }

        if (hasActiveRoute && preferences.activeRouteOnly) {
            return null
        }

        // Modo conducción libre (sin ruta) o fallback fuera de ruta
        if (vehicleBearingDegrees != null) {
            val (alongForward, lateral) = SpatialMath.projectOntoHeadingVector(
                origin = vehiclePosition,
                headingDegrees = vehicleBearingDegrees,
                target = element.position
            )
            if (alongForward <= 0.0 || alongForward > maxDistanceMeters) {
                return null
            }
            if (abs(lateral) > lateralCorridorMeters) {
                return null
            }
            if (preferences.directionOnly && !element.bidirectional && element.bearingDegrees != null) {
                val angleDiff = SpatialMath.angularDifferenceDegrees(
                    vehicleBearingDegrees,
                    element.bearingDegrees
                )
                if (angleDiff > MAX_BEARING_DIFF_DEGREES) {
                    return null
                }
            }
            return SpatialMath.haversineMeters(vehiclePosition, element.position)
        }

        val rawDist = SpatialMath.haversineMeters(vehiclePosition, element.position)
        if (rawDist <= 0.0 || rawDist > maxDistanceMeters) return null
        if (preferences.directionOnly && !element.bidirectional) return null
        return rawDist
    }

    private fun isAllowedByGeoCompliance(element: RoadElement, geoCountry: GeoCountry): Boolean {
        return when (geoCountry) {
            GeoCountry.ES -> true
            GeoCountry.FR -> true // FR transforma radares en 'Zone de danger' sin pin exacto
            GeoCountry.DE -> element.enforcementCategory != EnforcementCategory.RADAR &&
                element.enforcementCategory != EnforcementCategory.CAMERA
            GeoCountry.CH -> element.enforcementCategory == null
        }
    }

    private fun isAllowedByUserPreferences(element: RoadElement, prefs: AlertPreferences): Boolean {
        return when (element.enforcementCategory) {
            EnforcementCategory.RADAR,
            EnforcementCategory.CONTROL -> prefs.enforcementAlertsEnabled
            EnforcementCategory.CAMERA -> prefs.cameraAlertsEnabled
            null -> element.category in prefs.enabledCategories
        }
    }

    private fun isReliableEnough(element: RoadElement): Boolean {
        if (element.source == SourceKind.OFFICIAL) return true
        return element.confidenceScore >= MIN_NON_OFFICIAL_CONFIDENCE
    }

    private fun deduplicateCandidates(candidates: List<CandidateAlert>): List<CandidateAlert> {
        val sortedByTrust = candidates.sortedWith(
            compareBy<CandidateAlert> { sourcePriorityRank(it.element.source) }
                .thenByDescending { it.element.confidenceScore }
                .thenBy { it.distanceMeters }
        )
        val winners = mutableListOf<CandidateAlert>()
        for (candidate in sortedByTrust) {
            val isDuplicate = winners.any { existing ->
                val sameKind = existing.element.category == candidate.element.category &&
                    existing.element.enforcementCategory == candidate.element.enforcementCategory
                if (!sameKind) return@any false
                val distBetween = SpatialMath.haversineMeters(existing.element.position, candidate.element.position)
                if (distBetween > DEDUP_CLUSTER_RADIUS_METERS) return@any false
                val b1 = existing.element.bearingDegrees
                val b2 = candidate.element.bearingDegrees
                b1 == null || b2 == null || existing.element.bidirectional || candidate.element.bidirectional ||
                    SpatialMath.angularDifferenceDegrees(b1, b2) <= 30.0
            }
            if (!isDuplicate) {
                winners += candidate
            }
        }
        return winners
    }

    private fun determinePriority(
        element: RoadElement,
        speedEvaluation: SpeedEvaluation
    ): AlertPriority {
        if (element.category == SignCategory.DANGER &&
            element.verificationState != VerificationState.INFERRED
        ) {
            return AlertPriority.CRITICAL_NAV_HAZARD
        }
        if (element.enforcementCategory == EnforcementCategory.RADAR &&
            speedEvaluation.isOverThreshold
        ) {
            return AlertPriority.CRITICAL_NAV_HAZARD
        }
        if (element.enforcementCategory == EnforcementCategory.RADAR ||
            element.category == SignCategory.SPEED_LIMIT
        ) {
            return AlertPriority.RADAR_AND_SPEED
        }
        if (element.category in setOf(
                SignCategory.STOP,
                SignCategory.GIVE_WAY,
                SignCategory.PEDESTRIAN_CROSSING,
                SignCategory.TRAFFIC_LIGHT
            )
        ) {
            return AlertPriority.RELEVANT_SIGN
        }
        return AlertPriority.SECONDARY_INFO
    }

    private fun buildSpanishMessage(
        element: RoadElement,
        distanceMeters: Double,
        geoCountry: GeoCountry,
        speedEvaluation: SpeedEvaluation
    ): String {
        val roundedDist = ((distanceMeters / 10.0).roundToInt() * 10).coerceAtLeast(10)
        val prefix = when (element.verificationState) {
            VerificationState.INFERRED -> "Posible "
            VerificationState.PENDING -> "Aviso pendiente de verificación: "
            VerificationState.CONFIRMED -> ""
        }

        if (geoCountry == GeoCountry.FR && element.enforcementCategory == EnforcementCategory.RADAR) {
            return "Zona de peligro en ${element.roadName}. Mantenga la atención"
        }

        return when (element.enforcementCategory) {
            EnforcementCategory.RADAR -> {
                val limitText = if (element.speedLimitKmh != null && element.speedLimitKind != SpeedLimitKind.UNKNOWN) {
                    ", límite ${element.speedLimitKmh} kilómetros por hora"
                } else {
                    ""
                }
                val speedWarning = if (speedEvaluation.isOverThreshold) " Reduzca velocidad." else ""
                "${prefix}Radar a $roundedDist metros$limitText.$speedWarning"
            }
            EnforcementCategory.CAMERA ->
                "${prefix}Cámara de control de tráfico a $roundedDist metros en ${element.roadName}"
            EnforcementCategory.CONTROL ->
                "${prefix}Zona de control o acceso restringido a $roundedDist metros en ${element.roadName}"
            null -> when (element.category) {
                SignCategory.STOP -> "${prefix}Señal de STOP a $roundedDist metros"
                SignCategory.GIVE_WAY -> "${prefix}Ceda el paso a $roundedDist metros"
                SignCategory.PEDESTRIAN_CROSSING -> "${prefix}Paso de peatones a $roundedDist metros"
                SignCategory.TRAFFIC_LIGHT -> "${prefix}Semáforo a $roundedDist metros"
                SignCategory.SPEED_LIMIT -> {
                    if (element.speedLimitKmh != null && element.speedLimitKind != SpeedLimitKind.UNKNOWN) {
                        "${prefix}Límite de ${element.speedLimitKmh} a $roundedDist metros"
                    } else {
                        "${prefix}Cambio de límite de velocidad a $roundedDist metros"
                    }
                }
                SignCategory.DANGER -> "${prefix}Peligro en la vía a $roundedDist metros"
                SignCategory.OTHER -> "${prefix}Señal vial en ${element.roadName} a $roundedDist metros"
            }
        }
    }

    private fun buildCooldownKey(element: RoadElement): String {
        val latBucket = (element.position.lat * 1000.0).roundToInt()
        val lonBucket = (element.position.lon * 1000.0).roundToInt()
        return "${element.id}:${element.category}:${element.enforcementCategory}:$latBucket:$lonBucket"
    }

    private fun sourcePriorityRank(source: SourceKind): Int = when (source) {
        SourceKind.OFFICIAL -> 0
        SourceKind.OPEN_MAP -> 1
        SourceKind.COMMUNITY -> 2
        SourceKind.VISUAL_AI -> 3
        SourceKind.INFERRED -> 4
    }

    private fun maxLateralCorridorMeters(profile: RoadProfile): Double = when (profile) {
        RoadProfile.MOTORWAY,
        RoadProfile.DUAL_CARRIAGEWAY -> 15.0
        RoadProfile.URBAN,
        RoadProfile.CONVENTIONAL,
        RoadProfile.NIGHT,
        RoadProfile.CUSTOM -> 22.0
    }

    private data class CandidateAlert(
        val element: RoadElement,
        val distanceMeters: Double
    )

    companion object {
        val ALLOWED_DISTANCES_METERS: List<Int> = listOf(100, 150, 250, 300, 500, 750, 1000, 1500, 2000)
        private const val MAX_VEHICLE_ON_ROUTE_METERS = 45.0
        private const val MAX_BEARING_DIFF_DEGREES = 35.0
        private const val MAX_BEARING_DIFF_WITH_CURVE_DEGREES = 45.0
        private const val MIN_SPEED_FOR_RELIABLE_BEARING_KMH = 8
        private const val DEDUP_CLUSTER_RADIUS_METERS = 85.0
        private const val MIN_NON_OFFICIAL_CONFIDENCE = 0.40

        fun resolveAlertDistanceMeters(
            configuredMeters: Int?,
            speedKmh: Int,
            profile: RoadProfile
        ): Double {
            if (configuredMeters != null) {
                val snapped = ALLOWED_DISTANCES_METERS.minByOrNull { abs(it - configuredMeters) }
                    ?: configuredMeters.coerceIn(100, 2000)
                return snapped.toDouble()
            }

            val speedMps = speedKmh.coerceAtLeast(0) / 3.6
            val leadSeconds = when (profile) {
                RoadProfile.MOTORWAY -> 17.0
                RoadProfile.DUAL_CARRIAGEWAY -> 16.0
                RoadProfile.NIGHT -> 15.0
                RoadProfile.CONVENTIONAL,
                RoadProfile.CUSTOM -> 14.0
                RoadProfile.URBAN -> 12.0
            }
            return (speedMps * leadSeconds).coerceIn(150.0, 1200.0)
        }
    }
}
