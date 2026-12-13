package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roadguard.core.*
import com.roadguard.gps.R
import com.roadguard.gps.navigation.*
import com.roadguard.gps.ui.components.formatDistanceEs
import com.roadguard.gps.ui.theme.RoadGuardTheme
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchAndRoutesScreen(
    uiState: NavigationUiState,
    searchResults: List<SearchPlaceResult>,
    routes: List<RouteComparisonOption>,
    favorites: List<FavoritePlace>,
    onSearchPlaces: (String) -> Unit,
    onCompareRoutesTo: (Double, Double, String) -> Unit,
    onSelectRoute: (String) -> Unit,
    onSaveFavorite: (String, Double, Double) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier,
    activeTier: SubscriptionTier = SubscriptionTier.FREE,
    onOpenPlans: () -> Unit = {}
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isDrivingLocked = uiState.currentSpeedKmh > 10
    val hasAdvancedComparator = EntitlementPolicy.isFeatureEnabled(activeTier, FeatureKey.MULTI_ROUTE_COMPARISON)
    val canCompare = !isDrivingLocked && uiState.hasLocationFix &&
        !uiState.isGpsSignalLost && uiState.isBackgroundServiceRunning
    var query by rememberSaveable { mutableStateOf("") }
    var activeDestinationLabel by rememberSaveable { mutableStateOf("Destino seleccionado") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.search_routes_title),
            style = typo.screenTitle,
            color = palette.textPrimary
        )

        if (isDrivingLocked) {
            DrivingLockBannerCard(onReturnToNavigation = onReturnToNavigation)
        }

        if (!uiState.hasLocationFix || uiState.isGpsSignalLost || !uiState.isBackgroundServiceRunning) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = palette.pendingBg,
                border = BorderStroke(1.5.dp, palette.pending)
            ) {
                Text(
                    text = if (!uiState.isBackgroundServiceRunning) {
                        stringResource(R.string.home_location_stopped)
                    } else {
                        stringResource(R.string.home_location_searching)
                    },
                    style = typo.body,
                    color = palette.textPrimary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // Búsqueda por dirección, coordenadas o POI
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    enabled = !isDrivingLocked,
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onSearchPlaces(query.trim()) },
                    enabled = !isDrivingLocked && query.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 56.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.brandAccent,
                        contentColor = palette.textOnAccent
                    )
                ) {
                    Text(text = stringResource(R.string.search_action), style = typo.hudLabel)
                }

                if (searchResults.isNotEmpty()) {
                    searchResults.forEach { place ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surface2,
                            border = BorderStroke(1.dp, palette.border)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = place.name,
                                    style = typo.alertTitle,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "${place.subtitle} · (${String.format(Locale.US, "%.4f, %.4f", place.latitude, place.longitude)})",
                                    style = typo.caption,
                                    color = palette.textSecondary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            activeDestinationLabel = place.name
                                            onCompareRoutesTo(place.latitude, place.longitude, place.name)
                                        },
                                        enabled = canCompare,
                                        modifier = Modifier
                                            .weight(1f)
                                            .sizeIn(minHeight = 48.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.brandAccent,
                                            contentColor = palette.textOnAccent
                                        )
                                    ) {
                                        Text("Comparar rutas", style = typo.hudLabel)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onSaveFavorite(place.name, place.latitude, place.longitude)
                                        },
                                        enabled = !isDrivingLocked,
                                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Guardar favorito")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Favoritos y recientes
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.favorites_title),
                    style = typo.sectionTitle,
                    color = palette.textPrimary
                )
                if (favorites.isEmpty()) {
                    Text(
                        text = "Sin favoritos guardados todavía. Busca un lugar y pulsa guardar.",
                        style = typo.body,
                        color = palette.textSecondary
                    )
                } else {
                    favorites.forEach { fav ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surface2
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = palette.pending
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(fav.name, style = typo.hudLabel, color = palette.textPrimary)
                                        Text(
                                            text = String.format(Locale.US, "%.4f, %.4f", fav.latitude, fav.longitude),
                                            style = typo.caption,
                                            color = palette.textMuted
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = {
                                            activeDestinationLabel = fav.name
                                            onCompareRoutesTo(fav.latitude, fav.longitude, fav.name)
                                        },
                                        enabled = canCompare
                                    ) {
                                        Text("Ir", style = typo.hudLabel)
                                    }
                                    IconButton(
                                        onClick = { onRemoveFavorite(fav.id) },
                                        enabled = !isDrivingLocked
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Eliminar favorito",
                                            tint = palette.dangerText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Comparador visual de rutas
        Text(
            text = "${stringResource(R.string.routes_comparator_title)} · $activeDestinationLabel",
            style = typo.sectionTitle,
            color = palette.textPrimary
        )

        if (!hasAdvancedComparator) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.pendingBg,
                border = BorderStroke(1.5.dp, palette.pending)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.routes_premium_comparator_banner),
                        style = typo.body,
                        color = palette.textPrimary
                    )
                    OutlinedButton(
                        onClick = onOpenPlans,
                        enabled = !isDrivingLocked,
                        modifier = Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.5.dp, palette.brandAccent)
                    ) {
                        Text(
                            text = stringResource(R.string.routes_open_plans_cta),
                            style = typo.hudLabel,
                            color = palette.brandAccent
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = palette.inferredBg,
            border = BorderStroke(1.dp, palette.inferred)
        ) {
            Text(
                text = stringResource(R.string.routes_consumption_disclaimer),
                style = typo.caption,
                color = palette.inferred,
                modifier = Modifier.padding(12.dp)
            )
        }

        if (routes.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.surface1,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Text(
                    text = "Elige un destino para comparar rutas.",
                    style = typo.body,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            routes.forEach { route ->
                RouteComparisonCard(
                    route = route,
                    onSelectRoute = { onSelectRoute(route.id) }
                )
            }
        }

    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteComparisonCard(
    route: RouteComparisonOption,
    onSelectRoute: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surface1,
        border = BorderStroke(
            width = if (route.isSelected) 2.dp else 1.dp,
            color = if (route.isSelected) palette.brandAccent else palette.border
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Route,
                        contentDescription = null,
                        tint = palette.brandAccent
                    )
                    Text(
                        text = route.label,
                        style = typo.sectionTitle,
                        color = palette.textPrimary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.confirmedBg,
                    border = BorderStroke(1.dp, palette.confirmed)
                ) {
                    Text(
                        text = "Mapa: ${route.mapQualityLabel}",
                        style = typo.caption,
                        color = palette.confirmed,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricBox("Distancia", formatDistanceEs(route.distanceMeters.toDouble()))
                MetricBox("Duración", "${route.durationMinutes} min")
                MetricBox("Peajes", route.tollInfo)
                MetricBox("Tráfico", route.trafficSummary)
                MetricBox("Obras", "${route.roadworksCount}")
                MetricBox("Giros", route.turnsCount?.toString() ?: "—")
                MetricBox("Incorporaciones", route.mergesCount?.toString() ?: "—")
                MetricBox("Consumo est. (orientativo)", route.estimatedConsumptionLabel)
            }

            if (route.hasRoadTypeBreakdown) {
                // Barra visual proporcional tramos urbanos vs autopista/autovía
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Tipo de vía: ${route.urbanPercent}% urbano · ${route.motorwayPercent}% autovía/autopista",
                    style = typo.caption,
                    color = palette.textSecondary
                )
                val urbanFrac = (route.urbanPercent.coerceIn(0, 100)) / 100f
                val motorwayFrac = (route.motorwayPercent.coerceIn(0, 100)) / 100f
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                ) {
                    drawRect(color = palette.surface2, size = size)
                    val urbanW = size.width * urbanFrac
                    val motorwayW = size.width * motorwayFrac
                    drawRect(
                        color = palette.pending,
                        topLeft = Offset.Zero,
                        size = Size(urbanW, size.height)
                    )
                    drawRect(
                        color = palette.brandAccent,
                        topLeft = Offset(urbanW, 0f),
                        size = Size(motorwayW.coerceAtMost(size.width - urbanW), size.height)
                    )
                }
                }
            } else {
                Text(
                    text = "Tipo de vía: sin dato cartográfico",
                    style = typo.caption,
                    color = palette.textSecondary
                )
            }

            Button(
                onClick = onSelectRoute,
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (route.isSelected) palette.confirmed else palette.brandAccent,
                    contentColor = palette.textOnAccent
                )
            ) {
                Text(
                    text = if (route.isSelected) "Ruta activa · Ir al HUD" else stringResource(R.string.routes_select_button),
                    style = typo.hudLabel
                )
            }
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String) {
    val palette = RoadGuardTheme.palette
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = palette.surface2,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(text = label, style = RoadGuardTheme.typography.caption, color = palette.textMuted)
            Text(text = value, style = RoadGuardTheme.typography.hudLabel, color = palette.textPrimary)
        }
    }
}

@Composable
fun DrivingLockBannerCard(
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.dangerBg,
        border = BorderStroke(2.dp, palette.dangerText)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.driving_lock_notice),
                style = typo.alertTitle,
                color = palette.dangerText
            )
            Button(
                onClick = onReturnToNavigation,
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = 56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.brandAccent,
                    contentColor = palette.textOnAccent
                )
            ) {
                Text(text = stringResource(R.string.driving_lock_action_return), style = typo.hudLabel)
            }
        }
    }
}
