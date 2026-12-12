package com.roadguard.roadai

import com.roadguard.core.AlertPriority
import com.roadguard.core.GeoPoint
import com.roadguard.core.RoadElement
import com.roadguard.core.SignCategory
import com.roadguard.core.SourceKind
import com.roadguard.core.SpeedLimitKind
import com.roadguard.core.VerificationState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class RoadAiEngineTest {

    private val origin = GeoPoint(lat = 40.4168, lon = -3.7038)

    @Nested
    @DisplayName("ThermalGovernor — Gobernador térmico y de batería")
    inner class ThermalGovernorTests {

        private lateinit var governor: ThermalGovernor

        @BeforeEach
        fun setUp() {
            governor = ThermalGovernor()
        }

        @Test
        fun `regimen nominal por debajo de 38 C mantiene FPS nominal y camara habilitada`() {
            val state = governor.evaluate(
                temperatureCelsius = 34.5,
                batteryPercent = 72,
                isCharging = false
            )
            assertEquals(ThermalLevel.NOMINAL, state.level)
            assertEquals(ThermalGovernor.DEFAULT_NOMINAL_FPS, state.targetInferenceFps)
            assertTrue(state.isCameraAllowed)
            assertTrue(state.isGpsProtected)
            assertNull(state.suspensionReasonEs)
        }

        @Test
        fun `temperatura igual o superior a 38 C reduce FPS de inferencia protegiendo GPS`() {
            val stateAt38 = governor.evaluate(
                temperatureCelsius = 38.0,
                batteryPercent = 65,
                isCharging = false
            )
            val stateAt42 = governor.evaluate(
                temperatureCelsius = 42.4,
                batteryPercent = 65,
                isCharging = true
            )

            assertEquals(ThermalLevel.THROTTLED, stateAt38.level)
            assertTrue(stateAt38.isCameraAllowed)
            assertTrue(stateAt38.targetInferenceFps < ThermalGovernor.DEFAULT_NOMINAL_FPS)
            assertEquals(ThermalGovernor.DEFAULT_THROTTLED_FPS, stateAt38.targetInferenceFps)
            assertTrue(stateAt38.isGpsProtected)

            assertEquals(ThermalLevel.THROTTLED, stateAt42.level)
            assertTrue(stateAt42.isCameraAllowed)
            assertTrue(stateAt42.isGpsProtected)
        }

        @Test
        fun `temperatura igual o superior a 43 C suspende camara y protege GPS y navegador`() {
            val state = governor.evaluate(
                temperatureCelsius = 43.0,
                batteryPercent = 90,
                isCharging = true
            )
            assertEquals(ThermalLevel.SUSPENDED, state.level)
            assertFalse(state.isCameraAllowed)
            assertEquals(0.0, state.targetInferenceFps)
            assertTrue(state.isGpsProtected)
            assertNotNull(state.suspensionReasonEs)
            assertFalse(governor.shouldProcessFrame(1_000L, state))
        }

        @Test
        fun `bateria inferior al 15 por ciento sin carga bloquea camara pero cargando la permite`() {
            val unchargedLow = governor.evaluate(
                temperatureCelsius = 30.0,
                batteryPercent = 14,
                isCharging = false
            )
            assertEquals(ThermalLevel.SUSPENDED, unchargedLow.level)
            assertFalse(unchargedLow.isCameraAllowed)
            assertEquals(0.0, unchargedLow.targetInferenceFps)
            assertTrue(unchargedLow.isGpsProtected)

            val chargingLow = governor.evaluate(
                temperatureCelsius = 30.0,
                batteryPercent = 14,
                isCharging = true
            )
            assertEquals(ThermalLevel.NOMINAL, chargingLow.level)
            assertTrue(chargingLow.isCameraAllowed)
            assertTrue(chargingLow.isGpsProtected)
        }
    }

    @Nested
    @DisplayName("FrameDeduplicator — Confirmación multi-frame y supresión de duplicados")
    inner class FrameDeduplicatorTests {

        private lateinit var deduplicator: FrameDeduplicator

        @BeforeEach
        fun setUp() {
            deduplicator = FrameDeduplicator()
        }

        private fun sampleDetection(
            objectClass: RoadObjectClass = RoadObjectClass.SPEED_LIMIT_60,
            confidence: Float = 0.84f,
            timestampMs: Long,
            boxShift: Float = 0f
        ) = DetectedRoadObject(
            objectClass = objectClass,
            confidence = confidence,
            boundingBox = NormalizedBoundingBox(
                left = 0.40f + boxShift,
                top = 0.25f,
                right = 0.60f + boxShift,
                bottom = 0.50f
            ),
            sourceClassification = AiSourceClassification.UNVERIFIED,
            consecutiveFrames = 1,
            detectedAtEpochMs = timestampMs,
            estimatedPosition = origin,
            estimatedBearingDegrees = 0.0
        )

        @Test
        fun `exige al menos 3 fotogramas coherentes antes de elevar confianza y confirmar VISUAL_RECOGNIZED`() {
            val frame1 = deduplicator.processFrame(
                listOf(sampleDetection(confidence = 0.82f, timestampMs = 1_000L)),
                frameTimestampEpochMs = 1_000L
            )
            assertTrue(frame1.confirmedDetections.isEmpty())
            assertEquals(1, frame1.pendingCandidates.size)
            assertEquals(AiSourceClassification.UNVERIFIED, frame1.pendingCandidates.first().sourceClassification)

            val frame2 = deduplicator.processFrame(
                listOf(sampleDetection(confidence = 0.84f, timestampMs = 1_150L, boxShift = 0.01f)),
                frameTimestampEpochMs = 1_150L
            )
            assertTrue(frame2.confirmedDetections.isEmpty())
            assertEquals(1, frame2.pendingCandidates.size)
            assertEquals(2, frame2.pendingCandidates.first().consecutiveFrames)

            val frame3 = deduplicator.processFrame(
                listOf(sampleDetection(confidence = 0.86f, timestampMs = 1_300L, boxShift = 0.02f)),
                frameTimestampEpochMs = 1_300L
            )
            assertEquals(1, frame3.confirmedDetections.size)
            val confirmed = frame3.confirmedDetections.first()
            assertEquals(AiSourceClassification.VISUAL_RECOGNIZED, confirmed.sourceClassification)
            assertEquals(3, confirmed.consecutiveFrames)
            assertTrue(confirmed.confidence > 0.86f)
        }

        @Test
        fun `suprime duplicados consecutivos dentro de la ventana temporal y espacial`() {
            val baseTime = 10_000L
            for (i in 0 until 3) {
                deduplicator.processFrame(
                    listOf(sampleDetection(timestampMs = baseTime + i * 150L)),
                    frameTimestampEpochMs = baseTime + i * 150L
                )
            }

            // Fotograma 4 y 5 en la misma ubicación y ventana (< 20 s): deben suprimirse
            val dup4 = deduplicator.processFrame(
                listOf(sampleDetection(timestampMs = baseTime + 500L)),
                frameTimestampEpochMs = baseTime + 500L
            )
            val dup5 = deduplicator.processFrame(
                listOf(sampleDetection(timestampMs = baseTime + 700L)),
                frameTimestampEpochMs = baseTime + 700L
            )

            assertTrue(dup4.confirmedDetections.isEmpty())
            assertEquals(1, dup4.suppressedDuplicatesInFrame)
            assertTrue(dup5.confirmedDetections.isEmpty())
            assertEquals(2L, dup5.totalSuppressedDuplicates)
        }

        @Test
        fun `un salto temporal superior al maximo permitido reinicia la racha multi-frame`() {
            deduplicator.processFrame(
                listOf(sampleDetection(timestampMs = 1_000L)),
                frameTimestampEpochMs = 1_000L
            )
            deduplicator.processFrame(
                listOf(sampleDetection(timestampMs = 1_200L)),
                frameTimestampEpochMs = 1_200L
            )

            // Pausa de 3 segundos (> DEFAULT_MAX_FRAME_GAP_MS = 1500 ms) reinicia a racha 1
            val afterGap = deduplicator.processFrame(
                listOf(sampleDetection(timestampMs = 4_500L)),
                frameTimestampEpochMs = 4_500L
            )
            assertTrue(afterGap.confirmedDetections.isEmpty())
            assertEquals(1, afterGap.pendingCandidates.first().consecutiveFrames)
        }
    }

    @Nested
    @DisplayName("TrafficSignClassifier — Preprocesamiento, mapa DGT y umbral 0.72")
    inner class TrafficSignClassifierTests {

        private fun createSolidRgbFrame(width: Int, height: Int, r: Int, g: Int, b: Int): TrafficSignClassifier.RgbFrameBuffer {
            val pixel = (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
            return TrafficSignClassifier.RgbFrameBuffer(
                width = width,
                height = height,
                argbPixels = IntArray(width * height) { pixel }
            )
        }

        @Test
        fun `documenta ausencia de pesos entrenados por defecto y realiza preprocesamiento RGB float32`() {
            val classifier = TrafficSignClassifier()
            assertFalse(classifier.isModelLoaded)
            assertTrue(classifier.modelDescription.contains("NO_TRAINED_WEIGHTS_BUNDLED"))

            val frame = createSolidRgbFrame(width = 640, height = 480, r = 255, g = 128, b = 0)
            val tensor = classifier.preprocessToFloat32Rgb(frame)

            assertEquals(224, tensor.width)
            assertEquals(224, tensor.height)
            assertEquals(3, tensor.channels)
            assertEquals(224 * 224 * 3, tensor.floatRgbData.size)
            assertEquals(1.0f, tensor.floatRgbData[0], 1e-3f)
            assertEquals(128f / 255f, tensor.floatRgbData[1], 1e-2f)
            assertEquals(0.0f, tensor.floatRgbData[2], 1e-3f)

            val noModelResult = classifier.classifyFrame(frame, timestampEpochMs = 1_000L)
            assertEquals(TrafficSignClassifier.InferenceStatus.NO_WEIGHTS_LOADED, noModelResult.status)
            assertTrue(noModelResult.acceptedDetections.isEmpty())
        }

        @Test
        fun `mapa de etiquetas DGT cubre R-2, R-1, R-301-30 a 120, P-18, P-20, P-3 y usuarios vulnerables`() {
            val codes = TrafficSignClassifier.DGT_LABEL_MAP.map { it.dgtCode }.toSet()
            assertTrue("ES:R-2" in codes)
            assertTrue("ES:R-1" in codes)
            for (speed in listOf(30, 40, 50, 60, 70, 80, 90, 100, 110, 120)) {
                assertTrue("ES:R-301-$speed" in codes, "Falta etiqueta ES:R-301-$speed")
            }
            assertTrue("ES:P-18" in codes)
            assertTrue("ES:P-20" in codes)
            assertTrue("ES:P-3" in codes)
            assertTrue("OBS:PEDESTRIAN" in codes)
            assertTrue("OBS:CYCLIST" in codes)
            assertTrue("OBS:STOPPED_VEHICLE" in codes)
        }

        @Test
        fun `rechaza clasificaciones por debajo del umbral minimo 0_72 y acepta iguales o superiores`() {
            val stopIdx = TrafficSignClassifier.indexOfDgtCode("ES:R-2")
            val speed80Idx = TrafficSignClassifier.indexOfDgtCode("ES:R-301-80")
            val pedestrianIdx = TrafficSignClassifier.indexOfDgtCode("OBS:PEDESTRIAN")

            val syntheticBackend = TrafficSignClassifier.SyntheticScoreInferenceBackend {
                FloatArray(TrafficSignClassifier.DGT_LABEL_MAP.size).apply {
                    this[stopIdx] = 0.719f        // Rechazado (< 0.72)
                    this[speed80Idx] = 0.720f     // Aceptado en frontera (>= 0.72)
                    this[pedestrianIdx] = 0.91f   // Aceptado (>= 0.72)
                }
            }

            val classifier = TrafficSignClassifier(inferenceBackend = syntheticBackend)
            val frame = createSolidRgbFrame(width = 320, height = 240, r = 200, g = 40, b = 40)
            val result = classifier.classifyFrame(frame, timestampEpochMs = 5_000L)

            assertEquals(TrafficSignClassifier.InferenceStatus.SUCCESS, result.status)
            assertEquals(1, result.rejectedLowConfidenceCount)
            assertEquals(2, result.acceptedDetections.size)
            assertEquals("OBS:PEDESTRIAN", result.acceptedDetections[0].dgtCode)
            assertEquals("ES:R-301-80", result.acceptedDetections[1].dgtCode)
            assertEquals(80, result.acceptedDetections[1].speedLimitKmh)
            // Inicialmente UNVERIFIED hasta confirmar 3 fotogramas en FrameDeduplicator
            assertTrue(result.acceptedDetections.all { it.sourceClassification == AiSourceClassification.UNVERIFIED })
        }
    }

    @Nested
    @DisplayName("RoadAiFusionEngine & Analyzer — 5 categorías de origen y privacidad volátil")
    inner class FusionAndOriginTests {

        @Test
        fun `diferencia estrictamente las 5 categorias de origen de la Parte 5_2 y nunca sustituye señal fisica`() {
            val visualConfirmed = DetectedRoadObject(
                objectClass = RoadObjectClass.SPEED_LIMIT_60,
                confidence = 0.90f,
                boundingBox = NormalizedBoundingBox(0.3f, 0.2f, 0.5f, 0.4f),
                sourceClassification = AiSourceClassification.VISUAL_RECOGNIZED,
                consecutiveFrames = 3,
                detectedAtEpochMs = 1_000L,
                estimatedPosition = origin
            )
            val visualPending = DetectedRoadObject(
                objectClass = RoadObjectClass.PEDESTRIAN,
                confidence = 0.76f,
                boundingBox = NormalizedBoundingBox(0.6f, 0.4f, 0.7f, 0.8f),
                sourceClassification = AiSourceClassification.UNVERIFIED,
                consecutiveFrames = 1,
                detectedAtEpochMs = 1_000L,
                estimatedPosition = origin
            )

            val mapOfficial = RoadElement(
                id = "dgt-1",
                category = SignCategory.SPEED_LIMIT,
                enforcementCategory = null,
                position = origin,
                bearingDegrees = 0.0,
                bidirectional = false,
                roadName = "M-30",
                speedLimitKmh = 90,
                speedLimitKind = SpeedLimitKind.SPECIFIC,
                source = SourceKind.OFFICIAL,
                sourceLabel = "DGT NAP",
                verificationState = VerificationState.CONFIRMED,
                confidenceScore = 0.98,
                updatedAtIso = "2026-12-11T12:00:00Z"
            )
            val communityReport = mapOfficial.copy(
                id = "comm-1",
                category = SignCategory.DANGER,
                source = SourceKind.COMMUNITY,
                sourceLabel = "Reporte usuario",
                verificationState = VerificationState.PENDING,
                confidenceScore = 0.74
            )
            val inferredPredict = mapOfficial.copy(
                id = "pred-1",
                category = SignCategory.DANGER,
                source = SourceKind.INFERRED,
                sourceLabel = "ROADGUARD PREDICT",
                verificationState = VerificationState.INFERRED,
                confidenceScore = 0.68
            )

            val engine = RoadAiFusionEngine()
            val result = engine.fuse(
                RoadAiFusionEngine.RoadAiFusionContext(
                    visualDetections = listOf(visualConfirmed, visualPending),
                    mapAndCommunityElements = listOf(mapOfficial, communityReport, inferredPredict),
                    weatherHazards = listOf(
                        RoadAiFusionEngine.WeatherHazardContext(
                            condition = RoadAiFusionEngine.WeatherCondition.FOG,
                            aemetSeverityLabelEs = "Niebla densa AEMET"
                        )
                    ),
                    vehiclePosition = origin,
                    vehicleSpeedKmh = 85,
                    currentMapSpeedLimitKmh = 90,
                    evaluatedAtEpochMs = 1_000L
                )
            )

            val distinctSources = result.events.map { it.sourceClassification }.toSet()
            assertEquals(
                setOf(
                    AiSourceClassification.VISUAL_RECOGNIZED,
                    AiSourceClassification.MAP_REGISTERED,
                    AiSourceClassification.COMMUNITY_REPORTED,
                    AiSourceClassification.INFERRED,
                    AiSourceClassification.UNVERIFIED
                ),
                distinctSources
            )

            assertTrue(result.visualMapDiscrepancyDetected)
            assertTrue(result.isAdvisoryOnly)
            assertFalse(result.takesVehicleControl)
            assertTrue(result.events.all { it.isAdvisoryOnly && !it.replacesPhysicalSign && !it.takesVehicleControl })
            assertNotNull(result.weatherVisibilityWarningEs)
        }

        @Test
        fun `pipeline completo RoadAiCameraAnalyzer opera solo en memoria volátil sin grabar ni subir imagenes`() {
            val worksIdx = TrafficSignClassifier.indexOfDgtCode("ES:P-18")
            val classifier = TrafficSignClassifier(
                inferenceBackend = TrafficSignClassifier.SyntheticScoreInferenceBackend {
                    FloatArray(TrafficSignClassifier.DGT_LABEL_MAP.size).apply {
                        this[worksIdx] = 0.89f
                    }
                }
            )
            val analyzer = RoadAiCameraAnalyzer(
                classifier = classifier,
                thermalGovernor = ThermalGovernor()
            )
            assertFalse(analyzer.isContinuousVideoRecordingEnabled)
            assertFalse(analyzer.isAutomaticImageUploadAllowed)

            analyzer.isUserOptedIn = true
            analyzer.latestVehiclePosition = origin
            analyzer.latestVehicleSpeedKmh = 80
            analyzer.latestMapSpeedLimitKmh = 100

            val frame = TrafficSignClassifier.RgbFrameBuffer(
                width = 64,
                height = 64,
                argbPixels = IntArray(64 * 64) { 0xFFFFCC00.toInt() }
            )
            val nominalState = ThermalGovernor().evaluate(31.0, 85, isCharging = false)

            // 3 fotogramas espaciados >= 150 ms confirman P-18 como VISUAL_RECOGNIZED y prioridad crítica
            analyzer.analyzeVolatileFrame(frame, nominalState, nowEpochMs = 10_000L)
            analyzer.analyzeVolatileFrame(frame, nominalState, nowEpochMs = 10_200L)
            val fusion = analyzer.analyzeVolatileFrame(frame, nominalState, nowEpochMs = 10_400L)

            assertNotNull(fusion)
            val worksEvent = fusion!!.events.firstOrNull()
            assertNotNull(worksEvent)
            assertEquals(AiSourceClassification.VISUAL_RECOGNIZED, worksEvent!!.sourceClassification)
            assertEquals(AlertPriority.CRITICAL_NAV_HAZARD, worksEvent.priority)

            val telemetry = analyzer.telemetryFlow.value
            assertTrue(telemetry.zeroContinuousRecordingVerified)
            assertTrue(telemetry.zeroImageUploadVerified)
            assertEquals(1, telemetry.activeConfirmedCount)
        }
    }
}
