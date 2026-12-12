package com.roadguard.watchdog.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Informe en texto plano para copiar al portapapeles o pegar en un mensaje. */
object ReportBuilder {

    fun build(
        snapshot: SecuritySnapshot,
        trusted: Set<String>,
        alerts: List<Alert>,
        now: Long = System.currentTimeMillis()
    ): String {
        val score = WatchdogEngine.securityScore(snapshot, trusted, now)
        val assessments = WatchdogEngine.evaluate(snapshot)
        val risky = assessments.filter { !it.app.isSystem && it.score > 0 }
        val critical = risky.count { it.score >= 60 }
        val high = risky.count { it.score in 35..59 }
        val trustedCount = trusted.count { it in snapshot.apps }

        val text = StringBuilder()
        text.appendLine("ROADGUARD CENTINELA · INFORME")
        text.appendLine("Fecha: ${dateTime(now)}")
        text.appendLine("Nota: $score/100 (${scoreLabel(score)})")
        text.appendLine(
            "Apps: ${snapshot.apps.size} · con riesgo: ${risky.size} " +
                "($critical graves, $high altas) · de confianza: $trustedCount"
        )
        text.appendLine()

        text.appendLine("AJUSTES")
        text.appendLine("- Accesibilidad: ${describeSet(snapshot.settings.accessibilityServices)}")
        text.appendLine("- Lectores de notificaciones: ${describeSet(snapshot.settings.notificationListeners)}")
        text.appendLine("- Administradores: ${describeSet(snapshot.settings.deviceAdmins)}")
        text.appendLine("- Apps que instalan APKs: ${snapshot.settings.installerApps.size}")
        text.appendLine("- Teclado: ${snapshot.settings.activeKeyboard ?: "—"}")
        text.appendLine("- Pantalla de inicio: ${snapshot.settings.launcherPackage ?: "—"}")
        text.appendLine("- Bloqueo de pantalla: ${if (snapshot.settings.screenLockSecure) "activado" else "SIN BLOQUEO"}")
        text.appendLine("- Parche de seguridad: ${snapshot.settings.securityPatch ?: "—"}")
        text.appendLine("- Verificación de apps: ${if (snapshot.settings.verifierEnabled) "activada" else "DESACTIVADA"}")
        text.appendLine("- Depuración USB: ${if (snapshot.settings.adbEnabled) "activada" else "desactivada"}")
        text.appendLine()

        text.appendLine("APPS CON MÁS RIESGO")
        val top = risky.sortedByDescending { it.score }.take(15)
        if (top.isEmpty()) {
            text.appendLine("- Ninguna")
        } else {
            top.forEachIndexed { index, assessment ->
                val name = assessment.app.label
                text.appendLine("${index + 1}. $name (${assessment.app.packageName}) ${assessment.score}")
                assessment.findings.take(3).forEach { finding ->
                    text.appendLine("   - ${finding.title}")
                }
            }
        }
        text.appendLine()

        text.appendLine("ÚLTIMOS AVISOS")
        if (alerts.isEmpty()) {
            text.appendLine("- Ninguno")
        } else {
            alerts.take(20).forEach { alert ->
                text.appendLine("- [${alert.severity.name}] ${alert.title} — ${alert.detail}")
            }
        }

        return text.toString().trimEnd()
    }

    private fun scoreLabel(score: Int): String = when {
        score >= 75 -> "protección alta"
        score >= 45 -> "protección media"
        else -> "protección baja"
    }

    private fun describeSet(values: Set<String>): String =
        if (values.isEmpty()) "ninguno" else values.joinToString(", ")

    private fun dateTime(timestamp: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))
}
