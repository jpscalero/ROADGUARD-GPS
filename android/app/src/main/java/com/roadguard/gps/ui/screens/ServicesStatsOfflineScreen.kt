package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.roadguard.core.*
import com.roadguard.gps.R
import com.roadguard.gps.billing.BillingUiState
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
    onSetSubscriptionTier: (SubscriptionTier) -> Unit = {},
    onReturnToNavigation: () -> Unit,
    modifier: Modifier = Modifier,
    initialTab: Int = 0,
    billingState: BillingUiState = BillingUiState(
        isPlayStoreReady = false,
        storeCatalogLoaded = false,
        isDebugEvaluationAllowed = false,
        statusMessageEs = "",
        formattedPricesByProductId = emptyMap()
    ),
    selectedBillingPeriod: BillingPeriod = BillingPeriod.MONTHLY,
    onSelectBillingPeriod: (BillingPeriod) -> Unit = {},
    onPurchaseOrActivatePlan: (SubscriptionTier) -> Unit = onSetSubscriptionTier,
    onRestorePurchases: () -> Unit = {}
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isDrivingLocked = uiState.currentSpeedKmh > 10

    val tabTitles = listOf(
        stringResource(R.string.tab_services),
        stringResource(R.string.tab_stats),
        stringResource(R.string.tab_offline),
        stringResource(R.string.tab_vehicles),
        stringResource(R.string.tab_plans)
    )
    var selectedTab by rememberSaveable {
        mutableIntStateOf(initialTab.coerceIn(0, tabTitles.lastIndex))
    }
    var lastAppliedInitialTab by rememberSaveable { mutableIntStateOf(initialTab) }

    LaunchedEffect(initialTab) {
        if (initialTab != lastAppliedInitialTab) {
            selectedTab = initialTab.coerceIn(0, tabTitles.lastIndex)
            lastAppliedInitialTab = initialTab
        }
    }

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
                1 -> RoadStatsTabContent(
                    stats = statsSummary,
                    activeTier = subscriptionTier,
                    enabled = !isDrivingLocked,
                    onOpenPlans = { selectedTab = 4 }
                )
                2 -> OfflineRegionsTabContent(
                    regions = offlineRegions,
                    activeTier = subscriptionTier,
                    enabled = !isDrivingLocked,
                    onDownloadRegion = onDownloadOfflineRegion,
                    onOpenPlans = { selectedTab = 4 }
                )
                3 -> VehiclesTabContent(
                    vehicles = vehicles,
                    activeVehicleId = activeVehicleId,
                    activeTier = subscriptionTier,
                    enabled = !isDrivingLocked,
                    onSelectVehicle = onSelectVehicle,
                    onAddOrUpdateVehicle = onAddOrUpdateVehicle,
                    onOpenPlans = { selectedTab = 4 }
                )
                4 -> SubscriptionsTabContent(
                    activeTier = subscriptionTier,
                    billingState = billingState,
                    selectedBillingPeriod = selectedBillingPeriod,
                    enabled = !isDrivingLocked,
                    onSelectBillingPeriod = onSelectBillingPeriod,
                    onPurchaseOrActivatePlan = onPurchaseOrActivatePlan,
                    onRestorePurchases = onRestorePurchases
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
private fun RoadStatsTabContent(
    stats: RoadStatsSummary,
    activeTier: SubscriptionTier,
    enabled: Boolean,
    onOpenPlans: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val exportEnabled = EntitlementPolicy.isFeatureEnabled(activeTier, FeatureKey.ROAD_STATS_EXPORT)
    val requiredTier: SubscriptionTier? = EntitlementPolicy.requiredTier(FeatureKey.ROAD_STATS_EXPORT)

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

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (exportEnabled) palette.surface1 else palette.pendingBg,
        border = BorderStroke(
            width = if (exportEnabled) 1.dp else 1.5.dp,
            color = if (exportEnabled) palette.confirmed else palette.pending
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
                Text(
                    text = stringResource(R.string.stats_export_title),
                    style = typo.alertTitle,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                TierPillBadge(
                    label = if (exportEnabled) tierLabelEs(activeTier) else tierLabelEs(requiredTier ?: SubscriptionTier.PREMIUM),
                    highlighted = exportEnabled
                )
            }
            Text(
                text = if (exportEnabled) {
                    stringResource(R.string.stats_export_available, tierLabelEs(activeTier))
                } else {
                    stringResource(R.string.stats_export_premium_required)
                },
                style = typo.body,
                color = palette.textSecondary
            )
            if (!exportEnabled) {
                OutlinedButton(
                    onClick = onOpenPlans,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, palette.brandAccent)
                ) {
                    Text(
                        text = stringResource(R.string.plans_cta_unlock),
                        style = typo.hudLabel,
                        color = palette.brandAccent
                    )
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
    activeTier: SubscriptionTier,
    enabled: Boolean,
    onDownloadRegion: (String) -> Unit,
    onOpenPlans: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val offlineEnabled = EntitlementPolicy.isFeatureEnabled(activeTier, FeatureKey.OFFLINE_REGIONS)
    val requiredTier: SubscriptionTier? = EntitlementPolicy.requiredTier(FeatureKey.OFFLINE_REGIONS)

    if (!offlineEnabled) {
        UpgradeFeatureBanner(
            message = stringResource(R.string.offline_premium_required),
            requiredTierLabel = tierLabelEs(requiredTier ?: SubscriptionTier.PREMIUM),
            ctaLabel = stringResource(R.string.offline_unlock_button),
            enabled = enabled,
            onOpenPlans = onOpenPlans
        )
    }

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
                        onClick = {
                            if (offlineEnabled) {
                                onDownloadRegion(region.id)
                            } else {
                                onOpenPlans()
                            }
                        },
                        enabled = enabled && !region.isDownloading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                !offlineEnabled -> palette.surface2
                                region.isDownloaded -> palette.surface2
                                else -> palette.brandAccent
                            },
                            contentColor = when {
                                !offlineEnabled -> palette.brandAccent
                                region.isDownloaded -> palette.textPrimary
                                else -> palette.textOnAccent
                            }
                        )
                    ) {
                        Text(
                            text = when {
                                !offlineEnabled -> "Disponible en ${tierLabelEs(requiredTier ?: SubscriptionTier.PREMIUM)} · Ver Planes"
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
    activeTier: SubscriptionTier,
    enabled: Boolean,
    onSelectVehicle: (String) -> Unit,
    onAddOrUpdateVehicle: (VehicleProfile) -> Unit,
    onOpenPlans: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val hasHeavyAndZbe = EntitlementPolicy.isFeatureEnabled(activeTier, FeatureKey.VEHICLE_RESTRICTIONS_ZBE)
    val requiredTierZbe: SubscriptionTier? = EntitlementPolicy.requiredTier(FeatureKey.VEHICLE_RESTRICTIONS_ZBE)
    val maxVehicles: Int? = EntitlementPolicy.maxVehicles(activeTier)
    val isUnlimited = maxVehicles == null || maxVehicles >= 100
    val maxDisplay = if (isUnlimited) {
        stringResource(R.string.plans_vehicles_unlimited)
    } else {
        (maxVehicles ?: 1).toString()
    }
    val limitReached = !isUnlimited && vehicles.size >= (maxVehicles ?: 1)

    var newName by rememberSaveable { mutableStateOf("") }
    var newType by rememberSaveable { mutableStateOf(VehicleType.CAR) }
    var newBadge by rememberSaveable { mutableStateOf(ZbeBadge.ECO) }

    if (!hasHeavyAndZbe && (newType == VehicleType.TRUCK || newType == VehicleType.VAN)) {
        newType = VehicleType.CAR
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (!hasHeavyAndZbe || limitReached) palette.pendingBg else palette.surface1,
        border = BorderStroke(
            width = if (!hasHeavyAndZbe || limitReached) 1.5.dp else 1.dp,
            color = if (!hasHeavyAndZbe || limitReached) palette.pending else palette.border
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.vehicles_quota_summary, vehicles.size, maxDisplay),
                    style = typo.hudLabel,
                    color = palette.textPrimary
                )
                TierPillBadge(label = tierLabelEs(activeTier), highlighted = activeTier != SubscriptionTier.FREE)
            }
            if (!hasHeavyAndZbe) {
                Text(
                    text = stringResource(R.string.vehicles_premium_required),
                    style = typo.caption,
                    color = palette.textSecondary
                )
                OutlinedButton(
                    onClick = onOpenPlans,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, palette.brandAccent)
                ) {
                    Text(
                        text = stringResource(R.string.plans_cta_unlock),
                        style = typo.hudLabel,
                        color = palette.brandAccent
                    )
                }
            } else if (limitReached) {
                Text(
                    text = stringResource(R.string.vehicles_plus_required, maxVehicles ?: 3),
                    style = typo.caption,
                    color = palette.textSecondary
                )
                OutlinedButton(
                    onClick = onOpenPlans,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, palette.brandAccent)
                ) {
                    Text(
                        text = stringResource(R.string.plans_cta_unlock),
                        style = typo.hudLabel,
                        color = palette.brandAccent
                    )
                }
            }
        }
    }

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

                if (vehicle.hasHeavyVehicleDimensions() && !hasHeavyAndZbe) {
                    Text(
                        text = "Restricciones de gálibo/peso y ZBE completas en ${tierLabelEs(requiredTierZbe ?: SubscriptionTier.PREMIUM)}",
                        style = typo.caption,
                        color = palette.pending
                    )
                }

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
                enabled = enabled && !limitReached,
                singleLine = true,
                label = { Text("Nombre del vehículo (ej.: Furgoneta Camper)") },
                modifier = Modifier.fillMaxWidth()
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VehicleType.entries.forEach { vType ->
                    val isHeavyType = vType == VehicleType.TRUCK || vType == VehicleType.VAN
                    val typeAllowed = !isHeavyType || hasHeavyAndZbe
                    FilterChip(
                        selected = newType == vType,
                        enabled = enabled && !limitReached && typeAllowed,
                        onClick = { newType = vType },
                        label = {
                            Text(
                                text = if (typeAllowed) vehicleTypeLabelEs(vType) else "${vehicleTypeLabelEs(vType)} (PREMIUM)",
                                style = typo.caption
                            )
                        },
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
                        enabled = enabled && !limitReached,
                        onClick = { newBadge = badge },
                        label = { Text("ZBE ${badge.name}", style = typo.caption) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.confirmed,
                            selectedLabelColor = palette.textOnAccent
                        )
                    )
                }
            }

            if (limitReached) {
                OutlinedButton(
                    onClick = onOpenPlans,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, palette.brandAccent)
                ) {
                    Text(
                        text = "Límite de vehículos alcanzado · ${stringResource(R.string.plans_cta_unlock)}",
                        style = typo.hudLabel,
                        color = palette.brandAccent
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
                enabled = enabled && !limitReached,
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
    billingState: BillingUiState,
    selectedBillingPeriod: BillingPeriod,
    enabled: Boolean,
    onSelectBillingPeriod: (BillingPeriod) -> Unit,
    onPurchaseOrActivatePlan: (SubscriptionTier) -> Unit,
    onRestorePurchases: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    val effectivePeriod = if (selectedBillingPeriod == BillingPeriod.ANNUAL) {
        BillingPeriod.ANNUAL
    } else {
        BillingPeriod.MONTHLY
    }

    // Banner ético superior: 100% seguridad vial gratuita y 0 anuncios invasivos
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.confirmedBg,
        border = BorderStroke(1.5.dp, palette.confirmed)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = palette.confirmed
                )
                Text(
                    text = stringResource(R.string.plans_ethical_title),
                    style = typo.alertTitle,
                    color = palette.confirmed
                )
            }
            Text(
                text = stringResource(R.string.plans_safety_free_guarantee),
                style = typo.hudLabel,
                color = palette.textPrimary
            )
            Text(
                text = stringResource(R.string.plans_ethical_body),
                style = typo.caption,
                color = palette.textSecondary
            )
        }
    }

    // Estado transparente de Google Play Billing y botón Restaurar compras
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
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = palette.brandAccent
                    )
                    Text(
                        text = stringResource(R.string.plans_billing_status_title),
                        style = typo.hudLabel,
                        color = palette.textPrimary
                    )
                }
                val storeBadgeText = when {
                    billingState.isPlayStoreReady && billingState.storeCatalogLoaded ->
                        stringResource(R.string.plans_billing_store_ready)
                    billingState.isDebugEvaluationAllowed ->
                        stringResource(R.string.plans_billing_debug_badge)
                    else -> stringResource(R.string.plans_billing_store_offline)
                }
                TierPillBadge(
                    label = storeBadgeText,
                    highlighted = billingState.isPlayStoreReady && billingState.storeCatalogLoaded
                )
            }

            Text(
                text = billingState.statusMessageEs.ifBlank {
                    stringResource(R.string.plans_billing_connecting)
                },
                style = typo.caption,
                color = palette.textSecondary
            )

            OutlinedButton(
                onClick = onRestorePurchases,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.Restore, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.plans_restore_purchases),
                    style = typo.hudLabel
                )
            }
        }
    }

    // Selector Mensual vs Anual (-30 % aprox.)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val isMonthly = effectivePeriod == BillingPeriod.MONTHLY
        val isAnnual = effectivePeriod == BillingPeriod.ANNUAL
        Button(
            onClick = { onSelectBillingPeriod(BillingPeriod.MONTHLY) },
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .sizeIn(minHeight = 52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isMonthly) palette.brandAccent else palette.surface2,
                contentColor = if (isMonthly) palette.textOnAccent else palette.textPrimary
            )
        ) {
            Text(
                text = stringResource(R.string.plans_period_monthly),
                style = typo.hudLabel,
                textAlign = TextAlign.Center
            )
        }
        Button(
            onClick = { onSelectBillingPeriod(BillingPeriod.ANNUAL) },
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .sizeIn(minHeight = 52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isAnnual) palette.brandAccent else palette.surface2,
                contentColor = if (isAnnual) palette.textOnAccent else palette.textPrimary
            )
        ) {
            Text(
                text = stringResource(R.string.plans_period_annual),
                style = typo.hudLabel,
                textAlign = TextAlign.Center
            )
        }
    }

    val unitMonth = stringResource(R.string.plans_unit_month_short)
    val unitYear = stringResource(R.string.plans_unit_year_short)

    // Tarjetas completas desde SubscriptionCatalog.PLANS
    SubscriptionCatalog.PLANS.forEach { spec ->
        val selected = activeTier == spec.tier
        val safetyOk = EntitlementPolicy.isSafetyCoreGuaranteed(spec.tier)
        val monthlyEur: Double? = spec.monthlyPriceEur
        val annualEur: Double? = spec.annualPriceEur
        val prodMonthly: String? = spec.productIdMonthly
        val prodAnnual: String? = spec.productIdAnnual
        val specMaxVehicles: Int? = spec.maxVehicles

        val storePrice = when (effectivePeriod) {
            BillingPeriod.ANNUAL -> prodAnnual?.takeIf { it.isNotBlank() }?.let {
                billingState.formattedPricesByProductId[it]
            }
            BillingPeriod.MONTHLY, BillingPeriod.NONE -> prodMonthly?.takeIf { it.isNotBlank() }?.let {
                billingState.formattedPricesByProductId[it]
            }
        }

        val displayPrice = when {
            spec.tier == SubscriptionTier.FREE -> stringResource(R.string.plans_price_free)
            !storePrice.isNullOrBlank() -> {
                val unit = if (effectivePeriod == BillingPeriod.ANNUAL) unitYear else unitMonth
                if (storePrice.contains("/")) storePrice else "$storePrice/$unit"
            }
            effectivePeriod == BillingPeriod.ANNUAL -> "${formatEurEs(annualEur ?: 0.0)}/$unitYear"
            else -> "${formatEurEs(monthlyEur ?: 0.0)}/$unitMonth"
        }

        val priceSubtitle = when {
            spec.tier == SubscriptionTier.FREE -> "0,00 € para siempre · 0 anuncios · Sin tarjeta"
            effectivePeriod == BillingPeriod.ANNUAL ->
                "Equivalente a ${formatEurEs((annualEur ?: 0.0) / 12.0)}/$unitMonth · o ${formatEurEs(monthlyEur ?: 0.0)}/$unitMonth · IVA 21 % incl."
            else ->
                "O ${formatEurEs(annualEur ?: 0.0)}/$unitYear (-30 % aprox.) · IVA 21 % incl."
        }

        val vehicleLimitLabel = when {
            specMaxVehicles == null || specMaxVehicles >= 100 -> stringResource(R.string.plans_vehicles_unlimited)
            specMaxVehicles == 1 -> stringResource(R.string.plans_vehicles_one)
            else -> stringResource(R.string.plans_vehicles_up_to, specMaxVehicles)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) palette.confirmed else palette.border
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(spec.titleEs, style = typo.sectionTitle, color = palette.textPrimary)
                        Text(displayPrice, style = typo.alertTitle, color = palette.brandAccent)
                    }
                    if (selected) {
                        TierPillBadge(label = stringResource(R.string.plans_active_badge), highlighted = true)
                    } else if (safetyOk) {
                        TierPillBadge(label = "Seguridad 100%", highlighted = true)
                    }
                }

                Text(text = priceSubtitle, style = typo.caption, color = palette.textMuted)

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface2,
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.plans_vehicles_limit_label),
                            style = typo.caption,
                            color = palette.textSecondary
                        )
                        Text(
                            text = vehicleLimitLabel,
                            style = typo.hudLabel,
                            color = palette.textPrimary
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    spec.highlightsEs.forEach { bullet ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = palette.confirmed,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(16.dp)
                            )
                            Text(
                                text = bullet,
                                style = typo.body,
                                color = palette.textSecondary
                            )
                        }
                    }
                }

                val buttonText = when {
                    selected -> stringResource(R.string.plans_active_badge)
                    spec.tier == SubscriptionTier.FREE -> stringResource(R.string.plans_activate_free)
                    !billingState.isPlayStoreReady && billingState.isDebugEvaluationAllowed ->
                        stringResource(R.string.plans_activate_debug_action, spec.titleEs)
                    else -> "${stringResource(R.string.plans_subscribe_action, spec.titleEs)} · $displayPrice"
                }

                Button(
                    onClick = { onPurchaseOrActivatePlan(spec.tier) },
                    enabled = enabled && !selected,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) palette.confirmed else palette.brandAccent,
                        contentColor = palette.textOnAccent
                    )
                ) {
                    Text(
                        text = buttonText,
                        style = typo.hudLabel,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    // Tabla comparativa de funciones basada en EntitlementPolicy
    PlansComparisonTableCard()
}

@Composable
private fun PlansComparisonTableCard() {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography

    val featureRows = listOf(
        "Alertas esenciales seguridad (STOP, Ceda, Peatones, Radares)" to FeatureKey.BASIC_SAFETY_ALERTS,
        "Navegación HUD y límites con fuente/confianza" to FeatureKey.NAVIGATION_CORE,
        "Mapas y rutas 100 % offline por provincia/CCAA" to FeatureKey.OFFLINE_REGIONS,
        "Comparador avanzado (hasta 3 rutas, peajes, eco)" to FeatureKey.MULTI_ROUTE_COMPARISON,
        "Vehículos pesados (gálibo/masa) y ZBE avanzada" to FeatureKey.VEHICLE_RESTRICTIONS_ZBE,
        "Corredor meteorológico AEMET completo" to FeatureKey.AEMET_FULL_CORRIDOR,
        "Android Auto / CarPlay avanzado" to FeatureKey.ANDROID_AUTO_ADVANCED,
        "Road Stats historial y exportación" to FeatureKey.ROAD_STATS_EXPORT,
        "ROADGUARD PREDICT completo en corredor" to FeatureKey.PREDICT_CORRIDOR,
        "ROAD AI visión local en dispositivo (0 bytes nube)" to FeatureKey.ROAD_AI_VISION,
        "Telemetría OBD-II solo lectura" to FeatureKey.OBD2_TELEMETRY
    )

    val maxFree: Int? = EntitlementPolicy.maxVehicles(SubscriptionTier.FREE)
    val maxPrem: Int? = EntitlementPolicy.maxVehicles(SubscriptionTier.PREMIUM)
    val maxPlus: Int? = EntitlementPolicy.maxVehicles(SubscriptionTier.PREMIUM_PLUS)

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
                text = stringResource(R.string.plans_comparison_title),
                style = typo.sectionTitle,
                color = palette.textPrimary
            )

            ComparisonRow(
                label = stringResource(R.string.plans_col_feature),
                freeVal = stringResource(R.string.plans_col_free),
                premVal = stringResource(R.string.plans_col_premium),
                plusVal = stringResource(R.string.plans_col_plus),
                isHeader = true
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(palette.border)
            )
            ComparisonRow(
                label = "Publicidad invasiva",
                freeVal = "0",
                premVal = "0",
                plusVal = "0",
                isHeader = false
            )
            ComparisonRow(
                label = "Perfiles de vehículo",
                freeVal = formatQuotaShort(maxFree),
                premVal = formatQuotaShort(maxPrem),
                plusVal = formatQuotaShort(maxPlus),
                isHeader = false
            )

            featureRows.forEach { (label, key) ->
                val f = if (EntitlementPolicy.isFeatureEnabled(SubscriptionTier.FREE, key)) "✓" else "—"
                val p = if (EntitlementPolicy.isFeatureEnabled(SubscriptionTier.PREMIUM, key)) "✓" else "—"
                val pp = if (EntitlementPolicy.isFeatureEnabled(SubscriptionTier.PREMIUM_PLUS, key)) "✓" else "—"
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(palette.border.copy(alpha = 0.5f))
                )
                ComparisonRow(
                    label = label,
                    freeVal = f,
                    premVal = p,
                    plusVal = pp,
                    isHeader = false
                )
            }
        }
    }
}

@Composable
private fun ComparisonRow(
    label: String,
    freeVal: String,
    premVal: String,
    plusVal: String,
    isHeader: Boolean
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val textStyle = if (isHeader) typo.hudLabel else typo.caption
    val labelColor = if (isHeader) palette.textPrimary else palette.textSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = textStyle,
            color = labelColor,
            modifier = Modifier
                .weight(2.2f)
                .padding(end = 6.dp)
        )
        listOf(freeVal, premVal, plusVal).forEach { cell ->
            val cellColor = when {
                isHeader -> palette.brandAccent
                cell == "✓" || cell == "0" -> palette.confirmed
                cell == "—" -> palette.textMuted
                else -> palette.textPrimary
            }
            Text(
                text = cell,
                style = if (isHeader) typo.caption else typo.hudLabel,
                color = cellColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(0.75f)
            )
        }
    }
}

@Composable
private fun UpgradeFeatureBanner(
    message: String,
    requiredTierLabel: String,
    ctaLabel: String,
    enabled: Boolean,
    onOpenPlans: () -> Unit
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.pendingBg,
        border = BorderStroke(1.5.dp, palette.pending)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = palette.pending
                    )
                    Text(
                        text = "Función $requiredTierLabel",
                        style = typo.alertTitle,
                        color = palette.textPrimary
                    )
                }
                TierPillBadge(label = requiredTierLabel, highlighted = false)
            }
            Text(
                text = message,
                style = typo.body,
                color = palette.textSecondary
            )
            Button(
                onClick = onOpenPlans,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .sizeIn(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.brandAccent,
                    contentColor = palette.textOnAccent
                )
            ) {
                Text(text = ctaLabel, style = typo.hudLabel)
            }
        }
    }
}

@Composable
private fun TierPillBadge(
    label: String,
    highlighted: Boolean
) {
    val palette = RoadGuardTheme.palette
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (highlighted) palette.confirmedBg else palette.surface2,
        border = BorderStroke(1.dp, if (highlighted) palette.confirmed else palette.border)
    ) {
        Text(
            text = label,
            style = RoadGuardTheme.typography.caption,
            color = if (highlighted) palette.confirmed else palette.textSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun formatEurEs(amount: Double): String =
    String.format(Locale.US, "%.2f €", amount).replace('.', ',')

private fun formatQuotaShort(maxVehicles: Int?): String = when {
    maxVehicles == null || maxVehicles >= 100 -> "∞"
    else -> maxVehicles.toString()
}

private fun tierLabelEs(tier: SubscriptionTier): String = when (tier) {
    SubscriptionTier.FREE -> "FREE"
    SubscriptionTier.PREMIUM -> "PREMIUM"
    SubscriptionTier.PREMIUM_PLUS -> "PREMIUM+"
}

private fun vehicleTypeLabelEs(type: VehicleType): String = when (type) {
    VehicleType.CAR -> "Turismo"
    VehicleType.MOTORCYCLE -> "Motocicleta"
    VehicleType.VAN -> "Furgoneta"
    VehicleType.TRUCK -> "Camión"
    VehicleType.BICYCLE -> "Bicicleta"
}
