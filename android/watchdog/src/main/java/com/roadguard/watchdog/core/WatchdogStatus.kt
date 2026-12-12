package com.roadguard.watchdog.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado vivo compartido entre el servicio y la interfaz. */
object WatchdogStatus {

    private val _snapshot = MutableStateFlow<SecuritySnapshot?>(null)
    val snapshot: StateFlow<SecuritySnapshot?> = _snapshot.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    fun publishSnapshot(snapshot: SecuritySnapshot) {
        _snapshot.value = snapshot
    }

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
    }
}
