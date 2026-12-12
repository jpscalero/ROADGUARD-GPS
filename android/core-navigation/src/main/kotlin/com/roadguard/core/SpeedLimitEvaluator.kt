package com.roadguard.core

/**
 * Evalúa la velocidad del vehículo frente al límite vigente aplicando márgenes permitidos
 * (0, 3, 5, 10, 15 km/h) con histéresis anti-parpadeo y prohibición estricta de inventar
 * límites cuando el estado es UNKNOWN (Regla RV-01).
 */
class SpeedLimitEvaluator(
    private val hysteresisKmh: Int = DEFAULT_HYSTERESIS_KMH
) {

    private var wasOverThreshold: Boolean = false
    private var lastThresholdKmh: Int? = null

    fun evaluate(
        currentSpeedKmh: Int,
        limitKmh: Int?,
        limitKind: SpeedLimitKind,
        marginKmh: Int
    ): SpeedEvaluation {
        val safeSpeed = currentSpeedKmh.coerceAtLeast(0)
        val validMargin = sanitizeMarginKmh(marginKmh)

        if (limitKind == SpeedLimitKind.UNKNOWN || limitKmh == null || limitKmh <= 0) {
            reset()
            return SpeedEvaluation(
                currentSpeedKmh = safeSpeed,
                limitKmh = null,
                limitKind = SpeedLimitKind.UNKNOWN,
                excessKmh = null,
                isOverThreshold = false,
                marginKmh = validMargin
            )
        }

        val threshold = limitKmh + validMargin
        if (lastThresholdKmh != null && lastThresholdKmh != threshold) {
            // Si cambia el límite de vía o el margen seleccionado, recalcular estado sin histéresis obsoleta
            wasOverThreshold = false
        }
        lastThresholdKmh = threshold

        val isOver = if (!wasOverThreshold) {
            safeSpeed > threshold
        } else {
            val exitFloor = (threshold - hysteresisKmh).coerceAtLeast(limitKmh)
            safeSpeed > exitFloor
        }
        wasOverThreshold = isOver

        val excess = (safeSpeed - limitKmh).takeIf { it > 0 }
        return SpeedEvaluation(
            currentSpeedKmh = safeSpeed,
            limitKmh = limitKmh,
            limitKind = limitKind,
            excessKmh = excess,
            isOverThreshold = isOver,
            marginKmh = validMargin
        )
    }

    fun reset() {
        wasOverThreshold = false
        lastThresholdKmh = null
    }

    companion object {
        const val DEFAULT_HYSTERESIS_KMH = 2
        val ALLOWED_MARGINS_KMH: List<Int> = listOf(0, 3, 5, 10, 15)

        fun sanitizeMarginKmh(marginKmh: Int): Int {
            if (marginKmh in ALLOWED_MARGINS_KMH) return marginKmh
            return ALLOWED_MARGINS_KMH.minByOrNull { kotlin.math.abs(it - marginKmh) } ?: 5
        }

        /**
         * Resuelve la precedencia normativa española entre candidatos de límite:
         * TEMPORARY > VARIABLE > SPECIFIC > GENERAL > UNKNOWN.
         */
        fun resolveHighestPriorityLimit(
            candidates: List<Pair<Int?, SpeedLimitKind>>
        ): Pair<Int?, SpeedLimitKind> {
            val order = listOf(
                SpeedLimitKind.TEMPORARY,
                SpeedLimitKind.VARIABLE,
                SpeedLimitKind.SPECIFIC,
                SpeedLimitKind.GENERAL
            )
            for (kind in order) {
                val match = candidates.firstOrNull { (limit, k) ->
                    k == kind && limit != null && limit > 0
                }
                if (match != null) return match
            }
            return null to SpeedLimitKind.UNKNOWN
        }
    }
}
