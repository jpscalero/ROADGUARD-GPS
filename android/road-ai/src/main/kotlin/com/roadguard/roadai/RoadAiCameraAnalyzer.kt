package com.roadguard.roadai

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.roadguard.core.GeoPoint
import com.roadguard.core.RoadElement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Integrador `ImageAnalysis.Analyzer` de CameraX para ROAD AI (Fase 5).
 *
 * Garantías de privacidad y seguridad operativa:
 * 1. Cierra cada `ImageProxy` inmediatamente en bloque `finally` tras operar exclusivamente en RAM volátil.
 * 2. CERO grabación continua de vídeo (no usa `VideoCapture` ni `MediaRecorder` ni escritura en disco).
 * 3. CERO subida automática de imágenes o fotogramas (`ZERO_IMAGE_UPLOAD_BY_DEFAULT = true`).
 * 4. Subordinado al [ThermalGovernor]: suspende inferencia a >= 43 °C o batería < 15 % sin carga,
 *    manteniendo intactos GNSS y el módulo de navegación.
 */
class RoadAiCameraAnalyzer(
    private val appContext: Context? = null,
    private val classifier: TrafficSignClassifier = TrafficSignClassifier(),
    private val deduplicator: FrameDeduplicator = FrameDeduplicator(),
    private val thermalGovernor: ThermalGovernor = ThermalGovernor(),
    private val fusionEngine: RoadAiFusionEngine = RoadAiFusionEngine()
) : ImageAnalysis.Analyzer {

    @Volatile
    var isUserOptedIn: Boolean = false

    @Volatile
    var latestVehiclePosition: GeoPoint? = null

    @Volatile
    var latestVehicleBearingDegrees: Double? = null

    @Volatile
    var latestVehicleSpeedKmh: Int = 0

    @Volatile
    var latestMapSpeedLimitKmh: Int? = null

    @Volatile
    var latestContextElements: List<RoadElement> = emptyList()

    @Volatile
    var latestWeatherHazards: List<RoadAiFusionEngine.WeatherHazardContext> = emptyList()

    /**
     * Invariantes arquitectónicos de privacidad: nunca grabar vídeo continuo ni subir imágenes.
     */
    val isContinuousVideoRecordingEnabled: Boolean = false
    val isAutomaticImageUploadAllowed: Boolean = false

    private var framesAnalyzedCount: Long = 0L
    private var framesDroppedCount: Long = 0L

    private val _telemetryFlow = MutableStateFlow(
        RoadAiTelemetry(
            isEnabledByUser = false,
            isModelLoaded = classifier.isModelLoaded,
            modelDescription = classifier.modelDescription,
            thermalState = thermalGovernor.evaluate(
                temperatureCelsius = 25.0,
                batteryPercent = 100,
                isCharging = false
            ),
            framesAnalyzed = 0L,
            framesDroppedThermalOrInterval = 0L,
            lastInferenceLatencyMs = 0L,
            activeConfirmedCount = 0,
            suppressedDuplicatesCount = 0L,
            zeroContinuousRecordingVerified = true,
            zeroImageUploadVerified = true,
            updatedAtEpochMs = System.currentTimeMillis()
        )
    )
    val telemetryFlow: StateFlow<RoadAiTelemetry> = _telemetryFlow.asStateFlow()

    private val _fusionResultFlow = MutableStateFlow<RoadAiFusionEngine.RoadAiFusionResult?>(null)
    val fusionResultFlow: StateFlow<RoadAiFusionEngine.RoadAiFusionResult?> = _fusionResultFlow.asStateFlow()

    override fun analyze(imageProxy: ImageProxy) {
        try {
            val nowMs = System.currentTimeMillis()
            val thermalState = appContext?.let { thermalGovernor.evaluateFromSystem(it) }
                ?: thermalGovernor.evaluate(28.0, 80, isCharging = false)

            if (!isUserOptedIn || !thermalGovernor.shouldProcessFrame(nowMs, thermalState)) {
                framesDroppedCount += 1L
                publishTelemetry(
                    thermalState = thermalState,
                    latencyMs = 0L,
                    confirmedCount = 0,
                    suppressedTotal = 0L,
                    nowMs = nowMs
                )
                return
            }

            // Conversión estrictamente volátil en RAM; ningún byte toca disco ni red
            val volatileFrame = extractVolatileRgbFrame(imageProxy) ?: return
            analyzeVolatileFrame(
                frame = volatileFrame,
                thermalState = thermalState,
                nowEpochMs = nowMs
            )
        } finally {
            // Liberación inmediata garantizada del buffer de cámara
            imageProxy.close()
        }
    }

    /**
     * Ejecuta el pipeline sobre un buffer RGB en memoria volátil (apto también para pruebas
     * sintéticas sin hardware de cámara).
     */
    fun analyzeVolatileFrame(
        frame: TrafficSignClassifier.RgbFrameBuffer,
        thermalState: ThermalState,
        nowEpochMs: Long = System.currentTimeMillis()
    ): RoadAiFusionEngine.RoadAiFusionResult? {
        if (!isUserOptedIn || !thermalState.isCameraAllowed) {
            framesDroppedCount += 1L
            publishTelemetry(thermalState, 0L, 0, 0L, nowEpochMs)
            return null
        }

        val startNs = System.nanoTime()
        val classification = classifier.classifyFrame(
            frame = frame,
            timestampEpochMs = nowEpochMs,
            estimatedPosition = latestVehiclePosition,
            estimatedBearingDegrees = latestVehicleBearingDegrees
        )

        val dedupOutcome = deduplicator.processFrame(
            rawDetections = classification.acceptedDetections,
            frameTimestampEpochMs = nowEpochMs
        )

        val allVisualForContext = dedupOutcome.confirmedDetections + dedupOutcome.pendingCandidates
        val fusionResult = fusionEngine.fuse(
            RoadAiFusionEngine.RoadAiFusionContext(
                visualDetections = allVisualForContext,
                mapAndCommunityElements = latestContextElements,
                weatherHazards = latestWeatherHazards,
                vehiclePosition = latestVehiclePosition,
                vehicleSpeedKmh = latestVehicleSpeedKmh,
                currentMapSpeedLimitKmh = latestMapSpeedLimitKmh,
                evaluatedAtEpochMs = nowEpochMs
            )
        )

        val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        framesAnalyzedCount += 1L
        _fusionResultFlow.value = fusionResult
        publishTelemetry(
            thermalState = thermalState,
            latencyMs = latencyMs,
            confirmedCount = dedupOutcome.confirmedDetections.size,
            suppressedTotal = dedupOutcome.totalSuppressedDuplicates,
            nowMs = nowEpochMs
        )
        return fusionResult
    }

    private fun publishTelemetry(
        thermalState: ThermalState,
        latencyMs: Long,
        confirmedCount: Int,
        suppressedTotal: Long,
        nowMs: Long
    ) {
        _telemetryFlow.value = RoadAiTelemetry(
            isEnabledByUser = isUserOptedIn,
            isModelLoaded = classifier.isModelLoaded,
            modelDescription = classifier.modelDescription,
            thermalState = thermalState,
            framesAnalyzed = framesAnalyzedCount,
            framesDroppedThermalOrInterval = framesDroppedCount,
            lastInferenceLatencyMs = latencyMs,
            activeConfirmedCount = confirmedCount,
            suppressedDuplicatesCount = suppressedTotal,
            zeroContinuousRecordingVerified = !isContinuousVideoRecordingEnabled,
            zeroImageUploadVerified = !isAutomaticImageUploadAllowed,
            updatedAtEpochMs = nowMs
        )
    }

    private fun extractVolatileRgbFrame(imageProxy: ImageProxy): TrafficSignClassifier.RgbFrameBuffer? {
        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 0 || height <= 0) return null

        return when (imageProxy.format) {
            PixelFormat.RGBA_8888 -> rgbaToFrameBuffer(imageProxy)
            ImageFormat.YUV_420_888 -> yuv420ToFrameBuffer(imageProxy)
            else -> null
        }
    }

    private fun rgbaToFrameBuffer(imageProxy: ImageProxy): TrafficSignClassifier.RgbFrameBuffer? {
        val plane = imageProxy.planes.firstOrNull() ?: return null
        val width = imageProxy.width
        val height = imageProxy.height
        val buffer: ByteBuffer = plane.buffer
        buffer.rewind()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val pixels = IntArray(width * height)

        for (y in 0 until height) {
            val rowBase = y * rowStride
            for (x in 0 until width) {
                val offset = rowBase + x * pixelStride
                if (offset + 3 >= buffer.limit()) continue
                val r = buffer.get(offset).toInt() and 0xFF
                val g = buffer.get(offset + 1).toInt() and 0xFF
                val b = buffer.get(offset + 2).toInt() and 0xFF
                val a = buffer.get(offset + 3).toInt() and 0xFF
                pixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return TrafficSignClassifier.RgbFrameBuffer(width, height, pixels)
    }

    private fun yuv420ToFrameBuffer(imageProxy: ImageProxy): TrafficSignClassifier.RgbFrameBuffer? {
        if (imageProxy.planes.size < 3) return null
        val width = imageProxy.width
        val height = imageProxy.height

        val yPlane = imageProxy.planes[0]
        val uPlane = imageProxy.planes[1]
        val vPlane = imageProxy.planes[2]

        val yBuffer = yPlane.buffer.apply { rewind() }
        val uBuffer = uPlane.buffer.apply { rewind() }
        val vBuffer = vPlane.buffer.apply { rewind() }

        val pixels = IntArray(width * height)

        for (y in 0 until height) {
            val yRowOffset = y * yPlane.rowStride
            val uvRow = y / 2
            val uRowOffset = uvRow * uPlane.rowStride
            val vRowOffset = uvRow * vPlane.rowStride

            for (x in 0 until width) {
                val uvCol = x / 2
                val yIdx = yRowOffset + x * yPlane.pixelStride
                val uIdx = uRowOffset + uvCol * uPlane.pixelStride
                val vIdx = vRowOffset + uvCol * vPlane.pixelStride

                if (yIdx >= yBuffer.limit() || uIdx >= uBuffer.limit() || vIdx >= vBuffer.limit()) {
                    continue
                }

                val yVal = (yBuffer.get(yIdx).toInt() and 0xFF).toDouble()
                val uVal = (uBuffer.get(uIdx).toInt() and 0xFF) - 128.0
                val vVal = (vBuffer.get(vIdx).toInt() and 0xFF) - 128.0

                val r = (yVal + 1.402 * vVal).roundToInt().coerceIn(0, 255)
                val g = (yVal - 0.344136 * uVal - 0.714136 * vVal).roundToInt().coerceIn(0, 255)
                val b = (yVal + 1.772 * uVal).roundToInt().coerceIn(0, 255)

                pixels[y * width + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return TrafficSignClassifier.RgbFrameBuffer(width, height, pixels)
    }

    fun release() {
        classifier.close()
        deduplicator.reset()
        thermalGovernor.resetFramePacing()
    }
}
