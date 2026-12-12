package com.roadguard.core

import kotlin.math.cos
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class SpatialAndAlertEngineTest {

    private val origin = GeoPoint(lat = 40.4500, lon = -3.7500)
    private val northRoute = listOf(
        origin,
        offsetMeters(origin, northMeters = 1000.0),
        offsetMeters(origin, northMeters = 2500.0)
    )

    private fun offsetMeters(
        base: GeoPoint,
        northMeters: Double = 0.0,
        eastMeters: Double = 0.0
    ): GeoPoint {
        val metersPerDegLat = SpatialMath.EARTH_RADIUS_METERS * Math.PI / 180.0
        val metersPerDegLon = metersPerDegLat * cos(Math.toRadians(base.lat))
        return GeoPoint(
            lat = base.lat + northMeters / metersPerDegLat,
            lon = base.lon + eastMeters / metersPerDegLon
        )
    }

    private fun roadElement(
        id: String = "elem-1",
        category: SignCategory = SignCategory.OTHER,
        enforcementCategory: EnforcementCategory? = EnforcementCategory.RADAR,
        position: GeoPoint = offsetMeters(origin, northMeters = 400.0),
        bearingDegrees: Double? = 0.0,
        bidirectional: Boolean = false,
        roadName: String = "A-6",
        speedLimitKmh: Int? = 120,
        speedLimitKind: SpeedLimitKind = SpeedLimitKind.SPECIFIC,
        source: SourceKind = SourceKind.OFFICIAL,
        sourceLabel: String = "DGT",
        verificationState: VerificationState = VerificationState.CONFIRMED,
        confidenceScore: Double = 0.98,
        updatedAtIso: String = "2026-12-11T12:00:00Z"
    ): RoadElement = RoadElement(
        id = id,
        category = category,
        enforcementCategory = enforcementCategory,
        position = position,
        bearingDegrees = bearingDegrees,
        bidirectional = bidirectional,
        roadName = roadName,
        speedLimitKmh = speedLimitKmh,
        speedLimitKind = speedLimitKind,
        source = source,
        sourceLabel = sourceLabel,
        verificationState = verificationState,
        confidenceScore = confidenceScore,
        updatedAtIso = updatedAtIso
    )

    private fun normalSpeedEval(
        speedKmh: Int = 100,
        limitKmh: Int? = 120,
        limitKind: SpeedLimitKind = SpeedLimitKind.SPECIFIC,
        isOver: Boolean = false,
        marginKmh: Int = 5
    ): SpeedEvaluation = SpeedEvaluation(
        currentSpeedKmh = speedKmh,
        limitKmh = limitKmh,
        limitKind = limitKind,
        excessKmh = if (limitKmh != null && speedKmh > limitKmh) speedKmh - limitKmh else null,
        isOverThreshold = isOver,
        marginKmh = marginKmh
    )

    @Nested
    @DisplayName("SpatialMath")
    inner class SpatialMathTests {

        @Test
        fun `haversineMeters devuelve cero para el mismo punto y distancia precisa a 1000 m`() {
            assertEquals(0.0, SpatialMath.haversineMeters(origin, origin), 1e-6)

            val north1Km = offsetMeters(origin, northMeters = 1000.0)
            val dist = SpatialMath.haversineMeters(origin, north1Km)
            assertEquals(1000.0, dist, 0.5)
        }

        @Test
        fun `initialBearingDegrees y normalizeBearingDegrees cubren los cuatro puntos cardinales`() {
            assertEquals(0.0, SpatialMath.normalizeBearingDegrees(-360.0), 1e-6)
            assertEquals(270.0, SpatialMath.normalizeBearingDegrees(-90.0), 1e-6)
            assertEquals(90.0, SpatialMath.normalizeBearingDegrees(450.0), 1e-6)
            assertEquals(0.0, SpatialMath.initialBearingDegrees(origin, origin), 1e-6)

            val north = offsetMeters(origin, northMeters = 500.0)
            val east = offsetMeters(origin, eastMeters = 500.0)
            val south = offsetMeters(origin, northMeters = -500.0)
            val west = offsetMeters(origin, eastMeters = -500.0)

            assertEquals(0.0, SpatialMath.initialBearingDegrees(origin, north), 0.1)
            assertEquals(90.0, SpatialMath.initialBearingDegrees(origin, east), 0.1)
            assertEquals(180.0, SpatialMath.initialBearingDegrees(origin, south), 0.1)
            assertEquals(270.0, SpatialMath.initialBearingDegrees(origin, west), 0.1)
        }

        @Test
        fun `angularDifferenceDegrees maneja cruce 360-0 grados y sentidos opuestos`() {
            assertEquals(10.0, SpatialMath.angularDifferenceDegrees(355.0, 5.0), 1e-6)
            assertEquals(10.0, SpatialMath.angularDifferenceDegrees(5.0, 355.0), 1e-6)
            assertEquals(20.0, SpatialMath.angularDifferenceDegrees(-10.0, 10.0), 1e-6)
            assertEquals(180.0, SpatialMath.angularDifferenceDegrees(0.0, 180.0), 1e-6)
            assertEquals(180.0, SpatialMath.angularDifferenceDegrees(90.0, 270.0), 1e-6)
        }

        @Test
        fun `distancePointToSegmentMeters y projectOntoPolyline calculan distancia lateral y avance`() {
            val segStart = origin
            val segEnd = offsetMeters(origin, northMeters = 1000.0)
            val sidePoint = offsetMeters(origin, northMeters = 500.0, eastMeters = 30.0)

            val segProj = SpatialMath.distancePointToSegmentMeters(sidePoint, segStart, segEnd)
            assertEquals(30.0, segProj.lateralDistanceMeters, 0.5)
            assertEquals(0.5, segProj.segmentProgressRatio, 0.01)
            assertEquals(0.0, segProj.segmentBearingDegrees, 0.2)

            // Segmento degenerado de longitud cero
            val zeroSegProj = SpatialMath.distancePointToSegmentMeters(sidePoint, segStart, segStart)
            assertEquals(SpatialMath.haversineMeters(sidePoint, segStart), zeroSegProj.lateralDistanceMeters, 1e-6)
            assertEquals(0.0, zeroSegProj.segmentProgressRatio, 1e-6)

            // Polilínea L (1 km Norte + 1 km Este)
            val corner = offsetMeters(origin, northMeters = 1000.0)
            val endEast = offsetMeters(corner, eastMeters = 1000.0)
            val lRoute = listOf(origin, corner, endEast)

            assertNull(SpatialMath.projectOntoPolyline(sidePoint, listOf(origin)))
            val targetOnSecondSeg = offsetMeters(corner, northMeters = 12.0, eastMeters = 400.0)
            val routeProj = SpatialMath.projectOntoPolyline(targetOnSecondSeg, lRoute)
            assertNotNull(routeProj)
            assertEquals(1, routeProj!!.segmentIndex)
            assertEquals(12.0, routeProj.lateralDistanceMeters, 0.5)
            assertEquals(1400.0, routeProj.alongTrackMeters, 2.0)
            assertEquals(90.0, routeProj.segmentBearingDegrees, 0.2)
            assertEquals(2000.0, SpatialMath.totalPolylineLengthMeters(lRoute), 2.0)
        }
    }

    @Nested
    @DisplayName("SpeedLimitEvaluator")
    inner class SpeedLimitEvaluatorTests {

        private lateinit var evaluator: SpeedLimitEvaluator

        @BeforeEach
        fun setUp() {
            evaluator = SpeedLimitEvaluator()
        }

        @Test
        fun `SpeedLimitKind UNKNOWN o limite nulo nunca inventa limite ni dispara falso exceso`() {
            val resUnknown = evaluator.evaluate(
                currentSpeedKmh = 140,
                limitKmh = null,
                limitKind = SpeedLimitKind.UNKNOWN,
                marginKmh = 5
            )
            assertNull(resUnknown.limitKmh)
            assertEquals(SpeedLimitKind.UNKNOWN, resUnknown.limitKind)
            assertNull(resUnknown.excessKmh)
            assertFalse(resUnknown.isOverThreshold)

            // Incluso si entrase un numero residual con kind UNKNOWN, debe prevalecer UNKNOWN sin exceso
            val resUnknownWithNumber = evaluator.evaluate(
                currentSpeedKmh = 130,
                limitKmh = 50,
                limitKind = SpeedLimitKind.UNKNOWN,
                marginKmh = 0
            )
            assertNull(resUnknownWithNumber.limitKmh)
            assertEquals(SpeedLimitKind.UNKNOWN, resUnknownWithNumber.limitKind)
            assertNull(resUnknownWithNumber.excessKmh)
            assertFalse(resUnknownWithNumber.isOverThreshold)

            // Limite <= 0 tambien fuerza UNKNOWN seguro
            val resZero = evaluator.evaluate(
                currentSpeedKmh = 80,
                limitKmh = 0,
                limitKind = SpeedLimitKind.GENERAL,
                marginKmh = 5
            )
            assertNull(resZero.limitKmh)
            assertEquals(SpeedLimitKind.UNKNOWN, resZero.limitKind)
            assertFalse(resZero.isOverThreshold)
        }

        @Test
        fun `soporta todos los margenes 0 3 5 10 15 kmh y aplica histeresis anti-parpadeo`() {
            assertEquals(listOf(0, 3, 5, 10, 15), SpeedLimitEvaluator.ALLOWED_MARGINS_KMH)
            val limit = 120

            for (margin in SpeedLimitEvaluator.ALLOWED_MARGINS_KMH) {
                evaluator.reset()
                val threshold = limit + margin

                // En la frontera exacta no debe disparar exceso
                val atThreshold = evaluator.evaluate(threshold, limit, SpeedLimitKind.SPECIFIC, margin)
                assertFalse(atThreshold.isOverThreshold, "No debe disparar en frontera exacta para margen $margin")

                // Un km/h por encima del umbral activa alerta
                val above = evaluator.evaluate(threshold + 1, limit, SpeedLimitKind.SPECIFIC, margin)
                assertTrue(above.isOverThreshold, "Debe disparar a ${threshold + 1} km/h para margen $margin")
                assertEquals(margin + 1, above.excessKmh)

                // Histeresis de salida: (threshold - 2).coerceAtLeast(limit)
                val exitFloor = (threshold - SpeedLimitEvaluator.DEFAULT_HYSTERESIS_KMH).coerceAtLeast(limit)
                if (threshold > exitFloor) {
                    val insideBand = evaluator.evaluate(exitFloor + 1, limit, SpeedLimitKind.SPECIFIC, margin)
                    assertTrue(insideBand.isOverThreshold, "Debe mantener histeresis en ${exitFloor + 1} km/h para margen $margin")
                }

                val cleared = evaluator.evaluate(exitFloor, limit, SpeedLimitKind.SPECIFIC, margin)
                assertFalse(cleared.isOverThreshold, "Debe limpiar alerta al bajar a $exitFloor km/h para margen $margin")
            }
        }

        @Test
        fun `precedencia de limites respeta TEMPORARY sobre VARIABLE sobre SPECIFIC sobre GENERAL`() {
            val resolved = SpeedLimitEvaluator.resolveHighestPriorityLimit(
                listOf(
                    120 to SpeedLimitKind.GENERAL,
                    100 to SpeedLimitKind.SPECIFIC,
                    80 to SpeedLimitKind.VARIABLE,
                    60 to SpeedLimitKind.TEMPORARY
                )
            )
            assertEquals(60 to SpeedLimitKind.TEMPORARY, resolved)

            val resolvedNoValid = SpeedLimitEvaluator.resolveHighestPriorityLimit(
                listOf(null to SpeedLimitKind.TEMPORARY, 0 to SpeedLimitKind.SPECIFIC)
            )
            assertEquals(null to SpeedLimitKind.UNKNOWN, resolvedNoValid)
        }
    }

    @Nested
    @DisplayName("AlertFilterEngine")
    inner class AlertFilterEngineTests {

        private lateinit var engine: AlertFilterEngine

        @BeforeEach
        fun setUp() {
            engine = AlertFilterEngine()
        }

        @Test
        fun `rechaza estrictamente carreteras paralelas fuera del corredor lateral`() {
            // Vía de servicio paralela a 25 m (supera corredor urbano 22 m y autopista 15 m)
            val serviceRoadRadar = roadElement(
                id = "radar-service-25m",
                position = offsetMeters(origin, northMeters = 300.0, eastMeters = 25.0),
                bearingDegrees = 0.0
            )
            // Radar paralelo a 18 m: rechazado en MOTORWAY (corredor 15 m)
            val motorwaySideRadar = roadElement(
                id = "radar-parallel-18m",
                position = offsetMeters(origin, northMeters = 350.0, eastMeters = 18.0),
                bearingDegrees = 0.0
            )
            // Radar sobre la misma calzada (3 m lateral): aceptado
            val mainRoadRadar = roadElement(
                id = "radar-main-3m",
                position = offsetMeters(origin, northMeters = 400.0, eastMeters = 3.0),
                bearingDegrees = 0.0
            )

            val motorwayPrefs = AlertPreferences(
                profile = RoadProfile.MOTORWAY,
                distanceMeters = 1000
            )
            val alertsWithRoute = engine.evaluate(
                elements = listOf(serviceRoadRadar, motorwaySideRadar, mainRoadRadar),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 120,
                routePolyline = northRoute,
                preferences = motorwayPrefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 120),
                nowEpochMs = 1_000_000L
            )
            assertEquals(listOf("radar-main-3m"), alertsWithRoute.map { it.element.id })

            // También en conducción libre sin ruta (por vector de rumbo)
            engine.clearCooldowns()
            val freeDrivePrefs = motorwayPrefs.copy(activeRouteOnly = false)
            val alertsFreeDrive = engine.evaluate(
                elements = listOf(serviceRoadRadar, motorwaySideRadar, mainRoadRadar),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 120,
                routePolyline = emptyList(),
                preferences = freeDrivePrefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 120),
                nowEpochMs = 2_000_000L
            )
            assertEquals(listOf("radar-main-3m"), alertsFreeDrive.map { it.element.id })
        }

        @Test
        fun `rechaza elementos en sentido contrario y con desviacion angular mayor de 45 grados`() {
            val oppositeRadar = roadElement(
                id = "radar-opposite-180",
                position = offsetMeters(origin, northMeters = 300.0),
                bearingDegrees = 180.0,
                bidirectional = false
            )
            val obliqueRadar = roadElement(
                id = "radar-oblique-50",
                position = offsetMeters(origin, northMeters = 320.0),
                bearingDegrees = 50.0, // Δθ = 50° > 45°
                bidirectional = false
            )
            val bidirectionalRadar = roadElement(
                id = "radar-bidir",
                position = offsetMeters(origin, northMeters = 350.0),
                bearingDegrees = 180.0,
                bidirectional = true
            )
            val alignedRadar = roadElement(
                id = "radar-aligned-15",
                position = offsetMeters(origin, northMeters = 500.0),
                bearingDegrees = 15.0,
                bidirectional = false
            )

            val alerts = engine.evaluate(
                elements = listOf(oppositeRadar, obliqueRadar, bidirectionalRadar, alignedRadar),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 90,
                routePolyline = northRoute,
                preferences = AlertPreferences(distanceMeters = 1000, directionOnly = true),
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 90),
                nowEpochMs = 1_000_000L
            )

            assertEquals(listOf("radar-bidir", "radar-aligned-15"), alerts.map { it.element.id })
        }

        @Test
        fun `distancias configurables 100 a 2000 m y modo AUTO dependiente de velocidad`() {
            assertEquals(100.0, AlertFilterEngine.resolveAlertDistanceMeters(100, 90, RoadProfile.URBAN))
            assertEquals(2000.0, AlertFilterEngine.resolveAlertDistanceMeters(2000, 90, RoadProfile.MOTORWAY))
            assertEquals(100.0, AlertFilterEngine.resolveAlertDistanceMeters(40, 90, RoadProfile.URBAN))
            assertEquals(2000.0, AlertFilterEngine.resolveAlertDistanceMeters(3000, 120, RoadProfile.MOTORWAY))

            // Modo AUTO (configuredMeters == null) depende de velocidad y perfil, acotado en [150, 1200]
            val autoUrbanLow = AlertFilterEngine.resolveAlertDistanceMeters(null, 30, RoadProfile.URBAN)
            val autoConv90 = AlertFilterEngine.resolveAlertDistanceMeters(null, 90, RoadProfile.CONVENTIONAL)
            val autoMotorway120 = AlertFilterEngine.resolveAlertDistanceMeters(null, 120, RoadProfile.MOTORWAY)

            assertEquals(150.0, autoUrbanLow, 0.1)
            assertEquals(350.0, autoConv90, 0.1) // (90 / 3.6) * 14s = 350 m
            assertTrue(autoMotorway120 > autoConv90)
            assertEquals((120.0 / 3.6) * 17.0, autoMotorway120, 0.5)

            // Filtrado efectivo en ruta a 100 m vs 2000 m
            val nearRadar = roadElement(id = "near-90m", position = offsetMeters(origin, northMeters = 90.0))
            val farRadar = roadElement(id = "far-1900m", position = offsetMeters(origin, northMeters = 1900.0))
            val beyondRadar = roadElement(id = "beyond-2100m", position = offsetMeters(origin, northMeters = 2100.0))

            val alerts100 = engine.evaluate(
                elements = listOf(nearRadar, farRadar, beyondRadar),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 50,
                routePolyline = northRoute,
                preferences = AlertPreferences(distanceMeters = 100),
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 50),
                nowEpochMs = 1_000_000L,
                respectCooldown = false
            )
            assertEquals(listOf("near-90m"), alerts100.map { it.element.id })

            val alerts2000 = engine.evaluate(
                elements = listOf(nearRadar, farRadar, beyondRadar),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 120,
                routePolyline = northRoute,
                preferences = AlertPreferences(distanceMeters = 2000),
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 120),
                nowEpochMs = 1_000_000L,
                respectCooldown = false
            )
            assertEquals(listOf("near-90m", "far-1900m"), alerts2000.map { it.element.id })
        }

        @Test
        fun `deduplica fuentes multiples priorizando OFFICIAL y respeta cooldown minimo`() {
            val communityDup = roadElement(
                id = "comm-radar",
                position = offsetMeters(origin, northMeters = 415.0),
                source = SourceKind.COMMUNITY,
                sourceLabel = "Comunidad",
                verificationState = VerificationState.PENDING,
                confidenceScore = 0.70
            )
            val officialDup = roadElement(
                id = "dgt-radar",
                position = offsetMeters(origin, northMeters = 400.0),
                source = SourceKind.OFFICIAL,
                sourceLabel = "DGT",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.99
            )
            val lowConfNoise = roadElement(
                id = "noise-radar",
                position = offsetMeters(origin, northMeters = 700.0),
                source = SourceKind.COMMUNITY,
                verificationState = VerificationState.PENDING,
                confidenceScore = 0.25 // < 0.40 descartado
            )

            val prefs = AlertPreferences(distanceMeters = 1000, minCooldownSeconds = 20)
            val firstPass = engine.evaluate(
                elements = listOf(communityDup, officialDup, lowConfNoise),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 100,
                routePolyline = northRoute,
                preferences = prefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 100),
                nowEpochMs = 1_000_000L
            )
            assertEquals(1, firstPass.size)
            assertEquals("dgt-radar", firstPass.first().element.id)

            // Reevaluacion a los 10 s (< minCooldownSeconds = 20 s): suprimido
            val withinCooldown = engine.evaluate(
                elements = listOf(officialDup),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 100,
                routePolyline = northRoute,
                preferences = prefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 100),
                nowEpochMs = 1_010_000L
            )
            assertTrue(withinCooldown.isEmpty())

            // Reevaluacion a los 20 s (>= minCooldownSeconds): vuelve a disparar
            val afterCooldown = engine.evaluate(
                elements = listOf(officialDup),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 100,
                routePolyline = northRoute,
                preferences = prefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 100),
                nowEpochMs = 1_020_000L
            )
            assertEquals(1, afterCooldown.size)
        }

        @Test
        fun `ordena las 4 prioridades y escala prioridad de radar ante exceso de velocidad`() {
            val hazard = roadElement(
                id = "danger-1",
                category = SignCategory.DANGER,
                enforcementCategory = null,
                position = offsetMeters(origin, northMeters = 450.0)
            )
            val stop = roadElement(
                id = "stop-2",
                category = SignCategory.STOP,
                enforcementCategory = null,
                position = offsetMeters(origin, northMeters = 300.0)
            )
            val radar = roadElement(
                id = "radar-3",
                category = SignCategory.OTHER,
                enforcementCategory = EnforcementCategory.RADAR,
                position = offsetMeters(origin, northMeters = 200.0)
            )
            val camera = roadElement(
                id = "cam-4",
                category = SignCategory.OTHER,
                enforcementCategory = EnforcementCategory.CAMERA,
                position = offsetMeters(origin, northMeters = 150.0)
            )

            val prefs = AlertPreferences(
                enabledCategories = setOf(SignCategory.DANGER, SignCategory.STOP),
                enforcementAlertsEnabled = true,
                cameraAlertsEnabled = true,
                distanceMeters = 1000
            )

            // Sin exceso: CRITICAL_NAV_HAZARD (danger) -> RELEVANT_SIGN (stop) -> RADAR_AND_SPEED (radar) -> SECONDARY_INFO (camera)
            val normalOrder = engine.evaluate(
                elements = listOf(camera, radar, stop, hazard),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 90,
                routePolyline = northRoute,
                preferences = prefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 90, isOver = false),
                nowEpochMs = 1_000_000L,
                respectCooldown = false
            )
            assertEquals(
                listOf("danger-1", "stop-2", "radar-3", "cam-4"),
                normalOrder.map { it.element.id }
            )
            assertEquals(
                listOf(
                    AlertPriority.CRITICAL_NAV_HAZARD,
                    AlertPriority.RELEVANT_SIGN,
                    AlertPriority.RADAR_AND_SPEED,
                    AlertPriority.SECONDARY_INFO
                ),
                normalOrder.map { it.priority }
            )

            // Con exceso de velocidad: el radar mas cercano (200 m) sube a CRITICAL_NAV_HAZARD y precede al peligro (450 m)
            val overOrder = engine.evaluate(
                elements = listOf(camera, radar, stop, hazard),
                vehiclePosition = origin,
                vehicleBearingDegrees = 0.0,
                currentSpeedKmh = 135,
                routePolyline = northRoute,
                preferences = prefs,
                geoCountry = GeoCountry.ES,
                speedEvaluation = normalSpeedEval(speedKmh = 135, isOver = true),
                nowEpochMs = 2_000_000L,
                respectCooldown = false
            )
            assertEquals("radar-3", overOrder.first().element.id)
            assertEquals(AlertPriority.CRITICAL_NAV_HAZARD, overOrder.first().priority)
        }

        @Test
        fun `cumplimiento geo-legal diferencia ES, FR, DE y CH estrictamente`() {
            val radar = roadElement(
                id = "enf-radar",
                category = SignCategory.OTHER,
                enforcementCategory = EnforcementCategory.RADAR,
                position = offsetMeters(origin, northMeters = 300.0)
            )
            val camera = roadElement(
                id = "enf-camera",
                category = SignCategory.OTHER,
                enforcementCategory = EnforcementCategory.CAMERA,
                position = offsetMeters(origin, northMeters = 350.0)
            )
            val control = roadElement(
                id = "enf-control",
                category = SignCategory.OTHER,
                enforcementCategory = EnforcementCategory.CONTROL,
                position = offsetMeters(origin, northMeters = 400.0)
            )
            val stop = roadElement(
                id = "sign-stop",
                category = SignCategory.STOP,
                enforcementCategory = null,
                position = offsetMeters(origin, northMeters = 450.0)
            )

            val allElements = listOf(radar, camera, control, stop)
            val prefs = AlertPreferences(
                enabledCategories = setOf(SignCategory.STOP),
                enforcementAlertsEnabled = true,
                cameraAlertsEnabled = true,
                distanceMeters = 1000
            )

            val esAlerts = engine.evaluate(
                allElements, origin, 0.0, 90, northRoute, prefs,
                GeoCountry.ES, normalSpeedEval(90), 1_000_000L, respectCooldown = false
            )
            assertEquals(setOf("enf-radar", "enf-camera", "enf-control", "sign-stop"), esAlerts.map { it.element.id }.toSet())
            assertTrue(esAlerts.first { it.element.id == "enf-radar" }.messageEs.contains("Radar a "))

            val frAlerts = engine.evaluate(
                allElements, origin, 0.0, 90, northRoute, prefs,
                GeoCountry.FR, normalSpeedEval(90), 1_000_000L, respectCooldown = false
            )
            val frRadarMsg = frAlerts.first { it.element.id == "enf-radar" }.messageEs
            assertTrue(frRadarMsg.startsWith("Zona de peligro"))
            assertFalse(frRadarMsg.contains("Radar a "))

            // DE (StVO § 23 Abs. 1c): bloquea RADAR y CAMERA; mantiene CONTROL (ej. ZBE) y STOP
            val deAlerts = engine.evaluate(
                allElements, origin, 0.0, 90, northRoute, prefs,
                GeoCountry.DE, normalSpeedEval(90), 1_000_000L, respectCooldown = false
            )
            assertEquals(setOf("enf-control", "sign-stop"), deAlerts.map { it.element.id }.toSet())

            // CH (SVG Art. 57b / Via Sicura): bloquea todo enforcementCategory != null; solo señales viales
            val chAlerts = engine.evaluate(
                allElements, origin, 0.0, 90, northRoute, prefs,
                GeoCountry.CH, normalSpeedEval(90), 1_000_000L, respectCooldown = false
            )
            assertEquals(listOf("sign-stop"), chAlerts.map { it.element.id })
        }
    }
}
