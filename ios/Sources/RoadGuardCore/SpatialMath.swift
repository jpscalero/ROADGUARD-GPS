import Foundation

/// Utilidades geodésicas y geométricas puras para proyección sobre polilíneas,
/// filtrado de vías paralelas, diferencia angular y curvatura de Menger.
public enum SpatialMath {

    public static let earthRadiusMeters: Double = 6_371_000.0
    private static let metersPerDegreeLat: Double = 111_320.0

    public static func haversineMeters(_ a: GeoPoint, _ b: GeoPoint) -> Double {
        let lat1 = a.lat * .pi / 180.0
        let lat2 = b.lat * .pi / 180.0
        let dLat = (b.lat - a.lat) * .pi / 180.0
        let dLon = (b.lon - a.lon) * .pi / 180.0

        let sinDLat = sin(dLat / 2.0)
        let sinDLon = sin(dLon / 2.0)
        let h = sinDLat * sinDLat + cos(lat1) * cos(lat2) * sinDLon * sinDLon
        let c = 2.0 * atan2(sqrt(h), sqrt(max(0.0, 1.0 - h)))
        return earthRadiusMeters * c
    }

    public static func normalizeBearingDegrees(_ bearing: Double) -> Double {
        let mod = bearing.truncatingRemainder(dividingBy: 360.0)
        return mod < 0.0 ? mod + 360.0 : mod
    }

    public static func initialBearingDegrees(from: GeoPoint, to: GeoPoint) -> Double {
        if from.lat == to.lat && from.lon == to.lon {
            return 0.0
        }
        let lat1 = from.lat * .pi / 180.0
        let lat2 = to.lat * .pi / 180.0
        let dLon = (to.lon - from.lon) * .pi / 180.0

        let y = sin(dLon) * cos(lat2)
        let x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        let theta = atan2(y, x) * 180.0 / .pi
        return normalizeBearingDegrees(theta)
    }

    public static func angularDifferenceDegrees(_ a: Double, _ b: Double) -> Double {
        let diff = abs(normalizeBearingDegrees(a) - normalizeBearingDegrees(b))
        return diff > 180.0 ? 360.0 - diff : diff
    }

    public static func distancePointToSegmentMeters(
        point: GeoPoint,
        segStart: GeoPoint,
        segEnd: GeoPoint
    ) -> SegmentProjection {
        if segStart.lat == segEnd.lat && segStart.lon == segEnd.lon {
            return SegmentProjection(
                lateralDistanceMeters: haversineMeters(point, segStart),
                segmentBearingDegrees: 0.0,
                projectedPoint: segStart,
                segmentProgressRatio: 0.0
            )
        }

        let refLatRad = ((segStart.lat + segEnd.lat) * 0.5) * .pi / 180.0
        let metersPerDegLon = metersPerDegreeLat * max(1e-6, cos(refLatRad))

        let bx = (segEnd.lon - segStart.lon) * metersPerDegLon
        let by = (segEnd.lat - segStart.lat) * metersPerDegreeLat
        let px = (point.lon - segStart.lon) * metersPerDegLon
        let py = (point.lat - segStart.lat) * metersPerDegreeLat

        let abLenSq = bx * bx + by * by
        let t: Double
        if abLenSq <= 1e-9 {
            t = 0.0
        } else {
            t = min(1.0, max(0.0, (px * bx + py * by) / abLenSq))
        }

        let projLat = segStart.lat + t * (segEnd.lat - segStart.lat)
        let projLon = segStart.lon + t * (segEnd.lon - segStart.lon)
        let projected = GeoPoint(lat: projLat, lon: projLon)

        return SegmentProjection(
            lateralDistanceMeters: haversineMeters(point, projected),
            segmentBearingDegrees: initialBearingDegrees(from: segStart, to: segEnd),
            projectedPoint: projected,
            segmentProgressRatio: t
        )
    }

    public static func projectOntoPolyline(
        point: GeoPoint,
        polyline: [GeoPoint]
    ) -> RouteProjection? {
        guard polyline.count >= 2 else { return nil }

        var bestProjection: RouteProjection?
        var cumulativeMeters = 0.0

        for i in 0..<(polyline.count - 1) {
            let start = polyline[i]
            let end = polyline[i + 1]
            let segLength = haversineMeters(start, end)
            let segProj = distancePointToSegmentMeters(point: point, segStart: start, segEnd: end)
            let alongTrack = cumulativeMeters + segProj.segmentProgressRatio * segLength

            if bestProjection == nil || segProj.lateralDistanceMeters < bestProjection!.lateralDistanceMeters {
                bestProjection = RouteProjection(
                    alongTrackMeters: alongTrack,
                    lateralDistanceMeters: segProj.lateralDistanceMeters,
                    segmentBearingDegrees: segProj.segmentBearingDegrees,
                    nearestPoint: segProj.projectedPoint,
                    segmentIndex: i
                )
            }
            cumulativeMeters += segLength
        }

        return bestProjection
    }

    public static func totalPolylineLengthMeters(_ polyline: [GeoPoint]) -> Double {
        guard polyline.count >= 2 else { return 0.0 }
        var total = 0.0
        for i in 0..<(polyline.count - 1) {
            total += haversineMeters(polyline[i], polyline[i + 1])
        }
        return total
    }

    public static func projectOntoHeadingVector(
        origin: GeoPoint,
        headingDegrees: Double,
        target: GeoPoint
    ) -> HeadingProjection {
        let refLatRad = origin.lat * .pi / 180.0
        let metersPerDegLon = metersPerDegreeLat * max(1e-6, cos(refLatRad))
        let dxEast = (target.lon - origin.lon) * metersPerDegLon
        let dyNorth = (target.lat - origin.lat) * metersPerDegreeLat

        let rad = headingDegrees * .pi / 180.0
        let ux = sin(rad)
        let uy = cos(rad)

        let along = dxEast * ux + dyNorth * uy
        let lateral = dxEast * uy - dyNorth * ux
        return HeadingProjection(alongForwardMeters: along, signedLateralMeters: lateral)
    }

    /// Calcula la curvatura de Menger κ = 4·Area / (a·b·c) en m⁻¹ sobre plano tangente local.
    public static func mengerCurvature(p1: GeoPoint, p2: GeoPoint, p3: GeoPoint) -> Double {
        let refLatRad = p2.lat * .pi / 180.0
        let metersPerDegLon = metersPerDegreeLat * max(1e-6, cos(refLatRad))

        let x1 = (p1.lon - p2.lon) * metersPerDegLon
        let y1 = (p1.lat - p2.lat) * metersPerDegreeLat
        let x2 = 0.0
        let y2 = 0.0
        let x3 = (p3.lon - p2.lon) * metersPerDegLon
        let y3 = (p3.lat - p2.lat) * metersPerDegreeLat

        let a = hypot(x3 - x2, y3 - y2)
        let b = hypot(x3 - x1, y3 - y1)
        let c = hypot(x2 - x1, y2 - y1)
        let denom = a * b * c
        guard denom > 1e-6 else { return 0.0 }

        let twiceArea = abs((x2 - x1) * (y3 - y1) - (x3 - x1) * (y2 - y1))
        return (2.0 * twiceArea) / denom
    }

    /// Devuelve el radio de curvatura R = 1 / κ en metros, o `nil` para tramos prácticamente rectos.
    public static func mengerRadiusMeters(p1: GeoPoint, p2: GeoPoint, p3: GeoPoint) -> Double? {
        let curvature = mengerCurvature(p1: p1, p2: p2, p3: p3)
        guard curvature > 1e-6 else { return nil }
        return 1.0 / curvature
    }
}
