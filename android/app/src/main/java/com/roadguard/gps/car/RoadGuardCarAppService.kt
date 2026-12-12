package com.roadguard.gps.car

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator
import com.roadguard.core.GeoPoint
import com.roadguard.core.TurnByTurnProgress
import com.roadguard.gps.navigation.NavigationUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Puente reactivo sin acoplamiento de Activity para proyectar el estado de navegación
 * y alertas seguras hacia Android Auto incluso con la pantalla del teléfono apagada.
 */
object CarNavigationStateBridge {
    private val _uiState = MutableStateFlow<NavigationUiState?>(null)
    val uiState: StateFlow<NavigationUiState?> = _uiState.asStateFlow()

    private val _routePolyline = MutableStateFlow<List<GeoPoint>>(emptyList())
    val routePolyline: StateFlow<List<GeoPoint>> = _routePolyline.asStateFlow()

    private val _turnProgress = MutableStateFlow<TurnByTurnProgress?>(null)
    val turnProgress: StateFlow<TurnByTurnProgress?> = _turnProgress.asStateFlow()

    @Volatile
    var onToggleTracking: ((Boolean) -> Unit)? = null

    @Volatile
    var onToggleDemo: ((Boolean) -> Unit)? = null

    fun publish(
        state: NavigationUiState,
        polyline: List<GeoPoint>,
        turnProgress: TurnByTurnProgress?
    ) {
        _uiState.value = state
        _routePolyline.value = polyline
        _turnProgress.value = turnProgress
    }
}

class RoadGuardCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (isDebuggable) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        return RoadGuardCarSession()
    }
}

class RoadGuardCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        return RoadGuardCarNavigationScreen(carContext)
    }
}
