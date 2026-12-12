package com.roadguard.roadai

import android.content.res.AssetManager
import android.graphics.Bitmap
import com.roadguard.core.GeoPoint
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp

/**
 * Pipeline de preprocesamiento de imagen y clasificación de señales españolas DGT
 * y usuarios vulnerables de la vía para ROAD AI (Fase 5).
 *
 * AVISO EXPLÍCITO DE INTEGRIDAD:
 * Este repositorio NO incluye archivos `.tflite` ni pesos binarios entrenados.
 * Cuando se provee un archivo `.tflite` cuantizado compatible en ejecución, se carga
 * localmente mediante Google LiteRT (`org.tensorflow.lite.Interpreter`). Mientras no se
 * carguen pesos externos reales, [isModelLoaded] permanece `false` y el arnés de
 * pruebas admite proveedores sintéticos explícitos sin simular un modelo real en producción.
 */
class TrafficSignClassifier(
    val inputWidth: Int = DEFAULT_INPUT_WIDTH,
    val inputHeight: Int = DEFAULT_INPUT_HEIGHT,
    val minConfidenceThreshold: Float = MIN_CONFIDENCE_THRESHOLD,
    val normalizationMode: NormalizationMode = NormalizationMode.ZERO_TO_ONE,
    private var inferenceBackend: InferenceBackend = UnloadedModelBackend
) : AutoCloseable {

    enum class NormalizationMode {
        ZERO_TO_ONE,
        MINUS_ONE_TO_ONE
    }

    /**
     * Buffer de fotograma RGB en memoria volátil (formato ARGB_8888 empaquetado por píxel).
     */
    data class RgbFrameBuffer(
        val width: Int,
        val height: Int,
        val argbPixels: IntArray
    ) {
        init {
            require(width > 0 && height > 0) { "Las dimensiones del fotograma deben ser positivas." }
            require(argbPixels.size == width * height) {
                "El buffer ARGB debe tener exactamente width * height píxeles."
            }
        }
    }

    /**
     * Región de recorte normalizada [0.0, 1.0] para focalizar el carril/pórtico frontal.
     */
    data class CropRegion(
        val leftNorm: Float = 0.10f,
        val topNorm: Float = 0.05f,
        val rightNorm: Float = 0.90f,
        val bottomNorm: Float = 0.78f
    ) {
        init {
            require(leftNorm in 0f..1f && rightNorm in 0f..1f && leftNorm < rightNorm) {
                "Rango horizontal de recorte inválido."
            }
            require(topNorm in 0f..1f && bottomNorm in 0f..1f && topNorm < bottomNorm) {
                "Rango vertical de recorte inválido."
            }
        }
    }

    data class PreprocessedTensor(
        val width: Int,
        val height: Int,
        val channels: Int,
        val floatRgbData: FloatArray,
        val cropRegion: CropRegion
    ) {
        fun toDirectByteBuffer(): ByteBuffer {
            val buffer = ByteBuffer.allocateDirect(floatRgbData.size * FLOAT_BYTE_SIZE)
                .order(ByteOrder.nativeOrder())
            val floatView = buffer.asFloatBuffer()
            floatView.put(floatRgbData)
            buffer.rewind()
            return buffer
        }
    }

    enum class InferenceStatus {
        SUCCESS,
        NO_WEIGHTS_LOADED,
        BELOW_CONFIDENCE_THRESHOLD
    }

    data class ClassificationResult(
        val status: InferenceStatus,
        val acceptedDetections: List<DetectedRoadObject>,
        val rejectedLowConfidenceCount: Int,
        val modelDescription: String
    )

    interface InferenceBackend : AutoCloseable {
        val isReady: Boolean
        val description: String
        fun runInference(tensor: PreprocessedTensor): FloatArray?
        override fun close() = Unit
    }

    /**
     * Backend explícito por defecto cuando no existen pesos `.tflite` cargados.
     */
    object UnloadedModelBackend : InferenceBackend {
        override val isReady: Boolean = false
        override val description: String =
            "$NO_BUNDLED_WEIGHTS_NOTICE (sin archivo .tflite cargado actualmente)"

        override fun runInference(tensor: PreprocessedTensor): FloatArray? = null
    }

    /**
     * Backend real sobre Google LiteRT / TensorFlow Lite cuando el integrador aporta un `.tflite`.
     */
    class LiteRtInterpreterBackend(
        modelBuffer: MappedByteBuffer,
        private val labelCount: Int = DGT_LABEL_MAP.size,
        numThreads: Int = 2,
        override val description: String = "LiteRT Compiled Interpreter (modelo .tflite externo)"
    ) : InferenceBackend {

        private val interpreter: Interpreter = Interpreter(
            modelBuffer,
            Interpreter.Options().apply {
                setNumThreads(numThreads.coerceIn(1, 4))
            }
        )

        override val isReady: Boolean = true

        override fun runInference(tensor: PreprocessedTensor): FloatArray {
            val inputBuffer = tensor.toDirectByteBuffer()
            val output = Array(1) { FloatArray(labelCount) }
            interpreter.run(inputBuffer, output)
            return output[0]
        }

        override fun close() {
            interpreter.close()
        }
    }

    /**
     * Arnés de pruebas determinista con puntuaciones sintéticas para validar preprocesamiento,
     * mapa de etiquetas DGT y rechazo estricto por debajo de [MIN_CONFIDENCE_THRESHOLD] (0.72)
     * sin afirmar ni simular pesos entrenados reales.
     */
    class SyntheticScoreInferenceBackend(
        private val syntheticScoresProvider: (PreprocessedTensor) -> FloatArray
    ) : InferenceBackend {
        override val isReady: Boolean = true
        override val description: String =
            "Arnés sintético de verificación (sin pesos .tflite entrenados)"

        override fun runInference(tensor: PreprocessedTensor): FloatArray {
            return syntheticScoresProvider(tensor)
        }
    }

    val isModelLoaded: Boolean
        get() = inferenceBackend.isReady

    val modelDescription: String
        get() = inferenceBackend.description

    fun loadModelFromFile(modelFile: File, numThreads: Int = 2) {
        require(modelFile.exists() && modelFile.isFile) {
            "Archivo de modelo .tflite no encontrado: ${modelFile.absolutePath}"
        }
        FileInputStream(modelFile).use { stream ->
            val channel = stream.channel
            val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
            replaceBackend(LiteRtInterpreterBackend(mapped, numThreads = numThreads))
        }
    }

    fun loadModelFromAssets(
        assetManager: AssetManager,
        assetPath: String,
        numThreads: Int = 2
    ) {
        assetManager.openFd(assetPath).use { afd ->
            FileInputStream(afd.fileDescriptor).use { stream ->
                val channel = stream.channel
                val mapped = channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    afd.startOffset,
                    afd.declaredLength
                )
                replaceBackend(LiteRtInterpreterBackend(mapped, numThreads = numThreads))
            }
        }
    }

    fun setInferenceBackendForTesting(backend: InferenceBackend) {
        replaceBackend(backend)
    }

    private fun replaceBackend(newBackend: InferenceBackend) {
        if (inferenceBackend !== newBackend && inferenceBackend !== UnloadedModelBackend) {
            inferenceBackend.close()
        }
        inferenceBackend = newBackend
    }

    /**
     * Preprocesamiento real de imagen:
     * 1) Recorta la región de interés (ROI) de la vía.
     * 2) Re-muestrea por interpolación bilineal a [inputWidth] x [inputHeight].
     * 3) Extrae canales RGB y normaliza a `Float32` en [0, 1] o [-1, 1].
     */
    fun preprocessToFloat32Rgb(
        frame: RgbFrameBuffer,
        cropRegion: CropRegion = DEFAULT_ROAD_ROI
    ): PreprocessedTensor {
        val cropLeft = (cropRegion.leftNorm * frame.width).toInt().coerceIn(0, frame.width - 1)
        val cropTop = (cropRegion.topNorm * frame.height).toInt().coerceIn(0, frame.height - 1)
        val cropRight = (cropRegion.rightNorm * frame.width).toInt().coerceIn(cropLeft + 1, frame.width)
        val cropBottom = (cropRegion.bottomNorm * frame.height).toInt().coerceIn(cropTop + 1, frame.height)

        val cropW = (cropRight - cropLeft).coerceAtLeast(1)
        val cropH = (cropBottom - cropTop).coerceAtLeast(1)

        val output = FloatArray(inputWidth * inputHeight * RGB_CHANNELS)
        var outIdx = 0

        for (y in 0 until inputHeight) {
            val srcY = cropTop + ((y + 0.5f) * cropH / inputHeight) - 0.5f
            val y0 = srcY.toInt().coerceIn(cropTop, cropBottom - 1)
            val y1 = (y0 + 1).coerceIn(cropTop, cropBottom - 1)
            val wy = (srcY - y0).coerceIn(0f, 1f)

            for (x in 0 until inputWidth) {
                val srcX = cropLeft + ((x + 0.5f) * cropW / inputWidth) - 0.5f
                val x0 = srcX.toInt().coerceIn(cropLeft, cropRight - 1)
                val x1 = (x0 + 1).coerceIn(cropLeft, cropRight - 1)
                val wx = (srcX - x0).coerceIn(0f, 1f)

                val p00 = frame.argbPixels[y0 * frame.width + x0]
                val p10 = frame.argbPixels[y0 * frame.width + x1]
                val p01 = frame.argbPixels[y1 * frame.width + x0]
                val p11 = frame.argbPixels[y1 * frame.width + x1]

                val r = bilinearChannel(p00, p10, p01, p11, wx, wy, shift = 16)
                val g = bilinearChannel(p00, p10, p01, p11, wx, wy, shift = 8)
                val b = bilinearChannel(p00, p10, p01, p11, wx, wy, shift = 0)

                output[outIdx++] = normalizeChannel(r)
                output[outIdx++] = normalizeChannel(g)
                output[outIdx++] = normalizeChannel(b)
            }
        }

        return PreprocessedTensor(
            width = inputWidth,
            height = inputHeight,
            channels = RGB_CHANNELS,
            floatRgbData = output,
            cropRegion = cropRegion
        )
    }

    fun preprocessBitmap(
        bitmap: Bitmap,
        cropRegion: CropRegion = DEFAULT_ROAD_ROI
    ): PreprocessedTensor {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val buffer = RgbFrameBuffer(bitmap.width, bitmap.height, pixels)
        return preprocessToFloat32Rgb(buffer, cropRegion)
    }

    fun classifyFrame(
        frame: RgbFrameBuffer,
        timestampEpochMs: Long,
        cropRegion: CropRegion = DEFAULT_ROAD_ROI,
        estimatedPosition: GeoPoint? = null,
        estimatedBearingDegrees: Double? = null
    ): ClassificationResult {
        val tensor = preprocessToFloat32Rgb(frame, cropRegion)
        if (!inferenceBackend.isReady) {
            return ClassificationResult(
                status = InferenceStatus.NO_WEIGHTS_LOADED,
                acceptedDetections = emptyList(),
                rejectedLowConfidenceCount = 0,
                modelDescription = inferenceBackend.description
            )
        }

        val rawScores = inferenceBackend.runInference(tensor) ?: return ClassificationResult(
            status = InferenceStatus.NO_WEIGHTS_LOADED,
            acceptedDetections = emptyList(),
            rejectedLowConfidenceCount = 0,
            modelDescription = inferenceBackend.description
        )

        return classifyFromScores(
            rawScores = rawScores,
            timestampEpochMs = timestampEpochMs,
            boundingBox = NormalizedBoundingBox(
                left = cropRegion.leftNorm,
                top = cropRegion.topNorm,
                right = cropRegion.rightNorm,
                bottom = cropRegion.bottomNorm
            ),
            estimatedPosition = estimatedPosition,
            estimatedBearingDegrees = estimatedBearingDegrees
        )
    }

    /**
     * Evalúa un vector de puntuaciones frente al mapa de etiquetas DGT, rechazando
     * estrictamente cualquier detección con confianza < [minConfidenceThreshold] (0.72).
     */
    fun classifyFromScores(
        rawScores: FloatArray,
        timestampEpochMs: Long,
        boundingBox: NormalizedBoundingBox = NormalizedBoundingBox(0.25f, 0.15f, 0.75f, 0.75f),
        estimatedPosition: GeoPoint? = null,
        estimatedBearingDegrees: Double? = null,
        scoresAreLogits: Boolean = false
    ): ClassificationResult {
        val probabilities = if (scoresAreLogits) softmax(rawScores) else rawScores
        val count = minOf(probabilities.size, DGT_LABEL_MAP.size)

        val accepted = mutableListOf<DetectedRoadObject>()
        var rejectedLowConfidence = 0

        for (index in 0 until count) {
            val confidence = probabilities[index].coerceIn(0f, 1f)
            if (confidence <= 0f) continue
            if (confidence < minConfidenceThreshold) {
                rejectedLowConfidence += 1
                continue
            }

            val objectClass = DGT_LABEL_MAP[index]
            accepted += DetectedRoadObject(
                objectClass = objectClass,
                dgtCode = objectClass.dgtCode,
                labelEs = objectClass.labelEs,
                confidence = confidence,
                boundingBox = boundingBox,
                sourceClassification = AiSourceClassification.UNVERIFIED,
                speedLimitKmh = objectClass.speedLimitKmh,
                consecutiveFrames = 1,
                detectedAtEpochMs = timestampEpochMs,
                estimatedPosition = estimatedPosition,
                estimatedBearingDegrees = estimatedBearingDegrees
            )
        }

        val sortedAccepted = accepted.sortedByDescending { it.confidence }
        val status = if (sortedAccepted.isNotEmpty()) {
            InferenceStatus.SUCCESS
        } else {
            InferenceStatus.BELOW_CONFIDENCE_THRESHOLD
        }

        return ClassificationResult(
            status = status,
            acceptedDetections = sortedAccepted,
            rejectedLowConfidenceCount = rejectedLowConfidence,
            modelDescription = inferenceBackend.description
        )
    }

    override fun close() {
        if (inferenceBackend !== UnloadedModelBackend) {
            inferenceBackend.close()
        }
        inferenceBackend = UnloadedModelBackend
    }

    private fun bilinearChannel(
        p00: Int,
        p10: Int,
        p01: Int,
        p11: Int,
        wx: Float,
        wy: Float,
        shift: Int
    ): Float {
        val c00 = ((p00 ushr shift) and 0xFF).toFloat()
        val c10 = ((p10 ushr shift) and 0xFF).toFloat()
        val c01 = ((p01 ushr shift) and 0xFF).toFloat()
        val c11 = ((p11 ushr shift) and 0xFF).toFloat()

        val top = c00 + wx * (c10 - c00)
        val bottom = c01 + wx * (c11 - c01)
        return top + wy * (bottom - top)
    }

    private fun normalizeChannel(value255: Float): Float = when (normalizationMode) {
        NormalizationMode.ZERO_TO_ONE -> (value255 / 255.0f).coerceIn(0f, 1f)
        NormalizationMode.MINUS_ONE_TO_ONE -> ((value255 - 127.5f) / 127.5f).coerceIn(-1f, 1f)
    }

    private fun softmax(logits: FloatArray): FloatArray {
        if (logits.isEmpty()) return FloatArray(0)
        val maxLogit = logits.maxOrNull() ?: 0f
        val exps = FloatArray(logits.size)
        var sum = 0.0
        for (i in logits.indices) {
            val e = exp((logits[i] - maxLogit).toDouble())
            exps[i] = e.toFloat()
            sum += e
        }
        if (sum <= 0.0) return FloatArray(logits.size)
        for (i in exps.indices) {
            exps[i] = (exps[i] / sum).toFloat()
        }
        return exps
    }

    companion object {
        const val MIN_CONFIDENCE_THRESHOLD = 0.72f
        const val DEFAULT_INPUT_WIDTH = 224
        const val DEFAULT_INPUT_HEIGHT = 224
        const val RGB_CHANNELS = 3
        private const val FLOAT_BYTE_SIZE = 4

        const val NO_BUNDLED_WEIGHTS_NOTICE =
            "NO_TRAINED_WEIGHTS_BUNDLED: El repositorio no incluye pesos .tflite binarios entrenados."

        val DEFAULT_ROAD_ROI = CropRegion(
            leftNorm = 0.10f,
            topNorm = 0.05f,
            rightNorm = 0.90f,
            bottomNorm = 0.78f
        )

        val FULL_FRAME_ROI = CropRegion(
            leftNorm = 0.0f,
            topNorm = 0.0f,
            rightNorm = 1.0f,
            bottomNorm = 1.0f
        )

        /**
         * Mapa ordenado de clases DGT y usuarios vulnerables compatible con cabezal softmax/sigmoide.
         */
        val DGT_LABEL_MAP: List<RoadObjectClass> = listOf(
            RoadObjectClass.STOP_R2,
            RoadObjectClass.GIVE_WAY_R1,
            RoadObjectClass.SPEED_LIMIT_30,
            RoadObjectClass.SPEED_LIMIT_40,
            RoadObjectClass.SPEED_LIMIT_50,
            RoadObjectClass.SPEED_LIMIT_60,
            RoadObjectClass.SPEED_LIMIT_70,
            RoadObjectClass.SPEED_LIMIT_80,
            RoadObjectClass.SPEED_LIMIT_90,
            RoadObjectClass.SPEED_LIMIT_100,
            RoadObjectClass.SPEED_LIMIT_110,
            RoadObjectClass.SPEED_LIMIT_120,
            RoadObjectClass.ROADWORKS_P18,
            RoadObjectClass.PEDESTRIAN_CROSSING_P20,
            RoadObjectClass.TRAFFIC_LIGHT_P3,
            RoadObjectClass.PEDESTRIAN,
            RoadObjectClass.CYCLIST,
            RoadObjectClass.STOPPED_VEHICLE
        )

        fun indexOfDgtCode(dgtCode: String): Int = DGT_LABEL_MAP.indexOfFirst { it.dgtCode == dgtCode }
    }
}
