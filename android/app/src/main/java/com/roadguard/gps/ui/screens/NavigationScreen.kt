package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RoundaboutLeft
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.roadguard.core.GeoPoint
import com.roadguard.core.ManeuverType
import com.roadguard.gps.R
import com.roadguard.gps.navigation.NavigationUiState
import com.roadguard.gps.ui.components.AlertBanner
import com.roadguard.gps.ui.components.DemoSimulationBanner
import com.roadguard.gps.ui.components.RoadGuardMapView
import com.roadguard.gps.ui.components.SpeedLimitHud
import com.roadguard.gps.ui.components.formatDistanceEs
import com.roadguard.gps.ui.theme.RoadGuardTheme

@Composable
fun NavigationScreen(
    uiState: NavigationUiState,
    currentPosition: GeoPoint,
    routePolyline: List<GeoPoint> = emptyList(),
    onStopNavigation: () -> Unit,
    onOpenRoutes: () -> Unit,
    onOpenSignals: () -> Unit,
    onOpenServices: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val view = LocalView.current
    var recenterKey by remember { mutableIntStateOf(0) }
    var fitRouteKey by remember { mutableIntStateOf(0) }

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val remainingMeters = uiState.remainingDistanceMeters
    val etaMinutes = uiState.etaMinutes
    val roadLine = buildString {
        append(uiState.currentRoadName.ifBlank { "Vía sin nombre" })
        if (remainingMeters != null) {
            append(" · Restan ")
            append(formatDistanceEs(remainingMeters.toDouble()))
        }
        if (etaMinutes != null) {
            append(" · $etaMinutes min")
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        RoadGuardMapView(
            darkMode = uiState.preferences.darkModePreferred,
            isOnline = uiState.isOnline,
            targetLat = currentPosition.lat,
            targetLon = currentPosition.lon,
            routePolyline = routePolyline,
            bearingDegrees = uiState.currentBearingDegrees,
            speedKmh = uiState.currentSpeedKmh,
            fitRouteKey = fitRouteKey,
            showOverlays = false,
            recenterKey = recenterKey,
            modifier = Modifier.fillMaxSize()
        )

        // Cabecera compacta con la próxima maniobra
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 12.dp)
                .fillMaxWidth(0.70f),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, palette.border)
        ) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface2
                ) {
                    Icon(
                        imageVector = maneuverIcon(uiState.nextManeuverType),
                        contentDescription = null,
                        tint = palette.brandAccent,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    uiState.nextManeuverDistanceMeters?.let { distance ->
                        Text(
                            text = formatDistanceEs(distance.toDouble()),
                            style = typo.alertTitle,
                            color = palette.textPrimary
                        )
                    }
                    Text(
                        text = uiState.nextManeuverText.ifBlank { "Continúa por la vía actual" },
                        style = typo.hudLabel,
                        color = palette.textPrimary,
                        maxLines = 2
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = roadLine,
                        style = typo.caption,
                        color = palette.textSecondary,
                        maxLines = 1
                    )
                    if (!uiState.hasLocationFix || uiState.isGpsSignalLost ||
                        !uiState.isBackgroundServiceRunning
                    ) {
                        Text(
                            text = if (!uiState.isBackgroundServiceRunning) {
                                stringResource(R.string.home_location_stopped)
                            } else {
                                stringResource(R.string.home_location_searching)
                            },
                            style = typo.caption,
                            color = palette.pending
                        )
                    }
                }
            }
        }

        if (uiState.remainingDistanceMeters != null) {
            val stopDesc = stringResource(R.string.nav_stop_route)
            Surface(
                onClick = onStopNavigation,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = 12.dp)
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = stopDesc },
                shape = RoundedCornerShape(14.dp),
                color = palette.surface1.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, palette.border)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        if (routePolyline.size >= 2) {
            val fitRouteDesc = stringResource(R.string.map_fit_route)
            Surface(
                onClick = { fitRouteKey++ },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = 124.dp)
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = fitRouteDesc },
                shape = RoundedCornerShape(14.dp),
                color = palette.surface1.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, palette.brandAccent)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ZoomOutMap,
                        contentDescription = null,
                        tint = palette.brandAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        // Recentrar el mapa en la posición actual
        val recenterDesc = stringResource(R.string.map_recenter)
        Surface(
            onClick = { recenterKey++ },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 12.dp, top = 68.dp)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics { contentDescription = recenterDesc },
            shape = RoundedCornerShape(14.dp),
            color = palette.surface1.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, palette.brandAccent)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = palette.brandAccent,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Panel inferior: aviso, velocímetro y accesos del mapa
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (uiState.isDemoSimulationActive) {
                DemoSimulationBanner()
            }

            uiState.activeAlerts.firstOrNull()?.let { alert ->
                AlertBanner(alert = alert)
            }

            SpeedLimitHud(
                currentSpeedKmh = uiState.currentSpeedKmh,
                speedEvaluation = uiState.speedEvaluation,
                isGpsSignalLost = uiState.isGpsSignalLost
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MapActionButton(
                    icon = Icons.Rounded.Route,
                    label = stringResource(R.string.map_action_route),
                    onClick = onOpenRoutes,
                    modifier = Modifier.weight(1f)
                )
                MapActionButton(
                    icon = Icons.Rounded.Traffic,
                    label = stringResource(R.string.nav_signals),
                    onClick = onOpenSignals,
                    modifier = Modifier.weight(1f)
                )
                MapActionButton(
                    icon = Icons.Rounded.DirectionsCar,
                    label = stringResource(R.string.nav_services),
                    onClick = onOpenServices,
                    modifier = Modifier.weight(1f)
                )
                MapActionButton(
                    icon = Icons.Rounded.Tune,
                    label = stringResource(R.string.nav_settings),
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = stringResource(R.string.map_osm_attribution),
                style = typo.caption,
                color = palette.textMuted
            )
        }
    }
}

private fun maneuverIcon(type: ManeuverType?): ImageVector = when (type) {
    ManeuverType.LEFT, ManeuverType.SHARP_LEFT, ManeuverType.SLIGHT_LEFT -> Icons.Rounded.TurnLeft
    ManeuverType.RIGHT, ManeuverType.SHARP_RIGHT, ManeuverType.SLIGHT_RIGHT -> Icons.Rounded.TurnRight
    ManeuverType.ROUNDABOUT -> Icons.Rounded.RoundaboutLeft
    ManeuverType.ARRIVE -> Icons.Rounded.Flag
    ManeuverType.STRAIGHT, null -> Icons.Rounded.Straight
    else -> Icons.Rounded.Navigation
}

@Composable
private fun MapActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        onClick = onClick,
        modifier = modifier.sizeIn(minHeight = 56.dp),
        shape = RoundedCornerShape(14.dp),
        color = palette.surface1.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.brandAccent,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = typo.caption,
                color = palette.textPrimary,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    }
}
