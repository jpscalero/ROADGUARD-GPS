package com.roadguard.gps

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.roadguard.core.RoadProfile
import com.roadguard.gps.navigation.NavigationViewModel
import com.roadguard.gps.ui.screens.CommunityHazardsScreen
import com.roadguard.gps.ui.screens.HomeScreen
import com.roadguard.gps.ui.screens.NavigationScreen
import com.roadguard.gps.ui.screens.PrivacyScreen
import com.roadguard.gps.ui.screens.SearchAndRoutesScreen
import com.roadguard.gps.ui.screens.ServicesStatsOfflineScreen
import com.roadguard.gps.ui.screens.SettingsScreen
import com.roadguard.gps.ui.screens.SignalsPredictScreen
import com.roadguard.gps.ui.theme.RoadGuardTheme
import kotlinx.coroutines.launch

private enum class RoadGuardDestination(
    val labelRes: Int,
    val icon: ImageVector,
    val restrictedWhileDriving: Boolean,
    val inPrimaryBottomBar: Boolean
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, false, true),
    NAVIGATION(R.string.nav_navigation, Icons.Rounded.Navigation, false, true),
    SEARCH_ROUTES(R.string.nav_routes, Icons.Rounded.Route, true, true),
    SIGNALS_PREDICT(R.string.nav_signals, Icons.Rounded.Traffic, false, true),
    SERVICES_HUB(R.string.nav_services, Icons.Rounded.DirectionsCar, true, true),
    COMMUNITY(R.string.nav_community, Icons.Rounded.ReportProblem, true, false),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Tune, true, false),
    PRIVACY(R.string.nav_privacy, Icons.Rounded.PrivacyTip, true, false)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RoadGuardRootApp()
        }
    }
}

@Composable
private fun RoadGuardRootApp(
    viewModel: NavigationViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentPosition by viewModel.currentPosition.collectAsStateWithLifecycle()
    val routePolyline by viewModel.routePolyline.collectAsStateWithLifecycle()
    val catalogElements by viewModel.catalogElements.collectAsStateWithLifecycle()
    val audioOutputMode by viewModel.audioOutputMode.collectAsStateWithLifecycle()

    // Flujos Fase 2-6
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val routes by viewModel.routes.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val predictEvents by viewModel.predictEvents.collectAsStateWithLifecycle()
    val nearbyServices by viewModel.nearbyServices.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val activeVehicleId by viewModel.activeVehicleId.collectAsStateWithLifecycle()
    val offlineRegions by viewModel.offlineRegions.collectAsStateWithLifecycle()
    val statsSummary by viewModel.statsSummary.collectAsStateWithLifecycle()
    val subscriptionTier by viewModel.subscriptionTier.collectAsStateWithLifecycle()
    val billingState by viewModel.billingState.collectAsStateWithLifecycle()
    val selectedBillingPeriod by viewModel.selectedBillingPeriod.collectAsStateWithLifecycle()
    val subscriptionNotice by viewModel.subscriptionNotice.collectAsStateWithLifecycle()
    val communityReports by viewModel.communityReports.collectAsStateWithLifecycle()

    val activity = context as? Activity
    var currentDestination by rememberSaveable { mutableStateOf(RoadGuardDestination.HOME) }
    var servicesInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var hasLocationPermission by remember {
        mutableStateOf(checkLocationPermission(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fine = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = fine || coarse || checkLocationPermission(context)
    }

    val requestPermissionsSafely: () -> Unit = {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    // Arranca el GPS en cuanto hay permiso; sin esto la app usaba Madrid por defecto.
    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission && !uiState.isBackgroundServiceRunning) {
            viewModel.toggleBackgroundTracking(true)
        }
    }

    val isNightProfile = uiState.preferences.profile == RoadProfile.NIGHT
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drivingLockMessage = stringResource(R.string.driving_lock_notice)
    val isDrivingLocked = uiState.currentSpeedKmh > 10

    LaunchedEffect(subscriptionNotice) {
        val notice = subscriptionNotice ?: return@LaunchedEffect
        if (notice.isNotBlank()) {
            snackbarHostState.showSnackbar(notice)
        }
        viewModel.clearSubscriptionNotice()
    }

    val navigateSafely: (RoadGuardDestination) -> Unit = { target ->
        if (isDrivingLocked && target.restrictedWhileDriving) {
            scope.launch {
                snackbarHostState.showSnackbar(drivingLockMessage)
            }
        } else {
            if (target == RoadGuardDestination.SERVICES_HUB) {
                servicesInitialTab = 0
            }
            currentDestination = target
        }
    }

    val openPlansScreen: () -> Unit = {
        if (isDrivingLocked) {
            scope.launch {
                snackbarHostState.showSnackbar(drivingLockMessage)
            }
        } else {
            servicesInitialTab = 4
            currentDestination = RoadGuardDestination.SERVICES_HUB
        }
    }

    RoadGuardTheme(
        darkTheme = uiState.preferences.darkModePreferred || isNightProfile,
        nightDim = isNightProfile
    ) {
        val palette = RoadGuardTheme.palette

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = palette.canvas,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                NavigationBar(
                    containerColor = palette.surface1,
                    contentColor = palette.textPrimary
                ) {
                    RoadGuardDestination.entries
                        .filter { it.inPrimaryBottomBar }
                        .forEach { dest ->
                            val selected = currentDestination == dest
                            val blocked = isDrivingLocked && dest.restrictedWhileDriving
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateSafely(dest) },
                                icon = {
                                    Icon(
                                        imageVector = dest.icon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = RoadGuardTheme.typography.caption,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.brandAccent,
                                    selectedTextColor = palette.brandAccent,
                                    unselectedIconColor = if (blocked) palette.textMuted.copy(alpha = 0.45f) else palette.textSecondary,
                                    unselectedTextColor = if (blocked) palette.textMuted.copy(alpha = 0.45f) else palette.textSecondary,
                                    indicatorColor = palette.surface2
                                )
                            )
                        }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (currentDestination) {
                    RoadGuardDestination.HOME -> HomeScreen(
                        uiState = uiState,
                        hasLocationPermission = hasLocationPermission,
                        subscriptionTier = subscriptionTier,
                        onRequestLocationPermission = requestPermissionsSafely,
                        onStartNavigation = {
                            if (!hasLocationPermission) {
                                requestPermissionsSafely()
                            } else if (!uiState.hasLocationFix || uiState.isGpsSignalLost ||
                                !uiState.isBackgroundServiceRunning
                            ) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.home_location_searching)
                                    )
                                }
                            } else {
                                currentDestination = RoadGuardDestination.NAVIGATION
                            }
                        },
                        onOpenRoutes = { navigateSafely(RoadGuardDestination.SEARCH_ROUTES) },
                        onOpenSignalsPredict = { navigateSafely(RoadGuardDestination.SIGNALS_PREDICT) },
                        onOpenCommunity = { navigateSafely(RoadGuardDestination.COMMUNITY) },
                        onOpenServicesHub = { navigateSafely(RoadGuardDestination.SERVICES_HUB) },
                        onOpenSettings = { navigateSafely(RoadGuardDestination.SETTINGS) },
                        onOpenPrivacy = { navigateSafely(RoadGuardDestination.PRIVACY) },
                        onOpenPlans = openPlansScreen,
                        onToggleBackgroundTracking = { enable ->
                            if (enable && !hasLocationPermission) {
                                requestPermissionsSafely()
                            } else {
                                viewModel.toggleBackgroundTracking(enable)
                            }
                        }
                    )

                    RoadGuardDestination.NAVIGATION -> NavigationScreen(
                        uiState = uiState,
                        currentPosition = currentPosition,
                        routePolyline = routePolyline,
                        onStopNavigation = {
                            viewModel.clearActiveRoute()
                            currentDestination = RoadGuardDestination.HOME
                        },
                        onOpenRoutes = { navigateSafely(RoadGuardDestination.SEARCH_ROUTES) },
                        onOpenSignals = { navigateSafely(RoadGuardDestination.SIGNALS_PREDICT) },
                        onOpenServices = { navigateSafely(RoadGuardDestination.SERVICES_HUB) },
                        onOpenSettings = { navigateSafely(RoadGuardDestination.SETTINGS) }
                    )

                    RoadGuardDestination.SEARCH_ROUTES -> SearchAndRoutesScreen(
                        uiState = uiState,
                        searchResults = searchResults,
                        routes = routes,
                        favorites = favorites,
                        activeTier = subscriptionTier,
                        onSearchPlaces = viewModel::searchPlaces,
                        onCompareRoutesTo = viewModel::compareRoutesTo,
                        onSelectRoute = { routeId ->
                            viewModel.selectRoute(routeId)
                            currentDestination = RoadGuardDestination.NAVIGATION
                        },
                        onSaveFavorite = viewModel::saveFavorite,
                        onRemoveFavorite = viewModel::removeFavorite,
                        onOpenPlans = openPlansScreen,
                        onReturnToNavigation = {
                            currentDestination = RoadGuardDestination.NAVIGATION
                        }
                    )

                    RoadGuardDestination.SIGNALS_PREDICT -> SignalsPredictScreen(
                        catalogElements = catalogElements,
                        predictEvents = predictEvents,
                        activeTier = subscriptionTier,
                        onOpenPlans = openPlansScreen
                    )

                    RoadGuardDestination.COMMUNITY -> CommunityHazardsScreen(
                        uiState = uiState,
                        communityReports = communityReports,
                        onSubmitCommunityReport = viewModel::submitCommunityReport,
                        onConfirmReport = viewModel::confirmReport,
                        onReturnToNavigation = {
                            currentDestination = RoadGuardDestination.NAVIGATION
                        }
                    )

                    RoadGuardDestination.SERVICES_HUB -> ServicesStatsOfflineScreen(
                        uiState = uiState,
                        nearbyServices = nearbyServices,
                        statsSummary = statsSummary,
                        offlineRegions = offlineRegions,
                        vehicles = vehicles,
                        activeVehicleId = activeVehicleId,
                        subscriptionTier = subscriptionTier,
                        initialTab = servicesInitialTab,
                        billingState = billingState,
                        selectedBillingPeriod = selectedBillingPeriod,
                        onSelectVehicle = viewModel::selectVehicle,
                        onAddOrUpdateVehicle = viewModel::addOrUpdateVehicle,
                        onDownloadOfflineRegion = viewModel::downloadOfflineRegion,
                        onSelectBillingPeriod = viewModel::setBillingPeriod,
                        onPurchaseOrActivatePlan = { tier ->
                            viewModel.purchaseOrActivatePlan(activity, tier)
                        },
                        onRestorePurchases = viewModel::restorePurchases,
                        onReturnToNavigation = {
                            currentDestination = RoadGuardDestination.NAVIGATION
                        }
                    )

                    RoadGuardDestination.SETTINGS -> SettingsScreen(
                        uiState = uiState,
                        audioOutputMode = audioOutputMode,
                        onUpdatePreferences = viewModel::updatePreferences,
                        onSetAudioOutputMode = viewModel::setAudioOutputMode,
                        onTestVoiceAlert = viewModel::testVoiceAlert,
                        onSetGeoCountry = viewModel::setGeoCountry,
                        onToggleBackgroundTracking = { enable ->
                            if (enable && !hasLocationPermission) {
                                requestPermissionsSafely()
                            } else {
                                viewModel.toggleBackgroundTracking(enable)
                            }
                        },
                        onToggleDemoSimulation = viewModel::toggleDemoSimulation,
                        onReturnToNavigation = {
                            currentDestination = RoadGuardDestination.NAVIGATION
                        }
                    )

                    RoadGuardDestination.PRIVACY -> PrivacyScreen(
                        uiState = uiState,
                        onToggleBackgroundTracking = viewModel::toggleBackgroundTracking,
                        onRequestGdprExport = viewModel::requestGdprExportSummary,
                        onClearLocalHistory = viewModel::clearLocalHistory,
                        onReturnToNavigation = {
                            currentDestination = RoadGuardDestination.NAVIGATION
                        }
                    )
                }
            }
        }
    }
}

private fun checkLocationPermission(context: android.content.Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}
