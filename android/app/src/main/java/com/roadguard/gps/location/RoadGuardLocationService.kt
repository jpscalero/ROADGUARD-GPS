package com.roadguard.gps.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.roadguard.core.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Servicio en primer plano (FOREGROUND_SERVICE_LOCATION) para adquisición GNSS continua
 * a 1 Hz con recuperación automática ante pérdida de señal en túneles (p. ej. M-30 Calle 30)
 * y notificación discreta de bajo impacto.
 */
class RoadGuardLocationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchdogJob: Job? = null
    private var locationManager: LocationManager? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var lastFixElapsedMs: Long = 0L

    @Volatile
    private var lastValidBearingDegrees: Double? = null

    @Volatile
    private var lastRecoveryAttemptMs: Long = 0L

    @Volatile
    private var recoveryBackoffMs: Long = GNSS_RECOVERY_RETRY_MS

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleNewLocation(location)
        }

        override fun onProviderDisabled(provider: String) {
            markSignalDegraded("Proveedor $provider desactivado")
        }

        override fun onProviderEnabled(provider: String) {
            // El watchdog recupera automáticamente al llegar el primer fix válido
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTrackingAndSelf()
            return START_NOT_STICKY
        }

        if (!hasLocationPermission()) {
            _isRunningFlow.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(
            contentText = "Asistente vial y avisos GPS activos en ruta"
        )
        val startedForeground = startForegroundSafely(notification)
        if (!startedForeground) {
            _isRunningFlow.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunningFlow.value = true
        acquirePartialWakeLock()
        registerLocationProviders(removeExisting = true)
        primeLastKnownLocation()
        startGnssWatchdog()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cleanupResources()
        super.onDestroy()
    }

    private fun startForegroundSafely(notification: Notification): Boolean {
        return try {
            val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationProviders(removeExisting: Boolean = false) {
        val lm = locationManager ?: return
        if (!hasLocationPermission()) return

        // Volver a pedir con el mismo listener actualiza la petición sin cerrar la sesión
        // GNSS. Cerrarla reinicia la adquisición y, con señal débil, impide el primer fix.
        if (removeExisting) {
            try {
                lm.removeUpdates(locationListener)
            } catch (_: SecurityException) {
                return
            }
        }

        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                lm.allProviders.contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }

        for (provider in providers) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    lm.requestLocationUpdates(
                        provider,
                        MIN_UPDATE_INTERVAL_MS,
                        0f,
                        locationListener,
                        Looper.getMainLooper()
                    )
                }
            } catch (_: SecurityException) {
                // Permiso revocado dinámicamente
            } catch (_: IllegalArgumentException) {
                // Proveedor no disponible en dispositivo concreto
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun primeLastKnownLocation() {
        val lm = locationManager ?: return
        if (!hasLocationPermission()) return

        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                lm.allProviders.contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (lm.allProviders.contains(LocationManager.PASSIVE_PROVIDER)) {
                add(LocationManager.PASSIVE_PROVIDER)
            }
        }

        for (provider in providers) {
            try {
                val last = lm.getLastKnownLocation(provider) ?: continue
                if (System.currentTimeMillis() - last.time > LAST_KNOWN_MAX_AGE_MS) continue
                handleNewLocation(last)
                if (_telemetryFlow.value != null) return
            } catch (_: SecurityException) {
                return
            } catch (_: IllegalArgumentException) {
                // Proveedor no disponible en este dispositivo
            }
        }
    }

    private fun handleNewLocation(location: Location) {
        val speedKmh = if (location.hasSpeed()) {
            (location.speed * 3.6f).roundToInt().coerceAtLeast(0)
        } else {
            0
        }

        // Descartar saltos físicos imposibles por multipath severo
        if (speedKmh > MAX_PLAUSIBLE_SPEED_KMH) return

        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        val currentFix = _telemetryFlow.value
        val currentAccuracy = currentFix?.accuracyMeters
        val maxAccuracy = if (currentFix == null) MAX_INITIAL_ACCURACY_METERS else MAX_ACCEPTABLE_ACCURACY_METERS
        if (accuracy != null) {
            if (accuracy > maxAccuracy) {
                markSignalDegraded("Precisión GNSS baja (${accuracy.roundToInt()} m)")
                return
            }
            // El proveedor fused/red puede devolver cientos de metros mientras el GPS ya
            // es preciso: un fix peor no debe reemplazar al bueno ni mover el marcador.
            if (currentAccuracy != null &&
                accuracy > currentAccuracy + ACCURACY_DOWNGRADE_TOLERANCE_METERS
            ) {
                return
            }
        }

        val bearing = if (location.hasBearing() && speedKmh >= MIN_SPEED_FOR_BEARING_KMH) {
            location.bearing.toDouble().also { lastValidBearingDegrees = it }
        } else {
            lastValidBearingDegrees
        }

        lastFixElapsedMs = SystemClock.elapsedRealtime()
        recoveryBackoffMs = GNSS_RECOVERY_RETRY_MS
        val wasLost = _telemetryFlow.value?.isSignalLost == true

        _telemetryFlow.value = GnssTelemetry(
            point = GeoPoint(
                lat = location.latitude,
                lon = location.longitude,
                altitudeMeters = if (location.hasAltitude()) location.altitude else null
            ),
            speedKmh = speedKmh,
            bearingDegrees = bearing,
            accuracyMeters = accuracy,
            isSignalLost = false,
            timestampMs = System.currentTimeMillis()
        )

        if (wasLost) {
            updateNotification("Señal GPS recuperada · $speedKmh km/h")
        }
    }

    private fun startGnssWatchdog() {
        watchdogJob?.cancel()
        lastFixElapsedMs = SystemClock.elapsedRealtime()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(WATCHDOG_POLL_MS)
                val nowElapsed = SystemClock.elapsedRealtime()
                val elapsedSinceFix = nowElapsed - lastFixElapsedMs

                if (elapsedSinceFix > GNSS_LOSS_TIMEOUT_MS) {
                    val current = _telemetryFlow.value
                    if (current != null && !current.isSignalLost) {
                        _telemetryFlow.value = current.copy(
                            isSignalLost = true,
                            timestampMs = System.currentTimeMillis()
                        )
                        updateNotification("Señal GPS limitada (túnel o cobertura baja)")
                    }
                    if (elapsedSinceFix > recoveryBackoffMs &&
                        nowElapsed - lastRecoveryAttemptMs > recoveryBackoffMs
                    ) {
                        lastRecoveryAttemptMs = nowElapsed
                        registerLocationProviders(removeExisting = false)
                        recoveryBackoffMs = (recoveryBackoffMs * 2)
                            .coerceAtMost(GNSS_RECOVERY_MAX_BACKOFF_MS)
                    }
                }
            }
        }
    }

    private fun markSignalDegraded(reason: String) {
        val current = _telemetryFlow.value ?: return
        if (!current.isSignalLost) {
            _telemetryFlow.value = current.copy(
                isSignalLost = true,
                timestampMs = System.currentTimeMillis()
            )
            updateNotification(reason)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Navegación y alertas ROADGUARD",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene el GPS y los avisos de seguridad vial activos en segundo plano"
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            10,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, RoadGuardLocationService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("ROADGUARD GPS activo")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(contentPendingIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Detener",
                stopPendingIntent
            )
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun updateNotification(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun acquirePartialWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "RoadGuardGPS::LocationWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_WAKELOCK_MS)
        }
    }

    private fun stopTrackingAndSelf() {
        cleanupResources()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupResources() {
        watchdogJob?.cancel()
        watchdogJob = null
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (_: SecurityException) {
            // Ignorado al liberar
        }
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: RuntimeException) {
            // Ignorado si ya expiró
        }
        _isRunningFlow.value = false
        serviceScope.cancel()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    data class GnssTelemetry(
        val point: GeoPoint,
        val speedKmh: Int,
        val bearingDegrees: Double?,
        val accuracyMeters: Float?,
        val isSignalLost: Boolean,
        val timestampMs: Long
    )

    companion object {
        const val ACTION_START = "com.roadguard.gps.action.START_TRACKING"
        const val ACTION_STOP = "com.roadguard.gps.action.STOP_TRACKING"
        const val CHANNEL_ID = "roadguard_navigation_channel"
        const val NOTIFICATION_ID = 1001

        private const val MIN_UPDATE_INTERVAL_MS = 1000L
        private const val WATCHDOG_POLL_MS = 2000L
        private const val GNSS_LOSS_TIMEOUT_MS = 8000L
        private const val GNSS_RECOVERY_RETRY_MS = 60_000L
        private const val GNSS_RECOVERY_MAX_BACKOFF_MS = 5 * 60 * 1000L
        private const val MAX_WAKELOCK_MS = 4 * 60 * 60 * 1000L
        private const val MAX_PLAUSIBLE_SPEED_KMH = 240
        private const val MAX_ACCEPTABLE_ACCURACY_METERS = 75f
        private const val MAX_INITIAL_ACCURACY_METERS = 3000f
        private const val ACCURACY_DOWNGRADE_TOLERANCE_METERS = 20f
        private const val LAST_KNOWN_MAX_AGE_MS = 10 * 60 * 1000L
        private const val MIN_SPEED_FOR_BEARING_KMH = 8

        private val _telemetryFlow = MutableStateFlow<GnssTelemetry?>(null)
        val telemetryFlow: StateFlow<GnssTelemetry?> = _telemetryFlow.asStateFlow()

        private val _isRunningFlow = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, RoadGuardLocationService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RoadGuardLocationService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
