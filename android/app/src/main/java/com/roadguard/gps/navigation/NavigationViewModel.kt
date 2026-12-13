package com.roadguard.gps.navigation

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.roadguard.core.ActiveAlert
import com.roadguard.core.AlertFilterEngine
import com.roadguard.core.AlertPreferences
import com.roadguard.core.AlertPriority
import com.roadguard.core.AudioOutputMode
import com.roadguard.core.BillingPeriod
import com.roadguard.core.EnforcementCategory
import com.roadguard.core.EntitlementPolicy
import com.roadguard.core.FeatureKey
import com.roadguard.core.GeoCountry
import com.roadguard.core.GeoPoint
import com.roadguard.core.ManeuverType
import com.roadguard.core.Obd2ReadOnlyParser
import com.roadguard.core.PredictEvent
import com.roadguard.core.PredictEventKind
import com.roadguard.core.RoadElement
import com.roadguard.core.RoadGuardPredictEngine
import com.roadguard.core.RoadSegmentHint
import com.roadguard.core.RouteStep
import com.roadguard.core.SignCategory
import com.roadguard.core.SpatialMath
import com.roadguard.core.SpeedEvaluation
import com.roadguard.core.SpeedLimitEvaluator
import com.roadguard.core.SpeedLimitKind
import com.roadguard.core.SubscriptionCatalog
import com.roadguard.core.SubscriptionTier
import com.roadguard.core.TurnByTurnProgress
import com.roadguard.core.TurnByTurnTracker
import com.roadguard.core.VehicleProfile
import com.roadguard.core.VehicleType
import com.roadguard.core.VerificationState
import com.roadguard.core.ZbeBadge
import com.roadguard.gps.BuildConfig
import com.roadguard.gps.audio.VoiceAlertEngine
import com.roadguard.gps.billing.BillingActionOutcome
import com.roadguard.gps.billing.BillingUiState
import com.roadguard.gps.billing.RoadGuardBillingManager
import com.roadguard.gps.car.CarNavigationStateBridge
import com.roadguard.gps.data.FavoritesRepository
import com.roadguard.gps.data.OfflineRegionPackage
import com.roadguard.gps.data.OfflineRegionsRepository
import com.roadguard.gps.data.RoadGuardApiClient
import com.roadguard.gps.data.RoadGuardSettingsRepository
import com.roadguard.gps.data.RouteManeuver
import com.roadguard.gps.data.RouteSpeedLimitPoint
import com.roadguard.gps.location.RoadGuardLocationService
import com.roadguard.gps.obd.Obd2ReadOnlyService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.ceil
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt

typealias FavoritePlace = com.roadguard.gps.data.FavoritePlace

data class SearchPlaceResult(
    val id: String,
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double
)

data class RouteComparisonOption(
    val id: String,
    val label: String,
    val isSelected: Boolean,
    val mapQualityLabel: String,
    val distanceMeters: Int,
    val durationMinutes: Int,
    val hasTolls: Boolean,
    val tollInfo: String,
    val trafficSummary: String,
    val roadworksCount: Int,
    val turnsCount: Int?,
    val mergesCount: Int?,
    val estimatedConsumptionLabel: String,
    val urbanPercent: Int,
    val motorwayPercent: Int,
    val hasRoadTypeBreakdown: Boolean = true,
    val speedLimitPoints: List<RouteSpeedLimitPoint> = emptyList(),
    val polyline: List<GeoPoint> = emptyList(),
    val maneuvers: List<RouteManeuver> = emptyList(),
    val profileMode: String = ""
)

data class PredictHazardItem(
    val id: String,
    val kind: PredictEventKind,
    val title: String,
    val messageEs: String,
    val verificationState: VerificationState,
    val contextLabel: String,
    val confidencePercent: Int,
    val distanceAheadMeters: Int
)

data class CommunityReportUi(
    val id: String,
    val category: String,
    val verificationState: VerificationState,
    val roadName: String,
    val description: String,
    val distanceMeters: Int,
    val ageLabel: String,
    val confirmationsCount: Int
)

data class ServicePoiItem(
    val id: String,
    val name: String,
    val category: String,
    val addressOrRoad: String,
    val distanceMeters: Int
)

data class RoadStatsSummary(
    val totalDistanceKm: Double = 0.0,
    val totalTrips: Int = 0,
    val totalDrivingMinutes: Int = 0,
    val urbanKm: Double = 0.0,
    val conventionalKm: Double = 0.0,
    val highwayKm: Double = 0.0
)

data class OfflineRegionUi(
    val id: String,
    val name: String,
    val sizeMb: Int,
    val version: String,
    val sha256Verified: Boolean,
    val sha256Prefix: String,
    val isDownloading: Boolean = false,
    val progressPercent: Int = 0,
    val isDownloaded: Boolean = false
)

data class NavigationUiState(
    val currentSpeedKmh: Int = 0,
    val speedEvaluation: SpeedEvaluation,
    val currentRoadName: String = "Vía sin identificar",
    val nextManeuverText: String = "Sin ruta activa",
    val nextManeuverType: ManeuverType? = null,
    val nextManeuverDistanceMeters: Int? = null,
    val remainingDistanceMeters: Int? = null,
    val etaMinutes: Int? = null,
    val currentBearingDegrees: Double? = null,
    val gpsAccuracyMeters: Float? = null,
    val isGpsSignalLost: Boolean = false,
    val hasLocationFix: Boolean = false,
    val isOnline: Boolean = true,
    val activeAlerts: List<ActiveAlert> = emptyList(),
    val nextRadarAlert: ActiveAlert? = null,
    val nextSignAlert: ActiveAlert? = null,
    val preferences: AlertPreferences = AlertPreferences(),
    val geoCountry: GeoCountry = GeoCountry.ES,
    val isBackgroundServiceRunning: Boolean = false,
    val isDemoSimulationActive: Boolean = false
)

class NavigationViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = RoadGuardSettingsRepository(application)
    private val favoritesRepository = FavoritesRepository(application)
    private val offlineRegionsRepository = OfflineRegionsRepository(application)
    private val apiClient = RoadGuardApiClient()
    private val voiceEngine = VoiceAlertEngine(application)
    private val obd2Service = Obd2ReadOnlyService(application)

    private val alertFilterEngine = AlertFilterEngine()
    private val speedEvaluator = SpeedLimitEvaluator()
    private val predictEngine = RoadGuardPredictEngine()
    private val turnTracker = TurnByTurnTracker()

    private val localUserId = "driver-local-device"

    private val _uiState = MutableStateFlow(
        NavigationUiState(
            speedEvaluation = SpeedEvaluation(
                currentSpeedKmh = 0,
                limitKmh = null,
                limitKind = SpeedLimitKind.UNKNOWN,
                excessKmh = null,
                isOverThreshold = false,
                marginKmh = 5
            )
        )
    )
    val uiState: StateFlow<NavigationUiState> = _uiState.asStateFlow()

    private val _currentPosition = MutableStateFlow(DEFAULT_MADRID_CENTER)
    val currentPosition: StateFlow<GeoPoint> = _currentPosition.asStateFlow()

    private val _routePolyline = MutableStateFlow<List<GeoPoint>>(emptyList())
    val routePolyline: StateFlow<List<GeoPoint>> = _routePolyline.asStateFlow()

    private val _catalogElements = MutableStateFlow<List<RoadElement>>(emptyList())
    val catalogElements: StateFlow<List<RoadElement>> = _catalogElements.asStateFlow()

    private val _audioOutputMode = MutableStateFlow(AudioOutputMode.AUTO_A2DP)
    val audioOutputMode: StateFlow<AudioOutputMode> = _audioOutputMode.asStateFlow()

    // Estados compartidos con UI Compose (Fases 2, 3, 4, 5 y 6)
    private val _searchResults = MutableStateFlow<List<SearchPlaceResult>>(emptyList())
    val searchResults: StateFlow<List<SearchPlaceResult>> = _searchResults.asStateFlow()

    private val _routes = MutableStateFlow<List<RouteComparisonOption>>(emptyList())
    val routes: StateFlow<List<RouteComparisonOption>> = _routes.asStateFlow()

    private val _favorites = MutableStateFlow<List<FavoritePlace>>(emptyList())
    val favorites: StateFlow<List<FavoritePlace>> = _favorites.asStateFlow()

    private val _predictEvents = MutableStateFlow<List<PredictHazardItem>>(emptyList())
    val predictEvents: StateFlow<List<PredictHazardItem>> = _predictEvents.asStateFlow()

    private val _nearbyServices = MutableStateFlow<List<ServicePoiItem>>(emptyList())
    val nearbyServices: StateFlow<List<ServicePoiItem>> = _nearbyServices.asStateFlow()

    private val _vehicles = MutableStateFlow(RoadGuardSettingsRepository.DEFAULT_VEHICLES)
    val vehicles: StateFlow<List<VehicleProfile>> = _vehicles.asStateFlow()

    private val _activeVehicleId = MutableStateFlow(RoadGuardSettingsRepository.DEFAULT_VEHICLES.first().id)
    val activeVehicleId: StateFlow<String> = _activeVehicleId.asStateFlow()

    private val _offlineRegions = MutableStateFlow(
        OfflineRegionsRepository.DEFAULT_SPAIN_REGIONS.map { it.toUi() }
    )
    val offlineRegions: StateFlow<List<OfflineRegionUi>> = _offlineRegions.asStateFlow()

    private val _statsSummary = MutableStateFlow(RoadStatsSummary())
    val statsSummary: StateFlow<RoadStatsSummary> = _statsSummary.asStateFlow()

    private val _subscriptionTier = MutableStateFlow(SubscriptionTier.FREE)
    val subscriptionTier: StateFlow<SubscriptionTier> = _subscriptionTier.asStateFlow()

    private val _selectedBillingPeriod = MutableStateFlow(BillingPeriod.NONE)
    val selectedBillingPeriod: StateFlow<BillingPeriod> = _selectedBillingPeriod.asStateFlow()

    private val _subscriptionNotice = MutableStateFlow<String?>(null)
    val subscriptionNotice: StateFlow<String?> = _subscriptionNotice.asStateFlow()

    private val billingManager = RoadGuardBillingManager(
        context = application,
        onVerifiedEntitlementChanged = { verifiedTier, verifiedPeriod, purchaseToken, sourceNoteEs ->
            applyAndSyncSubscription(
                tier = verifiedTier,
                period = verifiedPeriod,
                syncBackend = true,
                purchaseToken = purchaseToken,
                noticeEs = sourceNoteEs.takeIf { it.isNotBlank() }
            )
        },
        onPurchaseNotice = { notice ->
            _subscriptionNotice.value = notice
        }
    )
    val billingState: StateFlow<BillingUiState> = billingManager.billingState

    private val _communityReports = MutableStateFlow<List<CommunityReportUi>>(emptyList())
    val communityReports: StateFlow<List<CommunityReportUi>> = _communityReports.asStateFlow()

    private val _roadAiSummary = MutableStateFlow("Estado sensor local: en espera · Temperatura SoC normal · 0 bytes de vídeo almacenados")
    val roadAiSummary: StateFlow<String> = _roadAiSummary.asStateFlow()

    private val _turnByTurnProgress = MutableStateFlow<TurnByTurnProgress?>(null)
    val turnByTurnProgress: StateFlow<TurnByTurnProgress?> = _turnByTurnProgress.asStateFlow()

    val obd2Telemetry: StateFlow<Obd2ReadOnlyParser.Obd2TelemetryState> = obd2Service.telemetryFlow

    private val downloadingRegionIds = MutableStateFlow<Map<String, Int>>(emptyMap())
    private var demoJob: Job? = null
    private var lastSyncedPoint: GeoPoint? = null
    private var lastDestinationPoint: GeoPoint? = null
    private var lastDestinationLabel: String? = null
    private var selectedRouteProfileMode: String? = null
    private var activeRouteSpeedLimits: List<RouteSpeedLimitPoint> = emptyList()
    private var activeRouteAverageSpeedKmh: Double = 0.0
    private var activeRouteSteps: List<RouteStep> = emptyList()
    private var activeAnalysisPolyline: List<GeoPoint> = emptyList()
    private var lastSpokenManeuverStep: Int = -1
    private var lastSpokenManeuverMilestone: Int = Int.MAX_VALUE

    init {
        CarNavigationStateBridge.onToggleTracking = ::toggleBackgroundTracking
        CarNavigationStateBridge.onToggleDemo = ::toggleDemoSimulation

        observeSettingsAndRepositories()
        observeLocationService()
        observeObd2Telemetry()
        loadInitialCatalog()
        billingManager.startConnection()
    }

    fun updatePreferences(transform: (AlertPreferences) -> AlertPreferences) {
        viewModelScope.launch {
            val tier = _subscriptionTier.value
            val updated = settingsRepository.updatePreferences { current ->
                val rawUpdated = transform(current)
                rawUpdated.copy(
                    enabledCategories = EntitlementPolicy.enforceSafetyBaseline(
                        tier = tier,
                        selectedCategories = rawUpdated.enabledCategories
                    )
                )
            }
            _uiState.update { it.copy(preferences = updated) }
            reEvaluateCurrentPosition(
                position = _currentPosition.value,
                bearing = null,
                speedKmh = _uiState.value.currentSpeedKmh,
                limitKmh = _uiState.value.speedEvaluation.limitKmh,
                limitKind = _uiState.value.speedEvaluation.limitKind
            )
        }
    }

    fun setAudioOutputMode(mode: AudioOutputMode) {
        _audioOutputMode.value = mode
        voiceEngine.setAudioOutputMode(mode)
        viewModelScope.launch {
            settingsRepository.updateAudioOutputMode(mode)
        }
    }

    fun testVoiceAlert() {
        voiceEngine.speakTestPhrase(_audioOutputMode.value)
    }

    fun setGeoCountry(country: GeoCountry) {
        _uiState.update { it.copy(geoCountry = country) }
        reEvaluateCurrentPosition(
            position = _currentPosition.value,
            bearing = null,
            speedKmh = _uiState.value.currentSpeedKmh,
            limitKmh = _uiState.value.speedEvaluation.limitKmh,
            limitKind = _uiState.value.speedEvaluation.limitKind
        )
    }

    fun toggleBackgroundTracking(enable: Boolean) {
        val ctx = getApplication<Application>()
        if (enable) {
            RoadGuardLocationService.start(ctx)
        } else {
            RoadGuardLocationService.stop(ctx)
        }
    }

    fun toggleDemoSimulation(enable: Boolean) {
        if (enable) {
            startDemoSimulation()
        } else {
            stopDemoSimulation()
        }
    }

    fun requestGdprExportSummary(): String {
        return runBlocking(Dispatchers.IO) {
            settingsRepository.buildGdprExportSummary()
        }
    }

    fun clearLocalHistory() {
        viewModelScope.launch {
            settingsRepository.clearLocalHistory()
            favoritesRepository.clearAllHistory()
            alertFilterEngine.clearCooldowns()
            _statsSummary.value = RoadStatsSummary()
            _uiState.update {
                it.copy(
                    activeAlerts = emptyList(),
                    nextRadarAlert = null,
                    nextSignAlert = null
                )
            }
            publishToCarBridge()
        }
    }

    fun searchPlaces(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            val pos = _currentPosition.value
            when (val res = apiClient.searchPlaces(trimmed, pos.lat, pos.lon)) {
                is RoadGuardApiClient.ApiResult.Success -> {
                    _searchResults.value = res.data.map {
                        SearchPlaceResult(
                            id = it.id,
                            name = it.name,
                            subtitle = it.address.ifBlank { it.sourceLabel },
                            latitude = it.position.lat,
                            longitude = it.position.lon
                        )
                    }
                }
                is RoadGuardApiClient.ApiResult.Error -> {
                    val qLower = trimmed.lowercase(Locale.ROOT)
                    _searchResults.value = _favorites.value
                        .filter {
                            it.name.lowercase(Locale.ROOT).contains(qLower) ||
                                it.address.lowercase(Locale.ROOT).contains(qLower)
                        }
                        .map {
                            SearchPlaceResult(
                                id = it.id,
                                name = it.name,
                                subtitle = it.address.ifBlank { "Favorito guardado" },
                                latitude = it.latitude,
                                longitude = it.longitude
                            )
                        }
                }
            }
        }
    }

    fun compareRoutesTo(lat: Double, lon: Double, label: String) {
        compareRoutesTo(lat, lon, label, preserveSelection = false)
    }

    private fun compareRoutesTo(
        lat: Double,
        lon: Double,
        label: String,
        preserveSelection: Boolean
    ) {
        if (!_uiState.value.hasLocationFix || _uiState.value.isGpsSignalLost ||
            !_uiState.value.isBackgroundServiceRunning
        ) return
        val origin = _currentPosition.value
        val destination = GeoPoint(lat, lon)
        lastDestinationPoint = destination
        lastDestinationLabel = label

        viewModelScope.launch {
            favoritesRepository.recordRecentDestinationIfConsented(label, lat, lon)
            val activeVehicle = _vehicles.value.firstOrNull { it.id == _activeVehicleId.value }
            val effectiveVehicle = if (hasEntitlement(FeatureKey.VEHICLE_RESTRICTIONS_ZBE)) {
                activeVehicle
            } else {
                activeVehicle?.takeUnless { it.requiresHeavyOrZbeEntitlement() }
            }
            val canCompareMultiRoute = hasEntitlement(FeatureKey.MULTI_ROUTE_COMPARISON)

            val allCompared = when (val res = apiClient.compareRoutes(origin, destination, effectiveVehicle)) {
                is RoadGuardApiClient.ApiResult.Success -> res.data.mapIndexed { idx, r ->
                    val km = r.distanceMeters / 1000.0
                    val consL = effectiveVehicle?.consumptionLPer100Km
                    val estLabel = if (consL != null) {
                        val lit = (km * consL) / 100.0
                        String.format(Locale.US, "~%.1f L (orientativo)", lit).replace('.', ',')
                    } else {
                        "Sin consumo combustible"
                    }
                    val breakdown = r.roadTypeBreakdown
                    val breakdownTotal = (breakdown?.urbanMeters ?: 0) +
                        (breakdown?.motorwayMeters ?: 0) +
                        (breakdown?.interurbanMeters ?: 0)
                    val urbanPct = if (breakdownTotal > 0) {
                        ((breakdown?.urbanMeters ?: 0) * 100 / breakdownTotal)
                    } else {
                        0
                    }
                    val motorwayPct = if (breakdownTotal > 0) {
                        ((breakdown?.motorwayMeters ?: 0) * 100 / breakdownTotal)
                    } else {
                        0
                    }
                    val routePolyline = if (
                        r.polyline.isNotEmpty() &&
                        SpatialMath.haversineMeters(origin, r.polyline.first()) > 20.0
                    ) {
                        listOf(origin) + r.polyline
                    } else {
                        r.polyline
                    }
                    RouteComparisonOption(
                        id = r.id,
                        label = r.labelEs,
                        isSelected = idx == 0,
                        mapQualityLabel = r.mapQuality ?: "OSM en vivo",
                        distanceMeters = r.distanceMeters,
                        durationMinutes = (r.durationSeconds / 60).coerceAtLeast(1),
                        hasTolls = r.estimatedCostEur != null && r.estimatedCostEur > 0.0,
                        tollInfo = r.tollInfoEs
                            ?: r.estimatedCostEur?.let { String.format(Locale.US, "%.2f € est.", it) }
                            ?: if (r.profileMode == "NO_TOLLS") "Sin peajes" else "Peajes no verificados",
                        trafficSummary = r.trafficSummaryEs ?: "Sin datos en vivo",
                        roadworksCount = r.warningsEs.count { it.contains("obra", ignoreCase = true) },
                        turnsCount = r.turnsCount,
                        mergesCount = r.mergesCount,
                        estimatedConsumptionLabel = estLabel,
                        urbanPercent = urbanPct,
                        motorwayPercent = motorwayPct,
                        hasRoadTypeBreakdown = breakdownTotal > 0,
                        speedLimitPoints = r.speedLimitPoints,
                        polyline = routePolyline,
                        maneuvers = r.maneuvers,
                        profileMode = r.profileMode
                    )
                }
                is RoadGuardApiClient.ApiResult.Error -> buildOfflineEstimatedRoutes(origin, destination, label, effectiveVehicle)
            }

            val compared = if (canCompareMultiRoute) {
                allCompared
            } else {
                val core = allCompared.firstOrNull()?.let { primary ->
                    listOf(
                        primary.copy(
                            label = "${primary.label} (Ruta núcleo FREE)",
                            isSelected = true
                        )
                    )
                } ?: emptyList()
                if (!preserveSelection && allCompared.size > 1) {
                    _subscriptionNotice.value =
                        "Plan Gratis (FREE): mostrando 1 ruta núcleo. El comparador multi-ruta avanzado está disponible en Premium."
                }
                core
            }

            val chosen = if (preserveSelection) {
                compared.firstOrNull { it.profileMode == selectedRouteProfileMode }
                    ?: compared.firstOrNull()
            } else {
                compared.firstOrNull()
            }
            if (chosen != null) {
                _routes.value = compared.map { it.copy(isSelected = it.id == chosen.id) }
                applySelectedRoute(chosen)
            } else {
                _routes.value = compared
            }
        }
    }

    fun selectRoute(routeId: String) {
        val updated = _routes.value.map { it.copy(isSelected = it.id == routeId) }
        _routes.value = updated
        val chosen = updated.firstOrNull { it.id == routeId } ?: return
        applySelectedRoute(chosen)
    }

    fun clearActiveRoute() {
        if (demoJob != null) {
            stopDemoSimulation()
        }
        _routePolyline.value = emptyList()
        _turnByTurnProgress.value = null
        _predictEvents.value = emptyList()
        activeRouteSteps = emptyList()
        activeAnalysisPolyline = emptyList()
        activeRouteSpeedLimits = emptyList()
        activeRouteAverageSpeedKmh = 0.0
        lastSpokenManeuverStep = -1
        lastSpokenManeuverMilestone = Int.MAX_VALUE
        lastDestinationPoint = null
        lastDestinationLabel = null
        selectedRouteProfileMode = null
        turnTracker.resetRecalculateTimer()
        _routes.value = emptyList()
        _uiState.update {
            it.copy(
                currentRoadName = "Vía sin identificar",
                nextManeuverText = "Sin ruta activa",
                nextManeuverType = null,
                nextManeuverDistanceMeters = null,
                remainingDistanceMeters = null,
                etaMinutes = null,
                currentBearingDegrees = null,
                activeAlerts = emptyList(),
                nextRadarAlert = null,
                nextSignAlert = null
            )
        }
        publishToCarBridge()
    }

    private fun applySelectedRoute(route: RouteComparisonOption) {
        selectedRouteProfileMode = route.profileMode
        activeRouteSpeedLimits = route.speedLimitPoints
        activeRouteAverageSpeedKmh = if (route.durationMinutes > 0) {
            (route.distanceMeters / 1000.0) / (route.durationMinutes / 60.0)
        } else {
            0.0
        }
        activeRouteSteps = buildRouteSteps(route.maneuvers)
        activeAnalysisPolyline = simplifyForAnalysis(route.polyline)
        lastSpokenManeuverStep = -1
        lastSpokenManeuverMilestone = Int.MAX_VALUE
        _routePolyline.value = route.polyline
        val progress = turnTracker.evaluateProgress(
            position = _currentPosition.value,
            speedKmh = _uiState.value.currentSpeedKmh,
            polyline = route.polyline,
            steps = activeRouteSteps
        )
        _turnByTurnProgress.value = progress

        _uiState.update {
            it.copy(
                currentRoadName = progress.currentRoadName,
                nextManeuverText = progress.nextManeuverText,
                nextManeuverType = progress.activeStep?.maneuverType,
                nextManeuverDistanceMeters = progress.nextManeuverDistanceMeters,
                remainingDistanceMeters = route.distanceMeters,
                etaMinutes = route.durationMinutes
            )
        }
        reEvaluateCurrentPosition(
            position = _currentPosition.value,
            bearing = null,
            speedKmh = _uiState.value.currentSpeedKmh,
            limitKmh = _uiState.value.speedEvaluation.limitKmh,
            limitKind = _uiState.value.speedEvaluation.limitKind
        )
    }

    fun saveFavorite(label: String, lat: Double, lon: Double) {
        viewModelScope.launch {
            val saved = favoritesRepository.saveFavorite(label, lat, lon)
            apiClient.saveRemoteFavorite(localUserId, saved)
        }
    }

    fun removeFavorite(id: String) {
        viewModelScope.launch {
            favoritesRepository.removeFavorite(id)
        }
    }

    fun submitCommunityReport(category: String, note: String) {
        val rawNote = note.trim()
        val backendCategory = mapDisplayCategoryToBackend(category)

        // Blindaje normativo en cliente: únicamente categorías viales seguras permitidas
        if (backendCategory !in ALLOWED_COMMUNITY_REPORT_CATEGORIES || hasForbiddenSafetyNote(rawNote)) {
            return
        }

        val pos = _currentPosition.value
        val idemKey = "idem-${UUID.randomUUID()}"
        viewModelScope.launch {
            when (
                val res = apiClient.submitCommunityReport(
                    userId = localUserId,
                    category = backendCategory,
                    lat = pos.lat,
                    lon = pos.lon,
                    bearingDeg = null,
                    noteEs = rawNote.ifBlank { category },
                    idempotencyKey = idemKey
                )
            ) {
                is RoadGuardApiClient.ApiResult.Success -> {
                    val item = CommunityReportUi(
                        id = res.data.id,
                        category = category,
                        verificationState = VerificationState.PENDING,
                        roadName = _uiState.value.currentRoadName,
                        description = rawNote.ifBlank { "Aviso enviado por comunidad" },
                        distanceMeters = 120,
                        ageLabel = "Hace unos segundos",
                        confirmationsCount = 1
                    )
                    _communityReports.update { listOf(item) + it }
                }
                is RoadGuardApiClient.ApiResult.Error -> {
                    val localItem = CommunityReportUi(
                        id = "local-rep-${UUID.randomUUID().toString().take(8)}",
                        category = category,
                        verificationState = VerificationState.PENDING,
                        roadName = _uiState.value.currentRoadName,
                        description = rawNote.ifBlank { "Aviso local pendiente de sincronizar" },
                        distanceMeters = 100,
                        ageLabel = "Local (sin conexión)",
                        confirmationsCount = 1
                    )
                    _communityReports.update { listOf(localItem) + it }
                }
            }
        }
    }

    fun confirmReport(reportId: String, vote: String) {
        val pos = _currentPosition.value
        val backendVote = when (vote.trim().uppercase(Locale.ROOT)) {
            "CONFIRMED", "STILL_PRESENT" -> "STILL_PRESENT"
            "GONE", "RESOLVED" -> "RESOLVED"
            else -> "INCORRECT_LOCATION"
        }
        val idemKey = "confirm-${UUID.randomUUID()}"

        viewModelScope.launch {
            val res = apiClient.confirmCommunityReport(
                reportId = reportId,
                userId = localUserId,
                vote = backendVote,
                lat = pos.lat,
                lon = pos.lon,
                idempotencyKey = idemKey
            )

            _communityReports.update { list ->
                list.mapNotNull { item ->
                    if (item.id != reportId) {
                        item
                    } else if (backendVote == "RESOLVED" && item.confirmationsCount <= 1) {
                        null
                    } else {
                        val deltaCount = if (backendVote == "STILL_PRESENT") 1 else -1
                        val nextCount = (item.confirmationsCount + deltaCount).coerceAtLeast(0)
                        val promoted = when (res) {
                            is RoadGuardApiClient.ApiResult.Success -> res.data >= 0.70
                            is RoadGuardApiClient.ApiResult.Error -> nextCount >= 2
                        }
                        item.copy(
                            confirmationsCount = nextCount,
                            verificationState = if (promoted) VerificationState.CONFIRMED else VerificationState.PENDING,
                            ageLabel = "Actualizado ahora"
                        )
                    }
                }
            }
        }
    }

    fun selectVehicle(vehicleId: String) {
        val target = _vehicles.value.firstOrNull { it.id == vehicleId } ?: return
        if (!hasEntitlement(FeatureKey.VEHICLE_RESTRICTIONS_ZBE) && target.requiresHeavyOrZbeEntitlement()) {
            _subscriptionNotice.value =
                "Los perfiles pesados (camión/gálibo/masa) y distintivos ZBE personalizados requieren el plan Premium (2,99 €/mes)."
            return
        }
        _activeVehicleId.value = vehicleId
        viewModelScope.launch {
            settingsRepository.setActiveVehicleId(vehicleId)
        }
    }

    fun addOrUpdateVehicle(profile: VehicleProfile) {
        val currentList = _vehicles.value
        val existingIdx = currentList.indexOfFirst { it.id == profile.id }
        val isNewVehicle = existingIdx < 0
        val tier = _subscriptionTier.value
        val maxVehicles = EntitlementPolicy.maxVehicles(tier)

        if (isNewVehicle && maxVehicles != null && currentList.size >= maxVehicles) {
            _subscriptionNotice.value = if (tier == SubscriptionTier.FREE) {
                "El plan Gratis (FREE) permite hasta 1 vehículo. Actualiza a Premium (3 vehículos) o Premium Plus (ilimitados)."
            } else {
                "El plan Premium permite hasta $maxVehicles vehículos. Actualiza a Premium Plus para gestionar vehículos ilimitados."
            }
            return
        }

        if (!hasEntitlement(FeatureKey.VEHICLE_RESTRICTIONS_ZBE) && profile.requiresHeavyOrZbeEntitlement()) {
            _subscriptionNotice.value =
                "Activar perfiles pesados (camión/furgoneta, gálibo/masa) o distintivo ZBE personalizado requiere el plan Premium (2,99 €/mes)."
            return
        }

        val updatedList = currentList.toMutableList().apply {
            if (existingIdx >= 0) set(existingIdx, profile) else add(profile)
        }
        _vehicles.value = updatedList
        if (profile.isDefault || _activeVehicleId.value.isBlank()) {
            _activeVehicleId.value = profile.id
        }
        viewModelScope.launch {
            settingsRepository.saveVehicles(updatedList, _activeVehicleId.value)
            apiClient.upsertVehicle(localUserId, profile)
        }
    }

    fun downloadOfflineRegion(regionId: String) {
        if (!hasEntitlement(FeatureKey.OFFLINE_REGIONS)) {
            _subscriptionNotice.value =
                "Los mapas offline verificados (gzip + SHA-256) requieren el plan Premium (2,99 €/mes o 24,99 €/año). La seguridad vial esencial en línea sigue 100 % desbloqueada."
            return
        }
        viewModelScope.launch {
            downloadingRegionIds.update { it + (regionId to 35) }
            delay(200L)
            downloadingRegionIds.update { it + (regionId to 80) }

            offlineRegionsRepository.downloadAndVerifyRegion(regionId)
            downloadingRegionIds.update { it - regionId }
        }
    }

    fun setBillingPeriod(period: BillingPeriod) {
        _selectedBillingPeriod.value = period
        viewModelScope.launch {
            settingsRepository.setBillingPeriod(period)
        }
    }

    fun purchaseOrActivatePlan(activity: Activity?, tier: SubscriptionTier) {
        val effectivePeriod = if (tier == SubscriptionTier.FREE) {
            BillingPeriod.NONE
        } else {
            _selectedBillingPeriod.value.takeUnless { it == BillingPeriod.NONE } ?: BillingPeriod.MONTHLY
        }
        when (val outcome = billingManager.launchOrEvaluatePlan(activity, tier, effectivePeriod)) {
            is BillingActionOutcome.ActivatedImmediately -> {
                applyAndSyncSubscription(
                    tier = outcome.tier,
                    period = outcome.period,
                    syncBackend = true,
                    purchaseToken = null,
                    noticeEs = outcome.noticeEs
                )
            }
            is BillingActionOutcome.BillingFlowLaunched -> {
                _subscriptionNotice.value = outcome.noticeEs
            }
            is BillingActionOutcome.RequiresVerifiedPurchase -> {
                _subscriptionNotice.value = outcome.noticeEs
            }
        }
    }

    fun restorePurchases() {
        _subscriptionNotice.value = "Consultando suscripciones activas en Google Play Billing…"
        billingManager.restorePurchases()
    }

    fun clearSubscriptionNotice() {
        _subscriptionNotice.value = null
    }

    fun hasEntitlement(feature: FeatureKey): Boolean {
        return EntitlementPolicy.isFeatureEnabled(_subscriptionTier.value, feature)
    }

    fun setSubscriptionTier(tier: SubscriptionTier) {
        purchaseOrActivatePlan(activity = null, tier = tier)
    }

    fun updateRoadAiSummary(summary: String) {
        _roadAiSummary.value = summary.ifBlank {
            "Estado sensor local: en espera · Temperatura SoC normal · 0 bytes de vídeo almacenados"
        }
    }

    fun connectObd2ReadOnly(deviceAddress: String) {
        if (hasEntitlement(FeatureKey.OBD2_TELEMETRY)) {
            obd2Service.startPassivePolling(deviceAddress)
        } else {
            _subscriptionNotice.value =
                "La telemetría pasiva OBD-II Bluetooth solo lectura requiere el plan Premium Plus (5,99 €/mes o 49,99 €/año)."
        }
    }

    fun disconnectObd2() {
        obd2Service.stop()
    }

    fun listPairedObd2Devices(): List<Pair<String, String>> = obd2Service.listPairedObdCandidates()

    fun setHistoryConsent(enabled: Boolean) {
        viewModelScope.launch {
            favoritesRepository.setHistoryConsent(enabled)
        }
    }

    private fun observeSettingsAndRepositories() {
        viewModelScope.launch {
            settingsRepository.preferencesFlow.collect { prefs ->
                _uiState.update { state ->
                    val reEvaluatedSpeed = speedEvaluator.evaluate(
                        currentSpeedKmh = state.currentSpeedKmh,
                        limitKmh = state.speedEvaluation.limitKmh,
                        limitKind = state.speedEvaluation.limitKind,
                        marginKmh = prefs.speedMarginKmh
                    )
                    state.copy(
                        preferences = prefs,
                        speedEvaluation = reEvaluatedSpeed
                    )
                }
                publishToCarBridge()
            }
        }
        viewModelScope.launch {
            settingsRepository.audioOutputModeFlow.collect { mode ->
                _audioOutputMode.value = mode
                voiceEngine.setAudioOutputMode(mode)
            }
        }
        viewModelScope.launch {
            settingsRepository.subscriptionTierFlow.collect { tier ->
                _subscriptionTier.value = tier
            }
        }
        viewModelScope.launch {
            settingsRepository.billingPeriodFlow.collect { period ->
                _selectedBillingPeriod.value = period
            }
        }
        viewModelScope.launch {
            settingsRepository.vehiclesFlow.collect { list ->
                _vehicles.value = list
            }
        }
        viewModelScope.launch {
            settingsRepository.activeVehicleIdFlow.collect { id ->
                _activeVehicleId.value = id
            }
        }
        viewModelScope.launch {
            favoritesRepository.favoritesFlow.collect { favs ->
                _favorites.value = favs
            }
        }
        viewModelScope.launch {
            favoritesRepository.tripHistoryFlow.collect { trips ->
                if (trips.isNotEmpty()) {
                    val totalKm = trips.sumOf { it.distanceMeters } / 1000.0
                    val totalMin = trips.sumOf { it.durationMinutes }
                    _statsSummary.value = RoadStatsSummary(
                        totalDistanceKm = totalKm,
                        totalTrips = trips.size,
                        totalDrivingMinutes = totalMin,
                        urbanKm = totalKm * 0.30,
                        conventionalKm = totalKm * 0.25,
                        highwayKm = totalKm * 0.45
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                offlineRegionsRepository.regionsFlow,
                downloadingRegionIds
            ) { list, downloading ->
                list.map { pkg ->
                    val pct = downloading[pkg.regionId]
                    pkg.toUi(
                        isDownloading = pct != null,
                        progressPercent = pct ?: if (pkg.isDownloaded) 100 else 0
                    )
                }
            }.collect { uiList ->
                _offlineRegions.value = uiList
            }
        }
    }

    private fun observeLocationService() {
        viewModelScope.launch {
            RoadGuardLocationService.isRunningFlow.collect { running ->
                _uiState.update { it.copy(isBackgroundServiceRunning = running) }
                publishToCarBridge()
            }
        }

        viewModelScope.launch {
            RoadGuardLocationService.telemetryFlow.collect { telemetry ->
                if (telemetry == null || _uiState.value.isDemoSimulationActive) return@collect

                _currentPosition.value = telemetry.point
                refreshBackendIfNeeded(telemetry.point)

                val obdSpeed = obd2Service.telemetryFlow.value.speedKmh
                val effectiveSpeed = if (telemetry.isSignalLost && obdSpeed != null) obdSpeed else telemetry.speedKmh

                _uiState.update {
                    it.copy(
                        currentSpeedKmh = effectiveSpeed,
                        gpsAccuracyMeters = telemetry.accuracyMeters,
                        isGpsSignalLost = telemetry.isSignalLost,
                        hasLocationFix = true
                    )
                }

                reEvaluateCurrentPosition(
                    position = telemetry.point,
                    bearing = telemetry.bearingDegrees,
                    speedKmh = effectiveSpeed,
                    limitKmh = _uiState.value.speedEvaluation.limitKmh,
                    limitKind = _uiState.value.speedEvaluation.limitKind
                )
            }
        }
    }

    private fun observeObd2Telemetry() {
        viewModelScope.launch {
            obd2Service.telemetryFlow.collect { obd ->
                val obdSpeed = obd.speedKmh
                if (_uiState.value.isGpsSignalLost && obdSpeed != null && !_uiState.value.isDemoSimulationActive) {
                    _uiState.update { it.copy(currentSpeedKmh = obdSpeed) }
                }
            }
        }
    }

    private fun loadInitialCatalog() {
        viewModelScope.launch {
            val offline = settingsRepository.loadOfflineCatalogOrDemo()
            _catalogElements.value = offline.elements
            val online = apiClient.checkHealth()
            _uiState.update { it.copy(isOnline = online) }
            if (online) {
                syncFromBackend(DEFAULT_MADRID_CENTER)
                syncSubscriptionWithBackend()
            } else {
                _nearbyServices.value = DEMO_NEARBY_SERVICES
                _communityReports.value = DEMO_COMMUNITY_REPORTS
            }
        }
    }

    private fun refreshBackendIfNeeded(point: GeoPoint) {
        val last = lastSyncedPoint
        if (last != null && SpatialMath.haversineMeters(last, point) < BACKEND_SYNC_DISTANCE_METERS) {
            return
        }
        lastSyncedPoint = point
        viewModelScope.launch {
            syncFromBackend(point)
        }
    }

    private suspend fun syncFromBackend(point: GeoPoint) {
        val country = _uiState.value.geoCountry.name
        val signsRes = apiClient.fetchSigns(point.lat, point.lon)
        val enfRes = apiClient.fetchEnforcementPoints(point.lat, point.lon, countryCode = country)
        val incRes = apiClient.fetchIncidents(point.lat, point.lon)

        val combined = buildList {
            if (signsRes is RoadGuardApiClient.ApiResult.Success) addAll(signsRes.data)
            if (enfRes is RoadGuardApiClient.ApiResult.Success) addAll(enfRes.data)
            if (incRes is RoadGuardApiClient.ApiResult.Success) addAll(incRes.data)
        }

        if (combined.isNotEmpty()) {
            _catalogElements.value = combined
            settingsRepository.saveOfflineCatalog(combined)
            _uiState.update { it.copy(isOnline = true) }
        } else {
            val offline = settingsRepository.loadOfflineCatalogOrDemo()
            _catalogElements.value = offline.elements
            _uiState.update { it.copy(isOnline = false) }
        }

        val servicesRes = apiClient.fetchNearbyServices(point.lat, point.lon)
        if (servicesRes is RoadGuardApiClient.ApiResult.Success && servicesRes.data.isNotEmpty()) {
            _nearbyServices.value = servicesRes.data.map { s ->
                ServicePoiItem(
                    id = s.id,
                    name = s.name,
                    category = serviceCategoryLabelEs(s.serviceType),
                    addressOrRoad = s.sourceLabel,
                    distanceMeters = s.distanceMeters
                )
            }
        } else if (_nearbyServices.value.isEmpty()) {
            _nearbyServices.value = DEMO_NEARBY_SERVICES
        }

        val regionsRes = apiClient.fetchOfflineRegions()
        if (regionsRes is RoadGuardApiClient.ApiResult.Success) {
            offlineRegionsRepository.mergeRemoteCatalog(regionsRes.data)
        }
    }

    private fun startDemoSimulation() {
        demoJob?.cancel()
        alertFilterEngine.clearCooldowns()
        speedEvaluator.reset()
        turnTracker.resetRecalculateTimer()

        _catalogElements.value = RoadGuardSettingsRepository.DEMO_REFERENCE_CATALOG
        _routePolyline.value = DEMO_M30_ROUTE_POLYLINE
        _nearbyServices.value = DEMO_NEARBY_SERVICES
        if (_communityReports.value.isEmpty()) {
            _communityReports.value = DEMO_COMMUNITY_REPORTS
        }

        _uiState.update {
            it.copy(
                isDemoSimulationActive = true,
                currentRoadName = "M-30 Calzada Central (Simulación DEMO)",
                nextManeuverText = "Manténgase en el tronco central hacia Enlace Norte",
                gpsAccuracyMeters = 4.2f,
                isGpsSignalLost = false,
                hasLocationFix = true
            )
        }

        viewModelScope.launch {
            settingsRepository.appendLocalHistoryEvent("Inicio simulación corredor DEMO M-30")
        }

        demoJob = viewModelScope.launch {
            var idx = 0
            while (isActive) {
                val frame = DEMO_CORRIDOR_FRAMES[idx % DEMO_CORRIDOR_FRAMES.size]
                _currentPosition.value = frame.point

                val remainingDist = computeRemainingRouteMeters(frame.point, DEMO_M30_ROUTE_POLYLINE)
                val etaMin = ((remainingDist / 1000.0) / (frame.speedKmh.coerceAtLeast(30)) * 60.0)
                    .roundToInt().coerceAtLeast(1)

                _uiState.update {
                    it.copy(
                        currentSpeedKmh = frame.speedKmh,
                        currentRoadName = frame.roadName,
                        nextManeuverText = frame.maneuverText,
                        nextManeuverDistanceMeters = frame.maneuverDistanceMeters,
                        remainingDistanceMeters = remainingDist,
                        etaMinutes = etaMin,
                        isGpsSignalLost = frame.isTunnelSignalLost
                    )
                }

                reEvaluateCurrentPosition(
                    position = frame.point,
                    bearing = frame.bearingDegrees,
                    speedKmh = frame.speedKmh,
                    limitKmh = frame.limitKmh,
                    limitKind = frame.limitKind,
                    segmentHints = DEMO_SEGMENT_HINTS
                )

                idx++
                delay(1000L)
            }
        }
    }

    private fun stopDemoSimulation() {
        demoJob?.cancel()
        demoJob = null
        alertFilterEngine.clearCooldowns()
        speedEvaluator.reset()
        turnTracker.resetRecalculateTimer()
        _routePolyline.value = emptyList()
        _predictEvents.value = emptyList()
        _turnByTurnProgress.value = null
        activeRouteSpeedLimits = emptyList()
        activeRouteAverageSpeedKmh = 0.0
        activeRouteSteps = emptyList()
        activeAnalysisPolyline = emptyList()
        lastSpokenManeuverStep = -1
        lastSpokenManeuverMilestone = Int.MAX_VALUE
        _uiState.update {
            it.copy(
                isDemoSimulationActive = false,
                currentBearingDegrees = null,
                currentSpeedKmh = 0,
                currentRoadName = "Vía sin identificar",
                nextManeuverText = "Sin ruta activa",
                nextManeuverType = null,
                nextManeuverDistanceMeters = null,
                remainingDistanceMeters = null,
                etaMinutes = null,
                isGpsSignalLost = false,
                hasLocationFix = false,
                activeAlerts = emptyList(),
                nextRadarAlert = null,
                nextSignAlert = null,
                speedEvaluation = speedEvaluator.evaluate(
                    currentSpeedKmh = 0,
                    limitKmh = null,
                    limitKind = SpeedLimitKind.UNKNOWN,
                    marginKmh = it.preferences.speedMarginKmh
                )
            )
        }
        publishToCarBridge()
    }

    private fun reEvaluateCurrentPosition(
        position: GeoPoint,
        bearing: Double?,
        speedKmh: Int,
        limitKmh: Int?,
        limitKind: SpeedLimitKind,
        segmentHints: List<RoadSegmentHint> = emptyList()
    ) {
        val currentState = _uiState.value
        val prefs = currentState.preferences
        val derivedLimit = if (currentState.isDemoSimulationActive) {
            null
        } else {
            deriveSpeedLimit(position, _catalogElements.value, currentState.isOnline)
        }
        val speedEval = speedEvaluator.evaluate(
            currentSpeedKmh = speedKmh,
            limitKmh = if (currentState.isDemoSimulationActive) limitKmh else derivedLimit?.first,
            limitKind = if (currentState.isDemoSimulationActive) {
                limitKind
            } else {
                derivedLimit?.second ?: SpeedLimitKind.UNKNOWN
            },
            marginKmh = prefs.speedMarginKmh
        )

        val nowMs = System.currentTimeMillis()
        val elements = _catalogElements.value
        val polyline = _routePolyline.value
        val analysisPolyline = activeAnalysisPolyline.ifEmpty { polyline }

        val tbt = if (polyline.size >= 2) {
            turnTracker.evaluateProgress(
                position = position,
                speedKmh = speedKmh,
                polyline = polyline,
                steps = activeRouteSteps,
                nowEpochMs = nowMs
            ).also { prog ->
                _turnByTurnProgress.value = prog
                if (prog.shouldRecalculateRoute && !currentState.isDemoSimulationActive) {
                    val dest = lastDestinationPoint
                    val destLabel = lastDestinationLabel
                    if (dest != null && destLabel != null) {
                        compareRoutesTo(dest.lat, dest.lon, destLabel, preserveSelection = true)
                    }
                }
            }
        } else {
            null
        }

        if (!currentState.isDemoSimulationActive && tbt != null) {
            announceManeuverIfNeeded(tbt, prefs)
        }

        if (hasEntitlement(FeatureKey.PREDICT_CORRIDOR)) {
            val rawPredict = predictEngine.evaluateCorridor(
                vehiclePosition = position,
                currentSpeedKmh = speedKmh,
                routePolyline = analysisPolyline,
                segmentHints = segmentHints,
                roadElements = elements
            )
            _predictEvents.value = rawPredict.map { it.toUiItem() }
        } else {
            _predictEvents.value = emptyList()
        }

        val previewAlerts = alertFilterEngine.evaluate(
            elements = elements,
            vehiclePosition = position,
            vehicleBearingDegrees = bearing,
            currentSpeedKmh = speedKmh,
            routePolyline = analysisPolyline,
            preferences = prefs,
            geoCountry = currentState.geoCountry,
            speedEvaluation = speedEval,
            nowEpochMs = nowMs,
            respectCooldown = false
        )

        val newlyTriggeredAlerts = alertFilterEngine.evaluate(
            elements = elements,
            vehiclePosition = position,
            vehicleBearingDegrees = bearing,
            currentSpeedKmh = speedKmh,
            routePolyline = analysisPolyline,
            preferences = prefs,
            geoCountry = currentState.geoCountry,
            speedEvaluation = speedEval,
            nowEpochMs = nowMs,
            respectCooldown = true
        )

        if (newlyTriggeredAlerts.isNotEmpty()) {
            voiceEngine.dispatchAlerts(newlyTriggeredAlerts, prefs)
        }

        val nextRadar = previewAlerts.firstOrNull {
            it.element.enforcementCategory == EnforcementCategory.RADAR
        }
        val nextSign = previewAlerts.firstOrNull {
            it.element.enforcementCategory == null &&
                it.element.category in setOf(
                    SignCategory.STOP,
                    SignCategory.GIVE_WAY,
                    SignCategory.PEDESTRIAN_CROSSING,
                    SignCategory.TRAFFIC_LIGHT,
                    SignCategory.SPEED_LIMIT
                )
        }

        _uiState.update { state ->
            state.copy(
                speedEvaluation = speedEval,
                currentBearingDegrees = bearing ?: state.currentBearingDegrees,
                activeAlerts = previewAlerts,
                nextRadarAlert = nextRadar,
                nextSignAlert = nextSign,
                currentRoadName = if (state.isDemoSimulationActive || tbt == null) state.currentRoadName else tbt.currentRoadName,
                nextManeuverText = if (state.isDemoSimulationActive || tbt == null) state.nextManeuverText else tbt.nextManeuverText,
                nextManeuverType = if (state.isDemoSimulationActive || tbt == null) state.nextManeuverType else tbt.activeStep?.maneuverType,
                nextManeuverDistanceMeters = if (state.isDemoSimulationActive || tbt == null) state.nextManeuverDistanceMeters else tbt.nextManeuverDistanceMeters,
                remainingDistanceMeters = if (state.isDemoSimulationActive || tbt == null) state.remainingDistanceMeters else tbt.remainingDistanceMeters,
                etaMinutes = if (state.isDemoSimulationActive || tbt == null) {
                    state.etaMinutes
                } else if (activeRouteAverageSpeedKmh > 1.0) {
                    ((tbt.remainingDistanceMeters / 1000.0) / activeRouteAverageSpeedKmh * 60.0)
                        .roundToInt()
                        .coerceAtLeast(1)
                } else {
                    tbt.etaMinutes
                }
            )
        }
        publishToCarBridge()
    }

    private fun announceManeuverIfNeeded(
        progress: TurnByTurnProgress,
        prefs: AlertPreferences
    ) {
        if (!prefs.voiceEnabled || progress.isOffRoute) return
        val step = progress.activeStep?.index ?: return
        val distance = progress.nextManeuverDistanceMeters
        if (distance <= 5) return

        if (step != lastSpokenManeuverStep) {
            lastSpokenManeuverStep = step
            lastSpokenManeuverMilestone = Int.MAX_VALUE
        }
        val milestone = when {
            distance <= 50 -> 50
            distance <= 200 -> 200
            distance <= 500 -> 500
            else -> 0
        }
        if (milestone == 0 || milestone >= lastSpokenManeuverMilestone) return
        lastSpokenManeuverMilestone = milestone

        val distanceText = when {
            distance >= 1000 -> {
                val km = (distance + 500) / 1000
                "$km kilómetro${if (km == 1) "" else "s"}"
            }
            distance >= 100 -> "${(distance / 50) * 50} metros"
            else -> "${(distance / 10).coerceAtLeast(1) * 10} metros"
        }
        voiceEngine.enqueueSpeech(
            dedupKey = "nav-$step-$milestone",
            text = "En $distanceText. ${progress.nextManeuverText}",
            priority = AlertPriority.RELEVANT_SIGN
        )
    }

    private fun buildRouteSteps(maneuvers: List<RouteManeuver>): List<RouteStep> {
        if (maneuvers.size < 2) return emptyList()
        return maneuvers.mapIndexedNotNull { index, maneuver ->
            val next = maneuvers.getOrNull(index + 1) ?: return@mapIndexedNotNull null
            if (maneuver.endAlongMeters <= maneuver.startAlongMeters) {
                return@mapIndexedNotNull null
            }
            RouteStep(
                index = index,
                instructionEs = next.instructionEs.ifBlank { "Continúe por la ruta" },
                maneuverType = next.toManeuverType(),
                startAlongMeters = maneuver.startAlongMeters,
                endAlongMeters = maneuver.endAlongMeters,
                roadName = maneuver.roadName,
                roundaboutExitNumber = next.exitNumber
            )
        }
    }

    private fun RouteManeuver.toManeuverType(): ManeuverType {
        val type = maneuverType.lowercase()
        val mod = modifier.lowercase()
        return when {
            type == "arrive" -> ManeuverType.ARRIVE
            type == "depart" -> ManeuverType.DEPART
            type.contains("roundabout") || type == "rotary" -> ManeuverType.ROUNDABOUT
            type == "merge" || type == "on ramp" || type == "off ramp" -> {
                when {
                    mod.contains("left") -> ManeuverType.SLIGHT_LEFT
                    mod.contains("right") -> ManeuverType.SLIGHT_RIGHT
                    else -> ManeuverType.STRAIGHT
                }
            }
            type == "fork" -> {
                when {
                    mod.contains("left") -> ManeuverType.SLIGHT_LEFT
                    mod.contains("right") -> ManeuverType.SLIGHT_RIGHT
                    else -> ManeuverType.STRAIGHT
                }
            }
            type == "turn_right" || type == "right" -> ManeuverType.RIGHT
            type == "turn_left" || type == "left" -> ManeuverType.LEFT
            mod.contains("uturn") -> ManeuverType.LEFT
            mod.contains("sharp left") -> ManeuverType.SHARP_LEFT
            mod.contains("sharp right") -> ManeuverType.SHARP_RIGHT
            mod.contains("slight left") -> ManeuverType.SLIGHT_LEFT
            mod.contains("slight right") -> ManeuverType.SLIGHT_RIGHT
            mod.contains("left") -> ManeuverType.LEFT
            mod.contains("right") -> ManeuverType.RIGHT
            else -> ManeuverType.STRAIGHT
        }
    }

    private fun simplifyForAnalysis(
        points: List<GeoPoint>,
        maxPoints: Int = 350
    ): List<GeoPoint> {
        if (points.size <= maxPoints) return points
        val step = ceil(points.size / maxPoints.toDouble()).toInt().coerceAtLeast(1)
        return points.filterIndexed { index, _ ->
            index % step == 0 || index == points.lastIndex
        }
    }

    private fun deriveSpeedLimit(
        position: GeoPoint,
        elements: List<RoadElement>,
        isOnline: Boolean
    ): Pair<Int, SpeedLimitKind>? {
        val nearestRoutePoint = activeRouteSpeedLimits
            .map { it to SpatialMath.haversineMeters(position, GeoPoint(it.lat, it.lon)) }
            .filter { it.second <= 150.0 }
            .minByOrNull { it.second }
        if (nearestRoutePoint != null) {
            return nearestRoutePoint.first.maxspeedKmh to SpeedLimitKind.SPECIFIC
        }
        if (!isOnline) return null
        val nearestSign = elements.asSequence()
            .filter { (it.speedLimitKmh ?: 0) > 0 }
            .map { it to SpatialMath.haversineMeters(position, it.position) }
            .filter { it.second <= 90.0 }
            .minByOrNull { it.second }
            ?: return null
        val limit = nearestSign.first.speedLimitKmh ?: return null
        val kind = if (nearestSign.first.speedLimitKind == SpeedLimitKind.UNKNOWN) {
            SpeedLimitKind.SPECIFIC
        } else {
            nearestSign.first.speedLimitKind
        }
        return limit to kind
    }

    private fun publishToCarBridge() {
        CarNavigationStateBridge.publish(
            state = _uiState.value,
            polyline = _routePolyline.value,
            turnProgress = _turnByTurnProgress.value
        )
    }

    private fun buildOfflineEstimatedRoutes(
        origin: GeoPoint,
        destination: GeoPoint,
        label: String,
        vehicle: VehicleProfile?
    ): List<RouteComparisonOption> {
        val straightMeters = SpatialMath.haversineMeters(origin, destination).coerceAtLeast(450.0)
        val fastMeters = (straightMeters * 1.24).roundToInt()
        val shortMeters = (straightMeters * 1.15).roundToInt()
        val noTollMeters = (straightMeters * 1.32).roundToInt()
        val midLat = (origin.lat + destination.lat) * 0.5
        val midLon = (origin.lon + destination.lon) * 0.5

        val consPer100 = vehicle?.consumptionLPer100Km
        fun estCons(m: Int): String = if (consPer100 != null) {
            String.format(Locale.US, "~%.1f L", (m / 1000.0) * consPer100 / 100.0).replace('.', ',')
        } else {
            "0 L (Eléctrico/Bici)"
        }

        val qualityLabel = if (vehicle?.hasHeavyVehicleDimensions() == true) {
            "OSM (sin gálibo online hacia $label)"
        } else {
            "Estimado offline"
        }

        return listOf(
            RouteComparisonOption(
                id = "offline-fastest",
                label = "Más rápida",
                isSelected = true,
                mapQualityLabel = qualityLabel,
                distanceMeters = fastMeters,
                durationMinutes = ((fastMeters / 1000.0) / 72.0 * 60.0).roundToInt().coerceAtLeast(1),
                hasTolls = true,
                tollInfo = "Posible peaje",
                trafficSummary = "Sin datos en vivo",
                roadworksCount = 0,
                turnsCount = 4,
                mergesCount = 2,
                estimatedConsumptionLabel = estCons(fastMeters),
                urbanPercent = 20,
                motorwayPercent = 80,
                polyline = listOf(origin, GeoPoint(midLat + 0.002, midLon), destination),
                profileMode = "FASTEST"
            ),
            RouteComparisonOption(
                id = "offline-shortest",
                label = "Más corta",
                isSelected = false,
                mapQualityLabel = qualityLabel,
                distanceMeters = shortMeters,
                durationMinutes = ((shortMeters / 1000.0) / 55.0 * 60.0).roundToInt().coerceAtLeast(1),
                hasTolls = false,
                tollInfo = "Sin peajes",
                trafficSummary = "Sin datos en vivo",
                roadworksCount = 0,
                turnsCount = 7,
                mergesCount = 1,
                estimatedConsumptionLabel = estCons(shortMeters),
                urbanPercent = 45,
                motorwayPercent = 55,
                polyline = listOf(origin, GeoPoint(midLat, midLon), destination),
                profileMode = "ALTERNATIVE_1"
            ),
            RouteComparisonOption(
                id = "offline-notolls",
                label = "Sin peajes",
                isSelected = false,
                mapQualityLabel = qualityLabel,
                distanceMeters = noTollMeters,
                durationMinutes = ((noTollMeters / 1000.0) / 62.0 * 60.0).roundToInt().coerceAtLeast(1),
                hasTolls = false,
                tollInfo = "Sin peajes",
                trafficSummary = "Sin datos en vivo",
                roadworksCount = 0,
                turnsCount = 6,
                mergesCount = 2,
                estimatedConsumptionLabel = estCons(noTollMeters),
                urbanPercent = 30,
                motorwayPercent = 70,
                polyline = listOf(origin, GeoPoint(midLat - 0.002, midLon), destination),
                profileMode = "NO_TOLLS"
            )
        )
    }

    private fun PredictEvent.toUiItem(): PredictHazardItem {
        val title = when (kind) {
            PredictEventKind.SHARP_CURVE -> "Curva pronunciada adelante"
            PredictEventKind.SPEED_TRANSITION -> "Transición de velocidad"
            PredictEventKind.TUNNEL_AHEAD -> "Túnel próximo"
            PredictEventKind.BRIDGE_AHEAD -> "Puente o viaducto"
            PredictEventKind.ROADWORKS_ZONE -> "Zona de obras"
            PredictEventKind.URBAN_ENTRY -> "Entrada a zona urbana"
            PredictEventKind.STEEP_GRADE -> "Pendiente pronunciada"
        }
        val confidence = when (verificationState) {
            VerificationState.CONFIRMED -> 92
            VerificationState.PENDING -> 68
            VerificationState.INFERRED -> 76
        }
        return PredictHazardItem(
            id = id,
            kind = kind,
            title = title,
            messageEs = messageEs,
            verificationState = verificationState,
            contextLabel = "Anticipación",
            confidencePercent = confidence,
            distanceAheadMeters = distanceAheadMeters.roundToInt().coerceAtLeast(10)
        )
    }

    private fun OfflineRegionPackage.toUi(
        isDownloading: Boolean = false,
        progressPercent: Int = if (isDownloaded) 100 else 0
    ): OfflineRegionUi {
        val mb = (sizeBytes / (1024L * 1024L)).toInt().coerceAtLeast(1)
        return OfflineRegionUi(
            id = regionId,
            name = nameEs,
            sizeMb = mb,
            version = packageVersion,
            sha256Verified = sha256Verified,
            sha256Prefix = sha256Checksum.take(16),
            isDownloading = isDownloading,
            progressPercent = progressPercent,
            isDownloaded = isDownloaded
        )
    }

    private fun serviceCategoryLabelEs(serviceType: String): String = when (serviceType.uppercase()) {
        "PARKING" -> "Aparcamiento"
        "EV_CHARGER" -> "Punto de carga EV"
        "REST_AREA" -> "Área de descanso"
        else -> "Gasolinera / Estación de servicio"
    }

    private fun mapDisplayCategoryToBackend(category: String): String {
        val up = category.trim().uppercase(Locale.ROOT)
        return when {
            up.contains("OBRA") || up == "ROADWORK" -> "ROADWORK"
            up.contains("ACCIDENT") -> "ACCIDENT"
            up.contains("DETENIDO") || up == "STOPPED_VEHICLE" -> "STOPPED_VEHICLE"
            up.contains("NIEBLA") || up.contains("HIELO") || up == "WEATHER" -> "WEATHER"
            up.contains("POLIC") || up.contains("ALCOHOL") || up.contains("DROG") -> up
            else -> "OBSTACLE"
        }
    }

    private fun computeRemainingRouteMeters(position: GeoPoint, polyline: List<GeoPoint>): Int {
        if (polyline.size < 2) return 0
        val total = SpatialMath.totalPolylineLengthMeters(polyline)
        val proj = SpatialMath.projectOntoPolyline(position, polyline) ?: return total.roundToInt()
        return (total - proj.alongTrackMeters).coerceAtLeast(0.0).roundToInt()
    }

    private fun hasForbiddenSafetyNote(text: String): Boolean {
        val forbiddenRegex = Regex("(alcoholem|drogas|guardia|polic)", RegexOption.IGNORE_CASE)
        return forbiddenRegex.containsMatchIn(text)
    }

    private fun currentUtcIso(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun applyAndSyncSubscription(
        tier: SubscriptionTier,
        period: BillingPeriod,
        syncBackend: Boolean,
        purchaseToken: String?,
        noticeEs: String?
    ) {
        val normalizedPeriod = if (tier == SubscriptionTier.FREE) {
            BillingPeriod.NONE
        } else {
            period.takeUnless { it == BillingPeriod.NONE } ?: BillingPeriod.MONTHLY
        }
        val previousTier = _subscriptionTier.value
        val previousPeriod = _selectedBillingPeriod.value

        _subscriptionTier.value = tier
        if (tier == SubscriptionTier.FREE || period != BillingPeriod.NONE) {
            _selectedBillingPeriod.value = normalizedPeriod
        }
        if (!noticeEs.isNullOrBlank()) {
            _subscriptionNotice.value = noticeEs
        }

        if (!EntitlementPolicy.isFeatureEnabled(tier, FeatureKey.PREDICT_CORRIDOR)) {
            _predictEvents.value = emptyList()
        }
        if (!EntitlementPolicy.isFeatureEnabled(tier, FeatureKey.OBD2_TELEMETRY)) {
            obd2Service.stop()
        }
        if (!EntitlementPolicy.isFeatureEnabled(tier, FeatureKey.VEHICLE_RESTRICTIONS_ZBE)) {
            val active = _vehicles.value.firstOrNull { it.id == _activeVehicleId.value }
            if (active != null && active.requiresHeavyOrZbeEntitlement()) {
                val fallback = _vehicles.value.firstOrNull { !it.requiresHeavyOrZbeEntitlement() }
                    ?: RoadGuardSettingsRepository.DEFAULT_VEHICLES.first()
                _activeVehicleId.value = fallback.id
                viewModelScope.launch {
                    settingsRepository.setActiveVehicleId(fallback.id)
                }
            }
        }

        val stateChanged = previousTier != tier || previousPeriod != normalizedPeriod
        viewModelScope.launch {
            settingsRepository.setSubscription(tier, normalizedPeriod)
            val enforced = settingsRepository.updatePreferences { prefs ->
                prefs.copy(
                    enabledCategories = EntitlementPolicy.enforceSafetyBaseline(tier, prefs.enabledCategories)
                )
            }
            _uiState.update { it.copy(preferences = enforced) }

            if (syncBackend && (stateChanged || !purchaseToken.isNullOrBlank() || !noticeEs.isNullOrBlank())) {
                val productId = SubscriptionCatalog.productIdFor(tier, normalizedPeriod)
                apiClient.updateSubscription(
                    userId = localUserId,
                    tier = tier,
                    billingPeriod = normalizedPeriod,
                    status = "ACTIVE",
                    productId = productId,
                    purchaseToken = purchaseToken
                )
            }
        }
    }

    private suspend fun syncSubscriptionWithBackend() {
        val remoteRes = apiClient.fetchSubscription(localUserId)
        if (remoteRes !is RoadGuardApiClient.ApiResult.Success) return
        val remote = remoteRes.data
        val currentLocalTier = _subscriptionTier.value

        if (billingManager.hasVerifiedStorePurchase()) {
            if (remote.effectiveTier != currentLocalTier) {
                val period = _selectedBillingPeriod.value.takeUnless { it == BillingPeriod.NONE }
                    ?: BillingPeriod.MONTHLY
                apiClient.updateSubscription(
                    userId = localUserId,
                    tier = currentLocalTier,
                    billingPeriod = period,
                    status = "ACTIVE",
                    productId = SubscriptionCatalog.productIdFor(currentLocalTier, period)
                )
            }
            return
        }

        if (BuildConfig.DEBUG) {
            if (currentLocalTier == SubscriptionTier.FREE && remote.effectiveTier != SubscriptionTier.FREE) {
                val period = remote.billingPeriod.takeUnless { it == BillingPeriod.NONE }
                    ?: BillingPeriod.MONTHLY
                applyAndSyncSubscription(
                    tier = remote.effectiveTier,
                    period = period,
                    syncBackend = false,
                    purchaseToken = null,
                    noticeEs = null
                )
            } else if (currentLocalTier != SubscriptionTier.FREE && remote.effectiveTier != currentLocalTier) {
                val period = _selectedBillingPeriod.value.takeUnless { it == BillingPeriod.NONE }
                    ?: BillingPeriod.MONTHLY
                apiClient.updateSubscription(
                    userId = localUserId,
                    tier = currentLocalTier,
                    billingPeriod = period,
                    status = "ACTIVE",
                    productId = SubscriptionCatalog.productIdFor(currentLocalTier, period)
                )
            }
        }
    }

    private fun VehicleProfile.requiresHeavyOrZbeEntitlement(): Boolean {
        return type == VehicleType.TRUCK ||
            hasHeavyVehicleDimensions() ||
            lengthMeters > 6.0 ||
            zbeBadge != ZbeBadge.C
    }

    override fun onCleared() {
        demoJob?.cancel()
        billingManager.destroy()
        voiceEngine.shutdown()
        obd2Service.shutdown()
        super.onCleared()
    }

    private data class DemoCorridorFrame(
        val point: GeoPoint,
        val bearingDegrees: Double,
        val speedKmh: Int,
        val limitKmh: Int?,
        val limitKind: SpeedLimitKind,
        val roadName: String,
        val maneuverText: String,
        val maneuverDistanceMeters: Int,
        val isTunnelSignalLost: Boolean = false
    )

    companion object {
        private const val BACKEND_SYNC_DISTANCE_METERS = 3000.0
        private val DEFAULT_MADRID_CENTER = GeoPoint(40.4168, -3.7038)

        private val ALLOWED_COMMUNITY_REPORT_CATEGORIES = setOf(
            "ROADWORK",
            "ACCIDENT",
            "STOPPED_VEHICLE",
            "WEATHER",
            "OBSTACLE"
        )

        private val DEMO_M30_ROUTE_POLYLINE = listOf(
            GeoPoint(40.4140, -3.6625, altitudeMeters = 640.0),
            GeoPoint(40.4180, -3.6625, altitudeMeters = 635.0),
            GeoPoint(40.4220, -3.6625, altitudeMeters = 620.0),
            GeoPoint(40.4260, -3.6612, altitudeMeters = 628.0),
            GeoPoint(40.4310, -3.6625, altitudeMeters = 638.0)
        )

        private val DEMO_SEGMENT_HINTS = listOf(
            RoadSegmentHint(
                startAlongMeters = 520.0,
                endAlongMeters = 880.0,
                roadName = "Túnel M-30 Norte (DEMO)",
                speedLimitKmh = 70,
                speedLimitKind = SpeedLimitKind.VARIABLE,
                isTunnel = true
            ),
            RoadSegmentHint(
                startAlongMeters = 900.0,
                endAlongMeters = 1350.0,
                roadName = "Enlace Urbano Norte (DEMO)",
                speedLimitKmh = 40,
                speedLimitKind = SpeedLimitKind.GENERAL,
                isUrbanArea = true
            )
        )

        private val DEMO_NEARBY_SERVICES = listOf(
            ServicePoiItem(
                id = "demo-srv-fuel-1",
                name = "Estación Servicio Norte (DEMO)",
                category = "Gasolinera / Estación de servicio",
                addressOrRoad = "M-30 Lateral Norte (Referencia DEMO)",
                distanceMeters = 450
            ),
            ServicePoiItem(
                id = "demo-srv-park-1",
                name = "Aparcamiento Disuasorio P+R (DEMO)",
                category = "Aparcamiento",
                addressOrRoad = "Enlace Avenida de América (Referencia DEMO)",
                distanceMeters = 780
            ),
            ServicePoiItem(
                id = "demo-srv-ev-1",
                name = "Punto de carga rápida (DEMO)",
                category = "Punto de carga EV",
                addressOrRoad = "Área Ventas (Referencia DEMO)",
                distanceMeters = 920
            )
        )

        private val DEMO_COMMUNITY_REPORTS = listOf(
            CommunityReportUi(
                id = "demo-rep-obras-1",
                category = "Obras",
                verificationState = VerificationState.CONFIRMED,
                roadName = "M-30 PK 8 (DEMO)",
                description = "Estrechamiento temporal de carril derecho señalizado",
                distanceMeters = 620,
                ageLabel = "Hace 6 min (DEMO)",
                confirmationsCount = 3
            ),
            CommunityReportUi(
                id = "demo-rep-veh-2",
                category = "Vehículo detenido",
                verificationState = VerificationState.PENDING,
                roadName = "A-2 Acceso Madrid (DEMO)",
                description = "Turismo en arcén derecho",
                distanceMeters = 1150,
                ageLabel = "Hace 2 min (DEMO)",
                confirmationsCount = 1
            )
        )

        private val DEMO_CORRIDOR_FRAMES = listOf(
            DemoCorridorFrame(
                point = GeoPoint(40.4150, -3.6625, altitudeMeters = 639.0),
                bearingDegrees = 0.0,
                speedKmh = 88,
                limitKmh = 90,
                limitKind = SpeedLimitKind.SPECIFIC,
                roadName = "M-30 Calzada Central (DEMO)",
                maneuverText = "Siga recto por M-30 Central",
                maneuverDistanceMeters = 950
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4168, -3.6625, altitudeMeters = 636.0),
                bearingDegrees = 0.0,
                speedKmh = 97,
                limitKmh = 90,
                limitKind = SpeedLimitKind.SPECIFIC,
                roadName = "M-30 Calzada Central (DEMO)",
                maneuverText = "Radar próximo en calzada central",
                maneuverDistanceMeters = 750
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4186, -3.6625, altitudeMeters = 632.0),
                bearingDegrees = 0.0,
                speedKmh = 92,
                limitKmh = 90,
                limitKind = SpeedLimitKind.TEMPORARY,
                roadName = "M-30 Tramo Obras (DEMO)",
                maneuverText = "Mantenga el carril derecho",
                maneuverDistanceMeters = 520
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4200, -3.6625, altitudeMeters = 624.0),
                bearingDegrees = 0.0,
                speedKmh = 84,
                limitKmh = 90,
                limitKind = SpeedLimitKind.VARIABLE,
                roadName = "M-30 Pórtico Variable (DEMO)",
                maneuverText = "Continúe 300 m hacia salida norte",
                maneuverDistanceMeters = 300,
                isTunnelSignalLost = true
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4222, -3.6625, altitudeMeters = 621.0),
                bearingDegrees = 0.0,
                speedKmh = 54,
                limitKmh = 50,
                limitKind = SpeedLimitKind.GENERAL,
                roadName = "Enlace Urbano Norte (DEMO)",
                maneuverText = "En 350 m STOP obligatorio",
                maneuverDistanceMeters = 350
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4244, -3.6618, altitudeMeters = 626.0),
                bearingDegrees = 0.0,
                speedKmh = 36,
                limitKmh = 40,
                limitKind = SpeedLimitKind.SPECIFIC,
                roadName = "Enlace Urbano Norte (DEMO)",
                maneuverText = "Aproxímese al STOP y paso de peatones",
                maneuverDistanceMeters = 120
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4265, -3.6614, altitudeMeters = 630.0),
                bearingDegrees = 0.0,
                speedKmh = 28,
                limitKmh = null,
                limitKind = SpeedLimitKind.UNKNOWN,
                roadName = "Tramo Sin Límite Etiquetado (DEMO)",
                maneuverText = "Semáforo a 280 m",
                maneuverDistanceMeters = 280
            ),
            DemoCorridorFrame(
                point = GeoPoint(40.4282, -3.6620, altitudeMeters = 634.0),
                bearingDegrees = 0.0,
                speedKmh = 22,
                limitKmh = 30,
                limitKind = SpeedLimitKind.SPECIFIC,
                roadName = "Glorieta Acceso (DEMO)",
                maneuverText = "Deténgase ante el semáforo",
                maneuverDistanceMeters = 90
            )
        )
    }
}
