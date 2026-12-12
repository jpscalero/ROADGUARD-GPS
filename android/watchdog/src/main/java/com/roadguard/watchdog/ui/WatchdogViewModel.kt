package com.roadguard.watchdog.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.roadguard.watchdog.core.Alert
import com.roadguard.watchdog.core.ReportBuilder
import com.roadguard.watchdog.core.ScanRunner
import com.roadguard.watchdog.core.ScorePoint
import com.roadguard.watchdog.core.SecuritySnapshot
import com.roadguard.watchdog.core.WatchdogStatus
import com.roadguard.watchdog.core.WatchdogStore
import com.roadguard.watchdog.service.WatchdogService
import com.roadguard.watchdog.util.WatchdogNotifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WatchdogViewModel(application: Application) : AndroidViewModel(application) {

    val snapshot: StateFlow<SecuritySnapshot?> = WatchdogStatus.snapshot
    val running: StateFlow<Boolean> = WatchdogStatus.serviceRunning

    private val _alerts = MutableStateFlow<List<Alert>>(emptyList())
    val alerts: StateFlow<List<Alert>> = _alerts.asStateFlow()

    private val _trusted = MutableStateFlow<Set<String>>(emptySet())
    val trusted: StateFlow<Set<String>> = _trusted.asStateFlow()

    private val _history = MutableStateFlow<List<ScorePoint>>(emptyList())
    val history: StateFlow<List<ScorePoint>> = _history.asStateFlow()

    private val _intervalMinutes = MutableStateFlow(
        WatchdogStore.loadIntervalMinutes(application)
    )
    val intervalMinutes: StateFlow<Int> = _intervalMinutes.asStateFlow()

    private val _alertsSeenAt = MutableStateFlow(
        WatchdogStore.loadAlertsSeenAt(application)
    )
    val alertsSeenAt: StateFlow<Long> = _alertsSeenAt.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _serviceError = MutableStateFlow<String?>(null)
    val serviceError: StateFlow<String?> = _serviceError.asStateFlow()

    init {
        refreshServiceState()
        loadStoredData()
        refresh()
    }

    fun refresh() {
        if (_scanning.value) return
        _scanning.value = true
        val context = getApplication<Application>()

        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { ScanRunner.execute(context) }
                // Una revisión manual también debe avisar, no solo el servicio.
                WatchdogNotifications.postAlerts(context, result.freshAlerts)
                loadStoredData()
            } finally {
                _scanning.value = false
            }
        }
    }

    fun toggleTrust(packageName: String) {
        val next = _trusted.value.let { current ->
            if (packageName in current) current - packageName else current + packageName
        }
        _trusted.value = next
        WatchdogStore.saveTrusted(getApplication(), next)
    }

    fun clearAlerts() {
        WatchdogStore.saveAlerts(getApplication(), emptyList())
        _alerts.value = emptyList()
        markAlertsSeen()
    }

    fun setInterval(minutes: Int) {
        WatchdogStore.saveIntervalMinutes(getApplication(), minutes)
        _intervalMinutes.value = minutes
        // Despierta el bucle: hace una revisión y toma el ritmo nuevo.
        WatchdogService.start(getApplication())
    }

    fun markAlertsSeen() {
        val now = System.currentTimeMillis()
        WatchdogStore.saveAlertsSeenAt(getApplication(), now)
        _alertsSeenAt.value = now
    }

    fun testNotification() {
        WatchdogNotifications.postTest(getApplication())
    }

    fun buildReport(): String {
        val current = WatchdogStatus.snapshot.value
            ?: return "Centinela aún no terminó la primera revisión."
        return ReportBuilder.build(current, _trusted.value, _alerts.value)
    }

    fun startGuard() {
        _serviceError.value = null
        WatchdogService.start(getApplication())
        verifyService(expectedRunning = true)
    }

    fun stopGuard() {
        _serviceError.value = null
        WatchdogService.stop(getApplication())
        verifyService(expectedRunning = false)
    }

    fun refreshServiceState() {
        val context = getApplication<Application>()
        WatchdogStatus.setServiceRunning(WatchdogService.isRunning(context))
    }

    private fun loadStoredData() {
        val context = getApplication<Application>()
        _alerts.value = WatchdogStore.loadAlerts(context)
        _trusted.value = WatchdogStore.loadTrusted(context)
        _history.value = WatchdogStore.loadHistory(context)
    }

    /** Comprueba el estado real un par de segundos después y avisa si no coincide. */
    private fun verifyService(expectedRunning: Boolean) {
        val context = getApplication<Application>()
        viewModelScope.launch {
            delay(VERIFY_DELAY_MS)
            val actual = withContext(Dispatchers.IO) { WatchdogService.isRunning(context) }
            WatchdogStatus.setServiceRunning(actual)

            _serviceError.value = when {
                expectedRunning && !actual ->
                    "No se pudo iniciar la vigilancia. Revisa el permiso de notificaciones y quita la restricción de batería de Centinela."
                !expectedRunning && actual ->
                    "La vigilancia sigue activa. Android puede reiniciarla sola; prueba otra vez."
                else -> null
            }
        }
    }

    private companion object {
        const val VERIFY_DELAY_MS = 2_500L
    }
}
