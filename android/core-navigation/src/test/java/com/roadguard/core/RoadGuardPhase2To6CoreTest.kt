package com.roadguard.core

import kotlin.math.cos
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class RoadGuardPhase2To6CoreTest {

    private val origin = GeoPoint(lat = 40.4600, lon = -3.7000)

    private fun offsetMeters(
        base: GeoPoint,
        northMeters: Double = 0.0,
        eastMeters: Double = 0.0,
        altitudeMeters: Double? = null
    ): GeoPoint {
        val metersPerDegLat = SpatialMath.EARTH_RADIUS_METERS * Math.PI / 180.0
        val metersPerDegLon = metersPerDegLat * cos(Math.toRadians(base.lat))
        return GeoPoint(
            lat = base.lat + northMeters / metersPerDegLat,
            lon = base.lon + eastMeters / metersPerDegLon,
            altitudeMeters = altitudeMeters
        )
    }

    @Nested
    @DisplayName("RoadGuardPredictEngine")
    inner class PredictTests {

        private val engine = RoadGuardPredictEngine()

        @Test
        fun `curvatura de Menger detecta curvas cerradas e ignora tramos rectos`() {
            val straightA = offsetMeters(origin, northMeters = 0.0)
            val straightB = offsetMeters(origin, northMeters = 100.0)
            val straightC = offsetMeters(origin, northMeters = 200.0)
            assertTrue(engine.mengerCurvatureRadiusMeters(straightA, straightB, straightC).isInfinite())

            val p1 = offsetMeters(origin, northMeters = 160.0, eastMeters = -45.0)
            val p2 = offsetMeters(origin, northMeters = 205.0, eastMeters = 0.0)
            val p3 = offsetMeters(origin, northMeters = 160.0, eastMeters = 45.0)
            val radius = engine.mengerCurvatureRadiusMeters(p1, p2, p3)
            assertEquals(45.0, radius, 1.5)

            val polyline = listOf(origin, p1, p2, p3, offsetMeters(origin, northMeters = 220.0, eastMeters = 150.0))
            val events = engine.evaluateCorridor(
                vehiclePosition = origin,
                currentSpeedKmh = 75,
                routePolyline = polyline
            )
            val curveEvent = events.firstOrNull { it.kind == PredictEventKind.SHARP_CURVE }
            assertNotNull(curveEvent)
            assertEquals(VerificationState.INFERRED, curveEvent!!.verificationState)
            assertEquals(SourceKind.INFERRED, curveEvent.source)
            assertEquals(PredictSeverity.HIGH_ATTENTION, curveEvent.severity)
        }

        @Test
        fun `pendiente porcentual requiere altitud real y nunca se inventa cuando falta`() {
            val noAltA = offsetMeters(origin, northMeters = 0.0, altitudeMeters = null)
            val withAltB = offsetMeters(origin, northMeters = 200.0, altitudeMeters = 620.0)
            assertNull(engine.computeSlopePercent(noAltA, withAltB))

            val lowPt = offsetMeters(origin, northMeters = 100.0, altitudeMeters = 600.0)
            val highPt = offsetMeters(origin, northMeters = 300.0, altitudeMeters = 618.0) // +18 m en 200 m = +9.0 %
            val slope = engine.computeSlopePercent(lowPt, highPt)
            assertNotNull(slope)
            assertEquals(9.0, slope!!, 0.25)

            // Sin altitudes en polilínea -> 0 eventos STEEP_GRADE inventados
            val flatNoAlt = listOf(
                offsetMeters(origin, northMeters = 0.0),
                offsetMeters(origin, northMeters = 200.0),
                offsetMeters(origin, northMeters = 400.0)
            )
            val eventsNoAlt = engine.evaluateCorridor(origin, 80, flatNoAlt)
            assertTrue(eventsNoAlt.none { it.kind == PredictEventKind.STEEP_GRADE })

            // Con descenso pronunciado -8 % -> STEEP_GRADE CAUTION
            val steepRoute = listOf(
                offsetMeters(origin, northMeters = 0.0, altitudeMeters = 640.0),
                offsetMeters(origin, northMeters = 200.0, altitudeMeters = 640.0),
                offsetMeters(origin, northMeters = 400.0, altitudeMeters = 624.0) // -16 m en 200 m = -8.0 %
            )
            val steepEvents = engine.evaluateCorridor(origin, 90, steepRoute)
            val gradeEv = steepEvents.firstOrNull { it.kind == PredictEventKind.STEEP_GRADE }
            assertNotNull(gradeEv)
            assertEquals(PredictSeverity.CAUTION, gradeEv!!.severity)
            assertEquals(-8.0, gradeEv.slopePercent!!, 0.3)
        }

        @Test
        fun `transiciones de limite detectan caidas bruscas e ignoran limites UNKNOWN`() {
            val route = listOf(
                offsetMeters(origin, northMeters = 0.0),
                offsetMeters(origin, northMeters = 400.0),
                offsetMeters(origin, northMeters = 800.0)
            )
            val hints = listOf(
                RoadSegmentHint(0.0, 200.0, "A-6", speedLimitKmh = 120, speedLimitKind = SpeedLimitKind.SPECIFIC),
                RoadSegmentHint(200.0, 450.0, "Tramo sin dato", speedLimitKmh = null, speedLimitKind = SpeedLimitKind.UNKNOWN),
                RoadSegmentHint(450.0, 750.0, "Enlace urbano", speedLimitKmh = 70, speedLimitKind = SpeedLimitKind.SPECIFIC, isUrbanArea = true)
            )

            val events = engine.evaluateCorridor(origin, 110, route, segmentHints = hints)
            val speedDrops = events.filter { it.kind == PredictEventKind.SPEED_TRANSITION }
            assertEquals(1, speedDrops.size)
            assertEquals(70, speedDrops.first().targetSpeedLimitKmh)
            assertTrue(events.any { it.kind == PredictEventKind.URBAN_ENTRY })
        }
    }

    @Nested
    @DisplayName("TurnByTurnTracker")
    inner class TurnByTurnTests {

        @Test
        fun `progresion de maniobra, glorieta y desvio fuera de ruta mayor a 45 m`() {
            val tracker = TurnByTurnTracker(offRouteThresholdMeters = 45.0, recalculateCooldownMs = 8_000L)
            val route = listOf(
                offsetMeters(origin, northMeters = 0.0),
                offsetMeters(origin, northMeters = 400.0),
                offsetMeters(origin, northMeters = 900.0)
            )
            val steps = listOf(
                RouteStep(
                    index = 0,
                    instructionEs = "Continúe por M-30 Norte",
                    maneuverType = ManeuverType.STRAIGHT,
                    startAlongMeters = 0.0,
                    endAlongMeters = 400.0,
                    roadName = "M-30 Norte",
                    lanesCount = 3,
                    recommendedLaneIndices = setOf(1, 2)
                ),
                RouteStep(
                    index = 1,
                    instructionEs = "Tome la segunda salida en glorieta",
                    maneuverType = ManeuverType.ROUNDABOUT,
                    startAlongMeters = 400.0,
                    endAlongMeters = 900.0,
                    roadName = "P.º Castellana",
                    roundaboutExitNumber = 2,
                    lanesCount = 2,
                    recommendedLaneIndices = setOf(1)
                )
            )

            // 1. En ruta en el tramo 0 (150 m avanzados -> faltan ~250 m al paso 1 glorieta)
            val onRoute = tracker.evaluateProgress(
                position = offsetMeters(origin, northMeters = 150.0, eastMeters = 2.0),
                speedKmh = 60,
                polyline = route,
                steps = steps,
                nowEpochMs = 10_000L
            )
            assertFalse(onRoute.isOffRoute)
            assertFalse(onRoute.shouldRecalculateRoute)
            assertEquals(0, onRoute.currentStepIndex)
            assertEquals("M-30 Norte", onRoute.currentRoadName)
            assertTrue(onRoute.nextManeuverDistanceMeters in 248..252)
            assertTrue(onRoute.remainingDistanceMeters in 748..752)
            assertEquals(2, onRoute.roundaboutExitNumber)
            assertTrue(onRoute.nextManeuverText.contains("salida 2"))
            assertEquals(listOf(false, true), onRoute.laneGuidance)

            // 2. Desvío fuera de ruta (> 45 m lateral) dispara recálculo respetando cooldown
            val offRoutePos = offsetMeters(origin, northMeters = 500.0, eastMeters = 60.0)
            val firstOff = tracker.evaluateProgress(offRoutePos, 50, route, steps, nowEpochMs = 20_000L)
            assertTrue(firstOff.isOffRoute)
            assertTrue(firstOff.lateralErrorMeters > 45.0)
            assertTrue(firstOff.shouldRecalculateRoute)

            // Dentro del cooldown (8000 ms) no re-dispara recálculo
            val suppressedOff = tracker.evaluateProgress(offRoutePos, 50, route, steps, nowEpochMs = 25_000L)
            assertTrue(suppressedOff.isOffRoute)
            assertFalse(suppressedOff.shouldRecalculateRoute)

            // Tras cooldown sí vuelve a solicitar recálculo
            val retriggeredOff = tracker.evaluateProgress(offRoutePos, 50, route, steps, nowEpochMs = 29_000L)
            assertTrue(retriggeredOff.shouldRecalculateRoute)
        }
    }

    @Nested
    @DisplayName("VehicleProfile & SubscriptionModels")
    inner class VehicleAndSubscriptionTests {

        @Test
        fun `evaluacion ZBE y dimensiones de vehiculo pesado`() {
            val carEco = VehicleProfile(id = "v1", name = "Híbrido", type = VehicleType.CAR, zbeBadge = ZbeBadge.ECO)
            val truckB = VehicleProfile(
                id = "v2",
                name = "Camión",
                type = VehicleType.TRUCK,
                heightMeters = 4.1,
                widthMeters = 2.5,
                weightKg = 18_000,
                zbeBadge = ZbeBadge.B
            )

            assertTrue(carEco.allowsZbeAccess(ZbeBadge.ECO))
            assertTrue(carEco.allowsZbeAccess(ZbeBadge.C))
            assertFalse(carEco.allowsZbeAccess(ZbeBadge.ZERO))
            assertFalse(carEco.hasHeavyVehicleDimensions())

            assertTrue(truckB.hasHeavyVehicleDimensions())
            assertFalse(truckB.allowsZbeAccess(ZbeBadge.C))
            assertTrue(truckB.allowsZbeAccess(ZbeBadge.B))
        }

        @Test
        fun `nivel FREE conserva siempre alertas esenciales de seguridad vial`() {
            assertTrue(EntitlementPolicy.isSafetyCoreGuaranteed(SubscriptionTier.FREE))
            assertTrue(EntitlementPolicy.isSafetyCoreGuaranteed(SubscriptionTier.PREMIUM))
            assertTrue(EntitlementPolicy.isSafetyCoreGuaranteed(SubscriptionTier.PREMIUM_PLUS))

            assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, FeatureKey.BASIC_SAFETY_ALERTS))
            assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, FeatureKey.SPEED_LIMITS_DISPLAY))
            assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, FeatureKey.FIXED_RADARS))
            assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, FeatureKey.NAVIGATION_CORE))

            val baseline = EntitlementPolicy.enforceSafetyBaseline(SubscriptionTier.FREE, emptySet())
            assertTrue(SignCategory.STOP in baseline)
            assertTrue(SignCategory.GIVE_WAY in baseline)
            assertTrue(SignCategory.PEDESTRIAN_CROSSING in baseline)
            assertTrue(SignCategory.TRAFFIC_LIGHT in baseline)
            assertTrue(SignCategory.DANGER in EntitlementPolicy.ESSENTIAL_SAFETY_CATEGORIES)
        }

        @Test
        fun `catalogo oficial, precios exactos, maxVehicles, requiredTier y diferenciacion PREMIUM vs PREMIUM_PLUS`() {
            assertEquals(3, SubscriptionCatalog.PLANS.size)
            assertEquals(
                listOf(
                    "roadguard_premium_monthly",
                    "roadguard_premium_annual",
                    "roadguard_premium_plus_monthly",
                    "roadguard_premium_plus_annual"
                ),
                SubscriptionCatalog.ALL_SUBSCRIPTION_PRODUCT_IDS
            )

            val freePlan = SubscriptionCatalog.planFor(SubscriptionTier.FREE)
            assertEquals(0.0, freePlan.monthlyPriceEur, 1e-6)
            assertEquals(0.0, freePlan.annualPriceEur, 1e-6)
            assertEquals(1, freePlan.maxVehicles)
            assertNull(freePlan.productIdMonthly)
            assertNull(freePlan.productIdAnnual)

            val premiumPlan = SubscriptionCatalog.planFor(SubscriptionTier.PREMIUM)
            assertEquals(2.99, premiumPlan.monthlyPriceEur, 1e-6)
            assertEquals(24.99, premiumPlan.annualPriceEur, 1e-6)
            assertEquals(3, premiumPlan.maxVehicles)
            assertEquals("roadguard_premium_monthly", premiumPlan.productIdMonthly)
            assertEquals("roadguard_premium_annual", premiumPlan.productIdAnnual)
            assertEquals("roadguard_premium_monthly", SubscriptionCatalog.productIdFor(SubscriptionTier.PREMIUM, BillingPeriod.MONTHLY))
            assertEquals("roadguard_premium_annual", SubscriptionCatalog.productIdFor(SubscriptionTier.PREMIUM, BillingPeriod.ANNUAL))
            assertNull(SubscriptionCatalog.productIdFor(SubscriptionTier.FREE, BillingPeriod.MONTHLY))

            val plusPlan = SubscriptionCatalog.planFor(SubscriptionTier.PREMIUM_PLUS)
            assertEquals(5.99, plusPlan.monthlyPriceEur, 1e-6)
            assertEquals(49.99, plusPlan.annualPriceEur, 1e-6)
            assertNull(plusPlan.maxVehicles)
            assertEquals("roadguard_premium_plus_monthly", plusPlan.productIdMonthly)
            assertEquals("roadguard_premium_plus_annual", plusPlan.productIdAnnual)

            assertEquals(
                SubscriptionTier.PREMIUM to BillingPeriod.ANNUAL,
                SubscriptionCatalog.tierAndPeriodForProductId("roadguard_premium_annual")
            )
            assertEquals(
                SubscriptionTier.PREMIUM_PLUS to BillingPeriod.MONTHLY,
                SubscriptionCatalog.tierAndPeriodForProductId("roadguard_premium_plus_monthly")
            )
            assertNull(SubscriptionCatalog.tierAndPeriodForProductId("unknown_product_id"))

            // Límites de vehículos en EntitlementPolicy
            assertEquals(1, EntitlementPolicy.maxVehicles(SubscriptionTier.FREE))
            assertEquals(3, EntitlementPolicy.maxVehicles(SubscriptionTier.PREMIUM))
            assertNull(EntitlementPolicy.maxVehicles(SubscriptionTier.PREMIUM_PLUS))

            // Nivel mínimo requerido
            assertEquals(SubscriptionTier.FREE, EntitlementPolicy.requiredTier(FeatureKey.BASIC_SAFETY_ALERTS))
            assertEquals(SubscriptionTier.FREE, EntitlementPolicy.requiredTier(FeatureKey.FIXED_RADARS))
            assertEquals(SubscriptionTier.PREMIUM, EntitlementPolicy.requiredTier(FeatureKey.OFFLINE_REGIONS))
            assertEquals(SubscriptionTier.PREMIUM, EntitlementPolicy.requiredTier(FeatureKey.VEHICLE_RESTRICTIONS_ZBE))
            assertEquals(SubscriptionTier.PREMIUM, EntitlementPolicy.requiredTier(FeatureKey.MULTI_ROUTE_COMPARISON))
            assertEquals(SubscriptionTier.PREMIUM, EntitlementPolicy.requiredTier(FeatureKey.ANDROID_AUTO_ADVANCED))
            assertEquals(SubscriptionTier.PREMIUM, EntitlementPolicy.requiredTier(FeatureKey.AEMET_FULL_CORRIDOR))
            assertEquals(SubscriptionTier.PREMIUM, EntitlementPolicy.requiredTier(FeatureKey.ROAD_STATS_EXPORT))
            assertEquals(SubscriptionTier.PREMIUM_PLUS, EntitlementPolicy.requiredTier(FeatureKey.PREDICT_CORRIDOR))
            assertEquals(SubscriptionTier.PREMIUM_PLUS, EntitlementPolicy.requiredTier(FeatureKey.ROAD_AI_VISION))
            assertEquals(SubscriptionTier.PREMIUM_PLUS, EntitlementPolicy.requiredTier(FeatureKey.OBD2_TELEMETRY))
            assertEquals(SubscriptionTier.PREMIUM_PLUS, EntitlementPolicy.requiredTier(FeatureKey.UNLIMITED_VEHICLES))

            // Prestaciones PREMIUM (bloqueadas en FREE, activas en PREMIUM y PREMIUM_PLUS)
            val premiumOnlyFeatures = listOf(
                FeatureKey.OFFLINE_REGIONS,
                FeatureKey.VEHICLE_RESTRICTIONS_ZBE,
                FeatureKey.MULTI_ROUTE_COMPARISON,
                FeatureKey.ANDROID_AUTO_ADVANCED,
                FeatureKey.AEMET_FULL_CORRIDOR,
                FeatureKey.ROAD_STATS_EXPORT
            )
            for (feat in premiumOnlyFeatures) {
                assertFalse(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, feat), "FREE no debe incluir $feat")
                assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.PREMIUM, feat), "PREMIUM debe incluir $feat")
                assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.PREMIUM_PLUS, feat), "PREMIUM_PLUS debe incluir $feat")
            }

            // Diferenciación estricta PREMIUM vs PREMIUM_PLUS
            val premiumPlusOnlyFeatures = listOf(
                FeatureKey.PREDICT_CORRIDOR,
                FeatureKey.ROAD_AI_VISION,
                FeatureKey.OBD2_TELEMETRY,
                FeatureKey.UNLIMITED_VEHICLES
            )
            for (feat in premiumPlusOnlyFeatures) {
                assertFalse(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, feat), "FREE no debe incluir $feat")
                assertFalse(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.PREMIUM, feat), "PREMIUM no debe incluir $feat")
                assertTrue(EntitlementPolicy.isFeatureEnabled(SubscriptionTier.PREMIUM_PLUS, feat), "PREMIUM_PLUS debe incluir $feat")
            }
        }
    }

    @Nested
    @DisplayName("Obd2ReadOnlyParser")
    inner class Obd2Tests {

        @Test
        fun `decodifica PIDs de solo lectura y rechaza comandos de escritura`() {
            assertTrue(Obd2ReadOnlyParser.isAllowedOutboundCommand("010D"))
            assertTrue(Obd2ReadOnlyParser.isAllowedOutboundCommand("01 0C"))
            assertTrue(Obd2ReadOnlyParser.isAllowedOutboundCommand("0105"))
            assertTrue(Obd2ReadOnlyParser.isAllowedOutboundCommand("012F"))
            assertTrue(Obd2ReadOnlyParser.isAllowedOutboundCommand("0142"))

            // Comandos prohibidos de escritura / borrado DTC / cabeceras
            for (forbidden in listOf("04", "ATSH7E0", "2E0100", "2F1234", "3101", "")) {
                assertFalse(Obd2ReadOnlyParser.isAllowedOutboundCommand(forbidden), "Debe bloquear $forbidden")
            }

            assertEquals(Obd2ReadOnlyParser.Obd2Reading.SpeedKmh(90), Obd2ReadOnlyParser.parseHexFrame("41 0D 5A>"))
            assertEquals(Obd2ReadOnlyParser.Obd2Reading.EngineRpm(2000), Obd2ReadOnlyParser.parseHexFrame("41 0C 1F 40"))
            assertEquals(Obd2ReadOnlyParser.Obd2Reading.CoolantTempCelsius(90), Obd2ReadOnlyParser.parseHexFrame("41 05 82"))

            val fuel = Obd2ReadOnlyParser.parseHexFrame("41 2F 80") as Obd2ReadOnlyParser.Obd2Reading.FuelLevelPercent
            assertEquals(128 * 100.0 / 255.0, fuel.percent, 0.01)

            val volt = Obd2ReadOnlyParser.parseHexFrame("41 42 30 D4") as Obd2ReadOnlyParser.Obd2Reading.ControlModuleVoltage
            assertEquals(12.5, volt.volts, 0.001)

            assertNull(Obd2ReadOnlyParser.parseHexFrame("NO DATA"))
            assertNull(Obd2ReadOnlyParser.parseHexFrame("44 00"))
        }
    }
}
