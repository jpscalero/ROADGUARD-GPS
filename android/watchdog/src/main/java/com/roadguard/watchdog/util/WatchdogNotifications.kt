package com.roadguard.watchdog.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.roadguard.watchdog.MainActivity
import com.roadguard.watchdog.core.Alert
import com.roadguard.watchdog.core.Severity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object WatchdogNotifications {

    const val STATUS_ID = 1
    private const val SUMMARY_ID = 2
    private const val TEST_ID = 3
    private const val ALERT_CHANNEL = "watchdog_alerts"
    private const val STATUS_CHANNEL = "watchdog_status"
    private const val ALERT_GROUP = "watchdog_alerts_group"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val alerts = NotificationChannel(
            ALERT_CHANNEL,
            "Alertas de seguridad",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Apps nuevas, permisos nuevos y ajustes peligrosos"
            enableVibration(true)
        }

        val status = NotificationChannel(
            STATUS_CHANNEL,
            "Vigilancia activa",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }

        manager.createNotificationChannel(alerts)
        manager.createNotificationChannel(status)
    }

    fun statusNotification(
        context: Context,
        score: Int,
        lastScanAt: Long,
        alertCount: Int = 0
    ): Notification {
        val text = when {
            score < 0 -> "Iniciando revisión…"
            alertCount > 0 ->
                "Protección $score/100 · $alertCount aviso(s) · ${formatTime(lastScanAt)}"
            else -> "Protección $score/100 · revisado ${formatTime(lastScanAt)}"
        }

        return NotificationCompat.Builder(context, STATUS_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Centinela vigilando")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent(context))
            .build()
    }

    fun postAlerts(context: Context, alerts: List<Alert>) {
        val relevant = alerts.filter {
            it.severity == Severity.CRITICAL || it.severity == Severity.HIGH
        }
        if (relevant.isEmpty()) return

        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return

        ensureChannels(context)

        relevant.take(5).forEach { alert ->
            val builder = NotificationCompat.Builder(context, ALERT_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle(alert.title)
                .setContentText(alert.detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(alert.detail))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setGroup(ALERT_GROUP)
                .setContentIntent(contentIntent(context))

            if (alert.packageName != null) {
                builder.addAction(0, "Ver app", appSettingsIntent(context, alert.packageName))
            }

            try {
                manager.notify(alert.id.hashCode(), builder.build())
            } catch (_: SecurityException) {
                // Sin permiso de notificaciones: el aviso queda guardado en la lista.
            }
        }

        // Si hay varios, Android muestra uno resumido en lugar de una pila suelta.
        if (relevant.size > 1) {
            val summary = NotificationCompat.Builder(context, ALERT_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("${relevant.size} avisos de Centinela")
                .setContentText("Toca para ver la lista completa")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setGroup(ALERT_GROUP)
                .setGroupSummary(true)
                .setContentIntent(contentIntent(context))
                .build()
            try {
                manager.notify(SUMMARY_ID, summary)
            } catch (_: SecurityException) {
                // Sin permiso de notificaciones
            }
        }
    }

    /** Aviso de prueba: sirve para comprobar que MIUI deja sonar a Centinela. */
    fun postTest(context: Context) {
        ensureChannels(context)
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return

        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Prueba de Centinela")
            .setContentText("Si ves este aviso, la vigilancia puede avisarte.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()

        try {
            manager.notify(TEST_ID, notification)
        } catch (_: SecurityException) {
            // Sin permiso de notificaciones
        }
    }

    private fun appSettingsIntent(context: Context, packageName: String): PendingIntent {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return PendingIntent.getActivity(
            context,
            packageName.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatTime(timestamp: Long): String =
        if (timestamp <= 0L) {
            "—"
        } else {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
        }
}
