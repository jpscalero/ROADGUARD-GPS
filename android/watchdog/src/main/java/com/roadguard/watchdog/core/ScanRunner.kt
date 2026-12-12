package com.roadguard.watchdog.core

import android.content.Context

data class ScanResult(
    val snapshot: SecuritySnapshot,
    val freshAlerts: List<Alert>,
    val score: Int,
    val totalAlerts: Int
)

/** Ejecuta una revisión completa y guarda el resultado. Bloqueante: llamar fuera del hilo principal. */
object ScanRunner {

    /** Baja de esta cantidad en la nota se convierte en aviso. */
    private const val SCORE_DROP_THRESHOLD = 5

    fun execute(context: Context): ScanResult {
        val appContext = context.applicationContext
        val snapshot = SecurityScanner.scan(appContext)
        val previous = WatchdogStore.loadSnapshot(appContext)
        val trusted = WatchdogStore.loadTrusted(appContext)
        val score = WatchdogEngine.securityScore(snapshot, trusted)

        val history = WatchdogStore.loadHistory(appContext)
        val lastScore = history.lastOrNull()?.score

        val alerts = WatchdogEngine.diff(previous, snapshot).toMutableList()
        if (lastScore != null && lastScore - score >= SCORE_DROP_THRESHOLD) {
            alerts += Alert(
                id = "scoredrop:${lastScore}_${score}:${snapshot.capturedAt}",
                timestamp = snapshot.capturedAt,
                severity = Severity.HIGH,
                title = "La protección bajó a $score/100",
                detail = "Antes estaba en $lastScore/100. Revisa la pestaña Apps para ver qué cambió."
            )
        }

        // Evita reescribir cientos de KB cada dos minutos si nada cambió.
        if (!snapshot.sameContent(previous)) {
            WatchdogStore.saveSnapshot(appContext, snapshot)
        }
        WatchdogStatus.publishSnapshot(snapshot)
        WatchdogStore.saveHistory(appContext, history + ScorePoint(snapshot.capturedAt, score))

        val stored = WatchdogStore.loadAlerts(appContext)
        val known = stored.map { it.id }.toHashSet()
        val fresh = alerts.filter { it.id !in known }
        if (fresh.isNotEmpty()) {
            WatchdogStore.saveAlerts(appContext, fresh + stored)
        }

        return ScanResult(
            snapshot = snapshot,
            freshAlerts = fresh,
            score = score,
            totalAlerts = stored.size + fresh.size
        )
    }
}
