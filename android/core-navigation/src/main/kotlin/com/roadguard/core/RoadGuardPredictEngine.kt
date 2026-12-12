package com.roadguard.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Motor ROADGUARD PREDICT (Fase 2):
 * Analiza geometría de ruta (curvatura de Menger sobre 3 puntos, pendiente por altitud)
 * y metadatos de vía/base de datos (túneles, puentes, obras, entradas urbanas, transiciones
 * de límite) sin inventar alertas cuando faltan datos geométricos o cartográficos.
 */
class RoadGuardPredictEngine {

    fun mengerCurvatureRadiusMeters(p1: GeoPoint, p2: GeoPoint, p3: GeoPoint): Double {
        val refLatRad = Math.toRadians(p2.lat)
        val metersPerDegLon = METERS_PER_DEGREE_LAT * cos(refLatRad).coerceAtLeast(1e-6)

        val x1 = (p1.lon - p2.lon) * metersPerDegLon
        val y1 = (p1.lat - p2.lat) * METERS_PER_DEGREE_LAT
        val x2 = 0.0
        val y2 = 0.0
        val x3 = (p3.lon - p2.lon) * metersPerDegLon
        val y3 = (p3.lat - p2.lat) * METERS_PER_DEGREE_LAT

        val a = sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1))
        val b = sqrt((x3 - x2) * (x3 - x2) + (y3 - y2) * (y3 - y2))
        val c = sqrt((x3 - x1) * (x3 - x1) + (y3 - y1) * (y3 - y1))

        if (a < MIN_CURVE_SEGMENT_METERS || b < MIN_CURVE_SEGMENT_METERS || c < MIN_CURVE_SEGMENT_METERS) {
            return Double.POSITIVE_INFINITY
        }

        val doubleArea = abs((x2 - x1) * (y3 - y1) - (y2 - y1) * (x3 - x1))
        if (doubleArea <= 1e-6) {
            return Double.POSITIVE_INFINITY
        }

        val curvature = (2.0 * doubleArea) / (a * b * c)
        return if (curvature > 1e-6) 1.0 / curvature else Double.POSITIVE_INFINITY
    }

    /**
     * Calcula la pendiente (%) entre dos puntos únicamente si ambos poseen altitud medida.
     * Nunca inventa altitud ni pendiente si falta telemetría.
     */
    fun computeSlopePercent(from: GeoPoint, to: GeoPoint): Double? {
        val alt1 = from.altitudeMeters ?: return null
        val alt2 = to.altitudeMeters ?: return null
        val horizontalMeters = SpatialMath.haversineMeters(from, to)
        if (horizontalMeters < MIN_SLOPE_SPAN_METERS) return null
        return ((alt2 - alt1) / horizontalMeters) * 100.0
    }

    fun evaluateCorridor(
        vehiclePosition: GeoPoint,
        currentSpeedKmh: Int,
        routePolyline: List<GeoPoint>,
        segmentHints: List<RoadSegmentHint> = emptyList(),
        roadElements: List<RoadElement> = emptyList(),
        lookaheadMeters: Double = DEFAULT_LOOKAHEAD_METERS
    ): List<PredictEvent> {
        if (routePolyline.size < 2) return emptyList()
        val vehicleProj = SpatialMath.projectOntoPolyline(vehiclePosition, routePolyline) ?: return emptyList()
        val vehicleAlong = vehicleProj.alongTrackMeters

        val cumulativeDistances = DoubleArray(routePolyline.size)
        for (i in 1 until routePolyline.size) {
            cumulativeDistances[i] = cumulativeDistances[i - 1] +
                SpatialMath.haversineMeters(routePolyline[i - 1], routePolyline[i])
        }

        val rawEvents = mutableListOf<PredictEvent>()

        // 1. Detección geométrica de curvas pronunciadas por curvatura de Menger
        if (routePolyline.size >= 3) {
            for (i in 1 until routePolyline.lastIndex) {
                val along = cumulativeDistances[i]
                val ahead = along - vehicleAlong
                if (ahead <= 15.0 || ahead > lookaheadMeters) continue

                val radius = mengerCurvatureRadiusMeters(
                    routePolyline[i - 1],
                    routePolyline[i],
                    routePolyline[i + 1]
                )
                if (radius.isFinite() && radius <= SHARP_CURVE_RADIUS_METERS) {
                    val severity = when {
                        radius <= VERY_SHARP_CURVE_RADIUS_METERS && currentSpeedKmh >= 50 -> PredictSeverity.HIGH_ATTENTION
                        radius <= VERY_SHARP_CURVE_RADIUS_METERS -> PredictSeverity.CAUTION
                        currentSpeedKmh >= 80 -> PredictSeverity.CAUTION
                        else -> PredictSeverity.INFO
                    }
                    val roundedDist = ((ahead / 10.0).roundToInt() * 10).coerceAtLeast(10)
                    val roundedRadius = radius.roundToInt().coerceAtLeast(10)
                    rawEvents += PredictEvent(
                        id = "predict-curve-$i",
                        kind = PredictEventKind.SHARP_CURVE,
                        severity = severity,
                        position = routePolyline[i],
                        distanceAheadMeters = ahead,
                        curvatureRadiusMeters = radius,
                        messageEs = "Curva pronunciada a $roundedDist m (radio geométrico ~${roundedRadius} m) [Inferido]",
                        verificationState = VerificationState.INFERRED,
                        source = SourceKind.INFERRED
                    )
                }
            }
        }

        // 2. Detección de pendiente pronunciada desde altitud real en la geometría
        for (i in 0 until routePolyline.lastIndex) {
            val ahead = cumulativeDistances[i] - vehicleAlong
            if (ahead <= 10.0 || ahead > lookaheadMeters) continue

            val slope = computeSlopePercent(routePolyline[i], routePolyline[i + 1]) ?: continue
            if (abs(slope) in MIN_STEEP_GRADE_PERCENT..MAX_PLAUSIBLE_GRADE_PERCENT) {
                val directionText = if (slope > 0) "subida" else "bajada"
                val roundedDist = ((ahead / 10.0).roundToInt() * 10).coerceAtLeast(10)
                rawEvents += PredictEvent(
                    id = "predict-grade-$i",
                    kind = PredictEventKind.STEEP_GRADE,
                    severity = if (slope <= -7.5) PredictSeverity.CAUTION else PredictSeverity.INFO,
                    position = routePolyline[i],
                    distanceAheadMeters = ahead,
                    slopePercent = slope,
                    messageEs = "Pendiente pronunciada de $directionText (${abs(slope).roundToInt()} %) a $roundedDist m [Inferido]",
                    verificationState = VerificationState.INFERRED,
                    source = SourceKind.INFERRED
                )
            }
        }

        // 3. Metadatos de segmentos de vía (túneles, puentes, obras, zonas urbanas, transiciones de límite)
        var previousSegmentLimit: Int? = null
        for ((index, hint) in segmentHints.sortedBy { it.startAlongMeters }.withIndex()) {
            val ahead = hint.startAlongMeters - vehicleAlong
            val pointAtHint = interpolateAlongPolyline(routePolyline, cumulativeDistances, hint.startAlongMeters)

            if (ahead > 0.0 && ahead <= lookaheadMeters && pointAtHint != null) {
                val roundedDist = ((ahead / 10.0).roundToInt() * 10).coerceAtLeast(10)
                if (hint.isTunnel) {
                    rawEvents += PredictEvent(
                        id = "predict-tunnel-$index",
                        kind = PredictEventKind.TUNNEL_AHEAD,
                        severity = PredictSeverity.CAUTION,
                        position = pointAtHint,
                        distanceAheadMeters = ahead,
                        messageEs = "Entrada a túnel a $roundedDist m · posible pérdida de señal GPS",
                        verificationState = VerificationState.CONFIRMED,
                        source = SourceKind.OPEN_MAP
                    )
                }
                if (hint.isBridge) {
                    rawEvents += PredictEvent(
                        id = "predict-bridge-$index",
                        kind = PredictEventKind.BRIDGE_AHEAD,
                        severity = PredictSeverity.INFO,
                        position = pointAtHint,
                        distanceAheadMeters = ahead,
                        messageEs = "Puente o viaducto próximo a $roundedDist m",
                        verificationState = VerificationState.CONFIRMED,
                        source = SourceKind.OPEN_MAP
                    )
                }
                if (hint.hasRoadworks) {
                    rawEvents += PredictEvent(
                        id = "predict-works-$index",
                        kind = PredictEventKind.ROADWORKS_ZONE,
                        severity = PredictSeverity.HIGH_ATTENTION,
                        position = pointAtHint,
                        distanceAheadMeters = ahead,
                        messageEs = "Zona de obras declarada a $roundedDist m",
                        verificationState = VerificationState.CONFIRMED,
                        source = SourceKind.OFFICIAL
                    )
                }
                if (hint.isUrbanArea) {
                    rawEvents += PredictEvent(
                        id = "predict-urban-$index",
                        kind = PredictEventKind.URBAN_ENTRY,
                        severity = PredictSeverity.INFO,
                        position = pointAtHint,
                        distanceAheadMeters = ahead,
                        messageEs = "Entrada en zona urbana a $roundedDist m",
                        verificationState = VerificationState.CONFIRMED,
                        source = SourceKind.OPEN_MAP
                    )
                }
                val newLimit = hint.speedLimitKmh
                val prev = previousSegmentLimit
                if (newLimit != null && hint.speedLimitKind != SpeedLimitKind.UNKNOWN &&
                    prev != null && (prev - newLimit) >= SPEED_DROP_TRANSITION_KMH
                ) {
                    rawEvents += PredictEvent(
                        id = "predict-speed-drop-$index",
                        kind = PredictEventKind.SPEED_TRANSITION,
                        severity = PredictSeverity.CAUTION,
                        position = pointAtHint,
                        distanceAheadMeters = ahead,
                        targetSpeedLimitKmh = newLimit,
                        messageEs = "Reducción de límite a $newLimit km/h en $roundedDist m",
                        verificationState = VerificationState.INFERRED,
                        source = SourceKind.INFERRED
                    )
                }
            }
            if (hint.speedLimitKmh != null && hint.speedLimitKind != SpeedLimitKind.UNKNOWN) {
                previousSegmentLimit = hint.speedLimitKmh
            }
        }

        // 4. Transiciones y obras procedentes del catálogo de elementos en el corredor
        for (elem in roadElements) {
            val elemProj = SpatialMath.projectOntoPolyline(elem.position, routePolyline) ?: continue
            if (elemProj.lateralDistanceMeters > 25.0) continue
            val ahead = elemProj.alongTrackMeters - vehicleAlong
            if (ahead <= 0.0 || ahead > lookaheadMeters) continue

            val roundedDist = ((ahead / 10.0).roundToInt() * 10).coerceAtLeast(10)
            if (elem.category == SignCategory.SPEED_LIMIT &&
                elem.speedLimitKmh != null &&
                elem.speedLimitKind != SpeedLimitKind.UNKNOWN &&
                currentSpeedKmh - elem.speedLimitKmh >= SPEED_DROP_TRANSITION_KMH
            ) {
                rawEvents += PredictEvent(
                    id = "predict-elem-speed-${elem.id}",
                    kind = PredictEventKind.SPEED_TRANSITION,
                    severity = PredictSeverity.CAUTION,
                    position = elem.position,
                    distanceAheadMeters = ahead,
                    targetSpeedLimitKmh = elem.speedLimitKmh,
                    messageEs = "Transición a ${elem.speedLimitKmh} km/h en $roundedDist m",
                    verificationState = elem.verificationState,
                    source = elem.source
                )
            }
        }

        return deduplicateEvents(rawEvents).sortedBy { it.distanceAheadMeters }
    }

    private fun deduplicateEvents(events: List<PredictEvent>): List<PredictEvent> {
        val sorted = events.sortedWith(
            compareBy<PredictEvent> { it.kind }
                .thenBy { it.curvatureRadiusMeters ?: Double.MAX_VALUE }
                .thenBy { it.distanceAheadMeters }
        )
        val kept = mutableListOf<PredictEvent>()
        for (candidate in sorted) {
            val duplicate = kept.any { existing ->
                existing.kind == candidate.kind &&
                    abs(existing.distanceAheadMeters - candidate.distanceAheadMeters) <= DEDUP_WINDOW_METERS
            }
            if (!duplicate) kept += candidate
        }
        return kept
    }

    private fun interpolateAlongPolyline(
        polyline: List<GeoPoint>,
        cumulativeDistances: DoubleArray,
        targetAlongMeters: Double
    ): GeoPoint? {
        if (polyline.isEmpty()) return null
        if (targetAlongMeters <= 0.0) return polyline.first()
        val total = cumulativeDistances.last()
        if (targetAlongMeters >= total) return polyline.last()

        for (i in 0 until polyline.lastIndex) {
            val d0 = cumulativeDistances[i]
            val d1 = cumulativeDistances[i + 1]
            if (targetAlongMeters in d0..d1) {
                val span = (d1 - d0).coerceAtLeast(1e-6)
                val ratio = ((targetAlongMeters - d0) / span).coerceIn(0.0, 1.0)
                val p0 = polyline[i]
                val p1 = polyline[i + 1]
                return GeoPoint(
                    lat = p0.lat + ratio * (p1.lat - p0.lat),
                    lon = p0.lon + ratio * (p1.lon - p0.lon)
                )
            }
        }
        return polyline.last()
    }

    companion object {
        private const val METERS_PER_DEGREE_LAT = 111_320.0
        private const val DEFAULT_LOOKAHEAD_METERS = 1200.0
        private const val MIN_CURVE_SEGMENT_METERS = 5.0
        private const val SHARP_CURVE_RADIUS_METERS = 180.0
        private const val VERY_SHARP_CURVE_RADIUS_METERS = 85.0
        private const val MIN_SLOPE_SPAN_METERS = 10.0
        private const val MIN_STEEP_GRADE_PERCENT = 6.0
        private const val MAX_PLAUSIBLE_GRADE_PERCENT = 25.0
        private const val SPEED_DROP_TRANSITION_KMH = 20
        private const val DEDUP_WINDOW_METERS = 110.0
    }
}
