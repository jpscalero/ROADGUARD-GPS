package com.roadguard.roadai

import com.roadguard.core.GeoPoint
import com.roadguard.core.SpatialMath
import kotlin.math.abs

/**
 * Supresor de detecciones duplicadas y validador de coherencia multi-frame en memoria volátil.
 *
 * Exige al menos [requiredCoherentFrames] (por defecto 3) fotogramas coherentes espacial y
 * temporalmente antes de elevar la confianza y promover una detección a [AiSourceClassification.VISUAL_RECOGNIZED].
 * Una vez emitida, suprime duplicados del mismo objeto dentro de la ventana temporal/espacial.
 */
class FrameDeduplicator(
    private val requiredCoherentFrames: Int = DEFAULT_REQUIRED_COHERENT_FRAMES,
    private val maxFrameGapMs: Long = DEFAULT_MAX_FRAME_GAP_MS,
    private val spatialClusterRadiusMeters: Double = DEFAULT_SPATIAL_CLUSTER_RADIUS_METERS,
    private val duplicateSuppressionWindowMs: Long = DEFAULT_DUPLICATE_SUPPRESSION_WINDOW_MS,
    private val trackExpiryMs: Long = DEFAULT_TRACK_EXPIRY_MS
) {

    data class DeduplicationOutcome(
        val confirmedDetections: List<DetectedRoadObject>,
        val pendingCandidates: List<DetectedRoadObject>,
        val suppressedDuplicatesInFrame: Int,
        val totalSuppressedDuplicates: Long
    )

    private data class CandidateTrack(
        val dgtCode: String,
        var latestDetection: DetectedRoadObject,
        var coherentFrameCount: Int,
        var confidenceSum: Float,
        var lastSeenEpochMs: Long,
        var lastConfirmedEpochMs: Long?,
        var lastConfirmedPosition: GeoPoint?
    )

    private val activeTracks = mutableListOf<CandidateTrack>()
    private var totalSuppressedDuplicates: Long = 0L

    @Synchronized
    fun processFrame(
        rawDetections: List<DetectedRoadObject>,
        frameTimestampEpochMs: Long
    ): DeduplicationOutcome {
        pruneExpiredTracks(frameTimestampEpochMs)

        if (rawDetections.isEmpty()) {
            return DeduplicationOutcome(
                confirmedDetections = emptyList(),
                pendingCandidates = activeTracks.filter { it.coherentFrameCount < requiredCoherentFrames }
                    .map { it.latestDetection.copy(sourceClassification = AiSourceClassification.UNVERIFIED) },
                suppressedDuplicatesInFrame = 0,
                totalSuppressedDuplicates = totalSuppressedDuplicates
            )
        }

        val confirmedNow = mutableListOf<DetectedRoadObject>()
        val pendingNow = mutableListOf<DetectedRoadObject>()
        var suppressedInFrame = 0

        for (raw in rawDetections) {
            val matchingTrack = findMatchingTrack(raw, frameTimestampEpochMs)
            if (matchingTrack == null) {
                val initialPending = raw.copy(
                    sourceClassification = AiSourceClassification.UNVERIFIED,
                    consecutiveFrames = 1,
                    detectedAtEpochMs = frameTimestampEpochMs
                )
                activeTracks += CandidateTrack(
                    dgtCode = raw.dgtCode,
                    latestDetection = initialPending,
                    coherentFrameCount = 1,
                    confidenceSum = raw.confidence,
                    lastSeenEpochMs = frameTimestampEpochMs,
                    lastConfirmedEpochMs = null,
                    lastConfirmedPosition = null
                )
                if (requiredCoherentFrames <= 1) {
                    val promoted = promoteTrack(activeTracks.last(), frameTimestampEpochMs)
                    confirmedNow += promoted
                } else {
                    pendingNow += initialPending
                }
                continue
            }

            val gapMs = frameTimestampEpochMs - matchingTrack.lastSeenEpochMs
            if (gapMs > maxFrameGapMs) {
                // La secuencia temporal se rompió: reiniciar el conteo coherente
                matchingTrack.coherentFrameCount = 1
                matchingTrack.confidenceSum = raw.confidence
            } else {
                matchingTrack.coherentFrameCount += 1
                matchingTrack.confidenceSum += raw.confidence
            }
            matchingTrack.lastSeenEpochMs = frameTimestampEpochMs
            matchingTrack.latestDetection = raw.copy(
                consecutiveFrames = matchingTrack.coherentFrameCount,
                detectedAtEpochMs = frameTimestampEpochMs
            )

            if (matchingTrack.coherentFrameCount < requiredCoherentFrames) {
                pendingNow += matchingTrack.latestDetection.copy(
                    sourceClassification = AiSourceClassification.UNVERIFIED
                )
                continue
            }

            if (isSuppressedDuplicate(matchingTrack, raw, frameTimestampEpochMs)) {
                suppressedInFrame += 1
                totalSuppressedDuplicates += 1L
                continue
            }

            confirmedNow += promoteTrack(matchingTrack, frameTimestampEpochMs)
        }

        return DeduplicationOutcome(
            confirmedDetections = confirmedNow,
            pendingCandidates = pendingNow,
            suppressedDuplicatesInFrame = suppressedInFrame,
            totalSuppressedDuplicates = totalSuppressedDuplicates
        )
    }

    @Synchronized
    fun reset() {
        activeTracks.clear()
        totalSuppressedDuplicates = 0L
    }

    private fun promoteTrack(track: CandidateTrack, nowMs: Long): DetectedRoadObject {
        val avgConfidence = (track.confidenceSum / track.coherentFrameCount.coerceAtLeast(1))
        val multiFrameBonus = ((track.coherentFrameCount - 1) * 0.02f).coerceAtMost(0.06f)
        val elevatedConfidence = (maxOf(track.latestDetection.confidence, avgConfidence) + multiFrameBonus)
            .coerceIn(0f, 0.99f)

        track.lastConfirmedEpochMs = nowMs
        track.lastConfirmedPosition = track.latestDetection.estimatedPosition

        return track.latestDetection.copy(
            confidence = elevatedConfidence,
            sourceClassification = AiSourceClassification.VISUAL_RECOGNIZED,
            consecutiveFrames = track.coherentFrameCount,
            detectedAtEpochMs = nowMs
        )
    }

    private fun isSuppressedDuplicate(
        track: CandidateTrack,
        incoming: DetectedRoadObject,
        nowMs: Long
    ): Boolean {
        val lastConfirmedMs = track.lastConfirmedEpochMs ?: return false
        val elapsedSinceConfirm = nowMs - lastConfirmedMs
        if (elapsedSinceConfirm >= duplicateSuppressionWindowMs) {
            return false
        }
        val prevPos = track.lastConfirmedPosition
        val currPos = incoming.estimatedPosition
        if (prevPos != null && currPos != null) {
            val distance = SpatialMath.haversineMeters(prevPos, currPos)
            return distance <= spatialClusterRadiusMeters * 1.5
        }
        return true
    }

    private fun findMatchingTrack(
        raw: DetectedRoadObject,
        nowMs: Long
    ): CandidateTrack? {
        return activeTracks.firstOrNull { track ->
            if (track.dgtCode != raw.dgtCode) return@firstOrNull false
            if (nowMs - track.lastSeenEpochMs > trackExpiryMs) return@firstOrNull false
            isSpatiallyCoherent(track.latestDetection, raw)
        }
    }

    private fun isSpatiallyCoherent(
        existing: DetectedRoadObject,
        incoming: DetectedRoadObject
    ): Boolean {
        val posA = existing.estimatedPosition
        val posB = incoming.estimatedPosition
        if (posA != null && posB != null) {
            if (SpatialMath.haversineMeters(posA, posB) > spatialClusterRadiusMeters) {
                return false
            }
        }
        val iou = existing.boundingBox.iou(incoming.boundingBox)
        val dx = abs(existing.boundingBox.centerX - incoming.boundingBox.centerX)
        val dy = abs(existing.boundingBox.centerY - incoming.boundingBox.centerY)
        return iou >= MIN_COHERENT_IOU || (dx <= MAX_CENTER_SHIFT_NORM && dy <= MAX_CENTER_SHIFT_NORM)
    }

    private fun pruneExpiredTracks(nowMs: Long) {
        activeTracks.removeAll { track ->
            val referenceMs = maxOf(track.lastSeenEpochMs, track.lastConfirmedEpochMs ?: 0L)
            (nowMs - referenceMs) > trackExpiryMs
        }
    }

    companion object {
        const val DEFAULT_REQUIRED_COHERENT_FRAMES = 3
        const val DEFAULT_MAX_FRAME_GAP_MS = 1_500L
        const val DEFAULT_SPATIAL_CLUSTER_RADIUS_METERS = 35.0
        const val DEFAULT_DUPLICATE_SUPPRESSION_WINDOW_MS = 20_000L
        const val DEFAULT_TRACK_EXPIRY_MS = 30_000L
        private const val MIN_COHERENT_IOU = 0.20f
        private const val MAX_CENTER_SHIFT_NORM = 0.35f
    }
}
