package com.roadguard.watchdog.service

import android.app.ActivityManager
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.roadguard.watchdog.core.ScanResult
import com.roadguard.watchdog.core.ScanRunner
import com.roadguard.watchdog.core.WatchdogStatus
import com.roadguard.watchdog.core.WatchdogStore
import com.roadguard.watchdog.util.WatchdogNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Servicio en primer plano que revisa el teléfono cada dos minutos.
 * No tiene permiso de internet: no puede enviar nada fuera.
 */
class WatchdogService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var scanJob: Job? = null
    private val scanRequests = Channel<Unit>(Channel.CONFLATED)

    /**
     * Android 8+ no entrega PACKAGE_ADDED a los receptores declarados en el manifiesto.
     * Registrado en caliente sí llega, y el servicio ya está vivo cuando ocurre.
     */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scanRequests.trySend(Unit)
        }
    }

    /** Al desbloquear el teléfono, revisa otra vez: es cuando instalan cosas. */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scanRequests.trySend(Unit)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        WatchdogNotifications.ensureChannels(this)
        registerPackageReceiver()
        registerUnlockReceiver()
    }

    private fun registerPackageReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        try {
            ContextCompat.registerReceiver(
                this,
                packageReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
            // Si falla, queda el repaso periódico cada dos minutos.
        }
    }

    private fun registerUnlockReceiver() {
        try {
            ContextCompat.registerReceiver(
                this,
                unlockReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
            // Si falla, queda el repaso periódico cada dos minutos.
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        WatchdogStatus.setServiceRunning(true)
        scanRequests.trySend(Unit)

        if (scanJob == null) {
            scanJob = scope.launch {
                while (isActive) {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            ScanRunner.execute(this@WatchdogService)
                        }
                        publish(result)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        // Un fallo puntual no debe matar la vigilancia.
                    }
                    withTimeoutOrNull(scanIntervalMs()) { scanRequests.receive() }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        WatchdogStatus.setServiceRunning(false)
        try {
            unregisterReceiver(packageReceiver)
        } catch (_: Exception) {
            // Ya estaba dado de baja
        }
        try {
            unregisterReceiver(unlockReceiver)
        } catch (_: Exception) {
            // Ya estaba dado de baja
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun publish(result: ScanResult) {
        WatchdogNotifications.postAlerts(this, result.freshAlerts)
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(
                WatchdogNotifications.STATUS_ID,
                WatchdogNotifications.statusNotification(
                    this,
                    result.score,
                    result.snapshot.capturedAt,
                    result.totalAlerts
                )
            )
        } catch (_: Exception) {
            // El servicio sigue vivo aunque falle el refresco de la notificación.
        }
    }

    private fun startAsForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(
                this,
                WatchdogNotifications.STATUS_ID,
                WatchdogNotifications.statusNotification(this, -1, 0L),
                type
            )
        } catch (_: Exception) {
            stopSelf()
        }
    }

    /** Lee el intervalo guardado en cada vuelta: el usuario puede cambiarlo sin reiniciar. */
    private fun scanIntervalMs(): Long =
        WatchdogStore.loadIntervalMinutes(this).coerceIn(1, 60) * 60_000L

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, WatchdogService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Android puede bloquear el arranque desde segundo plano; otro evento lo reintenta.
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, WatchdogService::class.java))
            } catch (_: Exception) {
                // Ignorado
            }
        }

        /** Consulta real del estado, no una bandera en memoria. */
        fun isRunning(context: Context): Boolean {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            @Suppress("DEPRECATION")
            val services = manager.getRunningServices(Int.MAX_VALUE)
            val className = WatchdogService::class.java.name
            return services.any {
                it.service.className == className && it.service.packageName == context.packageName
            }
        }
    }
}
