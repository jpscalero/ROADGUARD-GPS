package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roadguard.core.*
import com.roadguard.gps.R
import com.roadguard.gps.navigation.*
import com.roadguard.gps.ui.components.formatDistanceEs
import com.roadguard.gps.ui.theme.RoadGuardTheme
import java.util.Locale

@Composable
fun ServicesStatsOfflineScreen(
    uiState: NavigationUiState,
    nearbyServices: List<ServicePoiItem>,
    statsSummary: RoadStatsSummary,
    offlineRegions: List<OfflineRegionUi>,
    vehicles: List<VehicleProfile>,
    activeVehicleId: String,
    subscriptionTier: SubscriptionTier,
    onSelectVehicle: (String) -> Unit,
    onAddOrUpdateVehicle: (VehicleProfile) -> Unit,
    onDownloadOfflineRegion: (String) -> Unit,
    onSetSubscriptionTier: (SubscriptionTier) -> Unit,
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isDrivingLocked = uiState.currentSpeedKmh > 10
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabTitles = listOf(
        stringResource(R.string.tab_services),
        stringResource(R.string.tab_stats),
        stringResource(R.string.tab_offline),
        stringResource(R.string.tab_vehicles),
        stringResource(R.string.tab_plans)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 12.dp)
    ) {
        Text(
            text = stringResource(R.string.services_hub_title),
            style = typo.screenTitle,
            color = palette.textPrimary,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (isDrivingLocked) {
            DrivingLockBannerCard(
                onReturnToNavigation = onReturnToNavigation,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            containerColor = palette.surface1,
            contentColor = palette.brandAccent,
            edgePadding = 12.dp
        ) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = {
                        Text(
                            text = title,
                            style = typo.hudLabel,
                            color = if (selectedTab == index) palette.brandAccent else palette.textSecondary
                        )
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                0 -> ServicesTabContent(nearbyServices = nearbyServices)
                1 -> RoadStatsTabContent(stats = statsSummary)
                2 -> OfflineRegionsTabContent(
                    regions = offlineRegions,
                    enabled = !isDrivingLocked,
                    onDownloadRegion = onDownloadOfflineRegion
                )
                3 -> VehiclesTabContent(
                    vehicles = vehicles,
                    activeVehicleId = activeVehicleId,
                    enabled = !isDrivingLocked,
                    onSelectVehicle = onSelectVehicle,
                    onAddOrUpdateVehicle = onAddOrUpdateVehicle
                )
                4 -> SubscriptionsTabContent(
                    activeTier = subscriptionTier,
                    enabled = !isDrivingLocked,
                    onSelectTier = onSetSubscriptionTier
                )
            }
        }
    }
}

@Composable
private fun ServicesTabContent(nearbyServices: List<ServicePoiItem>) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.surface2,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Text(
            text = stringResource(R.string.services_no_inventory_disclaimer),
            style = typo.caption,
            color = palette.textSecondary,
            modifier = Modifier.padding(12.dp)
        )
    }

    if (nearbyServices.isEmpty()) {
        Text(
            text = "Sin estaciones de servicio, cargadores o aparcamientos cargados en este tramo.",
            style = typo.body,
            color = palette.textSecondary
        )
    } else {
        nearbyServices.forEach { poi ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.surface1,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val icon = when {
                        poi.category.contains("carga", ignoreCase = true) ||
                            poi.category.contains("ev", ignoreCase = true) -> Icons.Rounded.EvStation
                        poi.category.contains("park", ignoreCase = true) ||
                            poi.category.contains("aparc", ignoreCase = true) -> Icons.Rounded.LocalParking
                        else -> Icons.Rounded.LocalGasStation
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = palette.brandAccent,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(poi.name, style = typo.alertTitle, color = palette.textPrimary)
                        Text(
                            text = "${poi.category} · ${poi.addressOrRoad}",
                            style = typo.body,
                            color = palette.textSecondary
                        )
                    }
                    Text(
                        text = formatDistanceEs(poi.distanceMeters.toDouble()),
                        style = typo.hudLabel,
                        color = palette.brandAccent
                    )
                }
            }
        }
    }
}

@Composable
private fun RoadStatsTabContent(stats: RoadStatsSummary) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.confirmedBg,
        border = BorderStroke(1.dp, palette.confirmed)
    ) {
        Text(
            text = stringResource(R.string.stats_neutral_disclaimer),
            style = typo.caption,
            color = palette.confirmed,
            modifier = Modifier.padding(12.dp)
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatsKpiCard(
            label = "Distancia registrada",
            value = String.format(Locale.US, "%.1f km", stats.totalDistanceKm).replace('.', ','),
            modifier = Modifier.weight(1f)
        )
        StatsKpiCard(
            label = "Trayectos",
            value = "${stats.totalTrips}",
            modifier = Modifier.weight(1f)
        )
        StatsKpiCard(
            label = "Tiempo",
            value = "${stats.totalDrivingMinutes} min",
            modifier = Modifier.weight(1f)
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surface1,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Distribución por tipo de vía (descriptivo)",
                style = typo.sectionTitle,
                color = palette.textPrimary
            )

            val bars = listOf(
                Triple("Urbano", stats.urbanKm, palette.pending),
                Triple("Convencional", stats.conventionalKm, palette.confirmed),
                Triple("Autovía / Autopista", stats.highwayKm, palette.brandAccent)
            )
            val maxKm = (bars.maxOfOrNull { it.second } ?: 1.0).coerceAtLeast(1.0)

            bars.forEach { (label, km, color) ->
                val ratio = (km / maxKm).toFloat().coerceIn(0.05f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(label, style = typo.hudLabel, color = palette.textPrimary)
                        Text(
                            text = String.format(Locale.US, "%.1f km", km).replace('.', ','),
                            style = typo.hudLabel,
                            color = palette.textSecondary
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                    ) {
                        drawRect(color = palette.surface2, size = size)
                        drawRect(
                            color = color,
                            topLeft = Offset.Zero,
                            size = Size(size.width * ratio, size.height)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsKpiCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val palette = RoadGuardTheme.palette
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = palette.surface1,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = RoadGuardTheme.typography.caption, color = palette.textMuted)
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, style = RoadGuardTheme.typography.sectionTitle, color = palette.textPrimary)
        }
    }
}

@Composable
private fun OfflineRegionsTabContent(
    regions: List<OfflineRegionUi>,
    enabled: Boolean,
    onDownloadRegion: (String) -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    if (regions.isEmpty()) {
        Text(
            text = "Catálogo offline por Comunidad Autónoma y Provincia disponible al conectar.",
            style = typo.body,
            color = palette.textSecondary
        )
    } else {
        regions.forEach { region ->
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Map, contentDescription = null, tint = palette.brandAccent)
                            Column {
                                Text(region.name, style = typo.alertTitle, color = palette.textPrimary)
                                Text(
                                    text = "${region.sizeMb} MB · Versión ${region.version}",
                                    style = typo.caption,
                                    color = palette.textSecondary
                                )
                            }
                        }

                        if (region.sha256Verified) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = palette.confirmed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text("SHA-256 OK", style = typo.caption, color = palette.confirmed)
                            }
                        }
                    }

                    Text(
                        text = "${stringResource(R.string.offline_sha_label)}: ${region.sha256Prefix}",
                        style = typo.caption,
                        color = palette.textMuted
                    )

                    if (region.isDownloading) {
                        LinearProgressIndicator(
                            progress = { (region.progressPercent.coerceIn(0, 100)) / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = palette.brandAccent
                        )
                    }

                    Button(
                        onClick = { onDownloadRegion(region.id) },
                        enabled = enabled && !region.isDownloading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (region.isDownloaded) palette.surface2 else palette.brandAccent,
                            contentColor = if (region.isDownloaded) palette.textPrimary else palette.textOnAccent
                        )
                    ) {
                        Text(
                            text = when {
                                region.isDownloading -> "Descargando (${region.progressPercent}%)…"
                                region.isDownloaded -> "Actualizado en dispositivo · Verificar"
                                else -> "Descargar paquete (${region.sizeMb} MB)"
                            },
                            style = typo.hudLabel
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehiclesTabContent(
    vehicles: List<VehicleProfile>,
    activeVehicleId: String,
    enabled: Boolean,
    onSelectVehicle: (String) -> Unit,
    onAddOrUpdateVehicle: (VehicleProfile) -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    var newName by rememberSaveable { mutableStateOf("") }
    var newType by rememberSaveable { mutableStateOf(VehicleType.CAR) }
    var newBadge by rememberSaveable { mutableStateOf(ZbeBadge.ECO) }

    vehicles.forEach { vehicle ->
        val isActive = vehicle.id == activeVehicleId
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(
                width = if (isActive) 2.dp else 1.dp,
                color = if (isActive) palette.brandAccent else palette.border
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_sign_zbe),
                            contentDescription = null,
                            modifier = Modifier.size(42.dp)
                        )
                        Column {
                            Text(vehicle.name, style = typo.alertTitle, color = palette.textPrimary)
                            Text(
                                text = "${vehicleTypeLabelEs(vehicle.type)} · Etiqueta DGT: ${vehicle.zbeBadge.name}",
                                style = typo.hudLabel,
                                color = palette.textSecondary
                            )
                        }
                    }

                    if (isActive) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Vehículo activo", tint = palette.confirmed)
                    }
                }

                Text(
                    text = "Dimensiones: ${vehicle.heightMeters} m alto × ${vehicle.widthMeters} m ancho × ${vehicle.lengthMeters} m · ${vehicle.weightKg} kg",
                    style = typo.caption,
                    color = palette.textMuted
                )

                val restrictions = buildList {
                    if (vehicle.avoidTolls) add("Sin peajes")
                    if (vehicle.avoidMotorways) add("Sin autopistas")
                    if (vehicle.hasHeavyVehicleDimensions()) add("Restricciones gálibo/peso activas")
                    add(
                        if (vehicle.allowsZbeAccess(ZbeBadge.B)) {
                            "ZBE estándar permitida (≥ B)"
                        } else {
                            "ZBE restringida (Sin distintivo)"
                        }
                    )
                }.joinToString(" · ")

                Text(text = restrictions, style = typo.caption, color = palette.textSecondary)

                OutlinedButton(
                    onClick = { onSelectVehicle(vehicle.id) },
                    enabled = enabled && !isActive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.DirectionsCar, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isActive) "Vehículo activo" else "Activar este vehículo", style = typo.hudLabel)
                }
            }
        }
    }

    // Alta rápida de nuevo perfil de vehículo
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
            Text("Añadir perfil de vehículo", style = typo.sectionTitle, color = palette.textPrimary)

            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                enabled = enabled,
                singleLine = true,
                label = { Text("Nombre del vehículo (ej.: Furgoneta Camper)") },
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VehicleType.entries.forEach { vType ->
                    FilterChip(
                        selected = newType == vType,
                        enabled = enabled,
                        onClick = { newType = vType },
                        label = { Text(vehicleTypeLabelEs(vType), style = typo.caption) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.brandAccent,
                            selectedLabelColor = palette.textOnAccent
                        )
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ZbeBadge.entries.forEach { badge ->
                    FilterChip(
                        selected = newBadge == badge,
                        enabled = enabled,
                        onClick = { newBadge = badge },
                        label = { Text("ZBE ${badge.name}", style = typo.caption) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.confirmed,
                            selectedLabelColor = palette.textOnAccent
                        )
                    )
                }
            }

            Button(
                onClick = {
                    val safeName = newName.trim().ifBlank { "${vehicleTypeLabelEs(newType)} ${newBadge.name}" }
                    val isHeavy = newType == VehicleType.TRUCK || newType == VehicleType.VAN
                    onAddOrUpdateVehicle(
                        VehicleProfile(
                            id = "veh_${System.currentTimeMillis()}",
                            name = safeName,
                            type = newType,
                            heightMeters = if (newType == VehicleType.TRUCK) 3.8 else if (newType == VehicleType.VAN) 2.5 else 1.65,
                            widthMeters = if (newType == VehicleType.TRUCK) 2.5 else 1.95,
                            weightKg = if (newType == VehicleType.TRUCK) 7500 else if (newType == VehicleType.BICYCLE) 18 else 1650,
                            zbeBadge = newBadge,
                            avoidMotorways = newType == VehicleType.BICYCLE,
                            consumptionLPer100Km = if (newType == VehicleType.BICYCLE) null else if (isHeavy) 11.5 else 6.2
                        )
                    )
                    newName = ""
                },
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = 52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.brandAccent,
                    contentColor = palette.textOnAccent
                )
            ) {
                Text("Guardar perfil de vehículo", style = typo.hudLabel)
            }
        }
    }
}

@Composable
private fun SubscriptionsTabContent(
    activeTier: SubscriptionTier,
    enabled: Boolean,
    onSelectTier: (SubscriptionTier) -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.confirmedBg,
        border = BorderStroke(1.5.dp, palette.confirmed)
    ) {
        Text(
            text = stringResource(R.string.plans_safety_free_guarantee),
            style = typo.hudLabel,
            color = palette.confirmed,
            modifier = Modifier.padding(14.dp)
        )
    }

    val tiers = listOf(
        Triple(
            SubscriptionTier.FREE,
            "Gratis (FREE)",
            "Navegación esencial, STOP/Ceda/Peatones/Semáforos, límites R-301, radares fijos básicos y cero publicidad."
        ),
        Triple(
            SubscriptionTier.PREMIUM,
            "Premium",
            "Comparador de rutas y ajustes de vehículo."
        ),
        Triple(
            SubscriptionTier.PREMIUM_PLUS,
            "Premium Plus",
            "Funciones avanzadas en preparación."
        )
    )

    tiers.forEach { (tier, title, desc) ->
        val selected = activeTier == tier
        val safetyOk = EntitlementPolicy.isSafetyCoreGuaranteed(tier)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.brandAccent else palette.border
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title, style = typo.sectionTitle, color = palette.textPrimary)
                    if (safetyOk) {
                        Text("Seguridad 100% incluida", style = typo.caption, color = palette.confirmed)
                    }
                }
                Text(desc, style = typo.body, color = palette.textSecondary)
                Button(
                    onClick = { onSelectTier(tier) },
                    enabled = enabled && !selected,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) palette.confirmed else palette.brandAccent,
                        contentColor = palette.textOnAccent
                    )
                ) {
                    Text(if (selected) "Plan activo" else "Seleccionar $title", style = typo.hudLabel)
                }
            }
        }
    }
}

private fun vehicleTypeLabelEs(type: VehicleType): String = when (type) {
    VehicleType.CAR -> "Turismo"
    VehicleType.MOTORCYCLE -> "Motocicleta"
    VehicleType.VAN -> "Furgoneta"
    VehicleType.TRUCK -> "Camión"
    VehicleType.BICYCLE -> "Bicicleta"
}
