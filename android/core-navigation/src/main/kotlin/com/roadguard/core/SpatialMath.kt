package com.roadguard.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object SpatialMath {

    const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val METERS_PER_DEGREE_LAT = 111_320.0

    fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)

        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val h = sinDLat * sinDLat + cos(lat1) * cos(lat2) * sinDLon * sinDLon
        val c = 2.0 * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
        return EARTH_RADIUS_METERS * c
    }

    fun normalizeBearingDegrees(bearing: Double): Double {
        val mod = bearing % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    fun initialBearingDegrees(from: GeoPoint, to: GeoPoint): Double {
        if (from.lat == to.lat && from.lon == to.lon) return 0.0
        val lat1 = Math.toRadians(from.lat)
        val lat2 = Math.toRadians(to.lat)
        val dLon = Math.toRadians(to.lon - from.lon)

        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val theta = Math.toDegrees(atan2(y, x))
        return normalizeBearingDegrees(theta)
    }

    fun angularDifferenceDegrees(a: Double, b: Double): Double {
        val diff = abs(normalizeBearingDegrees(a) - normalizeBearingDegrees(b))
        return if (diff > 180.0) 360.0 - diff else diff
    }

    fun distancePointToSegmentMeters(
        point: GeoPoint,
        segStart: GeoPoint,
        segEnd: GeoPoint
    ): SegmentProjection {
        if (segStart.lat == segEnd.lat && segStart.lon == segEnd.lon) {
            return SegmentProjection(
                lateralDistanceMeters = haversineMeters(point, segStart),
                segmentBearingDegrees = 0.0,
                projectedPoint = segStart,
                segmentProgressRatio = 0.0
            )
        }

        val refLatRad = Math.toRadians((segStart.lat + segEnd.lat) * 0.5)
        val metersPerDegLon = METERS_PER_DEGREE_LAT * cos(refLatRad).coerceAtLeast(1e-6)

        val ax = 0.0
        val ay = 0.0
        val bx = (segEnd.lon - segStart.lon) * metersPerDegLon
        val by = (segEnd.lat - segStart.lat) * METERS_PER_DEGREE_LAT
        val px = (point.lon - segStart.lon) * metersPerDegLon
        val py = (point.lat - segStart.lat) * METERS_PER_DEGREE_LAT

        val abx = bx - ax
        val aby = by - ay
        val abLenSq = abx * abx + aby * aby
        val t = if (abLenSq <= 1e-9) {
            0.0
        } else {
            ((px * abx + py * aby) / abLenSq).coerceIn(0.0, 1.0)
        }

        val projLat = segStart.lat + t * (segEnd.lat - segStart.lat)
        val projLon = segStart.lon + t * (segEnd.lon - segStart.lon)
        val projected = GeoPoint(projLat, projLon)

        return SegmentProjection(
            lateralDistanceMeters = haversineMeters(point, projected),
            segmentBearingDegrees = initialBearingDegrees(segStart, segEnd),
            projectedPoint = projected,
            segmentProgressRatio = t
        )
    }

    fun projectOntoPolyline(point: GeoPoint, polyline: List<GeoPoint>): RouteProjection? {
        if (polyline.size < 2) return null

        var bestProjection: RouteProjection? = null
        var cumulativeMeters = 0.0

        for (i in 0 until polyline.lastIndex) {
            val start = polyline[i]
            val end = polyline[i + 1]
            val segLength = haversineMeters(start, end)
            val segProj = distancePointToSegmentMeters(point, start, end)
            val alongTrack = cumulativeMeters + segProj.segmentProgressRatio * segLength

            if (bestProjection == null || segProj.lateralDistanceMeters < bestProjection.lateralDistanceMeters) {
                bestProjection = RouteProjection(
                    alongTrackMeters = alongTrack,
                    lateralDistanceMeters = segProj.lateralDistanceMeters,
                    segmentBearingDegrees = segProj.segmentBearingDegrees,
                    nearestPoint = segProj.projectedPoint,
                    segmentIndex = i
                )
            }
            cumulativeMeters += segLength
        }

        return bestProjection
    }

    fun totalPolylineLengthMeters(polyline: List<GeoPoint>): Double {
        if (polyline.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until polyline.lastIndex) {
            total += haversineMeters(polyline[i], polyline[i + 1])
        }
        return total
    }

    /**
     * Proyecta un punto objetivo sobre el eje de avance definido por la posición y rumbo actual
     * (útil en modo conducción libre sin ruta activa para descartar vías paralelas).
     * @return Pair(alongForwardMeters, signedLateralMeters)
     */
    fun projectOntoHeadingVector(
        origin: GeoPoint,
        headingDegrees: Double,
        target: GeoPoint
    ): Pair<Double, Double> {
        val refLatRad = Math.toRadians(origin.lat)
        val metersPerDegLon = METERS_PER_DEGREE_LAT * cos(refLatRad).coerceAtLeast(1e-6)
        val dxEast = (target.lon - origin.lon) * metersPerDegLon
        val dyNorth = (target.lat - origin.lat) * METERS_PER_DEGREE_LAT

        val rad = headingDegrees * PI / 180.0
        val ux = sin(rad)
        val uy = cos(rad)

        val along = dxEast * ux + dyNorth * uy
        val lateral = dxEast * uy - dyNorth * ux
        return along to lateral
    }
}
