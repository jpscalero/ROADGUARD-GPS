package com.roadguard.gps.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.roadguard.core.GeoCountry
import com.roadguard.core.RoadProfile
import com.roadguard.core.SubscriptionTier
import com.roadguard.gps.R
import com.roadguard.gps.navigation.NavigationUiState
import com.roadguard.gps.ui.components.DemoSimulationBanner
import com.roadguard.gps.ui.components.LegalPrimacyBanner
import com.roadguard.gps.ui.theme.RoadGuardTheme
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    uiState: NavigationUiState,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onStartNavigation: () -> Unit,
    onOpenRoutes: () -> Unit,
    onOpenSignalsPredict: () -> Unit,
    onOpenCommunity: () -> Unit,
    onOpenServicesHub: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onToggleBackgroundTracking: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subscriptionTier: SubscriptionTier = SubscriptionTier.FREE,
    onOpenPlans: () -> Unit = {}
) {
    val palette = RoadGuardTheme.palette
    val typo = RoadGuardTheme.typography
    val isDrivingLocked = uiState.currentSpeedKmh > 10

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (uiState.isDemoSimulationActive) {
            DemoSimulationBanner()
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = typo.caption,
                        color = palette.brandAccent
                    )
                    Text(
                        text = stringResource(R.string.home_headline),
                        style = typo.screenTitle,
                        color = palette.textPrimary
                    )
                }
                val planLabel = when (subscriptionTier) {
                    SubscriptionTier.FREE -> stringResource(R.string.home_plan_free)
                    SubscriptionTier.PREMIUM -> stringResource(R.string.home_plan_premium)
                    SubscriptionTier.PREMIUM_PLUS -> stringResource(R.string.home_plan_premium_plus)
                }
                val planShort = when (subscriptionTier) {
                    SubscriptionTier.FREE -> "FREE"
                    SubscriptionTier.PREMIUM -> "PREMIUM"
                    SubscriptionTier.PREMIUM_PLUS -> "PREMIUM+"
                }
                val planChipDesc = stringResource(R.string.home_plan_chip_a11y, planShort)
                val isPaid = subscriptionTier != SubscriptionTier.FREE
                Surface(
                    onClick = onOpenPlans,
                    enabled = !isDrivingLocked,
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .semantics { contentDescription = planChipDesc },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isPaid) palette.confirmedBg else palette.surface2,
                    border = BorderStroke(
                        width = 1.5.dp,
                        color = if (isPaid) palette.confirmed else palette.brandAccent
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = if (isPaid) palette.confirmed else palette.brandAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = planLabel,
                            style = typo.hudLabel,
                            color = if (isPaid) palette.confirmed else palette.textPrimary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.home_subtitle),
                style = typo.body,
                color = palette.textSecondary
            )
        }

        if (!hasLocationPermission) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = palette.pendingBg,
                border = BorderStroke(1.5.dp, palette.pending)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = palette.pending
                        )
                        Text(
                            text = stringResource(R.string.location_permission_title),
                            style = typo.alertTitle,
                            color = palette.textPrimary
                        )
                    }
                    Text(
                        text = stringResource(R.string.location_permission_rationale),
                        style = typo.body,
                        color = palette.textSecondary
                    )
                    Button(
                        onClick = onRequestLocationPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 56.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.pending,
                            contentColor = palette.textOnAccent
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.location_permission_grant),
                            style = typo.hudLabel
                        )
                    }
                }
            }
        }

        // Botón primario de inicio de conducción (>= 64dp)
        Button(
            onClick = onStartNavigation,
            modifier = Modifier
                .fillMaxWidth()
                .sizeIn(minHeight = 64.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.brandAccent,
                contentColor = palette.textOnAccent
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Navigation,
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.home_start_navigation),
                style = typo.alertTitle
            )
        }

        // Estado operativo rápido
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = palette.surface1,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_active_profile) + ": ${roadProfileLabelEs(uiState.preferences.profile)}",
                    style = typo.sectionTitle,
                    color = palette.textPrimary
                )
                Text(
                    text = if (uiState.isOnline) {
                        stringResource(R.string.home_connectivity_online)
                    } else {
                        stringResource(R.string.home_connectivity_offline)
                    },
                    style = typo.hudLabel,
                    color = if (uiState.isOnline) palette.confirmed else palette.pending
                )
                Text(
                    text = when {
                        !uiState.hasLocationFix || uiState.isGpsSignalLost ->
                            stringResource(R.string.home_location_searching)
                        !uiState.isBackgroundServiceRunning ->
                            stringResource(R.string.home_location_stopped)
                        else -> stringResource(
                            R.string.home_location_active,
                            (uiState.gpsAccuracyMeters ?: 0.0f).roundToInt()
                        )
                    },
                    style = typo.caption,
                    color = when {
                        !uiState.hasLocationFix || uiState.isGpsSignalLost -> palette.pending
                        !uiState.isBackgroundServiceRunning -> palette.textMuted
                        else -> palette.confirmed
                    }
                )
                Text(
                    text = if (uiState.isBackgroundServiceRunning) {
                        stringResource(R.string.home_background_active)
                    } else {
                        stringResource(R.string.home_background_inactive)
                    },
                    style = typo.caption,
                    color = palette.textMuted
                )
            }
        }

        // Control del servicio en segundo plano (bloqueado si circula > 10 km/h)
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.settings_background_tracking),
                        style = typo.body,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = uiState.isBackgroundServiceRunning,
                        onCheckedChange = onToggleBackgroundTracking,
                        enabled = !isDrivingLocked
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onOpenRoutes,
                enabled = !isDrivingLocked,
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.Route, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.nav_routes), style = typo.hudLabel)
            }

            OutlinedButton(
                onClick = onOpenSignalsPredict,
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.Traffic, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.nav_signals), style = typo.hudLabel)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onOpenCommunity,
                enabled = !isDrivingLocked,
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.ReportProblem, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.nav_community), style = typo.hudLabel)
            }

            OutlinedButton(
                onClick = onOpenServicesHub,
                enabled = !isDrivingLocked,
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.DirectionsCar, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.nav_services), style = typo.hudLabel)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onOpenSettings,
                enabled = !isDrivingLocked,
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.Tune, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.nav_settings), style = typo.hudLabel)
            }

            OutlinedButton(
                onClick = onOpenPrivacy,
                enabled = !isDrivingLocked,
                modifier = Modifier
                    .weight(1f)
                    .sizeIn(minHeight = 56.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, palette.border)
            ) {
                Icon(imageVector = Icons.Rounded.PrivacyTip, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.nav_privacy), style = typo.hudLabel)
            }
        }

        if (isDrivingLocked) {
            Text(
                text = stringResource(R.string.driving_lock_notice),
                style = typo.hudLabel,
                color = palette.dangerText
            )
        }

        LegalPrimacyBanner()
    }
}

fun roadProfileLabelEs(profile: RoadProfile): String = when (profile) {
    RoadProfile.URBAN -> "Urbano"
    RoadProfile.CONVENTIONAL -> "Convencional"
    RoadProfile.DUAL_CARRIAGEWAY -> "Autovía"
    RoadProfile.MOTORWAY -> "Autopista"
    RoadProfile.NIGHT -> "Nocturno"
    RoadProfile.CUSTOM -> "Personalizado"
}

fun geoCountryLabelEs(country: GeoCountry): String = when (country) {
    GeoCountry.ES -> "España (DGT)"
    GeoCountry.FR -> "Francia (zona peligro)"
    GeoCountry.DE -> "Alemania (restricción radar)"
    GeoCountry.CH -> "Suiza (radares desactivados)"
}
